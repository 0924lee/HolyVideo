package com.holyvideo.app.park

/**
 * Challenge pages are recognized on their own. A firewall block is not a
 * challenge, and parsing the HTML is not the click.
 */
object ParkChallenge {
    fun firewall(body: String): Boolean {
        return body.contains("cf-error-details") &&
            Regex("""you have been blocked|why have i been blocked|error code:?\s*10(?:0[69]|20)\b""", RegexOption.IGNORE_CASE)
                .containsMatchIn(body)
    }

    fun markers(body: String, title: String = ""): Boolean {
        if (firewall(body)) return false
        val pageTitle = title.ifEmpty {
            Regex("""<title[^>]*>([^<]*)</title>""", RegexOption.IGNORE_CASE).find(body)?.groupValues?.getOrNull(1).orEmpty()
        }
        if (Regex("""^\s*(?:Just a moment|Attention Required)(?:\b|\s|\.)""", RegexOption.IGNORE_CASE).containsMatchIn(pageTitle)) {
            return true
        }
        if (body.contains("cloudflare", ignoreCase = true) &&
            Regex(
                """^\s*(?:请稍候|請稍候|请稍等|請稍等|しばらくお待ちください|잠시만 기다리세요|Un momento|Einen Moment|Один момент|لحظة واحدة)(?:[\s.…!！]|$)""",
                RegexOption.IGNORE_CASE,
            ).containsMatchIn(pageTitle)
        ) {
            return true
        }
        return Regex(
            """(?:window\.)?_cf_chl_opt\s*=|id\s*=\s*["'](?:challenge-form|cf-challenge-running)["']""",
            RegexOption.IGNORE_CASE,
        ).containsMatchIn(body) ||
            (!body.contains('<') && Regex("""^\s*(?:Just a moment|Attention Required)\b""", RegexOption.IGNORE_CASE).containsMatchIn(body))
    }

    fun frameAllowed(url: String, mainFrame: Boolean): Boolean {
        if (mainFrame) return false
        if (url == "about:blank") return true
        val uri = runCatching { java.net.URI(url) }.getOrNull() ?: return false
        return uri.scheme == "https" && uri.host == "challenges.cloudflare.com" &&
            ParkDomains.httpsPort(uri) == 443 && uri.userInfo.isNullOrEmpty()
    }

    /** Main-frame loads stay on the declared origin. Subframes may open a blank page or the challenge host. */
    fun allowNavigation(url: String, mainFrame: Boolean, documentAllowed: Boolean): Boolean {
        if (!mainFrame) return frameAllowed(url, false)
        return documentAllowed
    }

    fun hardStatus(status: Int): Boolean = status == 403 || status == 429 || status == 451 || status == 503

    fun legalNotice(body: String, title: String = ""): Boolean {
        val text = (title + "\n" + body.take(12_000)).lowercase()
        return "unavailable for legal reasons" in text ||
            "error 451" in text ||
            "http 451" in text ||
            "not available in your country" in text ||
            "not available in your region" in text ||
            "由于法律" in text ||
            "法律原因" in text ||
            "法律限制" in text ||
            "所在的地区" in text ||
            "地区限制" in text
    }

    fun blockPage(body: String, title: String = ""): Boolean {
        if (firewall(body)) return false
        val text = (title + "\n" + body.take(12_000)).lowercase()
        return "checking your browser" in text ||
            "cf-browser-verification" in text ||
            "enable javascript and cookies" in text ||
            "challenge-platform" in text ||
            ("cloudflare" in text && ("access denied" in text || "attention required" in text))
    }

    /**
     * A hard status is not a finished listing while the document is still a
     * challenge, an interstitial, or a legal/region notice. A firewall block
     * is reported on its own and is not held as a clickable challenge.
     */
    fun pendingHard(status: Int, body: String, title: String = ""): Boolean {
        if (!hardStatus(status) || firewall(body)) return false
        if (markers(body, title) || legalNotice(body, title) || blockPage(body, title)) return true
        return body.contains("cloudflare", ignoreCase = true)
    }

    /** Whether this document may be returned to the script. */
    fun deliver(status: Int, body: String, title: String = ""): Boolean {
        if (body.length < 200 || firewall(body) || markers(body, title)) return false
        return !pendingHard(status, body, title)
    }

    /**
     * Installed before page nodes exist so a closed shadow root can still be found.
     * The click itself is a real touch, checked against this snapshot.
     */
    const val DOCUMENT_SCRIPT = """
(() => {
  if (window !== window.top || window.__parkChallengeInput) return;
  const roots = new WeakMap();
  const attach = Element.prototype.attachShadow;
  Element.prototype.attachShadow = function(...args) {
    const root = Reflect.apply(attach, this, args);
    roots.set(this, root);
    return root;
  };
  const token = [...crypto.getRandomValues(new Uint32Array(4))].join('-');
  let attempts = 0, lastInput = -Infinity;
  const trusted = value => {
    try {
      const u = new URL(value);
      return u.protocol === 'https:' && u.hostname === 'challenges.cloudflare.com' &&
        !u.port && !u.username && !u.password;
    } catch (_) { return false; }
  };
  const snapshot = (expected, take = false) => {
    const attemptToken = token + '-' + attempts;
    if (attempts >= 3 || performance.now() - lastInput < 8000 ||
        (expected && expected !== attemptToken) || document.readyState !== 'complete') return null;
    const frames = [];
    let budget = 10000;
    const visit = (root, depth = 0) => {
      if (depth > 32) { budget = 0; return; }
      for (const el of root.querySelectorAll('*')) {
        if (--budget <= 0) return;
        if (el.tagName === 'IFRAME' && trusted(el.src)) frames.push(el);
        const shadow = roots.get(el) || el.shadowRoot;
        if (shadow) visit(shadow, depth + 1);
      }
    };
    visit(document);
    if (budget <= 0 || frames.length !== 1) return null;
    const frame = frames[0], r = frame.getBoundingClientRect();
    for (let node = frame; node; node = node.parentElement || node.getRootNode().host) {
      const style = getComputedStyle(node);
      if (style.visibility !== 'visible' || style.display === 'none' || Number(style.opacity) === 0) return null;
    }
    if (r.width < 290 || r.width > 310 || r.height < 60 || r.height > 85 ||
        r.x < 0 || r.y < 0 || r.right > innerWidth || r.bottom > innerHeight) return null;
    const x = r.x + 28, y = r.y + r.height / 2;
    let root = document, hit;
    for (let depth = 0; depth <= 32; depth++) {
      hit = root.elementFromPoint(x, y);
      if (!hit) return null;
      const shadow = roots.get(hit) || hit.shadowRoot;
      if (!shadow) break;
      root = shadow;
    }
    if (hit !== frame) return null;
    if (take) { attempts++; lastInput = performance.now(); }
    return {token: attemptToken, url: location.href, frame: frame.src, x, y,
      width: innerWidth, height: innerHeight};
  };
  Object.defineProperty(window, '__parkChallengeInput', {
    value: Object.freeze({snapshot}), configurable: false, writable: false
  });
})();
"""
}

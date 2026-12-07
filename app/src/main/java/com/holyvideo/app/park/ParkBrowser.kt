package com.holyvideo.app.park

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.annotation.Keep
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.NonCancellable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.coroutineContext
import kotlin.coroutines.resume

/**
 * Site requests that ask for a browser. Each origin has its own page, created
 * from the current activity and kept on screen at LeePark's 1024×768. The page
 * is behind the current screen until a check has to be finished by hand. A GET
 * document is opened by navigation. The body is returned in pieces so a large
 * page is not cut off.
 */
@SuppressLint("SetJavaScriptEnabled")
class ParkBrowser(
    @Suppress("UNUSED_PARAMETER") app: Context,
    private val cookies: ParkCookies,
    private val gateFor: (String) -> ParkGate? = { null },
) {
    private val pages = ConcurrentHashMap<String, OriginPage>()
    private val pending = ConcurrentHashMap<String, Accumulator>()
    private val bridge = Bridge()

    suspend fun fetch(request: ParkRequest): ParkHttpResult {
        val origin = request.origin.ifBlank { ParkPlayback.origin(request.url) }
        val page = pages.getOrPut(pageKey(request.source, origin)) { OriginPage() }
        page.used = SystemClock.uptimeMillis()
        return page.mutex.withLock {
            trim(page)
            try {
                withContext(Dispatchers.Main) {
                    val web = ensure(page)
                    prepare(web)
                    withTimeout(request.timeoutMs.coerceIn(8_000L, 90_000L).let { limit ->
                        if (request.responseBase64) limit else maxOf(limit, 75_000L)
                    }) {
                        val method = request.method.uppercase()
                        if (request.responseBase64 || (method != "GET" && method != "HEAD")) {
                            pageFetch(page, web, request)
                        } else {
                            readDocument(page, web, request)
                        }
                    }
                }
            } catch (error: TimeoutCancellationException) {
                withContext(NonCancellable + Dispatchers.Main) { page.view?.stopLoading() }
                throw timeout(request.url)
            } finally {
                withContext(NonCancellable + Dispatchers.Main) {
                    page.view?.let { web ->
                        if (!coroutineContext.isActive) web.stopLoading()
                        ParkWebWindow.conceal(web)
                    }
                }
            }
        }
    }

    private fun ensure(page: OriginPage): WebView {
        page.view?.let { existing ->
            val host = existing.context as? android.app.Activity
            if (host != null && !host.isDestroyed) return existing
            ParkWebWindow.detach(existing)
            existing.destroy()
            page.view = null
        }
        val created = ParkWebWindow.create() ?: throw ParkException("浏览器窗口没有挂上", "NETWORK")
        created.settings.javaScriptEnabled = true
        created.settings.domStorageEnabled = true
        created.settings.useWideViewPort = true
        created.settings.loadWithOverviewMode = false
        created.settings.userAgentString = ParkUserAgent.install(created.context).ifBlank {
            ParkUserAgent.remember(created.settings.userAgentString.orEmpty())
        }
        created.settings.mediaPlaybackRequiresUserGesture = true
        created.settings.javaScriptCanOpenWindowsAutomatically = false
        created.settings.setSupportMultipleWindows(false)
        created.settings.allowFileAccess = false
        created.settings.allowContentAccess = false
        created.settings.loadsImagesAutomatically = true
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(created, true)
        created.addJavascriptInterface(bridge, "ParkBrowser")
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(created, ParkChallenge.DOCUMENT_SCRIPT, setOf("*"))
        }
        created.isFocusable = false
        created.isFocusableInTouchMode = false
        page.view = created
        return created
    }

    private fun trim(keep: OriginPage) {
        val idle = pages.entries.filter { it.value !== keep && !it.value.mutex.isLocked }.sortedBy { it.value.used }
        var extra = pages.size - 4
        for (entry in idle) {
            if (extra <= 0) return
            if (!pages.remove(entry.key, entry.value)) continue
            extra -= 1
            val web = entry.value.view
            entry.value.view = null
            if (web != null) {
                Handler(Looper.getMainLooper()).post {
                    ParkWebWindow.detach(web)
                    web.destroy()
                }
            }
        }
    }

    private fun pageKey(source: String, origin: String): String = "$source\n$origin"

    private fun prepare(web: WebView) {
        web.onResume()
        web.alpha = 1f
        web.visibility = View.VISIBLE
        ParkWebWindow.attach(web)
        val window = web.context as? android.app.Activity
        val (widthPx, heightPx) = if (window != null) ParkWebWindow.size(window) else ParkWebWindow.PAGE_WIDTH to ParkWebWindow.PAGE_HEIGHT
        val width = View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY)
        val height = View.MeasureSpec.makeMeasureSpec(heightPx, View.MeasureSpec.EXACTLY)
        web.measure(width, height)
        web.layout(0, 0, widthPx, heightPx)
    }

    private suspend fun readDocument(page: OriginPage, web: WebView, request: ParkRequest): ParkHttpResult {
        val gate = gateFor(request.source)
        applyCookies(request)
        val ticket = ++page.generation
        val status = AtomicInteger(200)
        val startedNav = java.util.concurrent.atomic.AtomicBoolean(false)
        val landed = java.util.concurrent.atomic.AtomicReference("")
        val before = readLocation(web)
        web.webViewClient = client(request.origin.ifBlank { request.url }, status, startedNav, landed)
        web.loadUrl(request.url, extraHeaders(request.headers))
        val started = SystemClock.uptimeMillis()
        var contentSince = 0L
        val gates = GatePace(gate)
        while (true) {
            coroutineContext.ensureActive()
            if (ticket != page.generation) throw ParkException("页面已切换", "CANCELLED", url = request.url)
            delay(350)
            val probe = probe(web, gate) ?: continue
            val now = SystemClock.uptimeMillis()
            if (probe.firewall) throw firewall(request.url)
            val hold = waiting(web, request, probe, started, gates) || ParkChallenge.pendingHard(status.get(), probe.sample, probe.title)
            surface(web, hold, started, gates)
            if (hold) {
                contentSince = 0L
                continue
            }
            val requested = ParkDocument.sameDocument(request.url, probe.href)
            val stillThePreviousPage = requested && before.isNotBlank() &&
                ParkDocument.sameDocument(request.url, before) && !startedNav.get()
            if (stillThePreviousPage) continue
            val landedHere = startedNav.get() && probe.href.isNotBlank() && probe.href != before &&
                ParkDocument.sameDocument(landed.get(), probe.href)
            if (!requested && !landedHere) {
                contentSince = 0L
                continue
            }
            if (probe.length < 200) {
                contentSince = 0L
                continue
            }
            if (contentSince == 0L) contentSince = now
            if (!ParkDocument.settled(probe.ready, probe.length, now - contentSince, false)) continue
            if (requested && ParkDocument.sameHost(request.url, probe.href)) {
                val html = dump(web, probe.href)
                if (ParkChallenge.firewall(html)) throw firewall(request.url)
                if (ParkChallenge.deliver(status.get(), html, "")) {
                    ParkWebWindow.conceal(web)
                    return result(request, status.get(), html, probe.href)
                }
                contentSince = 0L
            } else if (landedHere) {
                return pageFetch(page, web, request)
            }
        }
    }

    private suspend fun pageFetch(page: OriginPage, web: WebView, request: ParkRequest): ParkHttpResult {
        val gate = gateFor(request.source)
        val origin = request.origin.ifBlank { ParkPlayback.origin(request.url) }.trimEnd('/')
        val here = readLocation(web)
        if (origin.startsWith("http") && !ParkDocument.sameHost(origin, here)) {
            applyCookies(request)
            val status = AtomicInteger(200)
            web.webViewClient = client(origin, status, java.util.concurrent.atomic.AtomicBoolean(true), java.util.concurrent.atomic.AtomicReference(origin))
            web.loadUrl("$origin/", extraHeaders(request.headers))
            val started = SystemClock.uptimeMillis()
            var contentSince = 0L
            val gates = GatePace(gate)
            val ticket = page.generation
            while (true) {
                coroutineContext.ensureActive()
                if (ticket != page.generation) throw ParkException("页面已切换", "CANCELLED", url = request.url)
                delay(350)
                val probe = probe(web, gate) ?: continue
                val now = SystemClock.uptimeMillis()
                if (probe.firewall) throw firewall(request.url)
                val hold = waiting(web, request, probe, started, gates) || ParkChallenge.pendingHard(status.get(), probe.sample, probe.title)
                surface(web, hold, started, gates)
                if (hold) {
                    contentSince = 0L
                    continue
                }
                if (!ParkDocument.sameHost(origin, probe.href) || probe.length < 200) {
                    contentSince = 0L
                    continue
                }
                if (contentSince == 0L) contentSince = now
                if (ParkDocument.settled(probe.ready, probe.length, now - contentSince, false)) break
            }
        }
        return scripted(web, request)
    }

    /**
     * A click is not a pass. The same document is offered at most three times,
     * and only after the WebView is actually attached. The caller keeps the
     * page until the challenge and the age gate are gone.
     */
    private suspend fun waiting(web: WebView, request: ParkRequest, probe: Probe, started: Long, pace: GatePace): Boolean {
        val now = SystemClock.uptimeMillis()
        if (pace.href.isNotEmpty() && !ParkDocument.sameDocument(pace.href, probe.href)) {
            pace.clicks = 0
            pace.lastClick = 0L
        }
        if (probe.href.isNotBlank()) pace.href = probe.href
        if (probe.challenge) {
            val gap = if (pace.clicks == 0) 5_000L else 8_000L
            if (pace.clicks < 3 && now - started >= gap && now - pace.lastClick >= gap) {
                if (!awaitAttached(web)) throw ParkException("浏览器窗口没有挂上", "NETWORK", url = request.url)
                pace.lastClick = now
                when (ParkChallengeInput.click(web)) {
                    null -> throw ParkException("浏览器窗口没有挂上", "NETWORK", url = request.url)
                    true -> pace.clicks++
                    false -> Unit
                }
            }
            return true
        }
        val gate = pace.gate
        if (gate != null && probe.gate) {
            pace.sawGate = true
            if (pace.ageClicks < 3 && now - pace.lastAge > 3_000L) {
                pace.lastAge = now
                if (clickAge(web, gate)) pace.ageClicks++
            }
            return true
        }
        if (gate != null && pace.sawGate && !probe.content) return true
        if (gate != null && pace.sawGate && !cookiesReady(request, gate)) return true
        return false
    }

    private suspend fun awaitAttached(web: WebView): Boolean {
        repeat(8) {
            if (ParkWebWindow.attach(web) && web.isAttachedToWindow && web.width > 0 && web.height > 0) return true
            delay(250)
        }
        return web.isAttachedToWindow && web.width > 0 && web.height > 0
    }

    private fun surface(web: WebView, hold: Boolean, started: Long, pace: GatePace) {
        if (!hold) {
            if (pace.revealed) {
                ParkWebWindow.conceal(web)
                pace.revealed = false
            }
            return
        }
        if (!pace.revealed && SystemClock.uptimeMillis() - started >= 18_000L) {
            pace.revealed = ParkWebWindow.reveal(web)
        }
    }

    private fun firewall(url: String): ParkException {
        return ParkException("站点拒绝了当前网络的访问，请更换网络或代理后重试", "BLOCKED", url = url)
    }

    private suspend fun clickAge(web: WebView, gate: ParkGate): Boolean {
        val source = """
            (function(){
              var gate;
              try { gate = document.querySelector(${ParkEngine.js(gate.selector)}); } catch (e) { return false; }
              if (!gate) return false;
              var check = ${ParkEngine.js(gate.checkSelector)};
              if (check) {
                var box;
                try { box = document.querySelector(check); } catch (e) { box = null; }
                if (box && gate.contains(box) && box.type === 'checkbox' && !box.checked) box.click();
              }
              var button;
              try { button = document.querySelector(${ParkEngine.js(gate.clickSelector)}); } catch (e) { return false; }
              if (!button || !gate.contains(button)) return false;
              button.click();
              return true;
            })()
        """.trimIndent()
        return eval(web, source) == "true"
    }

    private fun cookiesReady(request: ParkRequest, gate: ParkGate): Boolean {
        val url = request.origin.ifBlank { request.url }
        capture(request, url)
        val have = cookies.get(request.source, url).keys
        return gate.requiredCookies.all { it in have }
    }

    private fun client(
        origin: String,
        status: AtomicInteger,
        startedNav: java.util.concurrent.atomic.AtomicBoolean,
        landed: java.util.concurrent.atomic.AtomicReference<String>,
    ) = object : WebViewClient() {
        override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
            status.set(200)
            landed.set(url.orEmpty())
            startedNav.set(true)
            view?.evaluateJavascript(ParkChallenge.DOCUMENT_SCRIPT, null)
        }

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val url = request.url?.toString().orEmpty()
            val documentAllowed = allowsMainDocument(url, origin)
            return !ParkChallenge.allowNavigation(url, request.isForMainFrame, documentAllowed)
        }

        override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, errorResponse: WebResourceResponse) {
            if (!request.isForMainFrame) return
            val failed = request.url?.toString().orEmpty()
            val current = landed.get()
            if (failed.isBlank()) return
            if (current.isNotBlank() && failed != current && !ParkDocument.sameDocument(current, failed)) return
            status.set(errorResponse.statusCode)
        }
    }

    private fun allowsMainDocument(url: String, origin: String): Boolean {
        val uri = runCatching { java.net.URI(url) }.getOrNull() ?: return false
        if (uri.scheme != "https" || ParkDomains.httpsPort(uri) != 443 || !uri.userInfo.isNullOrEmpty()) return false
        return ParkDocument.sameHost(origin, url)
    }

    private suspend fun dump(web: WebView, pageUrl: String): String {
        val id = nextId()
        val script = """
            (function(){
              var html = document.documentElement ? document.documentElement.outerHTML : '';
              var size = ${ParkDocument.CHUNK};
              var parts = Math.max(1, Math.ceil(html.length / size));
              if (html.length > ${ParkDocument.MAX_HTML}) {
                ParkBrowser.done('$id', JSON.stringify({error:'huge'}));
                return;
              }
              for (var i = 0; i < parts; i++) ParkBrowser.chunk('$id', i, parts, html.substring(i * size, (i + 1) * size));
              ParkBrowser.done('$id', JSON.stringify({status:200, url: location.href || ${ParkEngine.js(pageUrl)}}));
            })();
        """.trimIndent()
        val fetched = runScript(web, id, script, ParkDocument.MAX_HTML)
        if (fetched.error.isNotBlank()) throw ParkException("页面不完整", "NETWORK", url = pageUrl)
        return fetched.body
    }

    private suspend fun scripted(web: WebView, request: ParkRequest): ParkHttpResult {
        val id = nextId()
        val max = if (request.responseBase64) ParkDocument.MAX_BINARY_TEXT else ParkDocument.MAX_HTML
        val payload = buildJsonObject {
            put("id", id)
            put("url", request.url)
            put("method", request.method.ifBlank { "GET" }.uppercase())
            put("body", request.body ?: "")
            put("binary", request.responseBase64)
            put("headers", buildJsonObject {
                request.headers.forEach { (key, value) ->
                    if (!key.equals("cookie", true) && !key.equals("user-agent", true) && !key.equals("referer", true) && !key.equals("origin", true)) {
                        put(key, value)
                    }
                }
            })
        }
        val script = """
            (function(){
              var req = $payload;
              var same = false;
              try { same = new URL(req.url).host === location.host; } catch (e) {}
              var init = {method: req.method, headers: req.headers, credentials: same ? 'include' : 'omit', mode: 'cors', redirect: 'follow'};
              if (req.body && req.method !== 'GET' && req.method !== 'HEAD') init.body = req.body;
              var send = function(status, url, text){
                var size = ${ParkDocument.CHUNK};
                var parts = Math.max(1, Math.ceil((text || '').length / size));
                if ((text || '').length > $max) { ParkBrowser.done(req.id, JSON.stringify({error:'huge'})); return; }
                if (text) for (var i = 0; i < parts; i++) ParkBrowser.chunk(req.id, i, parts, text.substring(i * size, (i + 1) * size));
                ParkBrowser.done(req.id, JSON.stringify({status: status, url: url || req.url}));
              };
              fetch(req.url, init).then(function(r){
                if (req.binary) {
                  return r.arrayBuffer().then(function(buf){
                    var bytes = new Uint8Array(buf);
                    var raw = 60000;
                    var parts = Math.max(1, Math.ceil(bytes.length / raw));
                    var text = '';
                    for (var i = 0; i < parts; i++) {
                      var slice = bytes.subarray(i * raw, Math.min(bytes.length, (i + 1) * raw));
                      var bin = '';
                      for (var j = 0; j < slice.length; j++) bin += String.fromCharCode(slice[j]);
                      text += btoa(bin);
                    }
                    send(r.status, r.url, text);
                  });
                }
                return r.text().then(function(body){ send(r.status, r.url, body); });
              }).catch(function(e){
                ParkBrowser.done(req.id, JSON.stringify({error: String(e && e.message || e)}));
              });
            })();
        """.trimIndent()
        val fetched = runScript(web, id, script, max)
        if (fetched.error.isNotBlank()) {
            throw ParkException(
                "浏览器请求失败",
                "NETWORK",
                url = request.url,
                diagnostics = mapOf("transport" to "browser", "reason" to "CONNECTION"),
            )
        }
        return result(request, fetched.status, fetched.body, fetched.url.ifBlank { request.url })
    }

    private suspend fun runScript(web: WebView, id: String, script: String, maxChars: Int): ScriptBody {
        val accumulator = Accumulator(maxChars)
        pending[id] = accumulator
        try {
            web.evaluateJavascript(script, null)
            return accumulator.done.await()
        } finally {
            pending.remove(id)
        }
    }

    private suspend fun probe(web: WebView, gate: ParkGate?): Probe? {
        val selector = gate?.selector.orEmpty()
        val readySelector = gate?.readySelector.orEmpty()
        val raw = withTimeoutOrNull(3_000) {
            eval(
                web,
                """
                (function(){
                  var html = document.documentElement ? document.documentElement.outerHTML : '';
                  var title = document.title || '';
                  var gate = false;
                  var content = true;
                  var selector = ${ParkEngine.js(selector)};
                  var readySelector = ${ParkEngine.js(readySelector)};
                  if (selector) { try { gate = !!document.querySelector(selector); } catch (e) { gate = false; } }
                  if (readySelector) { try { content = !!document.querySelector(readySelector); } catch (e) { content = false; } }
                  return JSON.stringify({
                    ready: document.readyState || '',
                    href: location.href || '',
                    title: title,
                    length: html.length,
                    sample: html.slice(0, 16000),
                    gate: gate,
                    content: content
                  });
                })()
                """.trimIndent(),
            )
        } ?: return null
        val obj = runCatching { Json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return null
        val sample = obj.str("sample")
        val title = obj.str("title")
        return Probe(
            ready = obj.str("ready"),
            href = obj.str("href"),
            title = title,
            sample = sample,
            length = obj.str("length").toIntOrNull() ?: 0,
            challenge = ParkChallenge.markers(sample, title),
            firewall = ParkChallenge.firewall(sample),
            gate = obj.str("gate") == "true",
            content = obj.str("content") != "false",
        )
    }

    private suspend fun readLocation(web: WebView): String =
        withTimeoutOrNull(2_000) { eval(web, "location.href") }.orEmpty()

    private suspend fun eval(web: WebView, expression: String): String = kotlinx.coroutines.suspendCancellableCoroutine { cont ->
        web.evaluateJavascript(expression) { raw ->
            if (cont.isActive) cont.resume(unwrap(raw))
        }
    }

    private fun result(request: ParkRequest, status: Int, body: String, url: String): ParkHttpResult {
        val finalUrl = url.ifBlank { request.url }
        capture(request, finalUrl)
        return ParkHttpResult(
            status = status,
            headers = mapOf("content-type" to if (request.responseBase64) "application/octet-stream" else "text/html"),
            body = body,
            url = finalUrl,
        )
    }

    private fun capture(request: ParkRequest, url: String) {
        val manager = runCatching { CookieManager.getInstance() }.getOrNull() ?: return
        manager.flush()
        listOf(url, request.origin, request.url).filter { it.startsWith("http") }.distinct().forEach { target ->
            cookies.importHeader(request.source, target, manager.getCookie(target).orEmpty())
        }
    }

    private fun applyCookies(request: ParkRequest) {
        val manager = CookieManager.getInstance()
        cookies.header(request.source, request.url).split(";").map { it.trim() }.filter { it.contains("=") }.forEach { pair ->
            manager.setCookie(request.url, "$pair; Path=/")
        }
        manager.flush()
    }

    private fun extraHeaders(headers: Map<String, String>): Map<String, String> {
        return headers.filterKeys { !it.equals("cookie", true) && !it.equals("user-agent", true) }
    }

    private fun unwrap(raw: String?): String {
        if (raw.isNullOrBlank() || raw == "null") return ""
        return runCatching { Json.parseToJsonElement(raw).jsonPrimitive.content }.getOrDefault(raw.trim('"'))
    }

    private fun timeout(url: String): ParkException {
        return ParkException(
            "页面响应超时",
            "NETWORK",
            url = url,
            diagnostics = mapOf("transport" to "browser", "reason" to "RECEIVE_TIMEOUT", "host" to ParkCookies.hostOf(url)),
        )
    }

    private fun nextId(): String = System.nanoTime().toString()

    private class OriginPage {
        val mutex = Mutex()
        var view: WebView? = null
        var generation = 0
        var used = 0L
    }

    private class GatePace(val gate: ParkGate?) {
        var href = ""
        var clicks = 0
        var lastClick = 0L
        var ageClicks = 0
        var lastAge = 0L
        var sawGate = false
        var revealed = false
    }

    private class Probe(
        val ready: String,
        val href: String,
        val title: String,
        val sample: String,
        val length: Int,
        val challenge: Boolean,
        val firewall: Boolean,
        val gate: Boolean,
        val content: Boolean,
    )

    private class ScriptBody(val status: Int, val url: String, val body: String, val error: String)

    private class Accumulator(private val maxChars: Int) {
        private val parts = ArrayList<String?>()
        private var filled = 0
        val done = CompletableDeferred<ScriptBody>()

        fun chunk(index: Int, total: Int, text: String) {
            if (done.isCompleted || total !in 1..400 || index !in 0 until total) return
            synchronized(this) {
                while (parts.size < total) parts.add(null)
                if (parts.size != total || parts[index] != null) return
                parts[index] = text
                filled += 1
            }
        }

        fun finish(json: String) {
            if (done.isCompleted) return
            try {
                finishParsed(json)
            } catch (error: Exception) {
                done.complete(ScriptBody(0, "", "", error.message ?: "页面不完整"))
            }
        }

        private fun finishParsed(json: String) {
            val obj = runCatching { Json.parseToJsonElement(json).jsonObject }.getOrNull()
            if (obj == null) {
                done.complete(ScriptBody(0, "", "", "浏览器请求失败"))
                return
            }
            val error = obj.str("error")
            if (error.isNotBlank()) {
                done.complete(ScriptBody(0, obj.str("url"), "", error))
                return
            }
            val incomplete = synchronized(this) { parts.isNotEmpty() && (filled != parts.size || parts.any { it == null }) }
            if (incomplete) {
                done.complete(ScriptBody(0, obj.str("url"), "", "页面不完整"))
                return
            }
            val body = synchronized(this) { ParkDocument.assemble(parts.map { it.orEmpty() }, maxChars) }
            done.complete(ScriptBody(obj.str("status").toIntOrNull() ?: 200, obj.str("url"), body, ""))
        }
    }

    @Keep
    private inner class Bridge {
        @JavascriptInterface
        fun chunk(id: String, index: Int, total: Int, text: String) {
            pending[id]?.chunk(index, total, text)
        }

        @JavascriptInterface
        fun done(id: String, json: String) {
            pending[id]?.finish(json)
        }
    }
}

package com.holyvideo.app.park

import android.annotation.SuppressLint
import android.content.Context
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.annotation.Keep
import com.holyvideo.app.cms.CmsHeaderPolicy
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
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
 * Site requests that ask for a browser. The WebView is attached to the
 * resumed activity so loading and layout actually finish, then the document
 * is polled instead of waiting for a single onPageFinished. Page text comes
 * back through the bridge in pieces.
 */
@SuppressLint("SetJavaScriptEnabled")
class ParkBrowser(
    app: Context,
    private val cookies: ParkCookies,
) {
    private val application = app.applicationContext
    private val mutex = Mutex()
    private val pending = ConcurrentHashMap<String, Accumulator>()
    private var view: WebView? = null
    private var generation = 0

    init {
        ParkHostActivity.whenGone { activity ->
            val web = view ?: return@whenGone
            val parent = web.parent as? View ?: return@whenGone
            if (parent.context === activity) (parent as? ViewGroup)?.removeView(web)
        }
    }

    suspend fun fetch(request: ParkRequest): ParkHttpResult {
        return mutex.withLock {
            try {
                withContext(Dispatchers.Main) {
                    val web = ensure()
                    attach(web)
                    withTimeout(request.timeoutMs.coerceIn(8_000L, 35_000L)) {
                        val method = request.method.uppercase()
                        if (request.responseBase64 || (method != "GET" && method != "HEAD")) {
                            pageFetch(web, request)
                        } else {
                            readDocument(web, request)
                        }
                    }
                }
            } catch (error: TimeoutCancellationException) {
                withContext(NonCancellable + Dispatchers.Main) { view?.stopLoading() }
                throw timeout(request.url)
            } finally {
                if (!coroutineContext.isActive) {
                    withContext(NonCancellable + Dispatchers.Main) { view?.stopLoading() }
                }
            }
        }
    }

    private fun ensure(): WebView {
        view?.let { return it }
        val created = WebView(application)
        created.settings.javaScriptEnabled = true
        created.settings.domStorageEnabled = true
        created.settings.userAgentString = CmsHeaderPolicy.USER_AGENT
        created.settings.mediaPlaybackRequiresUserGesture = true
        created.settings.javaScriptCanOpenWindowsAutomatically = false
        created.settings.setSupportMultipleWindows(false)
        created.settings.allowFileAccess = false
        created.settings.allowContentAccess = false
        created.settings.loadsImagesAutomatically = true
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(created, true)
        created.addJavascriptInterface(Bridge(), "ParkBrowser")
        created.isFocusable = false
        created.isFocusableInTouchMode = false
        view = created
        return created
    }

    private fun attach(web: WebView) {
        val activity = ParkHostActivity.current() ?: return
        val root = activity.window?.decorView as? ViewGroup ?: return
        if (web.parent === root) return
        (web.parent as? ViewGroup)?.removeView(web)
        web.alpha = 0f
        web.translationX = -8000f
        root.addView(web, ViewGroup.LayoutParams(1080, 1800))
    }

    private suspend fun readDocument(web: WebView, request: ParkRequest): ParkHttpResult {
        applyCookies(request)
        val ticket = ++generation
        val status = AtomicInteger(200)
        val startedNav = java.util.concurrent.atomic.AtomicBoolean(false)
        val landed = java.util.concurrent.atomic.AtomicReference("")
        web.webViewClient = client(request.url, status, startedNav, landed)
        web.loadUrl(request.url, extraHeaders(request.headers))
        val started = SystemClock.uptimeMillis()
        var lastLength = -1
        var stable = 0
        var clicked = false
        while (true) {
            coroutineContext.ensureActive()
            if (ticket != generation) throw ParkException("页面已切换", "CANCELLED", url = request.url)
            kotlinx.coroutines.delay(350)
            if (!startedNav.get()) continue
            val probe = probe(web) ?: continue
            if (probe.challenge) {
                stable = 0
                lastLength = -1
                if (!clicked && SystemClock.uptimeMillis() - started > 5_000L) {
                    click(web)
                    clicked = true
                }
                continue
            }
            if (!ParkDocument.sameHost(request.url, probe.href)) continue
            val requested = ParkDocument.sameDocument(request.url, probe.href)
            val committed = requested || ParkDocument.sameDocument(landed.get(), probe.href)
            if (!committed) continue
            stable = if (probe.length == lastLength) stable + 1 else 0
            lastLength = probe.length
            if (!ParkDocument.accept(probe.ready, probe.length, stable, false)) continue
            if (requested) {
                val html = dump(web, probe.href)
                if (html.length >= 200 && !ParkDocument.challenge("", html)) {
                    return result(request, status.get(), html, probe.href)
                }
            } else {
                return pageFetch(web, request)
            }
        }
    }

    private suspend fun pageFetch(web: WebView, request: ParkRequest): ParkHttpResult {
        val origin = request.origin.ifBlank { ParkPlayback.origin(request.url) }.trimEnd('/')
        val here = readLocation(web)
        if (origin.startsWith("http") && !ParkDocument.sameHost(origin, here)) {
            applyCookies(request)
            val status = AtomicInteger(200)
            web.webViewClient = client(origin, status, java.util.concurrent.atomic.AtomicBoolean(true), java.util.concurrent.atomic.AtomicReference(origin))
            web.loadUrl(origin, extraHeaders(request.headers))
            val started = SystemClock.uptimeMillis()
            var clicked = false
            var last = -1
            var stable = 0
            while (true) {
                coroutineContext.ensureActive()
                kotlinx.coroutines.delay(350)
                val probe = probe(web) ?: continue
                if (probe.challenge) {
                    stable = 0
                    if (!clicked && SystemClock.uptimeMillis() - started > 5_000L) {
                        click(web)
                        clicked = true
                    }
                    continue
                }
                if (!ParkDocument.sameHost(origin, probe.href)) continue
                stable = if (probe.length == last) stable + 1 else 0
                last = probe.length
                if (ParkDocument.accept(probe.ready, probe.length, stable, false)) break
            }
        }
        return scripted(web, request)
    }

    private fun client(
        allowed: String,
        status: AtomicInteger,
        startedNav: java.util.concurrent.atomic.AtomicBoolean,
        landed: java.util.concurrent.atomic.AtomicReference<String>,
    ) = object : WebViewClient() {
        override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
            status.set(200)
            landed.set(url.orEmpty())
            startedNav.set(true)
        }

        override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, errorResponse: WebResourceResponse) {
            if (request.isForMainFrame) status.set(errorResponse.statusCode)
        }

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            if (!request.isForMainFrame) return false
            return !ParkDocument.sameHost(allowed, request.url?.toString().orEmpty())
        }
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

    private suspend fun probe(web: WebView): Probe? {
        val raw = eval(
            web,
            """
            (function(){
              var html = document.documentElement ? document.documentElement.outerHTML : '';
              var title = document.title || '';
              var head = title + '\n' + html.slice(0, 4000);
              return JSON.stringify({
                ready: document.readyState || '',
                href: location.href || '',
                length: html.length,
                challenge: /challenges\.cloudflare\.com|cf-challenge|just a moment/i.test(head)
              });
            })()
            """.trimIndent(),
        )
        val obj = runCatching { Json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return null
        return Probe(
            ready = obj.str("ready"),
            href = obj.str("href"),
            length = obj.str("length").toIntOrNull() ?: 0,
            challenge = obj.str("challenge") == "true",
        )
    }

    private suspend fun readLocation(web: WebView): String = eval(web, "location.href")

    private suspend fun eval(web: WebView, expression: String): String = kotlinx.coroutines.suspendCancellableCoroutine { cont ->
        web.evaluateJavascript(expression) { raw ->
            if (cont.isActive) cont.resume(unwrap(raw))
        }
    }

    private fun result(request: ParkRequest, status: Int, body: String, url: String): ParkHttpResult {
        val finalUrl = url.ifBlank { request.url }
        cookies.importHeader(request.source, finalUrl, CookieManager.getInstance().getCookie(finalUrl).orEmpty())
        return ParkHttpResult(
            status = status,
            headers = mapOf("content-type" to if (request.responseBase64) "application/octet-stream" else "text/html"),
            body = body,
            url = finalUrl,
        )
    }

    private fun click(web: WebView) {
        web.evaluateJavascript(
            """
            (function(){
              var frame = document.querySelector('iframe[src*="challenges.cloudflare.com"], iframe[src*="turnstile"]');
              if (!frame) return '';
              var rect = frame.getBoundingClientRect();
              return JSON.stringify({x: rect.left + Math.min(28, rect.width / 2), y: rect.top + rect.height / 2});
            })()
            """.trimIndent(),
        ) { raw ->
            val text = unwrap(raw)
            if (text.isBlank()) return@evaluateJavascript
            val obj = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return@evaluateJavascript
            val x = obj.str("x").toFloatOrNull() ?: return@evaluateJavascript
            val y = obj.str("y").toFloatOrNull() ?: return@evaluateJavascript
            val now = SystemClock.uptimeMillis()
            val down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0)
            val up = MotionEvent.obtain(now, now + 40, MotionEvent.ACTION_UP, x, y, 0)
            web.dispatchTouchEvent(down)
            web.dispatchTouchEvent(up)
            down.recycle()
            up.recycle()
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

    private class Probe(val ready: String, val href: String, val length: Int, val challenge: Boolean)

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

package com.holyvideo.app.park

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.annotation.Keep
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.coroutineContext
import kotlin.coroutines.resume

/**
 * One on-screen page for a playback. Segments are fetched from that page after
 * its challenge, if any, has been handled by a real touch rather than by
 * reading the HTML alone.
 */
@SuppressLint("SetJavaScriptEnabled")
internal class ParkBrowserMedia(
    @Suppress("UNUSED_PARAMETER") app: Context,
    val policy: ParkMediaPolicy,
    supplied: Map<String, String>,
) : ParkMediaPipe {
    private val headers = policy.requestHeaders(supplied).filterKeys {
        it.lowercase() != "referer" && it.lowercase() != "origin"
    }
    private val pending = ConcurrentHashMap<String, Accumulator>()
    private var web: WebView? = null
    private var ready = false
    private var closed = false

    override suspend fun bytes(url: String, maxBytes: Int): ParkFetched {
        policy.validate(url)
        if (closed) throw ParkException("媒体会话已关闭", "CANCELLED", url = url)
        return withContext(Dispatchers.Main) {
            val view = ensure()
            awaitReady(view)
            withTimeout(45_000) { fetch(view, url, maxBytes) }
        }
    }

    private fun ensure(): WebView {
        web?.let { existing ->
            val host = existing.context as? android.app.Activity
            if (host != null && !host.isDestroyed) return existing
            ParkWebWindow.detach(existing)
            existing.destroy()
            web = null
        }
        val created = ParkWebWindow.create() ?: throw ParkException("浏览器窗口没有挂上", "NETWORK", url = policy.origin)
        created.settings.javaScriptEnabled = true
        created.settings.domStorageEnabled = true
        created.settings.useWideViewPort = true
        created.settings.loadWithOverviewMode = false
        created.settings.userAgentString = ParkUserAgent.install(created.context).ifBlank {
            ParkUserAgent.remember(created.settings.userAgentString.orEmpty())
        }
        ParkSessionCookies.apply(policy.site, "${policy.origin.trimEnd('/')}/")
        created.settings.mediaPlaybackRequiresUserGesture = true
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(created, true)
        created.addJavascriptInterface(Bridge(), "ParkMediaBridge")
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(created, ParkChallenge.DOCUMENT_SCRIPT, setOf("*"))
        }
        created.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                view?.evaluateJavascript(ParkChallenge.DOCUMENT_SCRIPT, null)
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val url = request.url?.toString().orEmpty()
                return !ParkChallenge.allowNavigation(url, request.isForMainFrame, policy.allowsDocument(url))
            }
        }
        web = created
        created.alpha = 1f
        created.visibility = android.view.View.VISIBLE
        ParkWebWindow.attach(created)
        created.loadUrl("${policy.origin.trimEnd('/')}/robots.txt")
        return created
    }

    private suspend fun awaitReady(view: WebView) {
        if (ready) return
        val started = SystemClock.uptimeMillis()
        var challenged = false
        var clicks = 0
        var lastClick = 0L
        try {
            withTimeout(25_000) {
                while (!ready) {
                    coroutineContext.ensureActive()
                    delay(400)
                    val probe = probe(view) ?: continue
                    if (ParkChallenge.firewall(probe.html)) {
                        throw ParkException("站点拒绝了当前网络的访问，请更换网络或代理后重试", "BLOCKED", url = policy.origin)
                    }
                    if (probe.challenge) {
                        challenged = true
                        val now = SystemClock.uptimeMillis()
                        val gap = if (clicks == 0) 5_000L else 8_000L
                        if (clicks < 3 && now - started >= gap && now - lastClick >= gap) {
                            if (!view.isAttachedToWindow) {
                                repeat(8) {
                                    if (ParkWebWindow.attach(view) && view.isAttachedToWindow) return@repeat
                                    delay(250)
                                }
                            }
                            if (!view.isAttachedToWindow) throw ParkException("浏览器窗口没有挂上", "NETWORK", url = policy.origin)
                            lastClick = now
                            if (ParkChallengeInput.click(view) == true) clicks++
                        }
                        continue
                    }
                    val bootstrap = probe.href.substringBefore('?').trimEnd('/') == "${policy.origin.trimEnd('/')}/robots.txt"
                    if (probe.ready && !probe.challenge && (policy.allowsDocument(probe.href) || (bootstrap && policy.allowsDocument(policy.origin + "/")))) {
                        ready = true
                        ParkSessionCookies.capture(policy.site, probe.href.ifBlank { policy.origin + "/" })
                    }
                }
            }
        } catch (timeout: TimeoutCancellationException) {
            throw ParkException(
                if (challenged) "浏览器验证未通过" else "浏览器请求超时",
                if (challenged) "CLOUDFLARE" else "NETWORK",
                url = policy.origin,
            )
        }
    }

    private suspend fun probe(view: WebView): Probe? {
        val raw = try {
            withTimeout(3_000) {
                eval(
                    view,
                    """
                    JSON.stringify({
                      href: location.href,
                      title: document.title || '',
                      ready: document.readyState === 'complete',
                      html: (document.documentElement && document.documentElement.outerHTML || '').slice(0, 65536)
                    })
                    """.trimIndent(),
                )
            }
        } catch (_: TimeoutCancellationException) {
            return null
        }
        val obj = runCatching { Json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return null
        val html = obj.str("html")
        val title = obj.str("title")
        return Probe(obj.str("href"), obj.str("ready") == "true", ParkChallenge.markers(html, title), html)
    }

    private suspend fun fetch(view: WebView, url: String, maxBytes: Int): ParkFetched {
        val id = System.nanoTime().toString(16)
        val headerJson = JSONObject(headers).toString()
        val script = """
            (function(){
              var jobs = globalThis.__parkMedia || (globalThis.__parkMedia = new Map());
              var controller = new AbortController();
              jobs.set('$id', controller);
              var timer = setTimeout(function(){ controller.abort(); }, 40000);
              var same = false;
              try { same = new URL(${JSONObject.quote(url)}).host === location.host; } catch (e) {}
              fetch(${JSONObject.quote(url)}, {
                credentials: same ? 'include' : 'omit',
                mode: 'cors',
                redirect: 'error',
                referrerPolicy: 'strict-origin-when-cross-origin',
                headers: $headerJson,
                signal: controller.signal
              }).then(function(response){
                if (response.status !== 200) return {status: response.status, url: response.url || ''};
                return response.arrayBuffer().then(function(buffer){
                  var bytes = new Uint8Array(buffer);
                  if (bytes.length > $maxBytes) return {error: 'huge'};
                  var size = 48000;
                  var parts = Math.max(1, Math.ceil(bytes.length / size));
                  for (var i = 0; i < parts; i++) {
                    var slice = bytes.subarray(i * size, Math.min(bytes.length, (i + 1) * size));
                    var binary = '';
                    for (var j = 0; j < slice.length; j++) binary += String.fromCharCode(slice[j]);
                    ParkMediaBridge.chunk('$id', i, parts, btoa(binary));
                  }
                  return {status: 200, url: response.url || '', parts: parts};
                });
              }).then(function(value){
                clearTimeout(timer);
                jobs.delete('$id');
                ParkMediaBridge.done('$id', JSON.stringify(value || {error: true}));
              }).catch(function(){
                clearTimeout(timer);
                jobs.delete('$id');
                ParkMediaBridge.done('$id', JSON.stringify({error: true}));
              });
            })();
        """.trimIndent()
        val accumulator = Accumulator()
        pending[id] = accumulator
        view.evaluateJavascript(script, null)
        val meta = accumulator.done.await()
        pending.remove(id)
        val obj = runCatching { Json.parseToJsonElement(meta).jsonObject }.getOrNull()
            ?: throw ParkException("媒体请求失败", "NETWORK", url = url)
        if (obj.str("error").isNotBlank()) throw ParkException("媒体请求失败", "NETWORK", url = url)
        val status = obj.str("status").toIntOrNull() ?: 0
        if (status != 200) throw ParkException("媒体请求失败", "NETWORK", status = status, url = url)
        val bytes = accumulator.bytes.toByteArray()
        if (bytes.isEmpty() || bytes.size > maxBytes) throw ParkException("媒体资源为空或过大", "NETWORK", url = url)
        val finalUrl = obj.str("url").ifBlank { url }
        policy.validate(finalUrl)
        return ParkFetched(bytes, finalUrl)
    }

    private suspend fun eval(web: WebView, source: String): String = suspendCancellableCoroutine { cont ->
        web.evaluateJavascript(source) { raw ->
            if (!cont.isActive) return@evaluateJavascript
            val text = raw?.trim().orEmpty().ifBlank { "null" }
            val value = runCatching { Json.parseToJsonElement(text).jsonPrimitive.content }.getOrDefault(text.trim('"'))
            cont.resume(value)
        }
    }

    override fun close() {
        closed = true
        val view = web
        web = null
        if (view != null) {
            ParkWebWindow.detach(view)
            view.destroy()
        }
    }

    private class Accumulator {
        val done = CompletableDeferred<String>()
        val bytes = ByteArrayOutputStream()
        var expected = -1
        val parts = sortedMapOf<Int, String>()
    }

    @Keep
    private inner class Bridge {
        @JavascriptInterface
        fun chunk(id: String, index: Int, total: Int, text: String) {
            val item = pending[id] ?: return
            item.parts[index] = text
            item.expected = total
        }

        @JavascriptInterface
        fun done(id: String, json: String) {
            val item = pending[id] ?: return
            if (item.expected > 0) {
                if ((0 until item.expected).any { item.parts[it] == null }) {
                    if (!item.done.isCompleted) item.done.complete("""{"error":"incomplete"}""")
                    return
                }
                for (index in 0 until item.expected) {
                    item.bytes.write(Base64.getDecoder().decode(item.parts.getValue(index)))
                }
            }
            if (!item.done.isCompleted) item.done.complete(json)
        }
    }

    private class Probe(val href: String, val ready: Boolean, val challenge: Boolean, val html: String)
}

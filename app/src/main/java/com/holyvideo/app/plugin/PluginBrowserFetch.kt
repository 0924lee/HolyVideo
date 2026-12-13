package com.holyvideo.app.plugin

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import com.holyvideo.app.cms.CmsUrls
import com.holyvideo.app.park.ParkWebWindow
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * Isolated WebView loader for PluginHost browserFetch when a script asks for
 * DOM rendering (render / waitForSelector / waitMs).
 *
 * Independent of HGhubX. Sites such as kankanya serve an HTTP 200 soft check
 * page whose JS posts to /robot.php and reloads; a plain HTTPS GET never runs
 * that script, so the listing never appears. This engine navigates in a WebView,
 * waits for the selector or for the soft check to clear, then returns the HTML
 * and harvests cookies into the plugin jar.
 */
interface PluginBrowserEngine {
    fun load(request: PluginBrowserRequest): PluginHttpResponse

    object Off : PluginBrowserEngine {
        override fun load(request: PluginBrowserRequest): PluginHttpResponse {
            throw PluginInputException("这台设备还不能用浏览器模式取页。")
        }
    }
}

data class PluginBrowserRequest(
    val url: String,
    val headers: Map<String, String>,
    val timeoutMs: Int,
    val waitForSelector: String?,
    val waitMs: Int,
    val interactive: Boolean,
    val cancelled: () -> Boolean,
    val cookies: PluginCookieJar,
    val originAllowed: (String) -> Boolean,
)

/**
 * Soft (HTTP 200) human-check pages that Cloudflare-style sniffers miss.
 * Matches the markers plaza scripts such as kankanya already look for.
 */
object PluginSoftChallenge {
    private val TITLE = Regex(
        "(?:人机验证|人機驗證|安全检查|安全檢查|安全验证|安全驗證|访问验证|訪問驗證|行为验证|行為驗證|" +
            "just a moment|attention required|checking your browser|verifying you are human|" +
            "verify you are human|captcha)",
        RegexOption.IGNORE_CASE,
    )
    private val BODY = Regex(
        "__cf_chl_opt|cf-browser-verification|cf_chl_prog|cdn-cgi/challenge-platform/|" +
            "id=[\"']bt-info[\"']|防火墙正在检查您的访问|正在进行人机识别",
        RegexOption.IGNORE_CASE,
    )

    fun present(html: String): Boolean {
        val head = html.take(8_192)
        val title = Regex("<title[^>]*>([\\s\\S]*?)</title>", RegexOption.IGNORE_CASE)
            .find(head)
            ?.groupValues
            ?.getOrNull(1)
            ?.replace(Regex("\\s+"), " ")
            ?.trim()
            .orEmpty()
        if (title.isNotEmpty() && TITLE.containsMatchIn(title)) return true
        return BODY.containsMatchIn(head)
    }
}

/**
 * Application-scoped WebView renderer. Callers must not wait on the main thread.
 */
class PluginBrowserWebEngine(
    context: Context,
) : PluginBrowserEngine {
    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())

    override fun load(request: PluginBrowserRequest): PluginHttpResponse {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            throw IllegalStateException("browserFetch never waits on the main thread")
        }
        if (request.cancelled()) throw PluginInputException("请求已取消")
        if (!request.url.startsWith("https://")) throw PluginInputException("只接受 HTTPS。")
        if (CmsUrls.blockedHost(CmsUrls.host(request.url))) throw PluginInputException("不能访问内网或本机地址。")
        if (!request.originAllowed(request.url)) throw PluginInputException("这个地址不在插件允许的来源里。")

        val timeout = request.timeoutMs.coerceIn(5_000, 30_000)
        val waitMs = request.waitMs.coerceIn(0, 5_000)
        val selector = request.waitForSelector?.trim()?.take(256).orEmpty()
        val session = Session(request, waitMs, selector)
        val started = CountDownLatch(1)
        val error = AtomicReference<Exception?>(null)
        main.post {
            try {
                session.open(app)
            } catch (ex: Exception) {
                error.set(ex)
            } finally {
                started.countDown()
            }
        }
        if (!started.await(8, TimeUnit.SECONDS)) {
            session.abort()
            throw PluginInputException("浏览器窗口没有准备好。")
        }
        error.get()?.let { throw (it as? PluginInputException) ?: PluginInputException("浏览器窗口没有准备好。") }

        try {
            return session.await(timeout.toLong())
        } finally {
            session.close()
        }
    }

    private inner class Session(
        private val request: PluginBrowserRequest,
        private val waitMs: Int,
        private val selector: String,
    ) {
        private val done = CountDownLatch(1)
        private val finished = AtomicBoolean(false)
        private val response = AtomicReference<PluginHttpResponse?>(null)
        private val failure = AtomicReference<Exception?>(null)
        private val status = AtomicInteger(200)
        private val landed = AtomicReference(request.url)
        private val closed = AtomicBoolean(false)
        @Volatile private var view: WebView? = null

        @SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
        fun open(context: Context) {
            if (closed.get()) return
            seedCookies(request.url, request.cookies)
            // Prefer the resumed activity window (same rule as ParkBrowser). Fall
            // back to the application context when no activity is in front yet.
            val page = ParkWebWindow.create() ?: WebView(context)
            if (page.parent == null) {
                runCatching { ParkWebWindow.attach(page) }
            }
            page.settings.javaScriptEnabled = true
            page.settings.domStorageEnabled = true
            page.settings.allowFileAccess = false
            page.settings.allowContentAccess = false
            page.settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            page.settings.loadsImagesAutomatically = false
            page.settings.blockNetworkImage = true
            page.settings.setSupportMultipleWindows(false)
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(page, true)
            page.addJavascriptInterface(Bridge(), BRIDGE)
            page.webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, webRequest: WebResourceRequest): Boolean {
                    val next = webRequest.url?.toString().orEmpty()
                    if (!next.startsWith("https://")) return true
                    if (CmsUrls.blockedHost(CmsUrls.host(next))) return true
                    if (!request.originAllowed(next)) return true
                    return false
                }

                override fun onPageFinished(view: WebView, url: String?) {
                    if (closed.get() || finished.get()) return
                    if (!url.isNullOrBlank()) landed.set(url)
                    scheduleProbe(first = true)
                }
            }
            view = page
            val headers = LinkedHashMap<String, String>()
            request.headers.forEach { (name, value) ->
                val clean = name.trim()
                if (clean.isBlank()) return@forEach
                if (clean.lowercase() in PluginHost.BLOCKED_HEADERS) return@forEach
                headers[clean] = value
            }
            page.loadUrl(request.url, headers)
        }

        fun await(timeoutMs: Long): PluginHttpResponse {
            val ok = done.await(timeoutMs, TimeUnit.MILLISECONDS)
            if (!ok) {
                abort()
                throw PluginInputException("连接超时。")
            }
            failure.get()?.let { throw it }
            return response.get() ?: throw PluginInputException("浏览器取页失败。")
        }

        fun abort() {
            if (finished.compareAndSet(false, true)) {
                failure.compareAndSet(null, PluginInputException("请求已取消"))
                done.countDown()
            }
            close()
        }

        fun close() {
            if (!closed.compareAndSet(false, true)) return
            main.post {
                view?.let { page ->
                    runCatching {
                        page.stopLoading()
                        page.removeJavascriptInterface(BRIDGE)
                        ParkWebWindow.detach(page)
                        page.destroy()
                    }
                }
                view = null
            }
        }

        private fun scheduleProbe(first: Boolean) {
            if (finished.get() || closed.get()) return
            val delay = when {
                first && waitMs > 0 -> waitMs.toLong()
                first -> 450L
                else -> 500L
            }
            main.postDelayed({ probe() }, delay)
        }

        private fun probe() {
            if (finished.get() || closed.get()) return
            if (request.cancelled()) {
                if (finished.compareAndSet(false, true)) {
                    failure.compareAndSet(null, PluginInputException("请求已取消"))
                    done.countDown()
                }
                return
            }
            val page = view ?: return
            page.evaluateJavascript(probeScript(selector), null)
        }

        private fun complete(html: String, href: String, matched: Boolean, soft: Boolean) {
            if (finished.get() || closed.get()) return
            val finalUrl = href.ifBlank { landed.get() }.ifBlank { request.url }
            if (soft || (selector.isNotEmpty() && !matched)) {
                scheduleProbe(first = false)
                return
            }
            if (!finished.compareAndSet(false, true)) return
            harvestCookies(finalUrl, request.cookies)
            val body = html.toByteArray(Charsets.UTF_8)
            if (body.size > PluginHost.RESPONSE_LIMIT) {
                failure.compareAndSet(null, PluginInputException("响应太大。"))
                done.countDown()
                return
            }
            response.set(
                PluginHttpResponse(
                    ok = status.get() in 200..299,
                    status = status.get().coerceAtLeast(200),
                    url = finalUrl,
                    headers = mapOf("content-type" to "text/html; charset=UTF-8"),
                    body = body,
                ),
            )
            done.countDown()
        }

        private inner class Bridge {
            @JavascriptInterface
            fun deliver(matched: Boolean, soft: Boolean, href: String, html: String) {
                complete(html, href, matched, soft)
            }

            @JavascriptInterface
            fun fail(reason: String) {
                if (finished.compareAndSet(false, true)) {
                    failure.compareAndSet(null, PluginInputException(reason.ifBlank { "浏览器取页失败。" }))
                    done.countDown()
                }
            }
        }
    }

    companion object {
        private const val BRIDGE = "HvPluginBrowser"

        private fun probeScript(selector: String): String {
            val sel = jsonString(selector)
            return """
                (function(){
                  try {
                    var sel = $sel;
                    var matched = true;
                    if (sel) {
                      matched = false;
                      var parts = String(sel).split(',');
                      for (var i = 0; i < parts.length; i++) {
                        var part = parts[i].trim();
                        if (!part) continue;
                        try { if (document.querySelector(part)) { matched = true; break; } } catch (e) {}
                      }
                    }
                    var html = document.documentElement ? document.documentElement.outerHTML : (document.body ? document.body.outerHTML : '');
                    if (!html) html = '';
                    if (html.length > 2000000) html = html.slice(0, 2000000);
                    var title = '';
                    try { title = String(document.title || ''); } catch (e) {}
                    var soft = false;
                    if (/(?:人机验证|人機驗證|安全检查|安全檢查|Just a moment|Attention Required|Checking your browser)/i.test(title)) soft = true;
                    if (!soft && /id=["']bt-info["']|防火墙正在检查您的访问|正在进行人机识别|cf-browser-verification|cdn-cgi/challenge-platform/i.test(html.slice(0, 8192))) soft = true;
                    var href = '';
                    try { href = String(location.href || ''); } catch (e) {}
                    HvPluginBrowser.deliver(matched, soft, href, html);
                  } catch (err) {
                    HvPluginBrowser.fail(String(err && err.message || err || 'probe failed'));
                  }
                })();
            """.trimIndent()
        }

        private fun jsonString(value: String): String {
            val sb = StringBuilder(value.length + 2)
            sb.append('"')
            value.forEach { ch ->
                when (ch) {
                    '\\' -> sb.append("\\\\")
                    '"' -> sb.append("\\\"")
                    '\n' -> sb.append("\\n")
                    '\r' -> sb.append("\\r")
                    '\t' -> sb.append("\\t")
                    else -> sb.append(ch)
                }
            }
            sb.append('"')
            return sb.toString()
        }

        private fun seedCookies(url: String, jar: PluginCookieJar) {
            val host = PluginCookieJar.hostOf(url) ?: return
            val header = jar.headerOf(jar.mergeForRequest(host, emptyMap()))
            if (header.isBlank()) return
            val manager = runCatching { CookieManager.getInstance() }.getOrNull() ?: return
            header.split(';').map { it.trim() }.filter { it.isNotEmpty() }.forEach { pair ->
                runCatching { manager.setCookie(url, pair) }
            }
            runCatching { manager.flush() }
        }

        private fun harvestCookies(url: String, jar: PluginCookieJar) {
            val host = PluginCookieJar.hostOf(url) ?: return
            val header = runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull().orEmpty()
            if (header.isBlank()) return
            val parsed = PluginCookieJar.parseExplicit(header)
                .mapNotNull { (name, value) ->
                    if (PluginCookieJar.isEphemeralChallengeCookie(name)) return@mapNotNull null
                    val text = value?.trim().orEmpty()
                    if (text.isEmpty()) null else name to text
                }
                .toMap(linkedMapOf())
            if (parsed.isEmpty()) return
            jar.putAll(host, parsed.mapValues { it.value })
        }
    }
}

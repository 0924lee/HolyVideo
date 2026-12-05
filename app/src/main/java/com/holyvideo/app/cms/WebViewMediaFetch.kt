package com.holyvideo.app.cms

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import com.holyvideo.app.challenge.SessionFetchScript
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Plugin media reads for one site origin, made by a WebView network stack.
 * The hidden page is blank and only uses the origin as its base, so it does not
 * navigate, open windows, or run the site's scripts. The caller's loader thread waits.
 */
internal object WebViewMediaFetch {
    private val wires = ConcurrentHashMap<String, WebViewMediaWire>()

    fun forOrigin(context: Context, origin: String): BrowserMedia {
        val key = CmsUrls.origin(origin).trimEnd('/')
        if (!key.startsWith("https://") || CmsHeaderPolicy.forbidden(key) || CmsUrls.blockedHost(CmsUrls.host(key))) {
            throw CmsError.Rejected("浏览器通道只接受公网 HTTPS 站点。")
        }
        return wires.computeIfAbsent(key) { WebViewMediaWire(context.applicationContext, key) }
    }
}

internal class WebViewMediaWire(
    private val context: Context,
    private val origin: String,
) : BrowserMedia {
    private val memory = BrowserHostMemory()
    private val main = Handler(Looper.getMainLooper())
    private val calls = ConcurrentHashMap<String, Pending>()
    private val ready = CompletableFuture<Unit>()
    private val started = AtomicBoolean(false)

    @Volatile private var view: WebView? = null
    @Volatile private var closed = false

    override fun prefers(url: String): Boolean = memory.prefers(url)

    override fun remember(url: String) {
        memory.remember(url)
    }

    override fun get(url: String, headers: Map<String, String>, timeoutMs: Long): BrowserMediaBody {
        if (Looper.myLooper() == Looper.getMainLooper()) throw CmsError.Network("播放请求不能在主线程等待。")
        if (!MediaBrowserFallback.eligible(url)) throw CmsError.Rejected("媒体地址只接受公网 HTTPS。")
        if (closed) throw CmsError.Network("浏览器通道已经关闭。")
        start()
        wait(ready, READY_TIMEOUT_MS, "媒体请求没有准备好。")
        val id = UUID.randomUUID().toString()
        val pending = Pending()
        calls[id] = pending
        val script = MediaFetchScript.start(id, url, headers, origin)
        main.post {
            val live = view
            if (live == null) {
                pending.future.completeExceptionally(CmsError.Network("浏览器通道已经关闭。"))
            } else {
                live.evaluateJavascript(script, null)
            }
        }
        try {
            return wait(pending.future, timeoutMs.coerceAtLeast(1_000L), "连接超时。")
        } catch (error: Throwable) {
            if (!pending.future.isDone) abort(id)
            throw error
        } finally {
            calls.remove(id)
        }
    }

    private fun abort(id: String) {
        val script = MediaFetchScript.abort(id)
        main.post { view?.evaluateJavascript(script, null) }
    }

    private fun start() {
        if (!started.compareAndSet(false, true)) return
        main.post {
            try {
                view = open()
            } catch (error: Exception) {
                ready.completeExceptionally(CmsError.Network("这台设备的 WebView 不可用。"))
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun open(): WebView {
        val page = WebView(context.applicationContext)
        page.settings.javaScriptEnabled = true
        page.settings.userAgentString = CmsHeaderPolicy.USER_AGENT
        page.settings.allowFileAccess = false
        page.settings.allowContentAccess = false
        page.settings.blockNetworkImage = true
        page.settings.loadsImagesAutomatically = false
        page.settings.javaScriptCanOpenWindowsAutomatically = false
        page.settings.setSupportMultipleWindows(false)
        page.settings.cacheMode = android.webkit.WebSettings.LOAD_NO_CACHE
        @Suppress("DEPRECATION")
        page.settings.safeBrowsingEnabled = false
        page.addJavascriptInterface(Bridge(), MediaFetchScript.BRIDGE)
        page.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = true

            override fun onPageFinished(view: WebView, url: String?) {
                ready.complete(Unit)
            }
        }
        page.loadDataWithBaseURL("$origin/", BLANK, "text/html", "utf-8", null)
        return page
    }

    private inner class Bridge {
        @JavascriptInterface
        fun begin(id: String, status: Int, url: String, headers: String, length: Int) {
            val call = calls[id] ?: return
            if (call.future.isDone) return
            try {
                call.assembler.begin(status, url, SessionFetchScript.headersOf(headers), length)
            } catch (error: IllegalArgumentException) {
                call.future.completeExceptionally(CmsError.Network(SessionFetchScript.failure("large")))
            }
        }

        @JavascriptInterface
        fun chunk(id: String, base64: String) {
            val call = calls[id] ?: return
            if (call.future.isDone) return
            try {
                call.assembler.chunk(base64)
            } catch (error: IllegalArgumentException) {
                call.future.completeExceptionally(CmsError.Network("媒体内容无法读取。"))
            }
        }

        @JavascriptInterface
        fun end(id: String) {
            val call = calls[id] ?: return
            if (call.future.isDone) return
            try {
                call.future.complete(call.assembler.finish())
            } catch (error: IllegalStateException) {
                call.future.completeExceptionally(CmsError.Network("媒体内容不完整。"))
            }
        }

        @JavascriptInterface
        fun fail(id: String, reason: String) {
            val call = calls[id] ?: return
            if (call.future.isDone) return
            call.future.completeExceptionally(CmsError.Network(SessionFetchScript.failure(reason)))
        }
    }

    private fun <T> wait(future: CompletableFuture<T>, timeoutMs: Long, timeoutMessage: String): T {
        try {
            return future.get(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (_: TimeoutException) {
            throw CmsError.Timeout(timeoutMessage)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            throw CmsError.Network("请求已取消。")
        } catch (wrapped: ExecutionException) {
            val cause = wrapped.cause
            if (cause is CmsError) throw cause
            throw CmsError.from(cause ?: wrapped)
        }
    }

    private class Pending {
        val future = CompletableFuture<BrowserMediaBody>()
        val assembler = MediaBodyAssembler()
    }

    companion object {
        const val READY_TIMEOUT_MS = 8_000L
        private const val BLANK = "<!doctype html><meta charset=\"utf-8\"><title></title>"
    }
}

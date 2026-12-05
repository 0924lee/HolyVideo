package com.holyvideo.app.challenge

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import com.holyvideo.app.cms.CmsUrls
import com.holyvideo.app.plugin.PluginHost
import com.holyvideo.app.plugin.PluginHttpRequest
import com.holyvideo.app.plugin.PluginHttpResponse
import com.holyvideo.app.plugin.PluginInputException
import com.holyvideo.app.plugin.PluginWire
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException

/**
 * Plugin requests for one verified origin, made by the WebView network stack that passed
 * the site's check. A hidden page sits on the origin without loading anything from it, and
 * each request is a same-origin fetch, so the browser sends its own cookies and identity.
 *
 * The caller's worker thread waits; the main thread only posts a short script.
 */
internal class WebViewSessionWire(
    private val context: Context,
    val origin: String,
) : PluginWire {
    private val main = Handler(Looper.getMainLooper())
    private val calls = ConcurrentHashMap<String, CompletableFuture<PluginHttpResponse>>()
    private val ready = CompletableFuture<Unit>()
    private val started = AtomicBoolean(false)
    @Volatile private var view: WebView? = null
    @Volatile private var closed = false

    override fun exchange(request: PluginHttpRequest): PluginHttpResponse {
        if (Looper.myLooper() == Looper.getMainLooper()) throw IllegalStateException("same-stack requests never wait on the main thread")
        if (CmsUrls.origin(request.url) != origin) throw PluginInputException("这个地址不在已验证的站点里。")
        if (closed) throw PluginInputException("验证会话已经关闭。")
        start()
        wait(ready, READY_TIMEOUT_MS, "验证会话没有准备好。")
        val id = UUID.randomUUID().toString()
        val pending = CompletableFuture<PluginHttpResponse>()
        calls[id] = pending
        val script = SessionFetchScript.start(id, request, origin, PluginHost.RESPONSE_LIMIT)
        main.post {
            val live = view
            if (live == null) {
                pending.completeExceptionally(PluginInputException("验证会话已经关闭。"))
            } else {
                live.evaluateJavascript(script, null)
            }
        }
        try {
            return wait(pending, request.timeoutMs.toLong().coerceAtLeast(1_000L), "连接超时。")
        } catch (error: Throwable) {
            if (!pending.isDone) abort(id)
            throw error
        } finally {
            calls.remove(id)
        }
    }

    fun close() {
        closed = true
        calls.values.forEach { it.completeExceptionally(PluginInputException("验证会话已经关闭。")) }
        calls.clear()
        main.post {
            view?.destroy()
            view = null
        }
    }

    private fun abort(id: String) {
        val script = SessionFetchScript.abort(id)
        main.post { view?.evaluateJavascript(script, null) }
    }

    private fun start() {
        if (!started.compareAndSet(false, true)) return
        main.post {
            try {
                view = open()
            } catch (error: Exception) {
                ready.completeExceptionally(PluginInputException("这台设备的 WebView 不可用。"))
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
    private fun open(): WebView {
        val page = WebView(context.applicationContext)
        page.settings.javaScriptEnabled = true
        page.settings.allowFileAccess = false
        page.settings.allowContentAccess = false
        page.settings.blockNetworkImage = true
        page.settings.loadsImagesAutomatically = false
        page.addJavascriptInterface(Bridge(), SessionFetchScript.BRIDGE)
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
        fun deliver(id: String, status: Int, url: String, headers: String, body: String) {
            val pending = calls[id] ?: return
            pending.complete(
                PluginHttpResponse(
                    ok = status in 200..299,
                    status = status,
                    url = url,
                    headers = SessionFetchScript.headersOf(headers),
                    body = body.toByteArray(Charsets.UTF_8),
                ),
            )
        }

        @JavascriptInterface
        fun fail(id: String, reason: String) {
            calls[id]?.completeExceptionally(PluginInputException(SessionFetchScript.failure(reason)))
        }
    }

    private fun <T> wait(future: CompletableFuture<T>, timeoutMs: Long, timeoutMessage: String): T {
        try {
            return future.get(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (_: TimeoutException) {
            throw PluginInputException(timeoutMessage)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            throw CancellationException("请求已取消。")
        } catch (wrapped: ExecutionException) {
            throw wrapped.cause ?: wrapped
        }
    }

    companion object {
        const val READY_TIMEOUT_MS = 8_000L
        private const val BLANK = "<!doctype html><meta charset=\"utf-8\"><title></title>"
    }
}

package com.holyvideo.app.leepark

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import uniffi.park_ffi.RecoveryBrowser
import uniffi.park_ffi.SourceBrowser
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 真实 WebView 浏览器请求执行器，供 Rust `SourceBrowser` 回调使用（移植上游
 * `VideoReader.kt` 中 `AndroidSourceBrowser` 的协议，按原生 Compose 页面简化了挂载与挑战输入）。
 *
 * - 每个站点固定一个隐藏 WebView + 持久 WebView Profile（Cookie 与站点隔离），
 *   `closeSession` 释放。
 * - 可读文档请求（`canReadDocument`，同上游判断）走 WebView 导航，等 `onPageFinished`
 *   稳定后取 `document.documentElement.outerHTML`，保留 JS 挑战运行后的 DOM 与最终 URL。
 * - API/媒体/禁止凭据等请求在已加载的同源页面里执行 `fetch()`，通过 JS Bridge 取
 *   status/headers/二进制 body（base64）；fetch 因跨域或 WebView 不可用失败时，回退
 *   到带 WebView Profile Cookie 的原生 HTTP 请求。
 * - 支持请求超时、取消（`requestId` / `cancelRequest`）、大小上限与错误码映射。
 *
 * 说明：隐藏 WebView 未挂到 Activity 窗口，个别 ROM 若限制离屏 JS 执行，API 请求仍可
 * 走原生 HTTP 回退；DOM 文档读取依赖运行中的 WebView。真机上的挑战站点需要实际复测。
 */
@SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
class ParkSourceBrowser(context: Context) : SourceBrowser, AutoCloseable {
    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val httpPool = Executors.newCachedThreadPool { r -> Thread(r, "leepark-browser-http").apply { isDaemon = true } }
    private val sessions = LinkedHashMap<String, SourceSession>()
    private val cancelled = ConcurrentHashMap.newKeySet<String>()
    private val closed = AtomicBoolean(false)

    private inner class SourceSession(val source: String) {
        var web: WebView? = null
        var profile: String = ""
        var cookieManager: CookieManager? = null
        val queue = ArrayDeque<Task>()
        var current: Task? = null
        var docTask: Task? = null
        var docStatus: Int = 200
        var finishedToken = 0
        var loadedHost: String? = null
        var loading: Boolean = false
        val jsCallbacks = mutableMapOf<String, (String) -> Unit>()
        var clientInstalledFor: Task? = null
    }

    private data class Task(
        val source: String,
        val input: JSONObject,
        val result: CompletableFuture<String>,
        val requestId: String,
        val deadlineMs: Long,
        val timeoutMs: Long,
        var timeoutPosted: Boolean = false,
        var completed: Boolean = false,
        var docMode: Boolean = false,
        var settleToken: Int = 0,
    )

    override fun request(source: String, payload: String): String {
        if (closed.get()) return errorJson("CANCELLED")
        val input = runCatching { JSONObject(payload) }.getOrNull() ?: return errorJson("CONFIG")
        if (input.has("closeSession")) {
            val session = input.optString("closeSession")
            main.post { closeSession(source) }
            return "{}"
        }
        if (input.has("cancelRequest")) {
            val id = input.optString("cancelRequest")
            if (id.isNotBlank()) main.post { cancelTask(id) }
            return "{}"
        }
        val requestId = input.optString("requestId").ifBlank { UUID.randomUUID().toString() }
        if (cancelled.remove(requestId)) return errorJson("CANCELLED")
        val timeoutMs = input.optLong("timeoutMs", 35_000L).coerceIn(1_000L, 45_000L)
        val future = CompletableFuture<String>()
        val task = Task(
            source = source,
            input = input,
            result = future,
            requestId = requestId,
            deadlineMs = System.currentTimeMillis() + timeoutMs + 1_500L,
            timeoutMs = timeoutMs,
        )
        val queued = AtomicBoolean(false)
        main.post {
            if (closed.get() || cancelled.remove(requestId)) {
                future.complete(errorJson("CANCELLED"))
                return@post
            }
            val session = openSession(source)
            session.queue.addLast(task)
            queued.set(true)
            runNext(session)
        }
        return try {
            future.get(timeoutMs + 4_000L, TimeUnit.MILLISECONDS)
        } catch (_: TimeoutException) {
            cancelled.add(requestId)
            main.post { cancelTask(requestId) }
            errorJson("TIMEOUT")
        } catch (_: Throwable) {
            errorJson("NETWORK")
        }
    }

    private fun errorJson(code: String) = JSONObject().put("error", code).toString()

    // ---------------- session & queue ----------------

    private fun openSession(source: String): SourceSession {
        sessions[source]?.let { existing ->
            sessions.remove(source)
            sessions[source] = existing
            return existing
        }
        // 最多保留 4 个站点的 WebView，淘汰最久未使用的空闲会话。
        if (sessions.size >= MAX_SESSIONS) {
            val candidate = sessions.entries.firstOrNull { it.value.current == null && it.value.queue.isEmpty() }
            if (candidate != null) {
                sessions.remove(candidate.key)
                destroySession(candidate.value)
            }
        }
        val session = SourceSession(source)
        session.profile = "park_src_" + sha256(source).take(20)
        createWebView(session)
        sessions[source] = session
        return session
    }

    private fun createWebView(session: SourceSession) {
        val view = try {
            WebView(app)
        } catch (_: Throwable) {
            null
        }
        if (view == null) return
        if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            runCatching { WebViewCompat.setProfile(view, session.profile) }
        }
        session.cookieManager = runCatching {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
                WebViewCompat.getProfile(view).cookieManager
            } else CookieManager.getInstance()
        }.getOrElse { CookieManager.getInstance() }
        view.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowContentAccess = false
            allowFileAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            useWideViewPort = true
            loadWithOverviewMode = true
        }
        view.addJavascriptInterface(object {
            @JavascriptInterface
            fun finish(token: String, payload: String) {
                main.post {
                    val callback = session.jsCallbacks.remove(token) ?: return@post
                    callback(payload)
                }
            }
        }, "__parkFetchBridge")
        // 保持引用，避免内联对象被 GC（JavascriptInterface 由 WebView 持有强引用）。
        session.web = view
        view.webViewClient = buildClient(session)
    }

    private fun buildClient(session: SourceSession): WebViewClient = object : WebViewClient() {
        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
            session.loading = true
            val task = session.docTask
            if (task != null) {
                task.settleToken++
            }
        }

        override fun onPageFinished(view: WebView, url: String?) {
            session.loading = false
            val task = session.docTask
            if (task != null) {
                val settle = ++task.settleToken
                main.postDelayed({
                    if (task.completed || task.settleToken != settle) return@postDelayed
                    if (session.docTask !== task) return@postDelayed
                    extractDocument(session, task, view)
                }, DOC_SETTLE_MS)
            } else if (session.current != null && session.current!!.docMode.not()) {
                // fetch 模式等待导航完成后执行脚本
                val fetchTask = session.current ?: return
                runFetchScript(session, fetchTask)
            }
        }

        override fun onReceivedHttpError(view: WebView, request: WebResourceRequest?, errorResponse: WebResourceResponse?) {
            if (request?.isForMainFrame == true) {
                val task = session.docTask ?: session.current
                if (task != null) {
                    task.settleToken++
                    session.docStatus = errorResponse?.statusCode ?: 200
                }
            }
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest?, error: WebResourceError?) {
            if (request?.isForMainFrame != true) return
            val task = session.docTask ?: session.current ?: return
            val code = when (error?.errorCode) {
                WebViewClient.ERROR_HOST_LOOKUP -> "DNS"
                WebViewClient.ERROR_CONNECT, WebViewClient.ERROR_IO -> "CONNECTION"
                WebViewClient.ERROR_TIMEOUT -> "RECEIVE_TIMEOUT"
                WebViewClient.ERROR_FAILED_SSL_HANDSHAKE -> "BLOCKED"
                else -> "NETWORK"
            }
            finish(session, task, errorJson(code))
        }

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest?): Boolean {
            val target = request?.url ?: return false
            val url = target.toString()
            if (!request.isForMainFrame && (url == "about:blank" || url == "about:srcdoc")) return false
            val task = session.docTask ?: session.current
            val domains = task?.let { collectDomains(it.input) }.orEmpty()
            val scheme = target.scheme?.lowercase()
            val host = target.host.orEmpty()
            val allowed = scheme == "https" && target.userInfo == null && target.port in listOf(-1, 443) &&
                (domains.isEmpty() || hostAllowed(host, domains))
            if (!allowed && request.isForMainFrame) {
                task?.let { finish(session, it, errorJson("BLOCKED")) }
                return true
            }
            return !allowed
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail?): Boolean {
            session.current?.let { finish(session, it, errorJson("NETWORK")) }
            session.docTask?.let { finish(session, it, errorJson("NETWORK")) }
            destroySession(session)
            sessions.remove(session.source)
            return true
        }
    }

    private fun runNext(session: SourceSession) {
        if (session.current != null || session.queue.isEmpty()) return
        val task = session.queue.removeFirst()
        if (task.completed) return runNext(session)
        if (cancelled.remove(task.requestId) || System.currentTimeMillis() >= task.deadlineMs) {
            task.result.complete(errorJson("CANCELLED"))
            return runNext(session)
        }
        session.current = task
        session.docStatus = 200
        main.postDelayed({
            if (session.current === task && !task.completed) finish(session, task, errorJson("TIMEOUT"))
        }, task.timeoutMs + 200L)
        val view = session.web
        if (view == null) {
            // WebView 不可用：直接走原生 HTTP（保留错误处理）
            nativeHttp(session, task)
            return
        }
        seedCookies(session, task.input)
        val userAgent = task.input.optString("userAgent")
        if (userAgent.isNotBlank()) view.settings.userAgentString = userAgent
        val url = task.input.optString("url").ifBlank { task.input.optString("origin") }
        if (url.isBlank()) {
            finish(session, task, errorJson("CONFIG"))
            return
        }
        if (canReadDocument(task.input)) {
            task.docMode = true
            session.docTask = task
            val headers = requestHeaders(task.input)
            view.loadUrl(url, headers)
        } else {
            task.docMode = false
            // 需要同源上下文：已加载页面同源则直接 fetch，否则加载 origin 页面。
            val originUrl = task.input.optString("origin").ifBlank { schemeHost(url) }
            val targetHost = hostOf(url)
            if (session.loadedHost != null && session.loadedHost == hostOf(view.url.orEmpty()) && !session.loading) {
                runFetchScript(session, task)
            } else {
                session.loadedHost = null
                val originHeaders = HashMap<String, String>()
                val origin = task.input.optString("origin")
                if (origin.isNotBlank()) originHeaders["Referer"] = origin
                view.loadUrl(originUrl, originHeaders)
            }
        }
    }

    private fun seedCookies(session: SourceSession, input: JSONObject) {
        val cookies = input.optJSONArray("cookies") ?: return
        if (input.optString("credentials", "include") == "omit") return
        val manager = session.cookieManager ?: CookieManager.getInstance()
        val domains = input.optJSONArray("documentDomains") ?: input.optJSONArray("domains")
        for (i in 0 until cookies.length()) {
            val row = cookies.optJSONObject(i) ?: continue
            val url = row.optString("url")
            val header = row.optString("header")
            if (url.isBlank() || header.isBlank()) continue
            if (domains != null && domains.length() > 0) {
                val host = hostOf(url)
                val allowed = (0 until domains.length()).any { hostAllowed(host, listOf(domains.optString(it))) }
                if (!allowed) continue
            }
            runCatching { manager.setCookie(url, header) }
        }
    }

    private fun extractDocument(session: SourceSession, task: Task, view: WebView) {
        if (task.completed) return
        val script = """(function(){
          try {
            var html = document.documentElement ? document.documentElement.outerHTML : '';
            return JSON.stringify({url: location.href, html: html, title: document.title || ''});
          } catch (e) { return JSON.stringify({url: location.href, html: '', title: ''}); }
        })()"""
        view.evaluateJavascript(script) { raw ->
            if (task.completed) return@evaluateJavascript
            val decoded = decodeEvalJson(raw) ?: "{}"
            val obj = runCatching { JSONObject(decoded) }.getOrDefault(JSONObject())
            val html = obj.optString("html")
            val finalUrl = obj.optString("url").ifBlank { task.input.optString("url") }
            val bytes = html.toByteArray(Charsets.UTF_8)
            val maxBytes = task.input.optLong("maxBytes", 8L * 1024 * 1024).coerceIn(1L, 64L * 1024 * 1024)
            if (bytes.size > maxBytes) {
                finish(session, task, errorJson("LIMIT"))
                return@evaluateJavascript
            }
            val headers = JSONObject().put("content-type", "text/html; charset=utf-8")
            val body = JSONObject()
                .put("status", session.docStatus.coerceAtLeast(200).takeIf { it >= 200 } ?: 200)
                .put("url", finalUrl)
                .put("headers", headers)
                .put("bodyBase64", Base64.encodeToString(bytes, Base64.NO_WRAP))
            if (looksFirewallBlocked(html)) body.put("firewallBlocked", true)
            finish(session, task, body.toString())
        }
    }

    private fun looksFirewallBlocked(html: String): Boolean {
        if (html.length > 256 * 1024) return false
        val plain = html.replace(Regex("<[^>]+>"), " ")
        return plain.contains("cf-error-details", ignoreCase = true) &&
            Regex("you have been blocked|why have i been blocked|error\\s*(code)?\\s*10(0[69]|20)", RegexOption.IGNORE_CASE)
                .containsMatchIn(plain)
    }

    private fun runFetchScript(session: SourceSession, task: Task) {
        if (task.completed) return
        val view = session.web ?: return nativeHttp(session, task)
        val input = task.input
        val url = input.optString("url")
        if (url.isBlank()) return finish(session, task, errorJson("CONFIG"))
        val method = input.optString("method", "GET").uppercase()
        val headers = input.optJSONObject("headers")
        val credentials = input.optString("credentials", "include").let {
            if (it in setOf("omit", "same-origin", "include")) it else "include"
        }
        val redirect = input.optString("redirect", "follow")
        val maxBytes = input.optLong("maxBytes", 8L * 1024 * 1024).coerceIn(1L, 64L * 1024 * 1024)
        val token = task.requestId.ifBlank { UUID.randomUUID().toString() }
        session.jsCallbacks[token] = { payload ->
            if (!task.completed) {
                val parsed = runCatching { JSONObject(payload) }.getOrNull()
                if (parsed == null || parsed.has("error")) {
                    val code = parsed?.optString("error") ?: "NETWORK"
                    if (code == "LIMIT") finish(session, task, errorJson("LIMIT"))
                    else nativeHttp(session, task)
                } else {
                    val bodyB64 = parsed.optString("bodyBase64")
                    val bodyBytes = runCatching { Base64.decode(bodyB64, Base64.NO_WRAP) }.getOrDefault(ByteArray(0))
                    if (bodyBytes.size > maxBytes) finish(session, task, errorJson("LIMIT"))
                    else {
                        val out = JSONObject()
                            .put("status", parsed.optInt("status", 200))
                            .put("url", parsed.optString("url").ifBlank { url })
                            .put("headers", parsed.optJSONObject("headers") ?: JSONObject())
                            .put("bodyBase64", bodyB64)
                        if (parsed.optString("type") == "opaqueredirect") out.put("status", 302)
                        finish(session, task, out.toString())
                    }
                }
            }
        }
        val headersJson = headers?.toString() ?: "{}"
        val bodyExpr = if (input.has("body") && !input.isNull("body")) {
            val bodyRaw = input.opt("body")?.toString().orEmpty()
            JSONObject.quote(bodyRaw)
        } else "null"
        val script = """
            (function(){
              var token = ${JSONObject.quote(token)};
              var finish = function(o){ try { window.__parkFetchBridge.finish(token, JSON.stringify(o)); } catch(e) {} };
              try {
                var init = {
                  method: ${JSONObject.quote(method)},
                  headers: $headersJson,
                  credentials: ${JSONObject.quote(credentials)},
                  redirect: ${JSONObject.quote(redirect)},
                  cache: 'no-store'
                };
                var body = $bodyExpr;
                if (body !== null && ${JSONObject.quote(method)} !== 'GET' && ${JSONObject.quote(method)} !== 'HEAD') init.body = body;
                fetch(${JSONObject.quote(url)}, init).then(function(r){
                  return r.arrayBuffer().then(function(buf){
                    var bytes = new Uint8Array(buf);
                    if (bytes.length > $maxBytes) { finish({error:'LIMIT'}); return; }
                    var binary = '';
                    var chunk = 0x8000;
                    for (var i = 0; i < bytes.length; i += chunk) {
                      binary += String.fromCharCode.apply(null, bytes.subarray(i, i + chunk));
                    }
                    var hs = {};
                    r.headers.forEach(function(v,k){ hs[k] = v; });
                    finish({
                      status: r.status,
                      url: r.url || ${JSONObject.quote(url)},
                      headers: hs,
                      bodyBase64: btoa(binary),
                      type: r.type
                    });
                  });
                }).catch(function(e){ finish({error:'NETWORK'}); });
              } catch (e) { finish({error:'NETWORK'}); }
            })()
        """.trimIndent()
        view.evaluateJavascript(script, null)
    }

    /** 原生 HTTP 回退：带 WebView Profile Cookie，处理重定向/大小上限/状态码。 */
    private fun nativeHttp(session: SourceSession, task: Task) {
        httpPool.execute {
            val json = try {
                httpRequest(session, task)
            } catch (t: Throwable) {
                errorJson(if (t is java.net.SocketTimeoutException) "RECEIVE_TIMEOUT" else "NETWORK")
            }
            main.post { finish(session, task, json) }
        }
    }

    private fun httpRequest(session: SourceSession, task: Task): String {
        val input = task.input
        val url = input.optString("url")
        val method = input.optString("method", "GET").uppercase()
        val headers = input.optJSONObject("headers") ?: JSONObject()
        val redirect = input.optString("redirect", "follow")
        val credentials = input.optString("credentials", "include")
        val maxBytes = input.optLong("maxBytes", 8L * 1024 * 1024).coerceIn(1L, 64L * 1024 * 1024)
        if (task.completed) return errorJson("CANCELLED")
        val current = URL(url)
        val conn = current.openConnection() as HttpURLConnection
        try {
            conn.requestMethod = method
            conn.instanceFollowRedirects = redirect != "error"
            conn.connectTimeout = minOf(15_000L, task.timeoutMs).toInt()
            conn.readTimeout = minOf(25_000L, task.timeoutMs).toInt()
            conn.useCaches = false
            val keys = headers.keys()
            var hasEncoding = false
            while (keys.hasNext()) {
                val key = keys.next()
                val value = headers.optString(key)
                if (key.equals("accept-encoding", true)) {
                    hasEncoding = true
                    continue
                }
                conn.setRequestProperty(key, value)
            }
            if (!hasEncoding) conn.setRequestProperty("Accept-Encoding", "identity")
            if (credentials != "omit") {
                val cookie = session.cookieManager?.getCookie(current.toString())
                    ?: runCatching { CookieManager.getInstance().getCookie(current.toString()) }.getOrNull()
                if (!cookie.isNullOrBlank()) conn.setRequestProperty("Cookie", cookie)
            }
            val responseCode = conn.responseCode
            if (redirect == "error" && responseCode in 300..399) {
                return errorJson("BLOCKED")
            }
            val stream = if (responseCode in 200..299) conn.inputStream else conn.errorStream
            val out = ByteArrayOutputStream()
            if (stream != null) {
                stream.use { input0 ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val read = input0.read(buffer)
                        if (read < 0) break
                        if (out.size() + read > maxBytes) return errorJson("LIMIT")
                        out.write(buffer, 0, read)
                    }
                }
            }
            val responseHeaders = JSONObject()
            for ((key, values) in conn.headerFields) {
                if (key.isNullOrBlank()) continue
                val lower = key.lowercase()
                if (lower == "set-cookie") continue
                responseHeaders.put(lower, values.joinToString(", "))
            }
            val bytes = out.toByteArray()
            return JSONObject()
                .put("status", responseCode)
                .put("url", current.toString())
                .put("headers", responseHeaders)
                .put("bodyBase64", Base64.encodeToString(bytes, Base64.NO_WRAP))
                .toString()
        } finally {
            conn.disconnect()
        }
    }

    // ---------------- completion & cancel ----------------

    private fun finish(session: SourceSession, task: Task, json: String) {
        if (task.completed) return
        task.completed = true
        if (session.docTask === task) session.docTask = null
        if (session.current === task) {
            session.current = null
            session.loadedHost = if (task.docMode) {
                val finalUrl = runCatching { JSONObject(json).optString("url") }.getOrNull().orEmpty()
                hostOf(finalUrl.ifBlank { session.web?.url.orEmpty() })
            } else session.loadedHost
            task.result.complete(json)
            main.post { runNext(session) }
        } else {
            task.result.complete(json)
        }
    }

    private fun cancelTask(requestId: String) {
        if (sessions.isEmpty()) {
            rememberCancelled(requestId)
            return
        }
        var found = false
        for (session in sessions.values) {
            val current = session.current
            if (current != null && current.requestId == requestId) {
                session.web?.stopLoading()
                finish(session, current, errorJson("CANCELLED"))
                found = true
                break
            }
            val queued = session.queue.firstOrNull { it.requestId == requestId }
            if (queued != null) {
                session.queue.remove(queued)
                if (!queued.completed) {
                    queued.completed = true
                    queued.result.complete(errorJson("CANCELLED"))
                }
                found = true
                break
            }
        }
        if (!found) rememberCancelled(requestId)
    }

    private fun rememberCancelled(id: String) {
        if (cancelled.size > 128) cancelled.clear()
        cancelled.add(id)
    }

    private fun closeSession(source: String) {
        val session = sessions.remove(source) ?: return
        session.queue.forEach { task ->
            if (!task.completed) {
                task.completed = true
                task.result.complete(errorJson("CANCELLED"))
            }
        }
        session.queue.clear()
        session.current?.let { task ->
            if (!task.completed) {
                task.completed = true
                task.result.complete(errorJson("CANCELLED"))
            }
            session.current = null
        }
        destroySession(session)
    }

    private fun destroySession(session: SourceSession) {
        val view = session.web
        session.web = null
        session.loadedHost = null
        session.loading = false
        if (view != null) {
            runCatching { view.stopLoading() }
            runCatching { (view.parent as? android.view.ViewGroup)?.removeView(view) }
            runCatching { view.destroy() }
        }
        session.jsCallbacks.clear()
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        val finish = {
            sessions.values.forEach { session ->
                session.queue.forEach { if (!it.completed) { it.completed = true; it.result.complete(errorJson("CANCELLED")) } }
                session.current?.let { if (!it.completed) { it.completed = true; it.result.complete(errorJson("CANCELLED")) } }
                session.docTask?.let { if (!it.completed) { it.completed = true; it.result.complete(errorJson("CANCELLED")) } }
                destroySession(session)
            }
            sessions.clear()
            httpPool.shutdownNow()
        }
        if (Looper.myLooper() == Looper.getMainLooper()) finish() else main.post { finish() }
    }

    // ---------------- helpers ----------------

    private fun collectDomains(input: JSONObject): List<String> {
        val out = mutableListOf<String>()
        for (key in listOf("domains", "documentDomains", "imageDomains")) {
            val arr = input.optJSONArray(key) ?: continue
            for (i in 0 until arr.length()) arr.optString(i).takeIf { it.isNotBlank() }?.let(out::add)
        }
        return out
    }

    private fun hostAllowed(host: String, domains: List<String>): Boolean {
        if (host.isBlank()) return false
        val h = host.lowercase().trim('.')
        return domains.any { raw ->
            val d = raw.lowercase().trim('.')
            d.isNotEmpty() && (h == d || h.endsWith(".$d"))
        }
    }

    private fun canReadDocument(input: JSONObject): Boolean {
        if (input.optString("redirect") == "error") return false
        if (!input.optBoolean("allowDocument", true)) return false
        if (input.optBoolean("hasSiteHeaders", false)) return false
        if (input.optString("method", "GET").uppercase() != "GET") return false
        if (input.has("body") && !input.isNull("body")) return false
        if (input.optString("responseType") == "base64") return false
        if (input.optString("credentials", "include") == "omit") return false
        val headers = input.optJSONObject("headers") ?: return true
        val keys = headers.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val value = headers.optString(key)
            if (!key.equals("accept", true) || !value.contains("text/html", ignoreCase = true)) return false
        }
        return true
    }

    private fun requestHeaders(input: JSONObject): HashMap<String, String> {
        val out = HashMap<String, String>()
        val headers = input.optJSONObject("headers") ?: return out
        val keys = headers.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val value = headers.optString(key)
            if (key.isBlank() || value.isBlank()) continue
            when (key.lowercase()) {
                "accept", "accept-language", "referer", "origin" -> out[key] = value
            }
        }
        return out
    }

    private fun schemeHost(url: String): String = runCatching {
        val u = java.net.URI(url)
        val port = if (u.port > 0 && u.port != 443 && u.port != 80) ":${u.port}" else ""
        "${u.scheme}://${u.host}$port/"
    }.getOrElse { url }

    private fun hostOf(url: String): String = runCatching { java.net.URI(url).host.orEmpty().lowercase() }.getOrDefault("")

    private fun decodeEvalJson(raw: String?): String? {
        if (raw == null || raw == "null") return null
        val value = runCatching { JSONTokener(raw!!).nextValue() }.getOrNull()
        return when (value) {
            is String -> value
            is JSONObject -> value.toString()
            else -> raw
        }
    }

    private fun sha256(text: String): String = MessageDigest.getInstance("SHA-256")
        .digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    companion object {
        private const val MAX_SESSIONS = 4
        private const val DOC_SETTLE_MS = 320L
    }
}

/**
 * 备份恢复/站点恢复使用的 Cookie 桥（`RecoveryBrowser`），在 Rust 线程调用时
 * 投递到主线程执行 CookieManager 操作并等待结果。
 */
object ParkRecoveryBrowser : RecoveryBrowser {
    override fun setCookie(source: String, url: String, header: String): Boolean {
        val action = {
            try {
                CookieManager.getInstance().setCookie(url, header)
                true
            } catch (_: Throwable) {
                false
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) return action()
        val latch = CountDownLatch(1)
        var result = false
        Handler(Looper.getMainLooper()).post {
            result = action()
            latch.countDown()
        }
        return if (latch.await(3, TimeUnit.SECONDS)) result else false
    }

    override fun flush(): Boolean {
        val action = {
            try {
                CookieManager.getInstance().flush()
                true
            } catch (_: Throwable) {
                false
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) return action()
        val latch = CountDownLatch(1)
        var result = false
        Handler(Looper.getMainLooper()).post {
            result = action()
            latch.countDown()
        }
        return if (latch.await(3, TimeUnit.SECONDS)) result else false
    }
}

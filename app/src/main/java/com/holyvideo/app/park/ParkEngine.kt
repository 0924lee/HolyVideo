package com.holyvideo.app.park

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.annotation.Keep
import com.holyvideo.app.cms.CmsHeaderPolicy
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.ByteArrayInputStream
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * One headless WebView per source. The page stays on a private origin and
 * only talks to the host through Park.__native. Site scripts keep the v2
 * contract; they do not run on the QuickJS plugin host.
 */
class ParkEngine(
    private val app: Context,
    private val cookies: ParkCookies,
    private val storeRoot: File,
) {
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val runtimes = LinkedHashMap<String, SourceRuntime>()
    private val gate = Mutex()
    private val runtimeJs: String by lazy {
        app.assets.open("park/runtime/park_runtime.js").bufferedReader().use { it.readText() }
    }
    private val browser = ParkBrowser(app, cookies, main)
    private val http = ParkHttp(cookies) { request -> browser.fetch(request) }

    suspend fun setup(key: String, script: String): ParkManifest {
        val runtime = runtime(key, script)
        val state = buildJsonObject {
            put("settings", buildJsonObject {})
            put("data", readStore(key))
        }
        val raw = runtime.eval(
            "Park.setup(${js(key)}, $state, {waitForInit:true})",
        )
        val element = Json.parseToJsonElement(raw)
        if (element is JsonObject && element.str("ok") == "false") {
            val error = element["error"] as? JsonObject
            throw ParkException(error?.str("message")?.ifBlank { "站点初始化失败" } ?: "站点初始化失败", error?.str("code") ?: "PARSE")
        }
        return ParkModels.manifest(element)
    }

    suspend fun invoke(key: String, script: String, path: String, args: String): JsonObject {
        val runtime = runtime(key, script)
        val invocation = "p" + System.nanoTime().toString(16)
        val raw = runtime.eval("Park.invoke(${js(key)}, ${js(path)}, $args, ${js(invocation)})")
        val obj = Json.parseToJsonElement(raw) as? JsonObject ?: throw ParkException("站点没有返回结果", "PARSE")
        val ok = (obj["ok"] as? JsonPrimitive)?.contentOrNull == "true"
        if (!ok) {
            val error = obj["error"] as? JsonObject
            throw ParkException(error?.str("message")?.ifBlank { "加载失败" } ?: "加载失败", error?.str("code") ?: "PARSE")
        }
        return obj
    }

    fun forget(key: String) {
        cookies.forget(key)
        File(storeRoot, "$key.json").delete()
        val runtime = synchronized(runtimes) { runtimes.remove(key) }
        runtime?.let { main.post { it.destroy() } }
    }

    private suspend fun runtime(key: String, script: String): SourceRuntime = gate.withLock {
        val existing = runtimes[key]
        if (existing != null) {
            existing.ready.await()
            return existing
        }
        val created = withContext(Dispatchers.Main) {
            while (runtimes.size >= 4) {
                val oldest = runtimes.entries.firstOrNull() ?: break
                runtimes.remove(oldest.key)
                oldest.value.destroy()
            }
            SourceRuntime(key, script).also {
                runtimes[key] = it
                it.start()
            }
        }
        created.ready.await()
        created
    }

    private fun readStore(key: String): JsonObject {
        val file = File(storeRoot, "$key.json")
        if (!file.isFile) return buildJsonObject {}
        return runCatching { Json.parseToJsonElement(file.readText()).jsonObject }.getOrDefault(buildJsonObject {})
    }

    private fun writeStore(key: String, data: String) {
        val file = File(storeRoot, "$key.json")
        file.parentFile?.mkdirs()
        file.writeText(data)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private inner class SourceRuntime(val key: String, val script: String) {
        val ready = CompletableDeferred<Unit>()
        private val booted = AtomicBoolean(false)
        private val hostCalls = ConcurrentHashMap<String, CompletableDeferred<String>>()
        private val ids = AtomicInteger()
        private var web: WebView? = null
        private var bridge: JsBridge? = null

        fun start() {
            val view = WebView(app)
            view.settings.javaScriptEnabled = true
            view.settings.domStorageEnabled = true
            view.settings.allowFileAccess = false
            view.settings.userAgentString = CmsHeaderPolicy.USER_AGENT
            val js = JsBridge(view)
            bridge = js
            view.addJavascriptInterface(js, "ParkBridge")
            view.webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
                    val host = request.url.host.orEmpty()
                    if (host.endsWith(".source.park.invalid") || host == "source.park.invalid") {
                        return super.shouldInterceptRequest(view, request)
                            ?: WebResourceResponse("text/html", "utf-8", ByteArrayInputStream(ByteArray(0)))
                    }
                    return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                }

                override fun onPageFinished(view: WebView, url: String) {
                    if (!booted.compareAndSet(false, true)) return
                    view.evaluateJavascript(program(runtimeJs)) { runtimeResult ->
                        if (runtimeResult == null) {
                            if (!ready.isCompleted) ready.completeExceptionally(ParkException("运行时没有启动", "CONFIG"))
                            return@evaluateJavascript
                        }
                        view.evaluateJavascript(program(script)) { scriptResult ->
                            if (!ready.isCompleted) {
                                if (scriptResult == null) ready.completeExceptionally(ParkException("站点脚本没有启动", "CONFIG"))
                                else ready.complete(Unit)
                            }
                        }
                    }
                }
            }
            view.loadDataWithBaseURL(origin(key), BOOTSTRAP, "text/html", "utf-8", null)
            web = view
        }

        suspend fun eval(expression: String): String {
            ready.await()
            val id = ids.incrementAndGet().toString()
            val deferred = CompletableDeferred<String>()
            hostCalls[id] = deferred
            withContext(Dispatchers.Main) {
                web?.evaluateJavascript(
                    "window.__parkHostCall(${js(id)}, ${js(expression)})",
                    null,
                )
            }
            return try {
                withTimeout(90_000) { deferred.await() }
            } finally {
                hostCalls.remove(id)
            }
        }

        fun finish(id: String, json: String) {
            hostCalls.remove(id)?.complete(json)
        }

        fun destroy() {
            ready.completeExceptionally(ParkException("站点已关闭", "CANCELLED"))
            hostCalls.values.forEach { it.completeExceptionally(ParkException("站点已关闭", "CANCELLED")) }
            hostCalls.clear()
            web?.apply {
                removeJavascriptInterface("ParkBridge")
                destroy()
            }
            web = null
        }

        @Keep
        inner class JsBridge(private val view: WebView) {
            @JavascriptInterface
            fun post(id: String, name: String, payload: String) {
                scope.launch {
                    val outcome = runCatching { dispatch(name, payload) }
                    val ok = outcome.isSuccess
                    val json = outcome.getOrElse { error ->
                        val park = error as? ParkException ?: ParkException(error.message ?: "网络连接失败", "NETWORK")
                        errorJson(park)
                    }
                    val literal = JsonPrimitive(json).toString()
                    main.post {
                        view.evaluateJavascript(
                            "window.__parkDone(${js(id)}, $ok, $literal)",
                            null,
                        )
                    }
                }
            }

            @JavascriptInterface
            fun hostDone(id: String, json: String) {
                finish(id, json)
            }

            @JavascriptInterface
            fun log(message: String?) = Unit
        }

        private suspend fun dispatch(name: String, payload: String): String {
            val obj = runCatching { Json.parseToJsonElement(payload).jsonObject }.getOrDefault(buildJsonObject {})
            return when (name) {
                "request" -> {
                    val result = http.execute(ParkHttp.parse(obj, key))
                    buildJsonObject {
                        put("status", result.status)
                        put("url", result.url)
                        put("body", result.body)
                        put("headers", buildJsonObject { result.headers.forEach { (name, value) -> put(name, value) } })
                    }.toString()
                }
                "chatRequest" -> throw ParkException("直播聊天还没接入", "UNSUPPORTED")
                "crypto" -> {
                    val args = (obj["args"] as? JsonObject)?.mapValues { it.value }.orEmpty()
                    ParkCrypto.call(obj.str("op"), args).toString()
                }
                "cookies" -> cookieOp(obj)
                "persist" -> {
                    val data = obj["data"]?.toString() ?: "{}"
                    writeStore(key, data)
                    "null"
                }
                else -> throw ParkException("不支持的宿主调用", "UNSUPPORTED")
            }
        }

        private fun cookieOp(obj: JsonObject): String {
            val jar = this@ParkEngine.cookies
            val args = obj["args"] as? JsonObject ?: buildJsonObject {}
            val url = args.str("url")
            return when (obj.str("op")) {
                "get" -> buildJsonObject {
                    jar.get(key, url).forEach { (name, value) -> put(name, value) }
                }.toString()
                "set" -> {
                    val values = linkedMapOf<String, String>()
                    (args["cookies"] as? JsonObject)?.forEach { (name, value) ->
                        values[name] = (value as? JsonPrimitive)?.contentOrNull.orEmpty()
                    }
                    jar.set(key, url, values)
                    "true"
                }
                "clear" -> {
                    jar.clear(key, url)
                    "true"
                }
                else -> "null"
            }
        }
    }

    companion object {
        fun origin(key: String): String = "https://${sourceHost(key)}.source.park.invalid/"

        fun sourceHost(key: String): String {
            val identity = key.toByteArray(Charsets.UTF_8).joinToString("") { "%02x".format(it) }
            if (identity.isEmpty()) return "probe"
            return identity.chunked(60).joinToString(".") { "k$it" }
        }

        fun js(value: String): String = JsonPrimitive(value).toString()

        /** Evaluate a file as a statement list and return a tiny value, not the script's last object. */
        fun program(source: String): String = "(function(){\n$source\n;return 1;})()"

        fun errorJson(error: ParkException): String = buildJsonObject {
            put("code", error.code)
            put("message", error.message ?: error.code)
            error.status?.let { put("status", it) }
            if (error.url.isNotBlank()) put("url", error.url)
            if (error.diagnostics.isNotEmpty()) {
                put(
                    "diagnostics",
                    buildJsonObject {
                        error.diagnostics.forEach { (key, value) -> put(key, value) }
                    },
                )
            }
        }.toString()

        private val BOOTSTRAP = """
            <!DOCTYPE html><html><head><meta charset="utf-8"></head><body><script>
            (function(){
              var pending = {};
              function call(name, payload){
                return new Promise(function(resolve, reject){
                  var id = String(Date.now()) + Math.random().toString(16).slice(2);
                  pending[id] = {resolve: resolve, reject: reject};
                  ParkBridge.post(id, name, JSON.stringify(payload == null ? null : payload));
                });
              }
              window.__parkDone = function(id, ok, json){
                var item = pending[id];
                if (!item) return;
                delete pending[id];
                var value;
                try { value = JSON.parse(json); } catch (e) { item.reject(e); return; }
                if (ok) item.resolve(value); else item.reject(value);
              };
              window.__parkHostCall = function(id, source){
                var run;
                try { run = (0, eval)(source); }
                catch (e) {
                  ParkBridge.hostDone(id, JSON.stringify({ok:false, error:{code:'PARSE', message:String(e && e.message || e)}}));
                  return;
                }
                Promise.resolve(run).then(function(value){
                  var json;
                  try { json = JSON.stringify(value === undefined ? null : value); }
                  catch (e) { json = JSON.stringify({ok:false, error:{code:'PARSE', message:String(e)}}); }
                  ParkBridge.hostDone(id, json);
                }, function(error){
                  ParkBridge.hostDone(id, JSON.stringify({ok:false, error:{code:(error && error.code) || 'PARSE', message:(error && error.message) || String(error)}}));
                });
              };
              window.Park = { __native: {
                request: function(o){ return call('request', o); },
                chatRequest: function(o){ return call('chatRequest', o); },
                crypto: function(op, args){ return call('crypto', {op: op, args: args || {}}); },
                cookies: function(op, args){ return call('cookies', {op: op, args: args || {}}); },
                persist: function(key, data, flush){ return call('persist', {data: data, flush: !!flush}); },
                log: function(){ }
              } };
            })();
            </script></body></html>
        """.trimIndent()
    }
}

/**
 * Browser-mode fallback. A second WebView navigates or fetches on the site
 * origin so Cloudflare and same-origin pages stay off the script runtime.
 */
@SuppressLint("SetJavaScriptEnabled")
private class ParkBrowser(
    private val app: Context,
    private val cookies: ParkCookies,
    private val main: Handler,
) {
    private var view: WebView? = null
    private val pending = ConcurrentHashMap<String, CompletableDeferred<String>>()

    suspend fun fetch(request: ParkRequest): ParkHttpResult = withContext(Dispatchers.Main) {
        val web = view ?: WebView(app).also { created ->
            created.settings.javaScriptEnabled = true
            created.settings.domStorageEnabled = true
            created.settings.userAgentString = CmsHeaderPolicy.USER_AGENT
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(created, true)
            created.addJavascriptInterface(Bridge(), "ParkBrowser")
            created.layout(0, 0, 1080, 1920)
            view = created
        }
        withTimeout(request.timeoutMs.coerceIn(3_000L, 90_000L)) {
            load(web, request)
        }
    }

    private suspend fun load(web: WebView, request: ParkRequest): ParkHttpResult {
        applyCookies(request)
        val method = request.method.uppercase()
        if (method == "GET" || method == "HEAD") {
            var body = navigate(web, request.url, request.headers)
            if (challenge(body)) {
                click(web)
                kotlinx.coroutines.delay(2500)
                body = readDocument(web)
            }
            val finalUrl = readLocation(web).ifBlank { request.url }
            cookies.importHeader(request.source, finalUrl, CookieManager.getInstance().getCookie(finalUrl).orEmpty())
            return ParkHttpResult(200, mapOf("content-type" to "text/html"), body, finalUrl)
        }
        val origin = ParkPlayback.origin(request.url).ifBlank { request.url }
        if (!readLocation(web).startsWith(origin.removeSuffix("/"))) {
            navigate(web, origin, request.headers)
        }
        val id = System.nanoTime().toString()
        val deferred = CompletableDeferred<String>()
        pending[id] = deferred
        val payload = buildJsonObject {
            put("id", id)
            put("url", request.url)
            put("method", method)
            put("body", request.body ?: "")
            put(
                "headers",
                buildJsonObject {
                    request.headers.forEach { (key, value) ->
                        if (!key.equals("cookie", true) && !key.equals("user-agent", true) && !key.equals("referer", true)) {
                            put(key, value)
                        }
                    }
                },
            )
        }
        web.evaluateJavascript(
            """
            (function(){
              var req = $payload;
              var init = {method: req.method, headers: req.headers, credentials: 'include', mode: 'same-origin', redirect: 'follow'};
              if (req.body && req.method !== 'GET' && req.method !== 'HEAD') init.body = req.body;
              fetch(req.url, init).then(function(r){
                return r.text().then(function(body){
                  ParkBrowser.done(req.id, JSON.stringify({status: r.status, url: r.url, body: body}));
                });
              }).catch(function(e){
                ParkBrowser.done(req.id, JSON.stringify({error: String(e && e.message || e)}));
              });
            })();
            """.trimIndent(),
            null,
        )
        val raw = deferred.await()
        pending.remove(id)
        val obj = Json.parseToJsonElement(raw).jsonObject
        if (obj.containsKey("error")) {
            throw ParkException("浏览器请求失败", "NETWORK", url = request.url, diagnostics = mapOf("transport" to "browser", "reason" to "CONNECTION"))
        }
        val finalUrl = obj.str("url").ifBlank { request.url }
        cookies.importHeader(request.source, finalUrl, CookieManager.getInstance().getCookie(finalUrl).orEmpty())
        return ParkHttpResult(
            status = obj.str("status").toIntOrNull() ?: 0,
            headers = mapOf("content-type" to "text/plain"),
            body = obj.str("body"),
            url = finalUrl,
        )
    }

    private suspend fun navigate(web: WebView, url: String, headers: Map<String, String>): String {
        return suspendCancellableCoroutine { cont ->
            web.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, finished: String) {
                    if (!cont.isActive) return
                    view.evaluateJavascript("document.documentElement?document.documentElement.outerHTML:''") { raw ->
                        if (cont.isActive) cont.resume(unwrap(raw))
                    }
                }
            }
            val extra = headers.filterKeys { !it.equals("cookie", true) && !it.equals("user-agent", true) }
            web.loadUrl(url, extra)
        }
    }

    private suspend fun readDocument(web: WebView): String = eval(web, "document.documentElement?document.documentElement.outerHTML:''")

    private suspend fun readLocation(web: WebView): String = eval(web, "location.href")

    private suspend fun eval(web: WebView, expression: String): String = suspendCancellableCoroutine { cont ->
        web.evaluateJavascript(expression) { raw ->
            if (cont.isActive) cont.resume(unwrap(raw))
        }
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
        val header = cookies.header(request.source, request.url)
        header.split(";").map { it.trim() }.filter { it.contains("=") }.forEach { pair ->
            manager.setCookie(request.url, "$pair; Path=/")
        }
        manager.flush()
    }

    private fun challenge(html: String): Boolean {
        val sample = html.take(12_000).lowercase()
        return "challenges.cloudflare.com" in sample || "cf-challenge" in sample || "just a moment" in sample
    }

    private fun unwrap(raw: String?): String {
        if (raw.isNullOrBlank() || raw == "null") return ""
        return runCatching { Json.parseToJsonElement(raw).jsonPrimitive.content }.getOrDefault(raw.trim('"'))
    }

    @Keep
    private inner class Bridge {
        @JavascriptInterface
        fun done(id: String, json: String) {
            pending.remove(id)?.complete(json)
        }
    }
}

package com.holyvideo.app.park

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.annotation.Keep
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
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
import kotlin.coroutines.coroutineContext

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
    private val documents = ConcurrentHashMap<String, JsonObject>()
    private val lastUsed = HashMap<String, Long>()
    private val busy = HashMap<String, Int>()
    private val gate = Mutex()

    init {
        ParkUserAgent.install(app)
        ParkSessionCookies.bind(cookies)
        scope.launch {
            while (isActive) {
                kotlinx.coroutines.delay(30_000)
                gate.withLock { trimLocked() }
            }
        }
    }
    private val runtimeJs: String by lazy {
        app.assets.open("park/runtime/park_runtime.js").bufferedReader().use { it.readText() }
    }
    private val browser = ParkBrowser(app, cookies, ::gateFor)

    suspend fun fetchBytes(source: String, url: String, headers: Map<String, String>, origin: String): ByteArray? {
        return try {
            val result = browser.fetch(
                ParkRequest(
                    method = "GET",
                    url = url,
                    headers = headers,
                    body = null,
                    bodyBase64 = null,
                    mode = "browser",
                    timeoutMs = 20_000L,
                    followRedirects = true,
                    responseBase64 = true,
                    source = source,
                    origin = origin,
                ),
            )
            if (result.status !in 200..299 || result.body.isBlank()) null
            else java.util.Base64.getDecoder().decode(result.body)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Throwable) {
            null
        }
    }
    private val http = ParkHttp(cookies) { request -> browser.fetch(request) }

    fun document(key: String): JsonObject? = documents[key]

    private fun gateFor(source: String): ParkGate? {
        val network = documents[source]?.get("network") as? JsonObject ?: return null
        return ParkGate.fromNetwork(network)
    }

    suspend fun setup(key: String, script: String): ParkManifest = retain(key) {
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
            throw ParkMessages.failure(element["error"] as? JsonObject, "站点初始化失败")
        }
        if (element is JsonObject) documents[key] = element
        ParkModels.manifest(element)
    }

    suspend fun invoke(key: String, script: String, path: String, args: String): JsonObject = retain(key) {
        val runtime = runtime(key, script)
        val invocation = "p" + System.nanoTime().toString(16)
        val raw = runtime.eval("Park.invoke(${js(key)}, ${js(path)}, $args, ${js(invocation)})")
        val obj = Json.parseToJsonElement(raw) as? JsonObject ?: throw ParkException("站点没有返回结果", "PARSE")
        val ok = (obj["ok"] as? JsonPrimitive)?.contentOrNull == "true"
        if (!ok) throw ParkMessages.failure(obj["error"] as? JsonObject, "加载失败")
        obj
    }

    private suspend fun <T> retain(key: String, block: suspend () -> T): T {
        gate.withLock { busy[key] = (busy[key] ?: 0) + 1 }
        try {
            return block()
        } finally {
            gate.withLock {
                busy[key] = ((busy[key] ?: 1) - 1).coerceAtLeast(0)
                lastUsed[key] = android.os.SystemClock.elapsedRealtime()
                trimLocked()
            }
        }
    }

    private fun trimLocked() {
        val now = android.os.SystemClock.elapsedRealtime()
        val snapshot = runtimes.keys.map { key ->
            ParkRuntimePool.Runtime(key, lastUsed[key] ?: now, (busy[key] ?: 0) > 0)
        }
        ParkRuntimePool.victims(snapshot, now).forEach { key ->
            runtimes.remove(key)?.let { runtime -> main.post { runtime.destroy() } }
            lastUsed.remove(key)
        }
    }

    fun forget(key: String) {
        cookies.forget(key)
        File(storeRoot, "$key.json").delete()
        val runtime = synchronized(runtimes) { runtimes.remove(key) }
        runtime?.let { main.post { it.destroy() } }
    }

    private suspend fun runtime(key: String, script: String): SourceRuntime = gate.withLock {
        lastUsed[key] = android.os.SystemClock.elapsedRealtime()
        val existing = runtimes[key]
        if (existing != null) {
            existing.ready.await()
            return existing
        }
        trimLocked()
        val created = withContext(Dispatchers.Main) {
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
        private val pulls = ConcurrentHashMap<String, List<String>>()
        private val bridgeJobs = ConcurrentHashMap<String, Pair<Int, Job>>()
        private val closedEvals = HashSet<Int>()
        private val bridgeGate = Any()
        private val evalToken = AtomicInteger()
        private val ids = AtomicInteger()
        private var web: WebView? = null
        private var bridge: JsBridge? = null

        fun start() {
            val view = WebView(app)
            view.settings.javaScriptEnabled = true
            view.settings.domStorageEnabled = true
            view.settings.allowFileAccess = false
            view.settings.userAgentString = ParkUserAgent.install(app).ifBlank {
                ParkUserAgent.remember(view.settings.userAgentString.orEmpty())
            }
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
            val token = evalToken.incrementAndGet()
            val id = ids.incrementAndGet().toString()
            val deferred = CompletableDeferred<String>()
            hostCalls[id] = deferred
            withContext(Dispatchers.Main) {
                web?.evaluateJavascript(
                    "window.__parkEpoch=$token;window.__parkHostCall(${js(id)}, ${js(expression)})",
                    null,
                )
            }
            return try {
                withTimeout(90_000) { deferred.await() }
            } finally {
                hostCalls.remove(id)
                if (!coroutineContext.isActive) cancelBridge(token)
            }
        }

        private fun cancelBridge(token: Int) {
            val jobs = synchronized(bridgeGate) {
                closedEvals.add(token)
                closedEvals.removeIf { it < token - 8 }
                bridgeJobs.filterValues { it.first == token }.keys.toList().map { bridgeId ->
                    bridgeJobs.remove(bridgeId)!!.second
                }
            }
            jobs.forEach { it.cancel() }
        }

        fun finish(id: String, json: String) {
            hostCalls.remove(id)?.complete(json)
        }

        fun destroy() {
            ready.completeExceptionally(ParkException("站点已关闭", "CANCELLED"))
            hostCalls.values.forEach { it.completeExceptionally(ParkException("站点已关闭", "CANCELLED")) }
            hostCalls.clear()
            cancelBridge(evalToken.get())
            web?.apply {
                removeJavascriptInterface("ParkBridge")
                destroy()
            }
            web = null
        }

        @Keep
        inner class JsBridge(private val view: WebView) {
            @JavascriptInterface
            fun post(id: String, name: String, payload: String, epoch: String) {
                val token = epoch.toIntOrNull() ?: return
                val job = synchronized(bridgeGate) {
                    if (token != evalToken.get() || token in closedEvals) return
                    val launched = scope.launch {
                        var ok = true
                        val reply = try {
                            dispatch(name, payload)
                        } catch (cancel: CancellationException) {
                            throw cancel
                        } catch (error: Throwable) {
                            ok = false
                            val park = error as? ParkException ?: ParkException(error.message ?: "网络连接失败", "NETWORK")
                            ParkReply(errorJson(park))
                        }
                        val parts = reply.body?.let { ParkDocument.chunks(it) }.orEmpty()
                        if (parts.isNotEmpty()) pulls[id] = parts
                        val succeeded = ok
                        main.post {
                            view.evaluateJavascript(
                                "window.__parkDone(${js(id)}, $succeeded, ${js(reply.json)}, ${parts.size})",
                            ) {
                                pulls.remove(id)
                            }
                        }
                    }
                    bridgeJobs[id] = token to launched
                    launched
                }
                job.invokeOnCompletion { synchronized(bridgeGate) { bridgeJobs.remove(id, token to job) } }
            }

            @JavascriptInterface
            fun pull(id: String, index: Int): String = pulls[id]?.getOrNull(index).orEmpty()

            @JavascriptInterface
            fun hostDone(id: String, json: String) {
                finish(id, json)
            }

            @JavascriptInterface
            fun log(message: String?) = Unit
        }

        private suspend fun dispatch(name: String, payload: String): ParkReply {
            val obj = runCatching { Json.parseToJsonElement(payload).jsonObject }.getOrDefault(buildJsonObject {})
            return when (name) {
                "request" -> {
                    val result = http.execute(ParkHttp.parse(obj, key))
                    val headers = buildJsonObject { result.headers.forEach { (header, value) -> put(header, value) } }
                    val inline = result.body.length <= ParkDocument.INLINE_BODY
                    ParkReply(
                        buildJsonObject {
                            put("status", result.status)
                            put("url", result.url)
                            if (inline) put("body", result.body)
                            put("headers", headers)
                        }.toString(),
                        body = if (inline) null else result.body,
                    )
                }
                "chatRequest" -> throw ParkException("直播聊天还没接入", "UNSUPPORTED")
                "crypto" -> {
                    val args = (obj["args"] as? JsonObject)?.mapValues { it.value }.orEmpty()
                    ParkReply(ParkCrypto.call(obj.str("op"), args).toString())
                }
                "cookies" -> ParkReply(cookieOp(obj))
                "persist" -> {
                    val data = obj["data"]?.toString() ?: "{}"
                    writeStore(key, data)
                    ParkReply("null")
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
            if (error.params.isNotEmpty()) {
                put(
                    "params",
                    buildJsonObject {
                        error.params.forEach { (key, value) -> put(key, value) }
                    },
                )
            }
        }.toString()

        private class ParkReply(val json: String, val body: String? = null)

        private val BOOTSTRAP = """
            <!DOCTYPE html><html><head><meta charset="utf-8"></head><body><script>
            (function(){
              var pending = {};
              function call(name, payload){
                return new Promise(function(resolve, reject){
                  var id = String(Date.now()) + Math.random().toString(16).slice(2);
                  pending[id] = {resolve: resolve, reject: reject};
                  ParkBridge.post(id, name, JSON.stringify(payload == null ? null : payload), String(window.__parkEpoch || 0));
                });
              }
              window.__parkDone = function(id, ok, json, parts){
                var item = pending[id];
                if (!item) return;
                delete pending[id];
                var value;
                try { value = JSON.parse(json); } catch (e) { item.reject(e); return; }
                if (ok && parts > 0 && value && typeof value === 'object') {
                  var body = '';
                  for (var i = 0; i < parts; i++) body += ParkBridge.pull(id, i);
                  value.body = body;
                }
                if (ok) item.resolve(value); else item.reject(value);
              };
              function parkError(error){
                var params = {};
                var raw = error && error.params;
                if (raw && typeof raw === 'object') {
                  Object.keys(raw).forEach(function(key){
                    var value = raw[key];
                    if (value == null || typeof value === 'object') return;
                    params[key] = String(value);
                  });
                }
                var status = error && typeof error.status === 'number' ? error.status : (params.status ? Number(params.status) : undefined);
                return {ok:false, error:{
                  code: (error && error.code) || 'PARSE',
                  message: (error && error.message) || String(error),
                  status: status,
                  url: (error && error.url) || '',
                  params: params,
                  diagnostics: (error && error.diagnostics && typeof error.diagnostics === 'object') ? error.diagnostics : undefined
                }};
              }
              window.__parkHostCall = function(id, source){
                var run;
                try { run = (0, eval)(source); }
                catch (e) {
                  ParkBridge.hostDone(id, JSON.stringify(parkError(e)));
                  return;
                }
                Promise.resolve(run).then(function(value){
                  var json;
                  try { json = JSON.stringify(value === undefined ? null : value); }
                  catch (e) { json = JSON.stringify(parkError(e)); }
                  ParkBridge.hostDone(id, json);
                }, function(error){
                  ParkBridge.hostDone(id, JSON.stringify(parkError(error)));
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

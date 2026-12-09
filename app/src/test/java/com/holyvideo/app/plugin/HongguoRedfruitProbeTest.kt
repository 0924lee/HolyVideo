package com.holyvideo.app.plugin

import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import org.junit.Test

class HongguoRedfruitProbeTest {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    @Test
    fun probePlayback() {
        val pack = java.io.File("src/test/resources/plaza-samples/com.hghubx.hongguo-redfruit.json").readText()
        val document = PluginPackageParser.parse(pack)
        println("DOC id=${document.id} version=${document.version}")
        val host = PluginHost(
            PluginFacts(
                document.id,
                document.version,
                document.origins,
                document.mediaOrigins,
                document.publishOrigins,
            ),
            MemoryPluginStorage(),
            JdkWire(),
        )
        val runtime = QuickJsRuntime(host)
        try {
            val wrapped = document.code + """
;
(function(){
  var logs = [];
  var origFetch = hFetch;
  hFetch = function(e){
    var url = e && e.url;
    try {
      var n = origFetch(e);
      var thenable = n && typeof n.then === "function";
      logs.push("fetch " + url + " thenable=" + thenable);
      if (thenable) return n.then(function(r){ logs.push("fetch-ok " + url + " status=" + (r && r.status)); return r; }, function(err){ logs.push("fetch-err " + url + " " + (err && err.message || err)); throw err; });
      logs.push("fetch-sync " + url + " status=" + (n && n.status));
      return n;
    } catch (err) {
      logs.push("fetch-throw " + url + " " + (err && err.message || err));
      throw err;
    }
  };
  var origRank = fetchAppRank;
  fetchAppRank = async function(){
    try { return await origRank.apply(this, arguments); }
    catch (err) { logs.push("rank-err " + (err && err.message || err) + " stack=" + (err && err.stack || "")); throw err; }
  };
  module.exports.__logs = function(){ return {logs: logs}; };
  module.exports.__rand = function(){
    var r = host.crypto.randomBytes(8);
    var decoded = randomBytes(8);
    var hex = randomHex(8);
    var big = "";
    try { big = String(BigInt("0x"+hex)); } catch(e){ big = "ERR "+(e&&e.message||e); }
    return {keys:Object.keys(r||{}), raw:r, decodedLen: decoded && decoded.length, hex: hex, big: big};
  };
  var orig = module.exports.home;
  module.exports.home = async function(e){
    try { return await orig(e); }
    catch (err) {
      return { probeError: String(err && err.message || err), stack: String(err && err.stack || "") };
    }
  };
  module.exports.__rawPlay = async function(e){
    try {
      var r = await __O.play(e||{});
      function brief(s){
        if (!s || typeof s !== "object") return s;
        return {url: s.url ? String(s.url) : "", key: s.key ? String(s.key).slice(0,80) : "", keyLen: s.key ? String(s.key).length : 0, name: s.name||"", codec: s.codec||"", height: s.height||0, keys: Object.keys(s)};
      }
      return {
        type: typeof r,
        topKeys: r && typeof r === "object" ? Object.keys(r) : [],
        allEncrypted: !!(r && r.__allEncrypted),
        streams: r && Array.isArray(r.streams) ? r.streams.map(brief) : null,
        url: r && r.url ? String(r.url).slice(0,120) : "",
        video_url: r && r.video_url ? String(r.video_url).slice(0,120) : ""
      };
    } catch (err) {
      return { probeError: String(err && err.message || err) };
    }
  };
  var op = module.exports.playback;
  module.exports.playback = async function(e){
    try { return await op(e); }
    catch (err) {
      return { probeError: String(err && err.message || err), stack: String(err && err.stack || "") };
    }
  };
})();
"""
            runtime.install(wrapped, 20_000)
            println("INSTALL ok")
            val timer = QuickJsRuntime(host)
            try {
                timer.install("""module.exports={t:async function(){try{await new Promise(function(r){setTimeout(r,10)});return {ok:true}}catch(e){return {err:String(e&&e.message||e), stack:String(e&&e.stack||"")}}}}""", 5_000)
                println("TIMER " + call(timer, "t", "{}"))
            } finally { timer.close() }
            val home = call(runtime, "home", """{"page":1,"size":3}""")
            println("HOME ${home.take(1500)}")
            println("LOGS " + call(runtime, "__logs", "{}").take(4000))
            println("RAND " + call(runtime, "__rand", "{}"))
            val id = firstId(home)
            println("ID=$id")
            if (id == null) return
            val detail = call(runtime, "detail", """{"id":"$id"}""")
            println("DETAIL ${detail.take(1800)}")
            val play1 = call(runtime, "playback", """{"id":"$id","ep":1}""")
            println("PLAY1 ${play1.take(3000)}")
            val play2 = call(runtime, "playback", """{"id":"$id","ep":2}""")
            println("PLAY2 ${play2.take(800)}")
            val raw1 = call(runtime, "__rawPlay", """{"id":"7711686075948747800","episodeId":"7711686075948747800"}""")
            println("RAW1 ${raw1}")
        } finally {
            runtime.close()
        }
    }

    private fun call(runtime: QuickJsRuntime, method: String, args: String): String {
        return try {
            when (val result = runtime.call(method, args, 60_000)) {
                is PluginCall.Missing -> "MISSING $method"
                is PluginCall.Value -> result.json
            }
        } catch (error: Exception) {
            "ERROR $method: ${error.javaClass.simpleName}: ${error.message}"
        }
    }

    private fun firstId(raw: String): String? {
        val root = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return null
        val items = (root["items"] as? JsonArray) ?: ((root["data"] as? JsonObject)?.get("items") as? JsonArray) ?: return null
        val first = items.firstOrNull() as? JsonObject ?: return null
        return (first["id"] as? JsonPrimitive)?.contentOrNull
    }

    private class JdkWire : PluginWire {
        private val client = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(Duration.ofSeconds(15))
            .build()

        override fun exchange(request: PluginHttpRequest): PluginHttpResponse {
            val builder = HttpRequest.newBuilder(URI(request.url))
                .timeout(Duration.ofMillis(request.timeoutMs.coerceAtLeast(1000).toLong()))
            request.headers.forEach { (k, v) ->
                if (!k.equals("Host", true) && !k.equals("Content-Length", true)) {
                    runCatching { builder.header(k, v) }
                }
            }
            val method = request.method.uppercase()
            val publisher = if (request.body.isEmpty()) HttpRequest.BodyPublishers.noBody()
            else HttpRequest.BodyPublishers.ofByteArray(request.body)
            builder.method(method, publisher)
            val response = client.send(builder.build(), HttpResponse.BodyHandlers.ofByteArray())
            val headers = linkedMapOf<String, String>()
            response.headers().map().forEach { (k, values) ->
                headers[k] = values.joinToString("\n")
            }
            val status = response.statusCode()
            return PluginHttpResponse(
                ok = status in 200..299,
                status = status,
                url = response.uri().toString(),
                headers = headers,
                body = response.body(),
            )
        }
    }
}

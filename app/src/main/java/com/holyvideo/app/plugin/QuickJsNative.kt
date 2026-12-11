package com.holyvideo.app.plugin

import java.io.File
import java.util.concurrent.ConcurrentHashMap

sealed class PluginCall {
    data class Value(val json: String) : PluginCall()
    data object Missing : PluginCall()
}

interface PluginRuntime : AutoCloseable {
    fun install(code: String, timeoutMs: Int)
    fun call(method: String, argsJson: String, timeoutMs: Int): PluginCall
}

object QuickJsNative {
    private val hosts = ConcurrentHashMap<Long, PluginHost>()
    @Volatile private var loaded = false

    fun ensureLoaded(): Boolean {
        if (loaded) return true
        synchronized(this) {
            if (loaded) return true
            val configured = System.getProperty("hv.qjs.path").orEmpty()
            val path = configured.ifBlank { locateTestLibrary()?.absolutePath.orEmpty() }
            try {
                if (path.isNotBlank()) System.load(path) else System.loadLibrary("hv_qjs")
                loaded = true
            } catch (_: UnsatisfiedLinkError) {
                loaded = false
            }
        }
        return loaded
    }

    fun open(host: PluginHost): Long {
        if (!ensureLoaded()) throw PluginInputException("这台设备还不能运行插件脚本。")
        val token = nativeCreate()
        if (token == 0L) throw PluginInputException("插件运行时没有启动。")
        hosts[token] = host
        return token
    }

    fun close(token: Long) {
        hosts.remove(token)
        if (token != 0L && loaded) nativeDestroy(token)
    }

    fun install(token: Long, code: String, timeoutMs: Int) {
        read(nativeInstall(token, code, timeoutMs))
    }

    fun call(token: Long, method: String, argsJson: String, timeoutMs: Int): PluginCall {
        val body = read(nativeCall(token, method, argsJson, timeoutMs))
        return if (body.contains("\"__hv\":\"missing\"") || body.contains("\"__hv\": \"missing\"")) {
            PluginCall.Missing
        } else {
            PluginCall.Value(body)
        }
    }

    @JvmStatic
    fun dispatch(token: Long, op: String, payload: String): String {
        val host = hosts[token] ?: return """{"ok":false,"message":"运行时已经关闭。"}"""
        return host.dispatch(op, payload)
    }

    private fun read(raw: String): String {
        if (raw.startsWith("0\n")) return raw.substring(2)
        val message = raw.substringAfter('\n', raw).trim().ifBlank { "脚本运行失败。" }
        throw PluginInputException(explain(message))
    }

        internal fun explain(message: String): String {
        val clean = message.replace(Regex("\\s+"), " ").trim()
        if (clean.contains("out of memory", ignoreCase = true)) return "脚本超出内存上限。"
        if (clean.contains("超时")) return "脚本运行超时。"
        if (clean.startsWith("脚本")) return clean.take(180)
        val body = clean
            .removePrefix("Error:")
            .removePrefix("TypeError:")
            .removePrefix("ReferenceError:")
            .removePrefix("InternalError:")
            .removePrefix("SyntaxError:")
            .trim()
        PluginSiteSignals.parse(body)?.let { signal ->
            return (signal.kind.name.let {
                when (signal.kind) {
                    PluginSiteSignalKind.CookieRequired -> PluginSiteSignals.COOKIE_PREFIX + " " + signal.reason
                    PluginSiteSignalKind.SiteVerify -> PluginSiteSignals.VERIFY_PREFIX + " " + signal.reason
                }
            }).trim().take(180)
        }
        val located = when {
            body.contains("is not a function") -> "脚本调用了宿主没有提供的方法。"
            body.contains("is not defined") -> "脚本用到了没有准备好的内容。"
            body.contains("Cannot read") || (body.contains("undefined") && body.contains("property")) -> "脚本读取的字段还不存在。"
            body.isBlank() -> "脚本运行失败。"
            else -> "脚本：" + body.replace(Regex("[A-Za-z0-9+/=_-]{24,}"), "…")
        }
        return located.take(180)
    }

    private fun locateTestLibrary(): File? {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(6) {
            val current = dir ?: return@repeat
            val found = File(current, "app/src/test/resources/natives/linux-x86_64/libhv_qjs.so")
            if (found.isFile) return found
            dir = current.parentFile
        }
        return null
    }

    @JvmStatic
    private external fun nativeCreate(): Long

    @JvmStatic
    private external fun nativeDestroy(token: Long)

    @JvmStatic
    private external fun nativeInstall(token: Long, code: String, timeoutMs: Int): String

    @JvmStatic
    private external fun nativeCall(token: Long, method: String, argsJson: String, timeoutMs: Int): String
}


private val REDFRUIT_CENC_COMPAT = """
;(function(){
  if (typeof __O === "undefined" || !__O || typeof __O.play !== "function") return;
  if (!module.exports || typeof module.exports.playback !== "function") return;
  var origPlayback = module.exports.playback;
  function episodeList(detail){
    if (!detail) return [];
    if (detail.lines && detail.lines[0] && detail.lines[0].episodes) return detail.lines[0].episodes;
    return detail.episodes || [];
  }
  function heightOf(stream){
    var h = Number(stream && stream.height);
    if (isFinite(h) && h > 0) return h;
    var m = /(\d{2,4})p/i.exec(String(stream && stream.name || ""));
    return m ? parseInt(m[1], 10) : 0;
  }
  function isH264(stream){
    var c = String(stream && (stream.codec || stream.encoding || "")).toLowerCase();
    return c === "h264" || c === "avc1" || c === "avc" || c === "avc3" || !!(stream && stream.h264);
  }
  function choose(streams){
    var list = [];
    for (var i = 0; i < streams.length; i++) if (streams[i] && streams[i].url) list.push(streams[i]);
    if (!list.length) return null;
    var h264 = [];
    for (var j = 0; j < list.length; j++) if (isH264(list[j])) h264.push(list[j]);
    var pool = h264.length ? h264 : list;
    var best = pool[0];
    for (var k = 1; k < pool.length; k++) {
      if (heightOf(pool[k]) > heightOf(best)) best = pool[k];
    }
    return best;
  }
  function hasUrl(result){
    if (!result || typeof result !== "object") return false;
    if (result.video_url || result.url) return true;
    var streams = result.streams;
    return !!(streams && (streams.main || streams.hevc));
  }
  module.exports.playback = async function(e){
    e = e || {};
    var firstError = null;
    try {
      var ok = await origPlayback(e);
      if (hasUrl(ok)) return ok;
    } catch (err) {
      firstError = err;
      var msg = String(err && err.message || err);
      if (msg.indexOf("cenc") < 0 && msg.indexOf("加密") < 0) throw err;
    }
    var n = Number(e.ep || 1);
    if (!isFinite(n) || n < 1) n = 1;
    var real = typeof __realId === "function" ? __realId(e.id) : e.id;
    var detail = await __O.detail({id: real});
    var episodes = episodeList(detail);
    var ep = episodes[n - 1];
    if (!ep) throw firstError || new Error("找不到第 " + n + " 集");
    var episodeId = ep.__ep_id || ep.id;
    var raw = await __O.play({id: real, episodeId: episodeId});
    var streams = raw && Array.isArray(raw.streams) ? raw.streams : [];
    var chosen = choose(streams);
    if (!chosen && raw && typeof raw === "object" && raw.url) chosen = raw;
    if (!chosen || !chosen.url) throw firstError || new Error("未能解析播放地址");
    var out = {
      id: e.id,
      ep: n,
      title: ep.name || ep.title || ("第" + n + "集"),
      duration: ep.duration || 0,
      video_url: chosen.url,
      video_url_hevc: chosen.url,
      streams: { main: chosen.url, hevc: chosen.url }
    };
    if (chosen.key) {
      out.decrypt = { kind: "mp4-cenc", key: String(chosen.key), encoding: "hex" };
    }
    return out;
  };
})();
""".trimIndent()

class QuickJsRuntime(host: PluginHost) : PluginRuntime {
    private val token = QuickJsNative.open(host)

    override fun install(code: String, timeoutMs: Int) = QuickJsNative.install(token, code + "\n" + REDFRUIT_CENC_COMPAT, timeoutMs)

    override fun call(method: String, argsJson: String, timeoutMs: Int): PluginCall {
        return QuickJsNative.call(token, method, argsJson, timeoutMs)
    }

    override fun close() = QuickJsNative.close(token)
}

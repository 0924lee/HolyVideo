package com.holyvideo.app.challenge

import com.holyvideo.app.cms.CmsUrls
import com.holyvideo.app.plugin.PluginHttpRequest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull

/**
 * The script a same-stack page runs for one plugin request. The page itself never loads
 * anything from the site; the browser attaches its own cookies and user agent, so neither
 * is copied, set or read here.
 */
internal object SessionFetchScript {
    const val BRIDGE = "HVSessionFetch"

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** Browser-owned headers. A plugin cannot override how the verified browser identifies itself. */
    private val DROPPED = setOf(
        "cookie",
        "cookie2",
        "host",
        "content-length",
        "transfer-encoding",
        "connection",
        "keep-alive",
        "upgrade",
        "te",
        "trailer",
        "expect",
        "proxy-authorization",
        "proxy-authenticate",
        "user-agent",
        "origin",
        "referer",
        "accept-encoding",
        "accept-charset",
        "date",
        "dnt",
        "via",
    )

    fun headers(source: Map<String, String>): Map<String, String> {
        val kept = linkedMapOf<String, String>()
        source.forEach { (name, value) ->
            val key = name.trim()
            val lower = key.lowercase()
            if (key.isEmpty() || lower in DROPPED || lower.startsWith("sec-") || lower.startsWith("proxy-")) return@forEach
            kept[key] = value
        }
        return kept
    }

    /** A same-origin Referer becomes the fetch referrer; any other one is dropped. */
    fun referrer(source: Map<String, String>, origin: String): String? {
        val value = source.entries.firstOrNull { it.key.trim().equals("referer", ignoreCase = true) }?.value?.trim()
        if (value.isNullOrEmpty()) return null
        return value.takeIf { CmsUrls.origin(it) == origin }
    }

    fun start(id: String, request: PluginHttpRequest, origin: String, limit: Int): String {
        val method = request.method.uppercase()
        val headers = buildJsonObject {
            headers(request.headers).forEach { (key, value) -> put(key, JsonPrimitive(value)) }
        }
        val body = if (method == "GET" || method == "HEAD" || request.body.isEmpty()) {
            "null"
        } else {
            quote(request.body.toString(Charsets.UTF_8))
        }
        val referrer = referrer(request.headers, origin)?.let(::quote) ?: "null"
        return buildString {
            append("(function(){")
            append("var b=window.").append(BRIDGE).append(";var id=").append(quote(id)).append(";")
            append("if(!b)return;")
            append("var c=new AbortController();")
            append("(window.__hvAborts=window.__hvAborts||{})[id]=c;")
            append("var init={method:").append(quote(method))
            append(",headers:").append(headers.toString())
            append(",credentials:'include',redirect:'follow',cache:'no-store',signal:c.signal};")
            append("var r=").append(referrer).append(";if(r!==null)init.referrer=r;")
            append("var d=").append(body).append(";if(d!==null)init.body=d;")
            append("fetch(").append(quote(request.url)).append(",init).then(function(res){")
            append("var h={};res.headers.forEach(function(v,k){h[k]=v;});")
            append("return res.text().then(function(t){")
            append("if(t.length>").append(limit).append("){b.fail(id,'large');return;}")
            append("b.deliver(id,res.status,res.url||'',JSON.stringify(h),t);});")
            append("}).catch(function(e){b.fail(id,String((e&&e.name)||'error'));})")
            append(".then(function(){delete window.__hvAborts[id];});")
            append("})();")
        }
    }

    fun abort(id: String): String {
        val quoted = quote(id)
        return "(function(){var a=window.__hvAborts;var c=a&&a[$quoted];if(c){c.abort();delete a[$quoted];}})();"
    }

    fun headersOf(text: String): Map<String, String> {
        val parsed = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return emptyMap()
        val out = linkedMapOf<String, String>()
        parsed.forEach { (key, value) ->
            (value as? JsonPrimitive)?.contentOrNull?.let { out[key.lowercase()] = it }
        }
        return out
    }

    fun failure(reason: String): String = when (reason) {
        "large" -> "响应太大。"
        "AbortError" -> "请求已取消。"
        "TypeError" -> "网络连接失败。"
        else -> "网络请求失败。"
    }

    private fun quote(text: String): String = JsonPrimitive(text).toString()
}

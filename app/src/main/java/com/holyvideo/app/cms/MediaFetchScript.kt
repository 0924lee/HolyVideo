package com.holyvideo.app.cms

import com.holyvideo.app.challenge.SessionFetchScript
import java.io.ByteArrayOutputStream
import java.util.Base64
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/**
 * One media GET run by a blank page that only borrows the site origin.
 * The page never loads the site, so the site's own scripts do not run.
 * Credentials stay omitted: a host that answers Access-Control-Allow-Origin: * rejects a credentialed fetch.
 * Bytes return in small base64 chunks. One binder call cannot carry a whole segment.
 */
internal object MediaFetchScript {
    const val BRIDGE = "HVMediaFetch"
    const val BODY_LIMIT = 16 * 1024 * 1024
    private const val CHUNK = 12 * 1024

    fun referrer(headers: Map<String, String>, origin: String): String {
        val given = SessionFetchScript.referrer(headers, origin)?.trim().orEmpty()
        if (given.isEmpty() || CmsUrls.origin(given) != origin) return "$origin/"
        if (given.trimEnd('/') == origin) return "$origin/"
        return given
    }

    fun mediaHeaders(headers: Map<String, String>): Map<String, String> {
        return SessionFetchScript.headers(headers).filterKeys { it.lowercase() != "range" }
    }

    fun start(id: String, url: String, headers: Map<String, String>, origin: String): String {
        val kept = buildJsonObject {
            mediaHeaders(headers).forEach { (key, value) -> put(key, JsonPrimitive(value)) }
        }
        return buildString {
            append("(function(){")
            append("var b=window.").append(BRIDGE).append(";var id=").append(quote(id)).append(";")
            append("if(!b)return;")
            append("var c=new AbortController();")
            append("(window.__hvMediaAborts=window.__hvMediaAborts||{})[id]=c;")
            append("var init={method:'GET',headers:").append(kept.toString())
            append(",credentials:'omit',redirect:'follow',cache:'no-store',referrer:").append(quote(referrer(headers, origin)))
            append(",signal:c.signal};")
            append("fetch(").append(quote(url)).append(",init).then(function(res){")
            append("var h={};res.headers.forEach(function(v,k){h[k]=v;});")
            append("return res.arrayBuffer().then(function(buf){")
            append("try{")
            append("var view=new Uint8Array(buf);")
            append("if(view.length>").append(BODY_LIMIT).append("){b.fail(id,'large');return;}")
            append("b.begin(id,res.status,res.url||'',JSON.stringify(h),view.length);")
            append("var step=").append(CHUNK).append(";")
            append("for(var i=0;i<view.length;i+=step){")
            append("var end=Math.min(i+step,view.length);var bin='';")
            append("for(var p=i;p<end;p+=4096){")
            append("var q=Math.min(p+4096,end);var piece=new Array(q-p);")
            append("for(var j=p;j<q;j++)piece[j-p]=view[j];")
            append("bin+=String.fromCharCode.apply(null,piece);")
            append("}")
            append("b.chunk(id,btoa(bin));")
            append("}")
            append("b.end(id);")
            append("}catch(err){b.fail(id,'large');}")
            append("});")
            append("}).catch(function(e){b.fail(id,String((e&&e.name)||'error'));})")
            append(".then(function(){delete window.__hvMediaAborts[id];});")
            append("})();")
        }
    }

    fun abort(id: String): String {
        val quoted = quote(id)
        return "(function(){var a=window.__hvMediaAborts;var c=a&&a[$quoted];if(c){c.abort();delete a[$quoted];}})();"
    }

    private fun quote(text: String): String = JsonPrimitive(text).toString()
}

/** Reassembles the base64 chunks the page posts back. */
internal class MediaBodyAssembler {
    private var status = 0
    private var url = ""
    private var headers: Map<String, String> = emptyMap()
    private var expected = -1
    private val buffer = ByteArrayOutputStream()

    fun begin(status: Int, url: String, headers: Map<String, String>, length: Int) {
        if (expected >= 0) throw IllegalStateException("already started")
        if (length < 0 || length > MediaFetchScript.BODY_LIMIT) throw IllegalArgumentException("large")
        this.status = status
        this.url = url
        this.headers = headers
        this.expected = length
    }

    fun chunk(base64: String) {
        if (expected < 0) throw IllegalStateException("not started")
        if (base64.isEmpty()) return
        val bytes = try {
            Base64.getDecoder().decode(base64)
        } catch (error: IllegalArgumentException) {
            throw IllegalArgumentException("chunk")
        }
        if (buffer.size() + bytes.size > expected) throw IllegalArgumentException("chunk")
        buffer.write(bytes)
    }

    fun finish(): BrowserMediaBody {
        if (expected < 0 || buffer.size() != expected) throw IllegalStateException("short")
        expected = -2
        return BrowserMediaBody(status, url, headers, buffer.toByteArray())
    }
}

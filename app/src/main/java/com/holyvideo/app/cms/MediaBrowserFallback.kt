package com.holyvideo.app.cms

import java.util.concurrent.ConcurrentHashMap

/**
 * A plugin media host can reject this app's own TLS client and still answer a browser.
 * The decision is only about the status and the address. It does not name a site.
 */
internal interface BrowserMedia {
    fun prefers(url: String): Boolean
    fun remember(url: String)
    fun get(url: String, headers: Map<String, String>, timeoutMs: Long): BrowserMediaBody
}

internal class BrowserMediaBody(
    val status: Int,
    val url: String,
    val headers: Map<String, String>,
    val bytes: ByteArray,
)

/** Hosts whose direct client was rejected and whose browser read then succeeded. */
internal class BrowserHostMemory {
    private val hosts = ConcurrentHashMap.newKeySet<String>()

    fun prefers(url: String): Boolean {
        val host = CmsUrls.host(url)
        return host.isNotEmpty() && host in hosts
    }

    fun remember(url: String) {
        val host = CmsUrls.host(url)
        if (host.isNotEmpty()) hosts.add(host)
    }
}

internal object MediaBrowserFallback {
    enum class Transport { Direct, Browser }

    /** Statuses a non-browser client is handed when the host only answers a browser stack. */
    fun rejected(status: Int): Boolean {
        return status == 401 || status == 403 || status == 429 || status == 503 || status == 525
    }

    fun eligible(url: String): Boolean {
        if (!url.startsWith("https://")) return false
        if (CmsHeaderPolicy.forbidden(url)) return false
        val host = CmsUrls.host(url)
        return host.isNotBlank() && !CmsUrls.blockedHost(host)
    }

    fun select(
        browser: BrowserMedia?,
        url: String,
        directStatus: Int?,
        transportFailed: Boolean = false,
    ): Transport {
        if (browser == null || !eligible(url)) return Transport.Direct
        if (browser.prefers(url)) return Transport.Browser
        if (transportFailed || (directStatus != null && rejected(directStatus))) return Transport.Browser
        return Transport.Direct
    }

    /**
     * The URL the player must keep. Relative playlist entries resolve against it,
     * so a redirect has to stay visible instead of being folded back to the first hop.
     */
    fun finalUrl(requested: String, reported: String): String {
        val candidate = reported.trim().ifBlank { requested.trim() }
        val origin = CmsUrls.origin(candidate)
        if (!origin.startsWith("http://") && !origin.startsWith("https://")) {
            throw CmsError.Rejected("媒体地址无法识别。")
        }
        if (!candidate.startsWith("https://")) throw CmsError.Rejected("媒体地址只接受 HTTPS。")
        if (CmsHeaderPolicy.forbidden(candidate)) throw CmsError.Rejected("媒体地址不能使用。")
        if (CmsUrls.blockedHost(CmsUrls.host(candidate))) throw CmsError.Rejected("媒体地址不能指向内网或本机。")
        return candidate
    }

    fun looksLikeHtml(bytes: ByteArray): Boolean {
        val count = minOf(bytes.size, 256)
        if (count == 0) return false
        val text = bytes.copyOfRange(0, count).toString(Charsets.ISO_8859_1).trimStart().lowercase()
        return text.startsWith("<!doctype") ||
            text.startsWith("<html") ||
            text.startsWith("<head") ||
            text.startsWith("<body")
    }

    /** A full 200 body is sliced locally. A 206 body is already the requested range. */
    fun slice(bytes: ByteArray, status: Int, position: Long, length: Long): ByteArray {
        var out = bytes
        if (status == 200 && position > 0L) {
            if (position > bytes.size.toLong() || position > Int.MAX_VALUE) {
                throw CmsError.Network("请求的位置超出文件。")
            }
            out = bytes.copyOfRange(position.toInt(), bytes.size)
        }
        if (length >= 0L && length < out.size.toLong()) out = out.copyOf(length.toInt())
        return out
    }

    fun responseHeaders(source: Map<String, String>, length: Int): Map<String, List<String>> {
        val out = linkedMapOf<String, List<String>>()
        var type: String? = null
        source.forEach { (name, value) ->
            val key = name.lowercase()
            if (key == "content-encoding" || key == "transfer-encoding" || key == "content-length") return@forEach
            if (key == "content-type") type = value
            out[name] = listOf(value)
        }
        if (type != null) out["Content-Type"] = listOf(type)
        out["Content-Length"] = listOf(length.toString())
        return out
    }
}

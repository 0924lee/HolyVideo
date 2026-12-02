package com.holyvideo.app.cms

data class SubscriptionHop(
    val code: Int,
    val location: String?,
    val contentType: String,
    val body: ByteArray,
)

fun interface SubscriptionWire {
    fun open(url: String): SubscriptionHop
}

/**
 * Downloads one subscription document from the URL the user typed.
 * Redirects are followed only while every hop stays on HTTPS.
 */
object SubscriptionFetcher {
    const val MAX_BYTES = 2 * 1024 * 1024
    const val MAX_HOPS = 5

    fun fetch(raw: String, wire: SubscriptionWire): String {
        var current = CmsUrls.normalizeListUrl(raw)
        repeat(MAX_HOPS) {
            val hop = try {
                wire.open(current)
            } catch (error: Exception) {
                throw CmsError.from(error)
            }
            if (hop.code in 300..399) {
                val location = hop.location?.trim().orEmpty()
                if (location.isBlank()) throw CmsError.Rejected("重定向没有目标地址。")
                val next = resolve(current, location)
                if (!next.startsWith("https://")) throw CmsError.Rejected("重定向到了非 HTTPS 地址。")
                current = CmsUrls.normalizeListUrl(next)
                return@repeat
            }
            if (hop.code !in 200..299) throw CmsError.Http(hop.code)
            if (hop.body.size > MAX_BYTES) throw CmsError.Rejected("清单太大。")
            val text = hop.body.toString(Charsets.UTF_8).removePrefix("\uFEFF")
            if (text.isBlank()) throw CmsError.NotJson("响应是空的。")
            if (looksLikeHtml(hop.contentType, text)) throw CmsError.Html()
            val revealed = CmsPayload.reveal(text)
            if (looksLikeHtml("", revealed)) throw CmsError.Html()
            if (!revealed.trimStart().startsWith("{")) throw CmsError.NotJson()
            if (revealed.length > MAX_BYTES) throw CmsError.Rejected("清单太大。")
            return revealed
        }
        throw CmsError.Rejected("重定向次数太多。")
    }

    fun looksLikeHtml(contentType: String, body: String): Boolean {
        val type = contentType.lowercase()
        if ("text/html" in type || "application/xhtml" in type) return true
        val start = body.trimStart().take(80).lowercase()
        return start.startsWith("<!doctype html") ||
            start.startsWith("<html") ||
            start.startsWith("<head") ||
            start.startsWith("<body")
    }

    fun resolve(current: String, location: String): String {
        val target = location.trim()
        if (target.contains("://") || target.startsWith("//")) {
            return if (target.startsWith("//")) "https:$target" else target
        }
        val base = URI_BASE(current)
        val scheme = base.scheme
        val host = base.host
        val port = if (base.port > 0 && base.port != 443) ":${base.port}" else ""
        val root = "$scheme://$host$port"
        if (target.startsWith("/")) return root + target
        val dir = base.path.substringBeforeLast('/', "")
        val prefix = if (dir.isBlank() || dir == "/") "" else dir
        return "$root$prefix/$target"
    }

    private fun URI_BASE(current: String) = java.net.URI(current)
}

class OkHttpSubscriptionWire(
    private val connector: CmsConnector = CmsConnector(),
) : SubscriptionWire {
    override fun open(url: String): SubscriptionHop {
        val hop = connector.execute(url, 10_000)
        return SubscriptionHop(
            code = hop.code,
            location = hop.location,
            contentType = hop.contentType,
            body = hop.body,
        )
    }
}

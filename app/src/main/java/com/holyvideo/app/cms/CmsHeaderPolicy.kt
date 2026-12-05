package com.holyvideo.app.cms

/**
 * Headers for CMS playback and sniffing.
 * A generic mobile user agent is used. x.com and twitter.com are never attached.
 */
object CmsHeaderPolicy {
    const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    fun requestHeaders(referer: String?): Map<String, String> {
        val headers = linkedMapOf("User-Agent" to USER_AGENT)
        val clean = referer?.trim().orEmpty()
        if (clean.isNotEmpty() && !forbidden(clean)) headers["Referer"] = clean
        return headers
    }

    fun sanitize(headers: Map<String, String>): Map<String, String> {
        val kept = linkedMapOf<String, String>()
        headers.forEach { (key, value) ->
            if (key.equals("User-Agent", ignoreCase = true)) return@forEach
            if (key.equals("Referer", ignoreCase = true) || key.equals("Origin", ignoreCase = true)) {
                if (forbidden(value)) return@forEach
            }
            if (value.contains("x.com", ignoreCase = true) || value.contains("twitter.com", ignoreCase = true)) return@forEach
            kept[key] = value
        }
        return kept
    }

    fun forbidden(value: String): Boolean {
        val host = CmsUrls.host(value).ifBlank { value.trim().lowercase() }
        if (host == "x.com" || host == "twitter.com") return true
        if (host.endsWith(".x.com") || host.endsWith(".twitter.com")) return true
        val lower = value.lowercase()
        return "://x.com" in lower || "://twitter.com" in lower || "://mobile.x.com" in lower
    }
}

enum class CmsRefererStep { None, ApiOrigin, PlayOrigin }

object CmsReferer {
    fun headers(
        step: CmsRefererStep,
        apiOrigin: String,
        playUrl: String,
        attachOrigin: Boolean = false,
    ): Map<String, String> {
        val referer = when (step) {
            CmsRefererStep.None -> null
            CmsRefererStep.ApiOrigin -> apiOrigin.takeIf { it.startsWith("http://") || it.startsWith("https://") }
            CmsRefererStep.PlayOrigin -> CmsUrls.origin(playUrl).ifBlank { null }
        }
        val headers = CmsHeaderPolicy.requestHeaders(referer)
        if (!attachOrigin || referer.isNullOrBlank()) return headers
        val origin = CmsUrls.origin(referer)
        if (origin.isBlank() || CmsHeaderPolicy.forbidden(origin)) return headers
        return LinkedHashMap(headers).apply { put("Origin", origin) }
    }

    fun next(step: CmsRefererStep, apiOrigin: String, playUrl: String): CmsRefererStep? {
        val playOrigin = CmsUrls.origin(playUrl)
        return when (step) {
            CmsRefererStep.None ->
                if (apiOrigin.isNotBlank()) CmsRefererStep.ApiOrigin
                else if (playOrigin.isNotBlank() && playOrigin != apiOrigin) CmsRefererStep.PlayOrigin
                else null
            CmsRefererStep.ApiOrigin ->
                if (playOrigin.isNotBlank() && !sameOrigin(playOrigin, apiOrigin)) CmsRefererStep.PlayOrigin else null
            CmsRefererStep.PlayOrigin -> null
        }
    }

    private fun sameOrigin(left: String, right: String): Boolean = left.trimEnd('/') == right.trimEnd('/')
}

/**
 * What the first media request of a playback should send.
 * CMS starts with no Referer and only offers the API origin after a failure.
 * A plugin starts on its own site, with that site as both Referer and Origin,
 * so a host that rejects a bare request never sees one.
 * A session origin counts only when it is already http(s); a plugin id does not.
 */
data class CmsPlaybackOpening(
    val step: CmsRefererStep,
    val origin: String,
    val attachOrigin: Boolean,
    val plugin: Boolean,
) {
    fun headers(playUrl: String): Map<String, String> = CmsReferer.headers(step, origin, playUrl, attachOrigin)

    companion object {
        fun plan(sessionOrigin: String, plugin: Boolean, siteOrigin: String): CmsPlaybackOpening {
            if (!plugin) return CmsPlaybackOpening(CmsRefererStep.None, sessionOrigin, attachOrigin = false, plugin = false)
            val site = webOrigin(sessionOrigin).ifBlank { webOrigin(siteOrigin) }
            // 站点解析不出来时只是没有 Referer 可带，通道仍是插件播放，
            // 不能退回 plugin = false，否则又会走回 rustls 并丢掉系统栈的 HTTP/2。
            if (site.isBlank()) return CmsPlaybackOpening(CmsRefererStep.None, "", attachOrigin = false, plugin = true)
            return CmsPlaybackOpening(CmsRefererStep.ApiOrigin, site, attachOrigin = true, plugin = true)
        }

        fun webOrigin(raw: String): String {
            val text = raw.trim()
            if (!text.startsWith("https://") && !text.startsWith("http://")) return ""
            val origin = CmsUrls.origin(text)
            return if (origin.startsWith("https://") || origin.startsWith("http://")) origin else ""
        }
    }
}

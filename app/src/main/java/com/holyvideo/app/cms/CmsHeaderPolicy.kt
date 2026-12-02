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
    fun headers(step: CmsRefererStep, apiOrigin: String, playUrl: String): Map<String, String> {
        val referer = when (step) {
            CmsRefererStep.None -> null
            CmsRefererStep.ApiOrigin -> apiOrigin.takeIf { it.startsWith("http://") || it.startsWith("https://") }
            CmsRefererStep.PlayOrigin -> CmsUrls.origin(playUrl).ifBlank { null }
        }
        return CmsHeaderPolicy.requestHeaders(referer)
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

package com.holyvideo.app.plugin

import com.holyvideo.app.cms.CmsUrls

/**
 * A site answered a plugin request with its own human check
 * (Cloudflare Managed Challenge / Turnstile). [pageUrl] is what the user opens to pass it.
 */
data class PluginChallenge(val origin: String, val pageUrl: String) {
    companion object {
        fun of(url: String, method: String): PluginChallenge? {
            val origin = CmsUrls.origin(url)
            if (!origin.startsWith("https://")) return null
            val page = if (method.equals("GET", ignoreCase = true)) url else "$origin/"
            return PluginChallenge(origin, page)
        }
    }
}

/**
 * Where a plugin request goes once the site asked for a human check.
 * The host only consults this after a challenge was seen, so sources that are never
 * challenged keep the plain wire and pay one status comparison per response.
 */
interface PluginChallengeGate {
    /** A wire on the stack that passed the check for this origin, or null to keep the default wire. */
    fun wireFor(url: String): PluginWire?

    /**
     * Shows the site's own check to the user and waits. True once the same stack loads
     * [challenge] again without a check. False when the user cancels or it times out.
     */
    suspend fun verify(challenge: PluginChallenge): Boolean

    object Off : PluginChallengeGate {
        override fun wireFor(url: String): PluginWire? = null
        override suspend fun verify(challenge: PluginChallenge): Boolean = false
    }
}

object PluginChallengeSniffer {
    private val STATUSES = setOf(403, 429, 503)
    private const val SCAN_BYTES = 32 * 1024
    private val MARKERS = listOf(
        "/cdn-cgi/challenge-platform/",
        "window._cf_chl_opt",
        "challenges.cloudflare.com/turnstile",
    )

    /** Cheap for normal traffic: only 403/429/503 are looked at, and the body only without `cf-mitigated`. */
    fun challenged(status: Int, headers: Map<String, String>, body: ByteArray): Boolean {
        if (status !in STATUSES) return false
        val mitigated = header(headers, "cf-mitigated")
        if (mitigated != null) return mitigated.trim().equals("challenge", ignoreCase = true)
        if (header(headers, "server")?.contains("cloudflare", ignoreCase = true) != true) return false
        val head = String(body, 0, minOf(body.size, SCAN_BYTES), Charsets.UTF_8)
        return MARKERS.any { head.contains(it) }
    }

    /** For a page load where only the status and headers are visible. */
    fun challengedHeaders(status: Int, headers: Map<String, String>): Boolean {
        if (status !in STATUSES) return false
        return header(headers, "cf-mitigated")?.trim()?.equals("challenge", ignoreCase = true) == true
    }

    private fun header(headers: Map<String, String>, name: String): String? {
        return headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value
    }
}

/** Thrown out of a script lane when the session could not start because of a check. */
internal class PluginChallengeBlocked(val challenge: PluginChallenge) : Exception("需要先完成人机验证。")

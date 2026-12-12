package com.holyvideo.app.cms

import java.net.URI
import java.util.concurrent.ConcurrentHashMap

/**
 * Stable media-cache keys for CMS plugin playback.
 *
 * Signed CDN URLs change on every resolve; keys prefer
 * catalog/vod/line/episode when known, otherwise the URL with volatile
 * query parameters stripped. Decrypted CENC windows keep the clear suffix.
 */
internal object CmsPlayCacheKey {
    const val CLEAR_SUFFIX = "\u0000cenc-clear"

    private val episodeByUrl = ConcurrentHashMap<String, String>()

    private val volatileQuery = setOf(
        "sign", "signature", "sig", "expires", "expire", "exp", "e",
        "token", "auth_key", "auth", "authorization",
        "t", "ts", "timestamp", "time", "nonce", "n",
        "ossaccesskeyid", "security-token", "ohash",
        "x-expires", "x-signature", "x-amz-signature", "x-amz-credential",
        "x-amz-date", "x-amz-security-token", "x-amz-algorithm",
        "x-amz-signedheaders", "x-amz-expires",
        "wsSecret", "wsTime", "txSecret", "txTime",
        "us", "uf", "key", "k", "vkey", "pkey",
    )

    fun rememberEpisode(
        url: String,
        catalogId: String,
        vodId: String,
        lineIndex: Int,
        episodeIndex: Int,
    ) {
        if (url.isBlank() || catalogId.isBlank() || vodId.isBlank()) return
        val base = stripClear(url)
        if (base.isBlank()) return
        val id = "$catalogId\u0000$vodId\u0000$lineIndex\u0000$episodeIndex"
        episodeByUrl[base] = id
        episodeByUrl[stripVolatileQuery(base)] = id
        while (episodeByUrl.size > 256) {
            val victim = episodeByUrl.keys.firstOrNull { it != base } ?: break
            episodeByUrl.remove(victim)
        }
    }

    fun forgetSource(catalogId: String) {
        if (catalogId.isBlank()) return
        val prefix = catalogId + "\u0000"
        episodeByUrl.entries.removeIf { it.value.startsWith(prefix) }
    }

    /** Disk / cross-resolve key for [url] (may include the CENC clear suffix). */
    fun stable(url: String): String {
        if (url.isBlank()) return url
        val clear = url.endsWith(CLEAR_SUFFIX) || url.contains(CLEAR_SUFFIX)
        val base = stripClear(url)
        val episode = episodeByUrl[base] ?: episodeByUrl[stripVolatileQuery(base)]
        val core = if (episode != null) {
            "ep:$episode"
        } else {
            stripVolatileQuery(base)
        }
        return if (clear) core + CLEAR_SUFFIX else core
    }

    fun shouldPersistToDisk(url: String, contentType: String, bytes: ByteArray): Boolean {
        if (url.isBlank() || bytes.isEmpty()) return false
        val lowerType = contentType.lowercase()
        val looksPlaylist = lowerType.contains("mpegurl") ||
            lowerType.contains("m3u8") ||
            CmsContentSniffer.isPlaylist(bytes)
        if (!looksPlaylist) return true
        val text = runCatching { bytes.toString(Charsets.UTF_8) }.getOrNull() ?: return false
        // Live / event playlists have no end marker — do not pin them on disk.
        return text.contains("#EXT-X-ENDLIST", ignoreCase = true)
    }

    fun stripClear(url: String): String {
        val idx = url.indexOf(CLEAR_SUFFIX)
        return if (idx >= 0) url.substring(0, idx) else url
    }

    fun stripVolatileQuery(url: String): String {
        if (url.isBlank() || !url.contains('?')) return url
        return try {
            val uri = URI(url)
            val rawQuery = uri.rawQuery ?: return url
            val kept = rawQuery.split('&').mapNotNull { part ->
                if (part.isEmpty()) return@mapNotNull null
                val name = part.substringBefore('=').lowercase()
                if (name in volatileQuery) null else part
            }
            val base = buildString {
                append(uri.scheme).append("://").append(uri.rawAuthority)
                append(uri.rawPath ?: "")
                if (kept.isNotEmpty()) {
                    append('?').append(kept.joinToString("&"))
                }
                if (!uri.rawFragment.isNullOrEmpty()) {
                    append('#').append(uri.rawFragment)
                }
            }
            base
        } catch (_: Exception) {
            url
        }
    }
}

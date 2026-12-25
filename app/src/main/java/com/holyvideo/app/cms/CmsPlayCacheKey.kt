package com.holyvideo.app.cms

import com.holyvideo.app.business.HostBusinessNative
import com.holyvideo.app.business.HostBusinessResult
import com.holyvideo.app.business.expectBooleanValue
import com.holyvideo.app.business.expectJsonObject
import com.holyvideo.app.business.expectStringValue
import com.holyvideo.app.business.invalidShape
import com.holyvideo.app.business.objBool
import com.holyvideo.app.business.objString
import com.holyvideo.app.business.strictMap
import java.net.URI
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import com.holyvideo.app.business.HostBusinessCaller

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
        "wssecret", "wstime", "txsecret", "txtime",
        "us", "uf", "key", "k", "vkey", "pkey",
    )

    private data class NormalizedUrl(val clear: Boolean, val base: String, val stripped: String)

    private fun normalizeNative(url: String, caller: HostBusinessCaller = HostBusinessNative): NormalizedUrl? {
        return when (val result = caller.call("cmsPlayCacheKey.normalizeUrl", buildJsonObject {
            put("url", url)
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("cmsPlayCacheKey.normalizeUrl") { data ->
                    val obj = expectJsonObject(data, "cmsPlayCacheKey.normalizeUrl")
                    val what = "cmsPlayCacheKey.normalizeUrl"
                    val clear = objBool(obj, "clear", what)
                    val base = objString(obj, "base", what)
                    val stripped = objString(obj, "stripped", what)
                    if (url.isNotBlank() && base.isBlank()) invalidShape("cmsPlayCacheKey.normalizeUrl.base 为空")
                    NormalizedUrl(clear, base, stripped)
                }
                mapped.getOrNull()
            }
            is HostBusinessResult.Failure -> null
            HostBusinessResult.Unavailable -> null
        }
    }

    fun rememberEpisode(
        url: String,
        catalogId: String,
        vodId: String,
        lineIndex: Int,
        episodeIndex: Int,
        caller: HostBusinessCaller = HostBusinessNative,
    ) {
        if (url.isBlank() || catalogId.isBlank() || vodId.isBlank()) return
        val normalized = normalizeNative(url, caller) ?: run {
            rememberEpisodeLegacy(url, catalogId, vodId, lineIndex, episodeIndex)
            return
        }
        if (normalized.base.isBlank()) return
        val id = "$catalogId\u0000$vodId\u0000$lineIndex\u0000$episodeIndex"
        val base = normalized.base
        episodeByUrl[base] = id
        episodeByUrl[normalized.stripped] = id
        while (episodeByUrl.size > 256) {
            val victim = episodeByUrl.keys.firstOrNull { it != base } ?: break
            episodeByUrl.remove(victim)
        }
    }

    internal fun rememberEpisodeLegacy(
        url: String,
        catalogId: String,
        vodId: String,
        lineIndex: Int,
        episodeIndex: Int,
    ) {
        if (url.isBlank() || catalogId.isBlank() || vodId.isBlank()) return
        val base = stripClearLegacy(url)
        if (base.isBlank()) return
        val id = "$catalogId\u0000$vodId\u0000$lineIndex\u0000$episodeIndex"
        episodeByUrl[base] = id
        episodeByUrl[stripVolatileQueryLegacy(base)] = id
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
    fun stable(url: String, caller: HostBusinessCaller = HostBusinessNative): String {
        if (url.isBlank()) return url
        val normalized = normalizeNative(url, caller) ?: return stableLegacy(url)
        val episode = episodeByUrl[normalized.base] ?: episodeByUrl[normalized.stripped]
        val core = if (episode != null) {
            "ep:$episode"
        } else {
            normalized.stripped
        }
        return if (normalized.clear) core + CLEAR_SUFFIX else core
    }

    internal fun stableLegacy(url: String): String {
        if (url.isBlank()) return url
        val clear = url.endsWith(CLEAR_SUFFIX) || url.contains(CLEAR_SUFFIX)
        val base = stripClearLegacy(url)
        val episode = episodeByUrl[base] ?: episodeByUrl[stripVolatileQueryLegacy(base)]
        val core = if (episode != null) {
            "ep:$episode"
        } else {
            stripVolatileQueryLegacy(base)
        }
        return if (clear) core + CLEAR_SUFFIX else core
    }

    fun shouldPersistToDisk(url: String, contentType: String, bytes: ByteArray, caller: HostBusinessCaller = HostBusinessNative): Boolean {
        if (caller === HostBusinessNative) {
            return shouldPersistToDiskLegacy(url, contentType, bytes)
        }
        when (val result = caller.call("cmsPlayCacheKey.shouldPersist", buildJsonObject {
            put("url", url)
            put("contentType", contentType)
            put("bytesBase64", Base64.getEncoder().encodeToString(bytes))
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("cmsPlayCacheKey.shouldPersist") {
                    expectBooleanValue(it, "cmsPlayCacheKey.shouldPersist")
                }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return shouldPersistToDiskLegacy(url, contentType, bytes)
    }

    internal fun shouldPersistToDiskLegacy(url: String, contentType: String, bytes: ByteArray): Boolean {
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

    fun stripClear(url: String, caller: HostBusinessCaller = HostBusinessNative): String {
        when (val result = caller.call("cmsPlayCacheKey.stripClear", buildJsonObject { put("url", url) })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("cmsPlayCacheKey.stripClear") {
                    expectStringValue(it, "cmsPlayCacheKey.stripClear")
                }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return stripClearLegacy(url)
    }

    internal fun stripClearLegacy(url: String): String {
        val idx = url.indexOf(CLEAR_SUFFIX)
        return if (idx >= 0) url.substring(0, idx) else url
    }

    fun stripVolatileQuery(url: String, caller: HostBusinessCaller = HostBusinessNative): String {
        when (val result = caller.call("cmsPlayCacheKey.stripVolatileQuery", buildJsonObject {
            put("url", url)
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("cmsPlayCacheKey.stripVolatileQuery") {
                    expectStringValue(it, "cmsPlayCacheKey.stripVolatileQuery")
                }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return stripVolatileQueryLegacy(url)
    }

    internal fun stripVolatileQueryLegacy(url: String): String {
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

package com.holyvideo.app.cms

import com.holyvideo.app.business.HostBusinessNative
import com.holyvideo.app.business.HostBusinessResult
import com.holyvideo.app.business.expectJsonObject
import com.holyvideo.app.business.expectStringValue
import com.holyvideo.app.business.invalidShape
import com.holyvideo.app.business.objStringList
import com.holyvideo.app.business.requiredField
import com.holyvideo.app.business.strictMap
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import com.holyvideo.app.business.HostBusinessCaller

/**
 * HLS playlist / key / init / segment warm and a small sliding lookahead.
 * Behavioural target raised for plugin playback pre-read (1.7.212):
 * INITIAL_SEGMENTS=6 and LOOKAHEAD_SEGMENTS=6, written independently.
 */
internal object CmsHlsPreheat {
    const val INITIAL_SEGMENTS = 6
    const val LOOKAHEAD_SEGMENTS = 6
    const val MAX_PLAYLIST_BYTES = 2 * 1024 * 1024

    const val TYPE_PLAYLIST = "application/vnd.apple.mpegurl"
    const val TYPE_KEY = "application/octet-stream"
    const val TYPE_SEGMENT = "video/mp2t"
    const val TYPE_INIT = "video/mp4"

    data class Targets(
        val variantUrl: String?,
        val assetUrls: List<String>,
        val segmentUrls: List<String> = emptyList(),
        val renditionUrls: List<String> = emptyList(),
    )

    private data class Tracked(
        val segments: List<String>,
        val headers: Map<String, String>,
        val browser: BrowserMedia?,
        val connector: CmsConnector,
    )

    private val tracked = ConcurrentHashMap<String, Tracked>()
    private val segmentIndex = ConcurrentHashMap<String, Pair<String, Int>>()
    private val counter = AtomicInteger()
    private val pool = Executors.newFixedThreadPool(2) { r ->
        Thread(r, "cms-hls-lookahead-" + counter.incrementAndGet()).apply { isDaemon = true }
    }

    fun warm(
        playlistUrl: String,
        headers: Map<String, String>,
        browser: BrowserMedia?,
        connector: CmsConnector,
        initialSegments: Int = INITIAL_SEGMENTS,
        cancelIf: () -> Boolean = { false },
    ) {
        if (playlistUrl.isBlank()) return
        if (cancelIf()) return
        if (!(playlistUrl.startsWith("http://") || playlistUrl.startsWith("https://"))) return
        val byUrl = CmsContentSniffer.classify(playlistUrl)
        if (byUrl == CmsMediaKind.Progressive) return
        val textFetch = fetchWhole(playlistUrl, headers, browser, connector, cancelIf) ?: return
        val textBytes = textFetch.bytes
        if (MediaBrowserFallback.looksLikeHtml(textBytes)) return
        if (!CmsContentSniffer.isPlaylist(textBytes) && byUrl != CmsMediaKind.Hls) return
        putAsset(playlistUrl, textBytes, TYPE_PLAYLIST, textFetch.totalLength)
        val text = textBytes.toString(Charsets.UTF_8)
        var targets = extractTargets(text, playlistUrl, initialSegments)
        val renditions = targets.renditionUrls
        var mediaUrl = playlistUrl
        var mediaText = text
        val variant = targets.variantUrl
        if (variant != null) {
            if (cancelIf()) return
            val childFetch = fetchWhole(variant, headers, browser, connector, cancelIf) ?: return
            val childBytes = childFetch.bytes
            if (!CmsContentSniffer.isPlaylist(childBytes)) return
            putAsset(variant, childBytes, TYPE_PLAYLIST, childFetch.totalLength)
            mediaUrl = variant
            mediaText = childBytes.toString(Charsets.UTF_8)
            targets = extractTargets(mediaText, variant, initialSegments)
        }
        rememberPlaylist(mediaUrl, mediaText, headers, browser, connector)
        warmAssets(targets.assetUrls, headers, browser, connector, cancelIf)
        for (rendition in renditions) {
            if (rendition == variant || rendition == playlistUrl) continue
            if (cancelIf()) return
            val childFetch = fetchWhole(rendition, headers, browser, connector, cancelIf) ?: continue
            val childBytes = childFetch.bytes
            if (!CmsContentSniffer.isPlaylist(childBytes)) continue
            putAsset(rendition, childBytes, TYPE_PLAYLIST, childFetch.totalLength)
            val childText = childBytes.toString(Charsets.UTF_8)
            rememberPlaylist(rendition, childText, headers, browser, connector)
            val childTargets = extractTargets(childText, rendition, initialSegments)
            warmAssets(childTargets.assetUrls, headers, browser, connector, cancelIf)
        }
    }

    private fun warmAssets(
        assets: List<String>,
        headers: Map<String, String>,
        browser: BrowserMedia?,
        connector: CmsConnector,
        cancelIf: () -> Boolean = { false },
    ) {
        for (asset in assets) {
            if (cancelIf()) return
            if (CmsRangeCache.prefix(asset, 0L, 1) != null) continue
            val fetched = fetchWhole(asset, headers, browser, connector, cancelIf) ?: continue
            val body = fetched.bytes
            if (body.isEmpty()) continue
            putAsset(asset, body, guessType(asset, body), fetched.totalLength)
        }
    }

    /** Called from the media DataSource when any URL is opened — non-blocking lookahead. */
    fun onAssetAccess(
        url: String,
        headers: Map<String, String>,
        browser: BrowserMedia?,
        connector: CmsConnector,
    ) {
        val hit = segmentIndex[url] ?: return
        val (playlistUrl, index) = hit
        val track = tracked[playlistUrl] ?: return
        val hdrs = if (headers.isNotEmpty()) headers else track.headers
        val br = browser ?: track.browser
        val conn = connector
        for (delta in 1..LOOKAHEAD_SEGMENTS) {
            val next = track.segments.getOrNull(index + delta) ?: break
            if (CmsRangeCache.prefix(next, 0L, 1) != null) continue
            pool.execute {
                runCatching {
                    val fetched = fetchWhole(next, hdrs, br, conn) ?: return@runCatching
                    val body = fetched.bytes
                    if (body.isNotEmpty()) putAsset(next, body, guessType(next, body), fetched.totalLength)
                }
            }
        }
    }

    fun rememberPlaylist(
        playlistUrl: String,
        playlistText: String,
        headers: Map<String, String>,
        browser: BrowserMedia?,
        connector: CmsConnector,
    ) {
        val all = extractTargets(playlistText, playlistUrl, initialSegments = Int.MAX_VALUE / 4)
        if (all.segmentUrls.isEmpty()) return
        tracked[playlistUrl] = Tracked(all.segmentUrls, headers, browser, connector)
        segmentIndex.keys.filter { segmentIndex[it]?.first == playlistUrl }.forEach { segmentIndex.remove(it) }
        all.segmentUrls.forEachIndexed { i, seg -> segmentIndex[seg] = playlistUrl to i }
        while (tracked.size > 8) {
            val victim = tracked.keys.firstOrNull { it != playlistUrl } ?: break
            tracked.remove(victim)
            segmentIndex.entries.removeIf { it.value.first == victim }
        }
    }

    fun extractTargets(playlistText: String, playlistUrl: String, initialSegments: Int = INITIAL_SEGMENTS, caller: HostBusinessCaller = HostBusinessNative): Targets {
        when (val result = caller.call("cmsHls.extractTargets", buildJsonObject {
            put("playlistText", playlistText)
            put("playlistUrl", playlistUrl)
            put("initialSegments", initialSegments)
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("cmsHls.extractTargets") { data ->
                    val obj = expectJsonObject(data, "cmsHls.extractTargets")
                    val what = "cmsHls.extractTargets"
                    val variantEl = requiredField(obj, "variantUrl", what)
                    val variant = if (variantEl is JsonNull) {
                        null
                    } else {
                        expectStringValue(variantEl, "$what.variantUrl")
                    }
                    Targets(
                        variantUrl = variant,
                        assetUrls = objStringList(obj, "assetUrls", what),
                        segmentUrls = objStringList(obj, "segmentUrls", what),
                        renditionUrls = objStringList(obj, "renditionUrls", what),
                    )
                }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return extractTargetsLegacy(playlistText, playlistUrl, initialSegments)
    }

    internal fun extractTargetsLegacy(playlistText: String, playlistUrl: String, initialSegments: Int = INITIAL_SEGMENTS): Targets {
        val lines = playlistText.replace("\uFEFF", "").split('\n', '\r')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (lines.isEmpty() || !lines[0].startsWith("#EXTM3U")) return Targets(null, emptyList())

        var pendingStream = false
        val variants = ArrayList<String>()
        val renditions = ArrayList<String>()
        for (line in lines) {
            if (line.startsWith("#EXT-X-MEDIA:", ignoreCase = true)) {
                quotedUri(line)?.let { uri ->
                    resolve(playlistUrl, uri)?.let { abs ->
                        if (abs !in renditions) renditions.add(abs)
                    }
                }
                continue
            }
            if (line.startsWith("#EXT-X-STREAM-INF:", ignoreCase = true)) {
                pendingStream = true
                continue
            }
            if (pendingStream && !line.startsWith("#")) {
                resolve(playlistUrl, line)?.let { variants.add(it) }
                pendingStream = false
            }
        }
        if (variants.isNotEmpty()) {
            return Targets(
                variantUrl = variants.first(),
                assetUrls = emptyList(),
                renditionUrls = renditions,
            )
        }

        val assets = ArrayList<String>()
        val segments = ArrayList<String>()
        var gotKey = false
        var gotMap = false
        var segmentCount = 0
        for (line in lines) {
            if (line.startsWith("#EXT-X-KEY:", ignoreCase = true)) {
                if (!gotKey && !line.contains("METHOD=NONE", ignoreCase = true)) {
                    quotedUri(line)?.let { uri -> resolve(playlistUrl, uri)?.let { assets.add(it) } }
                    gotKey = true
                }
                continue
            }
            if (line.startsWith("#EXT-X-MAP:", ignoreCase = true)) {
                if (!gotMap) {
                    quotedUri(line)?.let { uri -> resolve(playlistUrl, uri)?.let { assets.add(it) } }
                    gotMap = true
                }
                continue
            }
            if (!line.startsWith("#")) {
                val abs = resolve(playlistUrl, line) ?: continue
                segments.add(abs)
                if (segmentCount < initialSegments) {
                    if (abs !in assets) assets.add(abs)
                    segmentCount += 1
                }
            }
        }
        return Targets(variantUrl = null, assetUrls = assets, segmentUrls = segments)
    }

    private fun putAsset(url: String, body: ByteArray, contentType: String, totalLength: Long? = null) {
        // A ranged fetch may stop at 2 MiB. Do not record that window as the whole asset,
        // or ExoPlayer treats the prefix as EOF and drops the rest (including audio).
        // Unknown totals stay unknown. A ranged window under 2 MiB is not proof of EOF.
        val total = when {
            totalLength != null && totalLength >= body.size.toLong() -> totalLength
            totalLength != null && totalLength < body.size.toLong() -> body.size.toLong()
            else -> null
        }
        CmsRangeCache.put(url, 0L, body, total, contentType)
    }

    fun guessType(url: String, body: ByteArray, caller: HostBusinessCaller = HostBusinessNative): String {
        when (val result = caller.call("cmsHls.guessType", buildJsonObject {
            put("url", url)
            put("isPlaylist", CmsContentSniffer.isPlaylist(body))
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("cmsHls.guessType") { data ->
                    val value = expectStringValue(data, "cmsHls.guessType")
                    if (value != TYPE_PLAYLIST && value != TYPE_KEY && value != TYPE_SEGMENT && value != TYPE_INIT) {
                        invalidShape("cmsHls.guessType=$value")
                    }
                    value
                }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return guessTypeLegacy(url, body)
    }

    internal fun guessTypeLegacy(url: String, body: ByteArray): String {
        if (CmsContentSniffer.isPlaylist(body)) return TYPE_PLAYLIST
        val lower = url.lowercase()
        return when {
            lower.contains(".m3u8") -> TYPE_PLAYLIST
            lower.contains(".mp4") || lower.contains(".m4s") || lower.contains("init") -> TYPE_INIT
            lower.contains(".ts") -> TYPE_SEGMENT
            lower.contains(".key") -> TYPE_KEY
            else -> TYPE_SEGMENT
        }
    }

    private fun quotedUri(line: String): String? {
        val marker = "URI=\""
        val start = line.indexOf(marker, ignoreCase = true)
        if (start < 0) return null
        val from = start + marker.length
        val end = line.indexOf('"', from)
        if (end <= from) return null
        return line.substring(from, end).trim().ifEmpty { null }
    }

    private fun resolve(base: String, ref: String): String? {
        val trimmed = ref.trim()
        if (trimmed.isEmpty()) return null
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            if (CmsUrls.blockedHost(CmsUrls.host(trimmed))) return null
            return trimmed
        }
        return try {
            val joined = URI(base).resolve(trimmed).toString()
            if (!joined.startsWith("http://") && !joined.startsWith("https://")) return null
            if (CmsUrls.blockedHost(CmsUrls.host(joined))) return null
            joined
        } catch (_: Exception) {
            null
        }
    }

    private fun fetchWhole(
        url: String,
        headers: Map<String, String>,
        browser: BrowserMedia?,
        connector: CmsConnector,
        cancelIf: () -> Boolean = { false },
    ): CmsCencFetched? {
        if (cancelIf()) return null
        return runCatching {
            val fetched = CmsCencHttp.fetchRange(
                url,
                headers,
                browser,
                connector,
                0L,
                (MAX_PLAYLIST_BYTES - 1).toLong(),
                cancelIf,
            )
            if (fetched.bytes.isEmpty()) null else fetched
        }.getOrNull()
    }
}


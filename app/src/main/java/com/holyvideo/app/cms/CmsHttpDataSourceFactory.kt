package com.holyvideo.app.cms

import com.holyvideo.app.plugin.PluginInlinePlaylists

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import java.net.URI

@OptIn(UnstableApi::class)
class CmsHttpDataSourceFactory internal constructor(
    private val headers: Map<String, String>,
    private val browser: BrowserMedia?,
) : DataSource.Factory {
    constructor(headers: Map<String, String>) : this(headers, null)

    override fun createDataSource(): DataSource = CmsRustlsDataSource(headers, browser = browser)
}

fun interface CmsHeadReader {
    fun read(url: String, headers: Map<String, String>): ByteArray
}

class RustlsHeadReader(
    private val connector: CmsConnector = CmsConnector(),
) : CmsHeadReader {
    override fun read(url: String, headers: Map<String, String>): ByteArray {
        var current = url
        repeat(SubscriptionFetcher.MAX_HOPS) {
            val requestHeaders = linkedMapOf(
                "User-Agent" to CmsHeaderPolicy.USER_AGENT,
                "Range" to "bytes=0-511",
            )
            requestHeaders.putAll(CmsHeaderPolicy.sanitize(headers))
            val proxy = CmsProxy.forMedia(current, startUrl = url)
            val opened = connector.withRoute(current, proxy) { addresses ->
                CmsRustls.open(
                    CmsCall(current, requestHeaders, addresses, 8_000, 8_000, proxy, 512),
                )
            }
            val body = try {
                CmsRustls.readAll(opened.handle, 512)
            } finally {
                CmsRustls.close(opened.handle)
            }
            if (opened.code in 300..399) {
                val location = opened.header("location")
                if (location.isBlank()) throw CmsError.Rejected("重定向没有目标地址。")
                current = nextHop(current, location)
                return@repeat
            }
            if (opened.code !in 200..299 && opened.code != 206) throw CmsError.Http(opened.code)
            return body
        }
        throw CmsError.Rejected("重定向次数太多。")
    }
}

@OptIn(UnstableApi::class)
internal class CmsRustlsDataSource(
    private val headers: Map<String, String>,
    private val connector: CmsConnector = CmsConnector(),
    private val browser: BrowserMedia? = null,
) : BaseDataSource(true) {
    private var opened = false
    private var handle = 0L
    private var memory: ByteArray? = null
    private var memoryOffset = 0
    private var currentUri: Uri? = null
    private var remaining = C.LENGTH_UNSET.toLong()
    /** Absolute file offset of the next byte [read] should return. */
    private var streamPosition = 0L
    private var warmUrl: String? = null
    private var openDataSpec: DataSpec? = null
    private val response = linkedMapOf<String, List<String>>()

    override fun open(dataSpec: DataSpec): Long {
        transferInitializing(dataSpec)
        memory = null
        memoryOffset = 0
        warmUrl = null
        openDataSpec = dataSpec
        streamPosition = dataSpec.position.coerceAtLeast(0L)
        var current = dataSpec.uri.toString()
        val inline = PluginInlinePlaylists.get(current)
        if (inline == null && PluginInlinePlaylists.isInlineUrl(current)) {
            // A relative URI left in a base-less inline playlist resolves onto the
            // synthetic inline origin; there is nothing on the network to fetch.
            throw CmsError.NoPlayable(PluginInlinePlaylists.MISSING_MESSAGE)
        }
        if (inline != null) {
            memory = inline.body
            memoryOffset = 0
            handle = 0L
            currentUri = Uri.parse(current)
            warmUrl = current
            response.clear()
            response["Content-Type"] = listOf(inline.contentType)
            response["Content-Length"] = listOf(inline.body.size.toString())
            remaining = inline.body.size.toLong() - dataSpec.position.coerceAtLeast(0L)
            if (remaining < 0L) remaining = 0L
            if (dataSpec.position > 0L && dataSpec.position < inline.body.size) {
                memory = inline.body.copyOfRange(dataSpec.position.toInt(), inline.body.size)
                remaining = memory!!.size.toLong()
            }
            transferStarted(dataSpec)
            opened = true
            return remaining
        }
        // Sliding HLS lookahead when this URL is a known media segment.
        CmsHlsPreheat.onAssetAccess(current, headers, browser, connector)
        // Neighbor warm / range cache may already hold the opening window.
        val warmed = CmsMediaHeadCache.takePrefix(current, dataSpec.position, dataSpec.length)
        if (warmed != null) {
            memory = warmed.bytes
            memoryOffset = 0
            handle = 0L
            currentUri = Uri.parse(current)
            warmUrl = current
            response.clear()
            response["Content-Type"] = listOf(warmed.contentType)
            response["Accept-Ranges"] = listOf("bytes")
            val total = warmed.totalLength
            // ExoPlayer ProgressiveMediaPeriod uses open()'s return value as the stream
            // length — never treat the warm window as the whole file.
            val span = CmsCencOpenPlan.warmOpenSpan(
                dataSpec.position,
                dataSpec.length,
                total,
                unset = C.LENGTH_UNSET.toLong(),
            )
            remaining = span
            val warmBytes = memory
            if (warmBytes != null && CmsContentSniffer.isPlaylist(warmBytes)) {
                CmsHlsPreheat.rememberPlaylist(
                    current,
                    warmBytes.toString(Charsets.UTF_8),
                    headers,
                    browser,
                    connector,
                )
            }
            if (span != C.LENGTH_UNSET.toLong()) {
                response["Content-Length"] = listOf(span.toString())
            }
            if (total != null && total > 0L && (dataSpec.position > 0L || span != total - dataSpec.position || warmed.bytes.size.toLong() < total)) {
                val reportedEnd = if (span != C.LENGTH_UNSET.toLong()) {
                    dataSpec.position + span - 1
                } else {
                    dataSpec.position + warmed.bytes.size - 1
                }
                response["Content-Range"] = listOf(
                    "bytes " + dataSpec.position + "-" + reportedEnd + "/" + total,
                )
            }
            transferStarted(dataSpec)
            opened = true
            return remaining
        }
        return openNetwork(current, dataSpec)
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (remaining == 0L) return C.RESULT_END_OF_INPUT
        val ask = if (remaining == C.LENGTH_UNSET.toLong()) {
            length
        } else {
            length.toLong().coerceAtMost(remaining).toInt().coerceAtLeast(0)
        }
        if (ask == 0) return C.RESULT_END_OF_INPUT
        val cached = memory
        if (cached != null) {
            if (memoryOffset < cached.size) {
                val count = ask.coerceAtMost(cached.size - memoryOffset)
                if (count <= 0) return C.RESULT_END_OF_INPUT
                cached.copyInto(buffer, offset, memoryOffset, memoryOffset + count)
                memoryOffset += count
                streamPosition += count.toLong()
                if (remaining != C.LENGTH_UNSET.toLong()) remaining -= count.toLong()
                bytesTransferred(count)
                return count
            }
            // Warm (or browser) window exhausted — keep reading from the network when
            // open() promised more bytes than the cached prefix.
            memory = null
            memoryOffset = 0
            val morePromised = remaining == C.LENGTH_UNSET.toLong() || remaining > 0L
            val url = warmUrl
            val spec = openDataSpec
            if (morePromised && url != null && spec != null && handle == 0L) {
                val continueSpec = spec.buildUpon()
                    .setUri(Uri.parse(url))
                    .setPosition(streamPosition)
                    .setLength(
                        if (remaining == C.LENGTH_UNSET.toLong()) C.LENGTH_UNSET.toLong() else remaining,
                    )
                    .build()
                // Do not call transferInitializing again; continue the same open.
                openNetworkContinue(url, continueSpec)
            } else if (handle == 0L) {
                return C.RESULT_END_OF_INPUT
            }
        }
        if (handle == 0L) return C.RESULT_END_OF_INPUT
        val size = CmsRustls.read(handle, buffer, offset, ask)
        if (size < 0) return C.RESULT_END_OF_INPUT
        streamPosition += size.toLong()
        if (remaining != C.LENGTH_UNSET.toLong()) remaining -= size.toLong()
        bytesTransferred(size)
        return size
    }

    override fun getUri(): Uri? = currentUri

    override fun getResponseHeaders(): Map<String, List<String>> = response

    override fun close() {
        memory = null
        memoryOffset = 0
        warmUrl = null
        openDataSpec = null
        streamPosition = 0L
        if (handle != 0L) {
            CmsRustls.close(handle)
            handle = 0L
        }
        if (opened) {
            opened = false
            transferEnded()
        }
        currentUri = null
    }

    /**
     * Reads [current] with the browser stack and keeps [getUri] on the final address.
     * The host is remembered only after a real media body comes back.
     */
    private fun openBrowser(current: String, dataSpec: DataSpec): Long {
        val live = browser ?: throw CmsError.Network("没有浏览器通道。")
        val fetched = live.get(current, headers, READ_TIMEOUT_MS)
        if (fetched.status !in 200..299 && fetched.status != 206) throw CmsError.Http(fetched.status)
        if (MediaBrowserFallback.looksLikeHtml(fetched.bytes)) {
            throw CmsError.Html("站点返回了网页，不是播放列表。")
        }
        val servedUrl = MediaBrowserFallback.finalUrl(current, fetched.url)
        live.remember(current)
        val bytes = MediaBrowserFallback.slice(fetched.bytes, fetched.status, dataSpec.position, dataSpec.length)
        memory = bytes
        memoryOffset = 0
        handle = 0L
        warmUrl = null // browser path already holds the full slice for this open
        if (CmsContentSniffer.isPlaylist(bytes)) {
            CmsHlsPreheat.rememberPlaylist(
                servedUrl,
                bytes.toString(Charsets.UTF_8),
                headers,
                browser,
                connector,
            )
            CmsRangeCache.put(
                servedUrl,
                dataSpec.position,
                bytes,
                bytes.size.toLong(),
                CmsHlsPreheat.TYPE_PLAYLIST,
            )
        }
        currentUri = Uri.parse(servedUrl)
        response.clear()
        response.putAll(MediaBrowserFallback.responseHeaders(fetched.headers, bytes.size))
        remaining = bytes.size.toLong()
        streamPosition = dataSpec.position
        transferStarted(dataSpec)
        opened = true
        return remaining
    }

    private fun openNetwork(current: String, dataSpec: DataSpec): Long {
        val length = openNetworkInternal(current, dataSpec, announce = true)
        opened = true
        return length
    }

    /** Resume after a warm prefix without re-firing transferStarted. */
    private fun openNetworkContinue(current: String, dataSpec: DataSpec) {
        openNetworkInternal(current, dataSpec, announce = false)
    }

    private fun openNetworkInternal(currentUrl: String, dataSpec: DataSpec, announce: Boolean): Long {
        // Live player owns this URL — detail/onPlay warm must not start a competing Range.
        CmsPlayPreheat.playerTaking(currentUrl)
        var current = currentUrl
        var live: CmsRustls.Opened? = null
        for (hop in 0 until SubscriptionFetcher.MAX_HOPS) {
            if (MediaBrowserFallback.select(browser, current, null) == MediaBrowserFallback.Transport.Browser) {
                if (!announce) throw CmsError.Network("预热续读无法切换浏览器通道。")
                return openBrowser(current, dataSpec)
            }
            val pluginUa = headers.entries.firstOrNull { it.key.equals("User-Agent", true) }?.value?.takeIf { it.isNotBlank() }
            val requestHeaders = linkedMapOf("User-Agent" to (pluginUa ?: CmsHeaderPolicy.USER_AGENT))
            requestHeaders.putAll(CmsHeaderPolicy.sanitize(headers))
            if (pluginUa != null) requestHeaders["User-Agent"] = pluginUa
            rangeHeader(dataSpec)?.let { requestHeaders["Range"] = it }
            val proxy = CmsProxy.forMedia(current, startUrl = currentUrl)
            val openedCall = try {
                connector.withRoute(current, proxy) { addresses ->
                    CmsRustls.open(
                        CmsCall(current, requestHeaders, addresses, CONNECT_TIMEOUT_MS, READ_TIMEOUT_MS, proxy, 1),
                    )
                }
            } catch (error: Exception) {
                if (error is CmsError.Rejected) throw error
                if (MediaBrowserFallback.select(browser, current, null, transportFailed = true) ==
                    MediaBrowserFallback.Transport.Browser
                ) {
                    if (!announce) throw CmsError.Network("预热续读无法切换浏览器通道。")
                    return openBrowser(current, dataSpec)
                }
                throw error
            }
            if (openedCall.code in 300..399) {
                CmsRustls.close(openedCall.handle)
                val location = openedCall.header("location")
                if (location.isBlank()) throw CmsError.Rejected("重定向没有目标地址。")
                current = nextHop(current, location)
                continue
            }
            live = openedCall
            break
        }
        val ready = live ?: throw CmsError.Rejected("重定向次数太多。")
        if (ready.code !in 200..299 && ready.code != 206) {
            CmsRustls.close(ready.handle)
            if (MediaBrowserFallback.select(browser, current, ready.code) == MediaBrowserFallback.Transport.Browser) {
                return openBrowser(current, dataSpec)
            }
            throw CmsError.Http(ready.code)
        }
        handle = ready.handle
        currentUri = Uri.parse(current)
        if (announce) {
            // Buffer small HLS playlists so we can register segments for N+1/N+2 lookahead.
            // Segment downloads stay async in CmsHlsPreheat's pool — not on this path.
            val buffered = maybeBufferPlaylist(current, dataSpec, ready)
            if (buffered != null) {
                return buffered
            }
            response.clear()
            ready.headers.forEach { (name, value) -> response[name] = listOf(value) }
            remaining = bytesRemaining(ready, dataSpec)
            if (ready.code == 200 && dataSpec.position > 0L) {
                discard(dataSpec.position)
                val length = ready.header("content-length").toLongOrNull()
                if (length != null) remaining = (length - dataSpec.position).coerceAtLeast(0L)
            }
            streamPosition = dataSpec.position
            transferStarted(dataSpec)
            opened = true
        } else {
            // Continuation after warm: keep the span [remaining] already promised to ExoPlayer.
            // Skip merging headers so Content-Length stays the full open span.
            if (ready.code == 200 && dataSpec.position > 0L) {
                discard(dataSpec.position)
            }
        }
        return remaining
    }

    /**
     * When [ready] looks like an HLS playlist, read it fully into memory, register
     * segments for lookahead, and serve from [memory]. Returns the open length, or
     * null to fall through to normal streaming.
     */
    private fun maybeBufferPlaylist(current: String, dataSpec: DataSpec, ready: CmsRustls.Opened): Long? {
        if (dataSpec.position > 0L) return null
        val contentType = ready.header("content-type")
        val looks = CmsContentSniffer.classify(current) == CmsMediaKind.Hls ||
            contentType.contains("mpegurl", ignoreCase = true) ||
            contentType.contains("m3u8", ignoreCase = true) ||
            current.lowercase().contains(".m3u8")
        if (!looks) return null
        val budget = CmsHlsPreheat.MAX_PLAYLIST_BYTES
        val body = try {
            CmsRustls.readAll(ready.handle, budget)
        } finally {
            CmsRustls.close(ready.handle)
            handle = 0L
        }
        if (body.isEmpty()) {
            memory = body
            memoryOffset = 0
            warmUrl = null
            remaining = 0L
            streamPosition = 0L
            transferStarted(dataSpec)
            opened = true
            return 0L
        }
        val playlist = CmsContentSniffer.isPlaylist(body)
        val headerTotal = contentRangeTotal(ready.header("content-range"))
            ?: ready.header("content-length").toLongOrNull()
        val knownTotal = when {
            headerTotal != null && headerTotal >= body.size.toLong() -> headerTotal
            playlist && body.size < CmsHlsPreheat.MAX_PLAYLIST_BYTES -> body.size.toLong()
            else -> null
        }
        if (playlist) {
            CmsHlsPreheat.rememberPlaylist(
                current,
                body.toString(Charsets.UTF_8),
                headers,
                browser,
                connector,
            )
            CmsRangeCache.put(current, 0L, body, knownTotal, CmsHlsPreheat.TYPE_PLAYLIST)
        } else {
            CmsRangeCache.put(current, 0L, body, knownTotal)
        }
        memory = body
        memoryOffset = 0
        // The connection is closed. If this buffer is only a window, continue with Range.
        warmUrl = if (!playlist && (knownTotal == null || knownTotal > body.size.toLong())) current else null
        response.clear()
        ready.headers.forEach { (name, value) -> response[name] = listOf(value) }
        if (playlist) {
            response["Content-Type"] = listOf(CmsHlsPreheat.TYPE_PLAYLIST)
        }
        val span = if (playlist && knownTotal != null) {
            knownTotal
        } else {
            CmsCencOpenPlan.warmOpenSpan(
                0L,
                dataSpec.length,
                knownTotal,
                unset = C.LENGTH_UNSET.toLong(),
            )
        }
        remaining = span
        if (span != C.LENGTH_UNSET.toLong()) {
            response["Content-Length"] = listOf(span.toString())
        } else {
            response.remove("Content-Length")
            response.remove("content-length")
        }
        streamPosition = 0L
        transferStarted(dataSpec)
        opened = true
        return remaining
    }

    private fun discard(bytes: Long) {
        var left = bytes
        val buffer = ByteArray(8192)
        while (left > 0L) {
            val ask = left.coerceAtMost(buffer.size.toLong()).toInt()
            val size = CmsRustls.read(handle, buffer, 0, ask)
            if (size < 0) throw CmsError.Network("连接被关闭。")
            left -= size
        }
    }

    companion object {
        const val CONNECT_TIMEOUT_MS = 10_000L
        const val READ_TIMEOUT_MS = 20_000L

        private fun rangeHeader(dataSpec: DataSpec): String? {
            if (dataSpec.position <= 0L && dataSpec.length <= 0L) return null
            val end = if (dataSpec.length > 0L) dataSpec.position + dataSpec.length - 1 else null
            return if (end == null) "bytes=${dataSpec.position}-" else "bytes=${dataSpec.position}-$end"
        }

        private fun bytesRemaining(opened: CmsRustls.Opened, dataSpec: DataSpec): Long {
            val length = opened.header("content-length").toLongOrNull()
            if (length != null) {
                return if (opened.code == 200 && dataSpec.position > 0L) {
                    (length - dataSpec.position).coerceAtLeast(0L)
                } else {
                    length
                }
            }
            val total = contentRangeTotal(opened.header("content-range")) ?: return C.LENGTH_UNSET.toLong()
            return (total - dataSpec.position).coerceAtLeast(0L)
        }

        private fun contentRangeTotal(header: String): Long? {
            val slash = header.substringAfter('/', "")
            return slash.toLongOrNull()
        }
    }
}

private fun nextHop(current: String, location: String): String {
    val next = SubscriptionFetcher.resolve(current, location)
    if (!next.startsWith("https://") && !next.startsWith("http://")) {
        throw CmsError.Rejected("重定向到了无法识别的地址。")
    }
    if (CmsUrls.blockedHost(CmsUrls.host(next))) throw CmsError.Rejected("重定向到了内网或本机地址。")
    return next
}

@OptIn(UnstableApi::class)
fun cmsMediaItem(url: String, decrypt: CmsPlayDecrypt? = null): MediaItem {
    // mp4-cenc is handled by CmsCencDataSourceFactory (local in-place decrypt), not Media3 DRM.
    return MediaItem.Builder().setUri(Uri.parse(url)).build()
}

package com.holyvideo.app.cms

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
            val proxy = runCatching { CmsProxy.choose(URI(current)) }.getOrDefault(CmsProxyChoice("none"))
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
    private val response = linkedMapOf<String, List<String>>()

    override fun open(dataSpec: DataSpec): Long {
        transferInitializing(dataSpec)
        memory = null
        memoryOffset = 0
        var current = dataSpec.uri.toString()
        // Neighbor warm may already hold the opening window for clear progressive media.
        val warmed = CmsMediaHeadCache.takePrefix(current, dataSpec.position, dataSpec.length)
        if (warmed != null) {
            memory = warmed.bytes
            memoryOffset = 0
            handle = 0L
            currentUri = Uri.parse(current)
            response.clear()
            response["Content-Type"] = listOf(warmed.contentType)
            response["Accept-Ranges"] = listOf("bytes")
            response["Content-Length"] = listOf(warmed.bytes.size.toString())
            val total = warmed.totalLength
            if (total != null && total > 0L && (dataSpec.position > 0L || warmed.bytes.size.toLong() < total)) {
                val end = dataSpec.position + warmed.bytes.size - 1
                response["Content-Range"] = listOf("bytes " + dataSpec.position + "-" + end + "/" + total)
            }
            remaining = warmed.bytes.size.toLong()
            transferStarted(dataSpec)
            opened = true
            return remaining
        }
        var live: CmsRustls.Opened? = null
        for (hop in 0 until SubscriptionFetcher.MAX_HOPS) {
            if (MediaBrowserFallback.select(browser, current, null) == MediaBrowserFallback.Transport.Browser) {
                return openBrowser(current, dataSpec)
            }
            val pluginUa = headers.entries.firstOrNull { it.key.equals("User-Agent", true) }?.value?.takeIf { it.isNotBlank() }
            val requestHeaders = linkedMapOf("User-Agent" to (pluginUa ?: CmsHeaderPolicy.USER_AGENT))
            requestHeaders.putAll(CmsHeaderPolicy.sanitize(headers))
            if (pluginUa != null) requestHeaders["User-Agent"] = pluginUa
            rangeHeader(dataSpec)?.let { requestHeaders["Range"] = it }
            val proxy = runCatching { CmsProxy.choose(URI(current)) }.getOrDefault(CmsProxyChoice("none"))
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
        response.clear()
        ready.headers.forEach { (name, value) -> response[name] = listOf(value) }
        remaining = bytesRemaining(ready, dataSpec)
        if (ready.code == 200 && dataSpec.position > 0L) {
            discard(dataSpec.position)
            val length = ready.header("content-length").toLongOrNull()
            if (length != null) remaining = (length - dataSpec.position).coerceAtLeast(0L)
        }
        transferStarted(dataSpec)
        opened = true
        return remaining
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
        val size = if (cached != null) {
            if (memoryOffset >= cached.size) return C.RESULT_END_OF_INPUT
            val count = ask.coerceAtMost(cached.size - memoryOffset)
            if (count <= 0) return C.RESULT_END_OF_INPUT
            cached.copyInto(buffer, offset, memoryOffset, memoryOffset + count)
            memoryOffset += count
            count
        } else {
            CmsRustls.read(handle, buffer, offset, ask)
        }
        if (size < 0) return C.RESULT_END_OF_INPUT
        if (remaining != C.LENGTH_UNSET.toLong()) remaining -= size
        bytesTransferred(size)
        return size
    }

    override fun getUri(): Uri? = currentUri

    override fun getResponseHeaders(): Map<String, List<String>> = response

    override fun close() {
        memory = null
        memoryOffset = 0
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
        currentUri = Uri.parse(servedUrl)
        response.clear()
        response.putAll(MediaBrowserFallback.responseHeaders(fetched.headers, bytes.size))
        remaining = bytes.size.toLong()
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

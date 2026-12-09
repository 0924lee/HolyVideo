package com.holyvideo.app.cms

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import java.net.URI
import java.util.concurrent.ConcurrentHashMap

/**
 * Fetches an encrypted progressive MP4 over HTTP, decrypts CENC windows in place,
 * and hands clear bytes to ExoPlayer. Same role as HGhubX's local /seg proxy for
 * `mp4-cenc`, written independently for Media3.
 *
 * [open] reports the full remaining span ExoPlayer may read. [OPEN_CHUNK] only
 * caps how many clear bytes sit in RAM at once; [read] refills from the session
 * when the window is exhausted so a warm/head window is never treated as EOF.
 */
@OptIn(UnstableApi::class)
class CmsCencDataSourceFactory internal constructor(
    private val headers: Map<String, String>,
    private val browser: BrowserMedia?,
    private val decrypt: CmsPlayDecrypt,
) : DataSource.Factory {
    override fun createDataSource(): DataSource = CmsCencDataSource(headers, browser, decrypt)
}

@OptIn(UnstableApi::class)
internal class CmsCencDataSource(
    private val headers: Map<String, String>,
    private val browser: BrowserMedia?,
    private val decrypt: CmsPlayDecrypt,
    private val connector: CmsConnector = CmsConnector(),
) : BaseDataSource(true) {
    private var opened = false
    private var memory: ByteArray? = null
    private var memoryOffset = 0
    private var currentUri: Uri? = null
    private var remaining = C.LENGTH_UNSET.toLong()
    private var readPosition = 0L
    private var endExclusive = 0L
    private var session: CmsCencSessions.Session? = null
    private val response = linkedMapOf<String, List<String>>()

    override fun open(dataSpec: DataSpec): Long {
        transferInitializing(dataSpec)
        memory = null
        memoryOffset = 0
        val url = dataSpec.uri.toString()
        CmsPlayPreheat.playerTaking(url)
        val keySet = CmsMp4Cenc.KeySet(decrypt.key, decrypt.kid)
        val live = CmsCencSessions.ensure(url, headers, browser, connector, keySet)
        session = live
        readPosition = dataSpec.position.coerceAtLeast(0L)
        val span = CmsCencOpenPlan.openSpanLength(readPosition, dataSpec.length, live.totalLength)
        endExclusive = readPosition + span
        remaining = span
        fillMemory()
        currentUri = Uri.parse(url)
        response.clear()
        response["Content-Type"] = listOf("video/mp4")
        response["Accept-Ranges"] = listOf("bytes")
        response["Content-Length"] = listOf(span.toString())
        if (live.totalLength > 0L && (readPosition > 0L || span < live.totalLength)) {
            val end = (endExclusive - 1).coerceAtLeast(readPosition)
            response["Content-Range"] = listOf("bytes $readPosition-$end/${live.totalLength}")
        }
        transferStarted(dataSpec)
        opened = true
        return remaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (remaining == 0L) return C.RESULT_END_OF_INPUT
        if (memory == null || memoryOffset >= (memory?.size ?: 0)) {
            if (readPosition >= endExclusive) return C.RESULT_END_OF_INPUT
            fillMemory()
            val fresh = memory
            if (fresh == null || fresh.isEmpty()) return C.RESULT_END_OF_INPUT
        }
        val cached = memory ?: return C.RESULT_END_OF_INPUT
        val count = length
            .coerceAtMost(cached.size - memoryOffset)
            .coerceAtMost(remaining.toInt().coerceAtLeast(0))
        if (count <= 0) return C.RESULT_END_OF_INPUT
        System.arraycopy(cached, memoryOffset, buffer, offset, count)
        memoryOffset += count
        readPosition += count.toLong()
        remaining -= count.toLong()
        bytesTransferred(count)
        return count
    }

    override fun getUri(): Uri? = currentUri
    override fun getResponseHeaders(): Map<String, List<String>> = response

    override fun close() {
        memory = null
        memoryOffset = 0
        session = null
        readPosition = 0L
        endExclusive = 0L
        if (opened) {
            opened = false
            transferEnded()
        }
        currentUri = null
    }

    /** Load the next OPEN_CHUNK (or whatever is left of this open span) into [memory]. */
    private fun fillMemory() {
        val live = session ?: run {
            memory = null
            return
        }
        if (readPosition >= endExclusive) {
            memory = null
            memoryOffset = 0
            return
        }
        // First window matches HGhubX's 512 KiB open-ended range so ExoPlayer can
        // parse the start without waiting for a 2 MiB decrypt. Later windows stay 2 MiB.
        val chunkBytes = if (readPosition == 0L) CmsCencSessions.INITIAL_OPEN_CHUNK else CmsCencSessions.OPEN_CHUNK
        val chunkEnd = minOf(readPosition + chunkBytes - 1L, endExclusive - 1L)
        memory = live.readClear(readPosition, chunkEnd)
        memoryOffset = 0
    }
}

internal object CmsCencSessions {
    private const val PROBE = 512 * 1024
    private val WHOLE_FILE_LIMIT = CmsCencOpenPlan.WHOLE_FILE_LIMIT
    /** In-memory clear window size; [CmsCencDataSource.read] refills until openSpanLength is done. */
    const val OPEN_CHUNK = 2L * 1024L * 1024L
    /** First clear window handed to ExoPlayer. HGhubX initial open-ended range is 512 KiB. */
    const val INITIAL_OPEN_CHUNK = 512L * 1024L
    private val cache = ConcurrentHashMap<String, Session>()

    fun ensure(
        url: String,
        headers: Map<String, String>,
        browser: BrowserMedia?,
        connector: CmsConnector,
        keySet: CmsMp4Cenc.KeySet,
    ): Session {
        cache[url]?.let { return it }
        val built = Session.open(url, headers, browser, connector, keySet)
        cache[url] = built
        while (cache.size > 8) {
            val victim = cache.keys.firstOrNull { it != url } ?: break
            cache.remove(victim)
        }
        return built
    }

    fun cached(url: String): Session? = cache[url]

    fun clear() = cache.clear()

    /**
     * Resolve the CENC index (and optionally decrypt the opening window) so a later
     * swipe can open without waiting on probe + moov parse. Safe to call off the
     * playback thread; failures are ignored by the caller.
     */
    fun warm(
        url: String,
        headers: Map<String, String>,
        browser: BrowserMedia?,
        connector: CmsConnector,
        keySet: CmsMp4Cenc.KeySet,
        headBytes: Long = CmsCencOpenPlan.WARM_HEAD_BYTES,
        cancelIf: () -> Boolean = { false },
    ): Session {
        val session = ensure(url, headers, browser, connector, keySet)
        if (cancelIf()) return session
        if (headBytes > 0L && session.totalLength > 0L) {
            val end = minOf(headBytes, session.totalLength) - 1L
            if (end >= 0L) {
                // Touch the opening window so the first ExoPlayer open is a cache hit
                // for index work and, for wholeClear sessions, already-decrypted bytes.
                runCatching { session.readClear(0L, end) }
            }
        }
        return session
    }

    class Session(
        val url: String,
        val totalLength: Long,
        private val index: CmsMp4Cenc.Index?,
        private val wholeClear: ByteArray?,
        private val headers: Map<String, String>,
        private val browser: BrowserMedia?,
        private val connector: CmsConnector,
    ) {
        val hasIndex: Boolean get() = index != null || wholeClear != null
        /** Decrypted head kept after [warm] so the first ExoPlayer open avoids a second fetch. */
        @Volatile private var headClear: ByteArray? = null
        @Volatile private var headEndExclusive: Long = 0L

        fun readClear(start: Long, endInclusive: Long): ByteArray {
            val safeEnd = minOf(endInclusive, totalLength - 1)
            if (safeEnd < start) return ByteArray(0)
            wholeClear?.let { clear ->
                val s = start.toInt().coerceAtLeast(0)
                val e = (safeEnd + 1).toInt().coerceAtMost(clear.size)
                return clear.copyOfRange(s, e)
            }
            val ranged = CmsRangeCache.get(CmsRangeCache.clearKey(url), start, safeEnd)
            if (ranged != null) return ranged
            val cached = headClear
            if (cached != null && start >= 0L && safeEnd < headEndExclusive) {
                val s = start.toInt()
                val e = (safeEnd + 1).toInt()
                return cached.copyOfRange(s, e)
            }
            val live = index ?: error("缺少解密索引")
            val (fetchStart, fetchEnd) = if (live.hasCbc()) {
                val exp = live.expandCbcWindow(start, safeEnd)
                exp[0] to minOf(exp[1], totalLength - 1)
            } else {
                start to safeEnd
            }
            // Range cache may hand back the stored array itself. Decrypt a copy so a
            // later cache hit is not decrypted a second time (CTR twice restores ciphertext).
            val raw = CmsCencHttp.fetchRange(url, headers, browser, connector, fetchStart, fetchEnd).bytes.copyOf()
            live.decryptWindow(fetchStart, raw)
            // Keep the opening window when a warm/open starts at byte 0.
            if (fetchStart == 0L && raw.isNotEmpty()) {
                headClear = raw
                headEndExclusive = raw.size.toLong()
            }
            if (raw.isNotEmpty()) {
                CmsRangeCache.put(CmsRangeCache.clearKey(url), fetchStart, raw, totalLength)
            }
            val sliceFrom = (start - fetchStart).toInt().coerceAtLeast(0)
            val sliceTo = (sliceFrom + (safeEnd - start + 1).toInt()).coerceAtMost(raw.size)
            return if (sliceFrom == 0 && sliceTo == raw.size) raw else raw.copyOfRange(sliceFrom, sliceTo)
        }

        companion object {
            fun open(
                url: String,
                headers: Map<String, String>,
                browser: BrowserMedia?,
                connector: CmsConnector,
                keySet: CmsMp4Cenc.KeySet,
            ): Session {
                val probeEnd = (PROBE - 1).toLong()
                val head = CmsCencHttp.fetchRange(url, headers, browser, connector, 0L, probeEnd)
                val length = CmsCencHttp.resolveTotalLength(head)
                    ?: error("无法确定加密片子长度。")
                val layout = CmsMp4Cenc.inspect(head.bytes, length)
                return when (val material = CmsCencOpenPlan.material(layout, head.bytes.size, length)) {
                    is CmsCencOpenPlan.Material.PrefixIndex -> {
                        val need = material.endExclusive
                        val prefix = if (need <= head.bytes.size.toLong()) {
                            head.bytes
                        } else {
                            CmsCencHttp.fetchRange(url, headers, browser, connector, 0L, need - 1).bytes
                        }
                        // Probe already equalled the whole object (tiny file / 200 fallback).
                        if (prefix.size.toLong() >= length && length <= WHOLE_FILE_LIMIT) {
                            val clear = prefix.copyOf()
                            CmsMp4Cenc.decryptInPlace(clear, keySet)
                            return Session(url, length, index = null, wholeClear = clear, headers, browser, connector)
                        }
                        val idx = CmsMp4Cenc.indexOf(prefix, keySet)
                        Session(url, length, index = idx, wholeClear = null, headers, browser, connector)
                    }
                    is CmsCencOpenPlan.Material.MoovSliceIndex -> {
                        val slice = CmsCencHttp.fetchRange(
                            url,
                            headers,
                            browser,
                            connector,
                            material.start,
                            material.endExclusive - 1,
                        ).bytes
                        val idx = CmsMp4Cenc.buildIndex(slice, material.start, keySet)
                        Session(url, length, index = idx, wholeClear = null, headers, browser, connector)
                    }
                    is CmsCencOpenPlan.Material.WholeFile -> {
                        val all = if (head.bytes.size.toLong() >= length) {
                            head.bytes
                        } else {
                            CmsCencHttp.fetchRange(url, headers, browser, connector, 0L, length - 1).bytes
                        }
                        val clear = all.copyOf()
                        CmsMp4Cenc.decryptInPlace(clear, keySet)
                        Session(url, length, index = null, wholeClear = clear, headers, browser, connector)
                    }
                }
            }
        }
    }
}

internal data class CmsCencFetched(
    val bytes: ByteArray,
    /** Total object size for this response only; never reused across URLs. */
    val totalLength: Long?,
    val code: Int,
)

internal object CmsCencHttp {
    /** Match HGhubX: when upstream ignores Range and returns 200, allow up to 64 MiB. */
    const val MAX_FULL_FALLBACK_BYTES = 64 * 1024 * 1024

    fun resolveTotalLength(fetched: CmsCencFetched): Long? {
        if (fetched.totalLength != null && fetched.totalLength > 0L) return fetched.totalLength
        // Upstream ignored Range and handed back the whole body.
        if (fetched.code == 200 && fetched.bytes.isNotEmpty()) return fetched.bytes.size.toLong()
        return null
    }

    /** How many body bytes readAll may accept for this status / Content-Length. */
    fun readBudget(code: Int, requestedInclusiveLength: Int, contentLength: Long?): Int {
        val requested = requestedInclusiveLength.coerceAtLeast(1)
        if (code == 200) {
            val cap = contentLength?.toInt()?.coerceAtMost(MAX_FULL_FALLBACK_BYTES)
                ?: MAX_FULL_FALLBACK_BYTES
            return cap.coerceAtLeast(requested)
        }
        return requested + 64
    }

    fun fetchRange(
        url: String,
        headers: Map<String, String>,
        browser: BrowserMedia?,
        connector: CmsConnector,
        start: Long,
        endInclusive: Long,
        cancelIf: () -> Boolean = { false },
    ): CmsCencFetched {
        val cached = CmsRangeCache.get(url, start, endInclusive)
        if (cached != null) {
            return CmsCencFetched(
                cached,
                CmsRangeCache.rememberedTotal(url),
                code = 206,
            )
        }
        var current = url
        var live: CmsRustls.Opened? = null
        for (hop in 0 until SubscriptionFetcher.MAX_HOPS) {
            if (MediaBrowserFallback.select(browser, current, null) == MediaBrowserFallback.Transport.Browser) {
                val fetched = browser!!.get(current, withUa(headers), CmsRustlsDataSource.READ_TIMEOUT_MS)
                if (fetched.status !in 200..299 && fetched.status != 206) throw CmsError.Http(fetched.status)
                browser.remember(current)
                val total = fetched.bytes.size.toLong()
                val s = start.toInt().coerceAtLeast(0)
                val e = (endInclusive + 1).toInt().coerceAtMost(fetched.bytes.size)
                val slice = fetched.bytes.copyOfRange(s, e)
                CmsRangeCache.put(url, start, slice, total)
                return CmsCencFetched(slice, total, fetched.status)
            }
            val requestHeaders = withUa(headers)
            requestHeaders["Range"] = "bytes=$start-$endInclusive"
            val proxy = runCatching { CmsProxy.choose(URI(current)) }.getOrDefault(CmsProxyChoice("none"))
            val openedCall = connector.withRoute(current, proxy) { addresses ->
                CmsRustls.open(
                    CmsCall(
                        current,
                        requestHeaders,
                        addresses,
                        CmsRustlsDataSource.CONNECT_TIMEOUT_MS,
                        CmsRustlsDataSource.READ_TIMEOUT_MS,
                        proxy,
                        1,
                    ),
                )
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
            throw CmsError.Http(ready.code)
        }
        val contentRangeTotal = contentRangeTotal(ready.header("content-range"))
        val contentLength = ready.header("content-length").toLongOrNull()
        val totalLength = when {
            contentRangeTotal != null -> contentRangeTotal
            ready.code == 200 && contentLength != null -> contentLength
            else -> null
        }
        if (ready.code == 200 && contentLength != null && contentLength > MAX_FULL_FALLBACK_BYTES) {
            CmsRustls.close(ready.handle)
            throw CmsError.Rejected("上游不支持分段且片子过大。")
        }
        try {
            if (cancelIf()) {
                CmsRustls.close(ready.handle)
                return CmsCencFetched(ByteArray(0), totalLength, ready.code)
            }
            val expect = (endInclusive - start + 1).toInt().coerceAtLeast(1)
            val budget = readBudget(ready.code, expect, contentLength)
            val read = CmsRustls.readBody(ready.handle, budget, cancelIf)
            val body = read.bytes
            // cancelIf broke mid-body: the prefix is not the requested window. Do not pin it
            // in CmsRangeCache (or hand it back), or the player can take a cut-off head /
            // playlist / segment as complete. Complete = stream EOF, or the response's
            // Content-Length fully read.
            val responseLength = contentLength
                ?: contentRangeSpan(ready.header("content-range"))
            val complete = read.reachedEof ||
                (responseLength != null && body.size.toLong() >= responseLength)
            if (!complete) {
                return CmsCencFetched(ByteArray(0), totalLength, ready.code)
            }
            if (ready.code == 200 && contentLength == null && body.size > MAX_FULL_FALLBACK_BYTES) {
                throw CmsError.Rejected("上游不支持分段且片子过大。")
            }
            val resolvedTotal = totalLength
                ?: if (ready.code == 200) body.size.toLong() else null
            if (ready.code == 200 && start > 0L) {
                val from = start.toInt().coerceAtMost(body.size)
                val to = (endInclusive + 1).toInt().coerceAtMost(body.size)
                val sliced = body.copyOfRange(from, to)
                CmsRangeCache.put(url, start, sliced, resolvedTotal)
                return CmsCencFetched(sliced, resolvedTotal, ready.code)
            }
            // 200 with Range ignored: return only the requested window when body is larger.
            if (ready.code == 200 && body.size > expect && start == 0L) {
                val window = body.copyOfRange(0, expect)
                val total = resolvedTotal ?: body.size.toLong()
                CmsRangeCache.put(url, 0L, window, total)
                return CmsCencFetched(window, total, ready.code)
            }
            CmsRangeCache.put(url, start, body, resolvedTotal)
            return CmsCencFetched(body, resolvedTotal, ready.code)
        } finally {
            CmsRustls.close(ready.handle)
        }
    }

    private fun withUa(headers: Map<String, String>): LinkedHashMap<String, String> {
        val ua = headers.entries.firstOrNull { it.key.equals("User-Agent", true) }?.value
            ?.takeIf { it.isNotBlank() }
            ?: CmsHeaderPolicy.USER_AGENT
        val out = linkedMapOf("User-Agent" to ua)
        out.putAll(CmsHeaderPolicy.sanitize(headers))
        out["User-Agent"] = ua
        return out
    }

    /** Length of this response's body from `Content-Range: bytes a-b/total`. */
    private fun contentRangeSpan(header: String): Long? {
        if (header.isBlank()) return null
        val range = header.substringAfter("bytes", "").substringBefore('/').trim()
        val from = range.substringBefore('-', "").trim().toLongOrNull() ?: return null
        val to = range.substringAfter('-', "").trim().toLongOrNull() ?: return null
        if (to < from) return null
        return to - from + 1
    }

    private fun contentRangeTotal(header: String): Long? {
        if (header.isBlank()) return null
        return header.substringAfter('/', "").toLongOrNull()
    }

    private fun nextHop(current: String, location: String): String {
        val next = SubscriptionFetcher.resolve(current, location)
        if (!next.startsWith("https://") && !next.startsWith("http://")) {
            throw CmsError.Rejected("重定向到了无法识别的地址。")
        }
        if (CmsUrls.blockedHost(CmsUrls.host(next))) throw CmsError.Rejected("重定向到了内网或本机地址。")
        return next
    }
}

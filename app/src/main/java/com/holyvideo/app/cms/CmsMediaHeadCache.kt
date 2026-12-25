package com.holyvideo.app.cms

import com.holyvideo.app.business.HostBusinessNative
import com.holyvideo.app.business.HostBusinessResult
import com.holyvideo.app.business.expectBooleanValue
import com.holyvideo.app.business.expectIntValue
import com.holyvideo.app.business.expectJsonObject
import com.holyvideo.app.business.invalidShape
import com.holyvideo.app.business.objBool
import com.holyvideo.app.business.objInt
import com.holyvideo.app.business.strictMap
import java.util.concurrent.ConcurrentHashMap
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import com.holyvideo.app.business.HostBusinessCaller

/**
 * Small per-URL opening-window cache for clear progressive CMS media.
 * Used by neighbor warm so a swipe can start from already-fetched head bytes.
 * Not tied to any single plugin; mp4-cenc warm stays on [CmsCencSessions].
 */
internal object CmsMediaHeadCache {
    data class Entry(
        val bytes: ByteArray,
        val totalLength: Long?,
        val contentType: String = "video/mp4",
    )

    private val cache = ConcurrentHashMap<String, Entry>()

    fun clear() {
        cache.clear()
        CmsRangeCache.clear()
    }

    fun get(url: String): Entry? = cache[url]

    fun put(url: String, entry: Entry) {
        if (url.isBlank() || entry.bytes.isEmpty()) return
        cache[url] = entry
        CmsRangeCache.put(url, 0L, entry.bytes, entry.totalLength)
        while (cache.size > 8) {
            val victim = cache.keys.firstOrNull { it != url } ?: break
            cache.remove(victim)
        }
    }

    /**
     * When [dataSpec] asks for a prefix covered by a warm entry, return that slice
     * and synthetic response headers so ExoPlayer can start without another RTT.
     */
    private data class HeadPlan(val useHead: Boolean, val from: Int, val want: Int, val rangeLimit: Int)

    private fun nativePlan(position: Long, length: Long, hit: Entry?, caller: HostBusinessCaller = HostBusinessNative): HeadPlan? {
        val payload = buildJsonObject {
            put("position", position)
            put("length", length)
            put("hasHead", hit != null)
            put("headSize", hit?.bytes?.size ?: 0)
            put("warmHeadBytes", CmsCencOpenPlan.WARM_HEAD_BYTES)
            put("rangeMaxSlice", CmsRangeCache.MAX_SLICE_BYTES)
        }
        return when (val result = caller.call("cmsMediaHead.takePlan", payload)) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("cmsMediaHead.takePlan") { data ->
                    val obj = expectJsonObject(data, "cmsMediaHead.takePlan")
                    val what = "cmsMediaHead.takePlan"
                    val plan = HeadPlan(
                        useHead = objBool(obj, "useHead", what),
                        from = objInt(obj, "from", what),
                        want = objInt(obj, "want", what),
                        rangeLimit = objInt(obj, "rangeLimit", what),
                    )
                    if (plan.useHead) {
                        if (plan.from < 0 || plan.want <= 0 || hit == null ||
                            plan.from.toLong() + plan.want.toLong() > hit.bytes.size.toLong()
                        ) {
                            invalidShape("cmsMediaHead.takePlan head 范围")
                        }
                    } else if (plan.rangeLimit < 0) {
                        invalidShape("cmsMediaHead.takePlan rangeLimit")
                    }
                    plan
                }
                mapped.getOrNull()
            }
            is HostBusinessResult.Failure -> null
            HostBusinessResult.Unavailable -> null
        }
    }

    fun takePrefix(
        url: String,
        position: Long,
        length: Long,
        caller: HostBusinessCaller = HostBusinessNative,
    ): Entry? {
        if (position < 0L) return null
        val hit = cache[url]
        val plan = nativePlan(position, length, hit, caller) ?: return takePrefixLegacy(url, position, length, hit)
        if (plan.useHead && hit != null) {
            val slice = if (plan.from == 0 && plan.want == hit.bytes.size) {
                hit.bytes
            } else {
                hit.bytes.copyOfRange(plan.from, plan.from + plan.want)
            }
            return Entry(slice, hit.totalLength, hit.contentType)
        }
        val ranged = CmsRangeCache.prefix(url, position, plan.rangeLimit) ?: return null
        return Entry(ranged.bytes, ranged.totalLength ?: CmsRangeCache.rememberedTotal(url), ranged.contentType)
    }

    internal fun takePrefixLegacy(url: String, position: Long, length: Long, hit: Entry? = cache[url]): Entry? {
        if (position < 0L) return null
        if (hit != null && position < hit.bytes.size) {
            val available = hit.bytes.size - position.toInt()
            val want = when {
                length > 0L -> length.toInt().coerceAtMost(available)
                else -> available.coerceAtMost(CmsCencOpenPlan.WARM_HEAD_BYTES.toInt())
            }
            if (want > 0) {
                val slice = if (position == 0L && want == hit.bytes.size) {
                    hit.bytes
                } else {
                    hit.bytes.copyOfRange(position.toInt(), position.toInt() + want)
                }
                return Entry(slice, hit.totalLength, hit.contentType)
            }
        }
        val limit = when {
            length > 0L -> length.toInt().coerceAtMost(CmsRangeCache.MAX_SLICE_BYTES)
            else -> CmsCencOpenPlan.WARM_HEAD_BYTES.toInt()
        }
        val ranged = CmsRangeCache.prefix(url, position, limit) ?: return null
        return Entry(ranged.bytes, ranged.totalLength ?: CmsRangeCache.rememberedTotal(url), ranged.contentType)
    }

    fun warm(
        url: String,
        headers: Map<String, String>,
        browser: BrowserMedia?,
        connector: CmsConnector,
        headBytes: Long = CmsCencOpenPlan.WARM_HEAD_BYTES,
        cancelIf: () -> Boolean = { false },
    ) {
        if (url.isBlank() || headBytes <= 0L) return
        if (cancelIf()) return
        if (CmsContentSniffer.classify(url) == CmsMediaKind.Hls) return
        cache[url]?.let { existing ->
            if (existing.bytes.size.toLong() >= headBytes) return
        }
        val end = headBytes - 1L
        val fetched = CmsCencHttp.fetchRange(url, headers, browser, connector, 0L, end, cancelIf)
        if (fetched.bytes.isEmpty()) return
        // Skip HTML / playlist mistakes so we never pin a bad warm entry.
        if (CmsContentSniffer.classify(url, fetched.bytes) == CmsMediaKind.Hls) return
        if (MediaBrowserFallback.looksLikeHtml(fetched.bytes)) return
        put(
            url,
            Entry(
                bytes = fetched.bytes,
                totalLength = CmsCencHttp.resolveTotalLength(fetched),
                contentType = "video/mp4",
            ),
        )
    }
}

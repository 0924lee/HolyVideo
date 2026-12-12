package com.holyvideo.app.cms

import java.util.ArrayList
import java.util.HashMap
import java.util.LinkedHashMap

/**
 * In-memory byte-range cache for CMS media opens, backed by [CmsDiskRangeCache].
 *
 * Limits: 2048 items / 512 MiB (cap, not preallocated). A single slice larger than
 * [MAX_SLICE_BYTES] is not stored in memory (disk may still keep it when under its
 * own slice cap). Ciphertext and decrypted mp4-cenc windows use separate keys via
 * [clearKey]. Lookups index by URL so large item counts stay O(windows per URL).
 */
internal object CmsRangeCache {
    const val MAX_ITEMS = 2048
    const val MAX_BYTES = 512 * 1024 * 1024
    /** Reject oversized single windows so one response cannot dominate the heap. */
    const val MAX_SLICE_BYTES = 32 * 1024 * 1024

    data class Slice(
        val start: Long,
        val bytes: ByteArray,
        val totalLength: Long? = null,
        val contentType: String = "application/octet-stream",
    ) {
        val endExclusive: Long get() = start + bytes.size.toLong()
    }

    /** Decrypted CENC windows share the media URL but must not collide with ciphertext. */
    fun clearKey(url: String): String = url + CmsPlayCacheKey.CLEAR_SUFFIX

    private data class Key(val url: String, val start: Long)

    private val lock = Any()
    private val order = LinkedHashMap<Key, Slice>(64, 0.75f, true)
    private val byUrl = HashMap<String, ArrayList<Key>>()
    private var totalBytes = 0

    fun clear() = synchronized(lock) {
        order.clear()
        byUrl.clear()
        totalBytes = 0
    }

    fun stats(): Pair<Int, Int> = synchronized(lock) { order.size to totalBytes }

    fun put(
        url: String,
        start: Long,
        bytes: ByteArray,
        totalLength: Long? = null,
        contentType: String = "application/octet-stream",
    ) {
        if (url.isBlank() || bytes.isEmpty() || start < 0L) return
        if (bytes.size <= MAX_SLICE_BYTES) {
            synchronized(lock) {
                val key = Key(url, start)
                val previous = order.remove(key)
                previous?.let {
                    totalBytes -= it.bytes.size
                    removeIndexLocked(key)
                }
                val keptTotal = totalLength ?: previous?.totalLength ?: rememberedTotalLocked(url)
                val end = start + bytes.size.toLong()
                val covered = (byUrl[url] ?: emptyList()).filter { existing ->
                    val slice = order[existing] ?: return@filter false
                    slice.start >= start && slice.endExclusive <= end
                }
                for (victim in covered) {
                    order.remove(victim)?.let { totalBytes -= it.bytes.size }
                    removeIndexLocked(victim)
                }
                order[key] = Slice(start, bytes, keptTotal, contentType)
                totalBytes += bytes.size
                indexLocked(key)
                evict()
            }
        }
        // Disk tier: stable key so signed URL re-resolves still hit.
        CmsDiskRangeCache.put(url, start, bytes, totalLength, contentType)
    }

    /**
     * Return bytes for the closed interval start..endInclusive when one cached slice
     * fully covers it. Sub-slices of a larger entry are copied out.
     */
    fun get(url: String, start: Long, endInclusive: Long): ByteArray? {
        if (url.isBlank() || endInclusive < start) return null
        synchronized(lock) {
            val keys = byUrl[url]
            if (keys != null) {
                var hitKey: Key? = null
                var hit: Slice? = null
                for (key in ArrayList(keys)) {
                    val slice = order[key] ?: continue
                    if (start < slice.start || endInclusive >= slice.endExclusive) continue
                    hitKey = key
                    hit = slice
                    break
                }
                val slice = hit
                val key = hitKey
                if (slice != null && key != null) {
                    order[key] = slice
                    val from = (start - slice.start).toInt()
                    val to = (endInclusive - slice.start + 1).toInt()
                    return if (from == 0 && to == slice.bytes.size) {
                        slice.bytes
                    } else {
                        slice.bytes.copyOfRange(from, to)
                    }
                }
            }
        }
        val fromDisk = CmsDiskRangeCache.get(url, start, endInclusive) ?: return null
        // Promote into memory for subsequent reads in this session.
        putMemoryOnly(url, fromDisk.start, fromDisk.bytes, fromDisk.totalLength, fromDisk.contentType)
        val from = (start - fromDisk.start).toInt()
        val to = (endInclusive - fromDisk.start + 1).toInt()
        return if (from == 0 && to == fromDisk.bytes.size) {
            fromDisk.bytes
        } else {
            fromDisk.bytes.copyOfRange(from, to)
        }
    }

    /** Longest prefix available at [position] for an open with unset length. */
    fun prefix(url: String, position: Long, limit: Int = MAX_SLICE_BYTES): Slice? {
        if (url.isBlank() || position < 0L || limit <= 0) return null
        synchronized(lock) {
            // accessOrder=true: order[key] = slice during this loop throws
            // ConcurrentModificationException once the cache holds more than one
            // window. Snapshot the per-URL key list first.
            var best: Slice? = null
            val touches = ArrayList<Key>()
            val keys = byUrl[url]
            if (keys != null) {
                for (key in ArrayList(keys)) {
                    val slice = order[key] ?: continue
                    if (position < slice.start || position >= slice.endExclusive) continue
                    touches.add(key)
                    val from = (position - slice.start).toInt()
                    val want = minOf(limit, slice.bytes.size - from)
                    if (want <= 0) continue
                    val bytes = if (from == 0 && want == slice.bytes.size) {
                        slice.bytes
                    } else {
                        slice.bytes.copyOfRange(from, from + want)
                    }
                    val candidate = Slice(position, bytes, slice.totalLength, slice.contentType)
                    if (best == null || candidate.bytes.size > best.bytes.size) best = candidate
                }
                for (key in touches) {
                    order[key]
                }
            }
            if (best != null) return best
        }
        val fromDisk = CmsDiskRangeCache.prefix(url, position, limit) ?: return null
        putMemoryOnly(url, fromDisk.start, fromDisk.bytes, fromDisk.totalLength, fromDisk.contentType)
        return fromDisk
    }

    fun rememberedTotal(url: String): Long? = synchronized(lock) {
        rememberedTotalLocked(url) ?: CmsDiskRangeCache.rememberedTotal(url)
    }

    private fun putMemoryOnly(
        url: String,
        start: Long,
        bytes: ByteArray,
        totalLength: Long?,
        contentType: String,
    ) {
        if (bytes.isEmpty() || bytes.size > MAX_SLICE_BYTES) return
        synchronized(lock) {
            val key = Key(url, start)
            val previous = order.remove(key)
            previous?.let {
                totalBytes -= it.bytes.size
                removeIndexLocked(key)
            }
            val keptTotal = totalLength ?: previous?.totalLength ?: rememberedTotalLocked(url)
            order[key] = Slice(start, bytes, keptTotal, contentType)
            totalBytes += bytes.size
            indexLocked(key)
            evict()
        }
    }

    private fun rememberedTotalLocked(url: String): Long? {
        val keys = byUrl[url] ?: return null
        for (key in keys) {
            val total = order[key]?.totalLength
            if (total != null) return total
        }
        return null
    }

    private fun indexLocked(key: Key) {
        val list = byUrl.getOrPut(key.url) { ArrayList() }
        if (!list.contains(key)) list.add(key)
    }

    private fun removeIndexLocked(key: Key) {
        val list = byUrl[key.url] ?: return
        list.remove(key)
        if (list.isEmpty()) byUrl.remove(key.url)
    }

    private fun evict() {
        while (order.size > MAX_ITEMS || totalBytes > MAX_BYTES) {
            val oldest = order.entries.firstOrNull() ?: break
            order.remove(oldest.key)
            totalBytes -= oldest.value.bytes.size
            removeIndexLocked(oldest.key)
        }
    }
}

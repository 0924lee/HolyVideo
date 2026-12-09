package com.holyvideo.app.cms

import java.util.ArrayList
import java.util.LinkedHashMap

/**
 * Small in-memory byte-range cache for CMS media opens.
 * Same role as HGhubX RANGE_CACHE (order-of-magnitude: dozens of items / ~8 MiB),
 * written independently for HolyVideo — not a port of that source.
 *
 * Holds clear progressive windows and, under a separate key, decrypted mp4-cenc
 * windows so a swipe can reuse head / tail-moov / HLS assets without another RTT.
 */
internal object CmsRangeCache {
    const val MAX_ITEMS = 32
    const val MAX_BYTES = 8 * 1024 * 1024

    data class Slice(
        val start: Long,
        val bytes: ByteArray,
        val totalLength: Long? = null,
        val contentType: String = "application/octet-stream",
    ) {
        val endExclusive: Long get() = start + bytes.size.toLong()
    }

    /** Decrypted CENC windows share the media URL but must not collide with ciphertext. */
    fun clearKey(url: String): String = url + "\u0000cenc-clear"

    private data class Key(val url: String, val start: Long)

    private val lock = Any()
    private val order = LinkedHashMap<Key, Slice>(16, 0.75f, true)
    private var totalBytes = 0

    fun clear() = synchronized(lock) {
        order.clear()
        totalBytes = 0
    }

    fun stats(): Pair<Int, Int> = synchronized(lock) { order.size to totalBytes }

    fun put(url: String, start: Long, bytes: ByteArray, totalLength: Long? = null, contentType: String = "application/octet-stream") {
        if (url.isBlank() || bytes.isEmpty() || start < 0L) return
        if (bytes.size > MAX_BYTES) return
        synchronized(lock) {
            val key = Key(url, start)
            val previous = order.remove(key)
            previous?.let { totalBytes -= it.bytes.size }
            val keptTotal = totalLength ?: previous?.totalLength ?: rememberedTotalLocked(url)
            val end = start + bytes.size.toLong()
            val covered = order.entries.filter { (k, slice) ->
                k.url == url && slice.start >= start && slice.endExclusive <= end
            }.map { it.key }
            for (victim in covered) {
                order.remove(victim)?.let { totalBytes -= it.bytes.size }
            }
            order[key] = Slice(start, bytes, keptTotal, contentType)
            totalBytes += bytes.size
            evict()
        }
    }

    /**
     * Return bytes for the closed interval start..endInclusive when one cached slice
     * fully covers it. Sub-slices of a larger entry are copied out.
     */
    fun get(url: String, start: Long, endInclusive: Long): ByteArray? {
        if (url.isBlank() || endInclusive < start) return null
        synchronized(lock) {
            // accessOrder=true: putting an existing key during entry iteration bumps
            // modCount and throws ConcurrentModificationException. Snapshot first.
            var hitKey: Key? = null
            var hit: Slice? = null
            for ((key, slice) in ArrayList(order.entries)) {
                if (key.url != url) continue
                if (start < slice.start || endInclusive >= slice.endExclusive) continue
                hitKey = key
                hit = slice
                break
            }
            val slice = hit ?: return null
            val key = hitKey ?: return null
            order[key] = slice
            val from = (start - slice.start).toInt()
            val to = (endInclusive - slice.start + 1).toInt()
            return if (from == 0 && to == slice.bytes.size) slice.bytes else slice.bytes.copyOfRange(from, to)
        }
    }

    /** Longest prefix available at [position] for an open with unset length. */
    fun prefix(url: String, position: Long, limit: Int = MAX_BYTES): Slice? {
        if (url.isBlank() || position < 0L || limit <= 0) return null
        synchronized(lock) {
            // accessOrder=true: order[key] = slice during this loop throws
            // ConcurrentModificationException once the cache holds more than one
            // window. 1.7.204 calls prefix from awaitWarmHead before Exo opens,
            // so a detail-page warm that stored playlist + segments crashed play.
            var best: Slice? = null
            val touches = ArrayList<Key>()
            for ((key, slice) in ArrayList(order.entries)) {
                if (key.url != url) continue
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
                // get() on an access-ordered map moves this window to most-recent.
                order[key]
            }
            return best
        }
    }

    fun rememberedTotal(url: String): Long? = synchronized(lock) {
        rememberedTotalLocked(url)
    }

    private fun rememberedTotalLocked(url: String): Long? {
        return order.entries.firstOrNull { it.key.url == url && it.value.totalLength != null }?.value?.totalLength
    }

    private fun evict() {
        while (order.size > MAX_ITEMS || totalBytes > MAX_BYTES) {
            val oldest = order.entries.firstOrNull() ?: break
            order.remove(oldest.key)
            totalBytes -= oldest.value.bytes.size
        }
    }
}

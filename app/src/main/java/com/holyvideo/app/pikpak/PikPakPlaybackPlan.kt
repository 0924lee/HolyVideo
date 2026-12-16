package com.holyvideo.app.pikpak

import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async

/**
 * Callers asking for the same key share one running call. A caller that is
 * cancelled stops waiting; the shared call keeps going for the others.
 * A failure reaches every waiter and the next call starts fresh.
 */
internal class SingleFlight<K : Any, V>(private val scope: CoroutineScope) {
    private val running = HashMap<K, Deferred<V>>()

    suspend fun join(key: K, block: suspend () -> V): V {
        val job = synchronized(running) {
            running[key] ?: scope.async(start = CoroutineStart.LAZY) { block() }.also { created ->
                running[key] = created
                created.invokeOnCompletion {
                    synchronized(running) { if (running[key] === created) running.remove(key) }
                }
            }
        }
        job.start()
        return job.await()
    }

    fun inFlight(key: K): Boolean = synchronized(running) { running.containsKey(key) }
}

/**
 * One file detail request per open. The quality list and the SDK handle read
 * the same detail, and a warm for the next item fills it before that item plays.
 * Kept briefly: the handle refreshes its own links after that.
 */
class PikPakDetailCache<V : Any>(
    scope: CoroutineScope,
    private val ttlMs: Long = TTL_MS,
    private val max: Int = MAX,
    private val now: () -> Long = { System.currentTimeMillis() },
    private val fetch: suspend (fileId: String) -> V,
) {
    private class Entry<V>(val value: V, val at: Long)

    private val recent = ConcurrentHashMap<String, Entry<V>>()
    private val flights = SingleFlight<String, V>(scope)

    suspend fun get(fileId: String): V {
        fresh(fileId)?.let { return it }
        return flights.join(fileId) {
            fresh(fileId) ?: fetch(fileId).also { value ->
                recent[fileId] = Entry(value, now())
                trim()
            }
        }
    }

    fun put(fileId: String, value: V) {
        recent[fileId] = Entry(value, now())
        trim()
    }

    fun cached(fileId: String): V? = fresh(fileId)

    fun clear() {
        recent.clear()
    }

    private fun fresh(fileId: String): V? {
        val entry = recent[fileId] ?: return null
        if (now() - entry.at >= ttlMs) {
            recent.remove(fileId, entry)
            return null
        }
        return entry.value
    }

    private fun trim() {
        if (recent.size <= max) return
        recent.entries.sortedBy { it.value.at }
            .take(recent.size - max)
            .forEach { recent.remove(it.key, it.value) }
    }

    companion object {
        const val TTL_MS = 60_000L
        const val MAX = 16
    }
}

/** Open SDK handles, one per gcid and variant. */
enum class PikPakWarmTier { FULL, NEAR, FAR }

object PikPakSlots {
    const val MAX = 4
    const val SESSION_MAX = 16

    fun key(gcid: String, mediaId: String?): String = gcid.lowercase() + "|" + (mediaId ?: PikPakRef.ORIGIN)

    /**
     * Least recently used first. A key in [keep] is never closed, even when
     * that leaves more than [max] open: closing the slot the player reads
     * would end playback.
     */
    fun victims(order: List<String>, keep: Set<String>, max: Int = MAX): List<String> {
        var open = order.size
        val out = mutableListOf<String>()
        for (key in order) {
            if (open <= max) break
            if (key in keep) continue
            out += key
            open -= 1
        }
        return out
    }
}

object PikPakWarmPlan {
    /**
     * Bytes of the file head to fetch ahead. The SDK knows a transcode's length
     * before the cache exists (openCache probes it and fails without it), so a
     * size of 0 only comes from an original whose detail reports 0. That cache
     * has no byte range to hold and its reader returns end of file, so nothing
     * is warmed.
     */
    fun headBytes(want: Long, size: Long): Long? {
        if (size <= 0L || want <= 0L) return null
        return want.coerceAtMost(size)
    }

    fun headRange(size: Long, transcode: Boolean, tier: PikPakWarmTier): LongRange? {
        if (size <= 0L) return null
        val wanted = when (tier) {
            PikPakWarmTier.FULL -> if (transcode) 4L * 1024 * 1024 else 8L * 1024 * 1024
            PikPakWarmTier.NEAR -> 2L * 1024 * 1024
            PikPakWarmTier.FAR -> 512L * 1024
        }
        val tail = 512L * 1024
        if (!transcode && size <= wanted + tail) return 0L until size
        return 0L until minOf(size, wanted)
    }

    fun tailRange(size: Long, transcode: Boolean, tier: PikPakWarmTier): LongRange? {
        if (size <= 0L || transcode) return null
        val wanted = when (tier) {
            PikPakWarmTier.FULL -> 8L * 1024 * 1024
            PikPakWarmTier.NEAR -> 2L * 1024 * 1024
            PikPakWarmTier.FAR -> 512L * 1024
        }
        val tail = 512L * 1024
        if (size <= wanted + tail) return null
        return (size - tail) until size
    }

    /** Head and trailing-index windows staged according to warm tier. */
    fun ranges(size: Long, transcode: Boolean, tier: PikPakWarmTier): List<LongRange> {
        if (size <= 0L) return emptyList()
        val out = ArrayList<LongRange>(2)
        headRange(size, transcode, tier)?.let { out += it }
        tailRange(size, transcode, tier)?.let { out += it }
        return out
    }
}

/**
 * Thumbnail links refreshed one parent folder at a time. Every visible item
 * of that folder shares one listing, and a recent listing answers later
 * requests without another request.
 */
class PikPakThumbBatch(
    scope: CoroutineScope,
    private val ttlMs: Long = TTL_MS,
    private val maxFolders: Int = MAX_FOLDERS,
    private val now: () -> Long = { System.currentTimeMillis() },
) {
    private class Listing(val links: Map<String, String>, val at: Long)

    private val listings = ConcurrentHashMap<String, Listing>()
    private val flights = SingleFlight<String, Map<String, String>>(scope)

    suspend fun link(folderId: String, fileId: String, load: suspend (folderId: String) -> Map<String, String>): String {
        fresh(folderId)?.let { return usable(it.links[fileId]) }
        val links = flights.join(folderId) {
            fresh(folderId)?.links ?: load(folderId).also { remember(folderId, it) }
        }
        return usable(links[fileId])
    }

    fun cached(folderId: String, fileId: String): String {
        val listing = fresh(folderId) ?: return ""
        return usable(listing.links[fileId])
    }

    fun clear() {
        listings.clear()
    }

    private fun fresh(folderId: String): Listing? {
        val listing = listings[folderId] ?: return null
        if (now() - listing.at >= ttlMs) {
            listings.remove(folderId, listing)
            return null
        }
        return listing
    }

    private fun remember(folderId: String, links: Map<String, String>) {
        listings[folderId] = Listing(links, now())
        if (listings.size <= maxFolders) return
        listings.entries.sortedBy { it.value.at }
            .take(listings.size - maxFolders)
            .forEach { listings.remove(it.key, it.value) }
    }

    private fun usable(link: String?): String {
        if (link.isNullOrBlank() || PikPakLinks.expired(link)) return ""
        return link
    }

    companion object {
        const val TTL_MS = 10L * 60L * 1000L
        const val MAX_FOLDERS = 32
        const val MAX_PAGES = 8
    }
}

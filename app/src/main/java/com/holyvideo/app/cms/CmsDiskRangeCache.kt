package com.holyvideo.app.cms

import android.content.Context
import com.holyvideo.app.business.HostBusinessNative
import com.holyvideo.app.business.HostBusinessResult
import com.holyvideo.app.business.expectStringValue
import com.holyvideo.app.business.invalidShape
import com.holyvideo.app.business.strictMap
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.LinkedHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import com.holyvideo.app.business.HostBusinessCaller

/**
 * Cross-session disk pool for CMS plugin media ranges.
 * Lives under filesDir (not cacheDir) so the system does not wipe it under pressure.
 * Cap: 16 GiB, LRU by last access. Ciphertext and clear CENC windows stay on
 * separate keys (see [CmsPlayCacheKey] / [CmsRangeCache.clearKey]).
 */
internal object CmsDiskRangeCache {
    const val MAX_BYTES = 16L * 1024L * 1024L * 1024L
    /** Single slice size cap on disk (matches memory single-slice policy). */
    const val MAX_SLICE_BYTES = 32 * 1024 * 1024

    private data class Meta(
        val stableKey: String,
        val start: Long,
        val length: Int,
        val totalLength: Long?,
        val contentType: String,
        var lastAccess: Long,
        val fileName: String,
    )

    private val lock = Any()
    private val ready = AtomicBoolean(false)
    @Volatile private var root: File? = null
    @Volatile private var blobDir: File? = null
    private val order = LinkedHashMap<String, Meta>(64, 0.75f, true)
    private var totalBytes = 0L
    private var initScheduled = false
    @Volatile private var loaded = CountDownLatch(1)
    @Volatile private var writerThread: Thread? = null
    private val writer = Executors.newSingleThreadExecutor { r ->
        Thread(r, "cms-disk-range").apply {
            isDaemon = true
            writerThread = this
        }
    }

    /**
     * Starts index recovery on the background writer. Public cache operations wait for it
     * before touching [order], while [init] returns without blocking Application startup.
     */
    fun init(context: Context) {
        val dir: File
        val blobs: File
        synchronized(lock) {
            if (initScheduled) return
            initScheduled = true
            dir = File(context.applicationContext.filesDir, "cms-play-cache")
            blobs = File(dir, "blobs")
            root = dir
            blobDir = blobs
        }
        writer.execute {
            try {
                synchronized(lock) {
                    if (!blobs.exists()) blobs.mkdirs()
                    loadIndexLocked()
                    ready.set(true)
                }
            } finally {
                loaded.countDown()
            }
        }
    }

    fun isReady(): Boolean = ready.get()

    fun stats(): Pair<Int, Long> = synchronized(lock) { order.size to totalBytes }

    /** Waits for the index load unless already on the single writer thread (avoids self-deadlock). */
    private fun awaitLoaded() {
        if (root == null) return
        if (Thread.currentThread() === writerThread) return
        loaded.await()
    }

    fun clearAll() {
        awaitLoaded()
        synchronized(lock) {
            if (!ready.get()) return
            order.clear()
            totalBytes = 0L
            blobDir?.listFiles()?.forEach { runCatching { it.delete() } }
            writeIndexLocked()
        }
    }

    fun put(
        url: String,
        start: Long,
        bytes: ByteArray,
        totalLength: Long? = null,
        contentType: String = "application/octet-stream",
    ) {
        if (root == null || url.isBlank() || bytes.isEmpty() || start < 0L) return
        if (bytes.size > MAX_SLICE_BYTES) return
        if (!CmsPlayCacheKey.shouldPersistToDisk(url, contentType, bytes)) return
        val stable = CmsPlayCacheKey.stable(url)
        if (stable.isBlank()) return
        awaitLoaded()
        if (!ready.get()) return
        val id = entryId(stable, start)
        val payload = bytes.copyOf()
        val total = totalLength
        val type = contentType
        writer.execute {
            synchronized(lock) {
                val blobs = blobDir ?: return@synchronized
                val fileName = id + ".bin"
                val file = File(blobs, fileName)
                try {
                    FileOutputStream(file).use { it.write(payload) }
                } catch (_: Exception) {
                    runCatching { file.delete() }
                    return@synchronized
                }
                val previous = order.remove(id)
                previous?.let {
                    totalBytes -= it.length.toLong()
                    if (it.fileName != fileName) {
                        runCatching { File(blobs, it.fileName).delete() }
                    }
                }
                // Drop covered sub-slices of the same stable key.
                val end = start + payload.size.toLong()
                val covered = order.entries.filter { (_, meta) ->
                    meta.stableKey == stable &&
                        meta.start >= start &&
                        meta.start + meta.length <= end
                }.map { it.key }
                for (victim in covered) {
                    val meta = order.remove(victim) ?: continue
                    totalBytes -= meta.length.toLong()
                    runCatching { File(blobs, meta.fileName).delete() }
                }
                val meta = Meta(
                    stableKey = stable,
                    start = start,
                    length = payload.size,
                    totalLength = total ?: previous?.totalLength,
                    contentType = type,
                    lastAccess = System.currentTimeMillis(),
                    fileName = fileName,
                )
                order[id] = meta
                totalBytes += payload.size.toLong()
                evictLocked()
                writeIndexLocked()
            }
        }
    }

    fun get(url: String, start: Long, endInclusive: Long): CmsRangeCache.Slice? {
        if (url.isBlank() || endInclusive < start) return null
        awaitLoaded()
        if (!ready.get()) return null
        val stable = CmsPlayCacheKey.stable(url)
        synchronized(lock) {
            var hit: Meta? = null
            var hitId: String? = null
            for ((id, meta) in ArrayList(order.entries)) {
                if (meta.stableKey != stable) continue
                val end = meta.start + meta.length
                if (start < meta.start || endInclusive >= end) continue
                hit = meta
                hitId = id
                break
            }
            val meta = hit ?: return null
            val id = hitId ?: return null
            val blobs = blobDir ?: return null
            val file = File(blobs, meta.fileName)
            if (!file.isFile) {
                order.remove(id)
                totalBytes -= meta.length.toLong()
                return null
            }
            val raw = try {
                file.readBytes()
            } catch (_: Exception) {
                return null
            }
            if (raw.size != meta.length) return null
            meta.lastAccess = System.currentTimeMillis()
            order[id] = meta // bump LRU
            val from = (start - meta.start).toInt()
            val to = (endInclusive - meta.start + 1).toInt()
            val sliceBytes = if (from == 0 && to == raw.size) raw else raw.copyOfRange(from, to)
            return CmsRangeCache.Slice(start, sliceBytes, meta.totalLength, meta.contentType)
        }
    }

    fun prefix(url: String, position: Long, limit: Int): CmsRangeCache.Slice? {
        if (url.isBlank() || position < 0L || limit <= 0) return null
        awaitLoaded()
        if (!ready.get()) return null
        val stable = CmsPlayCacheKey.stable(url)
        synchronized(lock) {
            var best: CmsRangeCache.Slice? = null
            var bestId: String? = null
            for ((id, meta) in ArrayList(order.entries)) {
                if (meta.stableKey != stable) continue
                val end = meta.start + meta.length
                if (position < meta.start || position >= end) continue
                val blobs = blobDir ?: continue
                val file = File(blobs, meta.fileName)
                if (!file.isFile) continue
                val raw = try {
                    file.readBytes()
                } catch (_: Exception) {
                    continue
                }
                if (raw.size != meta.length) continue
                val from = (position - meta.start).toInt()
                val want = minOf(limit, raw.size - from)
                if (want <= 0) continue
                val bytes = if (from == 0 && want == raw.size) raw else raw.copyOfRange(from, from + want)
                val candidate = CmsRangeCache.Slice(position, bytes, meta.totalLength, meta.contentType)
                if (best == null || candidate.bytes.size > best.bytes.size) {
                    best = candidate
                    bestId = id
                }
            }
            bestId?.let { id ->
                order[id]?.let { meta ->
                    meta.lastAccess = System.currentTimeMillis()
                    order[id] = meta
                }
            }
            return best
        }
    }

    fun rememberedTotal(url: String): Long? {
        if (url.isBlank()) return null
        awaitLoaded()
        if (!ready.get()) return null
        val stable = CmsPlayCacheKey.stable(url)
        synchronized(lock) {
            return order.values.firstOrNull {
                it.stableKey == stable && it.totalLength != null
            }?.totalLength
        }
    }

    /** Test-only: returns the singleton to an uninitialized state. */
    internal fun resetForTest() {
        awaitLoaded()
        synchronized(lock) {
            order.clear()
            totalBytes = 0L
            ready.set(false)
            root = null
            blobDir = null
            initScheduled = false
            loaded = CountDownLatch(1)
        }
    }

    internal fun entryId(stableKey: String, start: Long, caller: HostBusinessCaller = HostBusinessNative): String {
        if (caller === HostBusinessNative) return entryIdLegacy(stableKey, start)
        when (val result = caller.call("cmsDiskRange.entryId", buildJsonObject {
            put("stableKey", stableKey)
            put("start", start)
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("cmsDiskRange.entryId") { data ->
                    val id = expectStringValue(data, "cmsDiskRange.entryId")
                    if (!id.matches(Regex("[0-9a-f]{64}"))) invalidShape("cmsDiskRange.entryId=$id")
                    id
                }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return entryIdLegacy(stableKey, start)
    }

    internal fun entryIdLegacy(stableKey: String, start: Long): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("$stableKey|$start".toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { b -> "%02x".format(b) }
    }

    private fun evictLocked() {
        val blobs = blobDir ?: return
        while (totalBytes > MAX_BYTES && order.isNotEmpty()) {
            val oldest = order.entries.firstOrNull() ?: break
            order.remove(oldest.key)
            totalBytes -= oldest.value.length.toLong()
            runCatching { File(blobs, oldest.value.fileName).delete() }
        }
    }

    private fun loadIndexLocked() {
        order.clear()
        totalBytes = 0L
        val dir = root ?: return
        val index = File(dir, "index.bin")
        if (!index.isFile) {
            // Recover by scanning blob sidecars written next to bins.
            recoverFromSidecarsLocked()
            return
        }
        try {
            DataInputStream(FileInputStream(index)).use { input ->
                val version = input.readInt()
                if (version != 1) return
                val count = input.readInt().coerceAtLeast(0)
                repeat(count) {
                    val stableKey = input.readUTF()
                    val start = input.readLong()
                    val length = input.readInt()
                    val hasTotal = input.readBoolean()
                    val total = if (hasTotal) input.readLong() else null
                    val contentType = input.readUTF()
                    val lastAccess = input.readLong()
                    val fileName = input.readUTF()
                    val blobs = blobDir ?: return@repeat
                    val file = File(blobs, fileName)
                    if (!file.isFile || file.length().toInt() != length) return@repeat
                    val id = entryId(stableKey, start)
                    order[id] = Meta(stableKey, start, length, total, contentType, lastAccess, fileName)
                    totalBytes += length.toLong()
                }
            }
        } catch (_: Exception) {
            order.clear()
            totalBytes = 0L
            recoverFromSidecarsLocked()
        }
        evictLocked()
    }

    private fun recoverFromSidecarsLocked() {
        val blobs = blobDir ?: return
        val files = blobs.listFiles() ?: return
        for (file in files) {
            if (!file.name.endsWith(".meta")) continue
            try {
                val lines = file.readText().lines()
                if (lines.size < 6) continue
                val stableKey = lines[0]
                val start = lines[1].toLong()
                val length = lines[2].toInt()
                val total = lines[3].toLongOrNull().takeIf { lines[3] != "-" }
                val contentType = lines[4]
                val lastAccess = lines[5].toLongOrNull() ?: file.lastModified()
                val binName = file.name.removeSuffix(".meta") + ".bin"
                val bin = File(blobs, binName)
                if (!bin.isFile || bin.length().toInt() != length) continue
                val id = entryId(stableKey, start)
                order[id] = Meta(stableKey, start, length, total, contentType, lastAccess, binName)
                totalBytes += length.toLong()
            } catch (_: Exception) {
                // skip corrupt sidecar
            }
        }
    }

    private fun writeIndexLocked() {
        val dir = root ?: return
        val index = File(dir, "index.bin")
        val tmp = File(dir, "index.bin.tmp")
        try {
            DataOutputStream(FileOutputStream(tmp)).use { out ->
                out.writeInt(1)
                out.writeInt(order.size)
                for (meta in order.values) {
                    out.writeUTF(meta.stableKey)
                    out.writeLong(meta.start)
                    out.writeInt(meta.length)
                    out.writeBoolean(meta.totalLength != null)
                    meta.totalLength?.let { out.writeLong(it) }
                    out.writeUTF(meta.contentType)
                    out.writeLong(meta.lastAccess)
                    out.writeUTF(meta.fileName)
                }
            }
            if (!tmp.renameTo(index)) {
                tmp.copyTo(index, overwrite = true)
                tmp.delete()
            }
        } catch (_: Exception) {
            runCatching { tmp.delete() }
        }
    }
}

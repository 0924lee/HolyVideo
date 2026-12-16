package com.holyvideo.app.pikpak

import io.github.nihildigit.pikpak.BlockStore
import io.github.nihildigit.pikpak.BufferBudget
import io.github.nihildigit.pikpak.ConsumerIntent
import io.github.nihildigit.pikpak.PikPakFileCache
import io.github.nihildigit.pikpak.PikPakFileHandle
import io.github.nihildigit.pikpak.PlaybackBufferSnapshot
import io.github.nihildigit.pikpak.ServiceIntent
import io.github.nihildigit.pikpak.TransferDemand
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/**
 * Persistent 256 KiB block cache for PikPak playback. The SDK asks this store
 * before spending a CDN range request and offers every network-delivered block
 * back to it. Content keys come from PikPakFileHandle.contentKey and never carry
 * signed CDN URLs.
 */
internal class PikPakBlockStore(
    private val root: File,
) : BlockStore {
    private fun keyDir(file: String): File {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(file.toByteArray(Charsets.UTF_8))
            .joinToString("") { byte -> (byte.toInt() and 0xff).toString(16).padStart(2, '0') }
        return File(root, digest)
    }

    private fun blockFile(file: String, offset: Long, length: Int): File =
        File(keyDir(file), "${offset}_$length.blk")

    override suspend fun read(file: String, offset: Long, length: Int): ByteArray? =
        withContext(Dispatchers.IO) {
            if (length <= 0 || offset < 0L) return@withContext null
            val target = blockFile(file, offset, length)
            if (!target.isFile || target.length() != length.toLong()) return@withContext null
            try {
                target.readBytes().takeIf { it.size == length }
            } catch (_: IOException) {
                null
            }
        }

    override suspend fun write(file: String, offset: Long, bytes: ByteArray) {
        withContext(Dispatchers.IO) {
            if (bytes.isEmpty() || offset < 0L) return@withContext
            val target = blockFile(file, offset, bytes.size)
            val parent = target.parentFile ?: return@withContext
            if (!parent.isDirectory && !parent.mkdirs()) throw IOException("cannot create PikPak cache directory")
            val temp = File(parent, "${target.name}.tmp-${Thread.currentThread().id}-${System.nanoTime()}")
            try {
                temp.writeBytes(bytes)
                if (target.exists() && !target.delete()) {
                    /* rename below replaces it on Android/Linux */
                }
                if (!temp.renameTo(target)) {
                    if (target.exists()) target.delete()
                    if (!temp.renameTo(target)) throw IOException("cannot commit PikPak cache block")
                }
            } catch (error: IOException) {
                temp.delete()
                throw error
            }
        }
    }

    suspend fun clear() = withContext(Dispatchers.IO) {
        runCatching { root.deleteRecursively() }
        Unit
    }
}

internal data class PikPakMediaMeta(
    val gcid: String,
    val fileId: String,
    val mediaId: String?,
    val size: Long,
    val streamSize: Long?,
    val width: Int,
    val height: Int,
    val bitRate: Int,
    val durationMs: Long,
)

/**
 * Long-lived, non-secret metadata keyed by PikPak content identity. It is
 * separate from PikPakDetailCache: signed links expire in minutes, while
 * knownStreamSize and the gcid/fileId binding survive restarts.
 */
internal class PikPakMetadataStore(
    private val file: File,
    private val scope: CoroutineScope,
) {
    private val lock = Any()
    private val entries = LinkedHashMap<String, PikPakMediaMeta>()
    private val saveMutex = Mutex()
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    @Volatile
    private var loaded = false

    suspend fun ensureLoaded() {
        if (loaded) return
        withContext(Dispatchers.IO) {
            synchronized(lock) {
                if (loaded) return@synchronized
                loadLocked()
                loaded = true
            }
        }
    }

    fun meta(gcid: String, mediaId: String?): PikPakMediaMeta? = synchronized(lock) {
        entries[contentKey(gcid, mediaId)]
    }

    fun knownStreamSize(gcid: String, mediaId: String?): Long? =
        meta(gcid, mediaId)?.streamSize?.takeIf { it > 0L }

    fun fileId(gcid: String, mediaId: String?): String =
        meta(gcid, mediaId)?.fileId.orEmpty()

    fun rememberStreamSize(gcid: String, mediaId: String?, size: Long) {
        if (gcid.isBlank() || size <= 0L) return
        synchronized(lock) {
            val key = contentKey(gcid, mediaId)
            val old = entries[key]
            entries[key] = old?.copy(
                size = maxOf(old.size, size),
                streamSize = maxOf(old.streamSize ?: 0L, size),
            ) ?: PikPakMediaMeta(
                gcid = canonicalGcid(gcid),
                fileId = "",
                mediaId = mediaId,
                size = size,
                streamSize = size,
                width = 0,
                height = 0,
                bitRate = 0,
                durationMs = 0L,
            )
        }
        scheduleSave()
    }

    fun remember(
        gcid: String,
        fileId: String,
        mediaId: String?,
        size: Long,
        width: Int = 0,
        height: Int = 0,
        bitRate: Int = 0,
        durationMs: Long = 0L,
    ) {
        if (gcid.isBlank()) return
        synchronized(lock) {
            val key = contentKey(gcid, mediaId)
            val old = entries[key]
            entries[key] = PikPakMediaMeta(
                gcid = canonicalGcid(gcid),
                fileId = fileId.ifBlank { old?.fileId.orEmpty() },
                mediaId = mediaId,
                size = when {
                    size > 0L -> size
                    old != null -> old.size
                    else -> 0L
                },
                streamSize = old?.streamSize?.takeIf { it > 0L } ?: size.takeIf { it > 0L && mediaId == null },
                width = if (width > 0) width else old?.width ?: 0,
                height = if (height > 0) height else old?.height ?: 0,
                bitRate = if (bitRate > 0) bitRate else old?.bitRate ?: 0,
                durationMs = if (durationMs > 0L) durationMs else old?.durationMs ?: 0L,
            )
        }
        scheduleSave()
    }

    fun clear() {
        synchronized(lock) { entries.clear() }
        scheduleSave()
    }

    suspend fun flush() {
        saveMutex.withLock {
            withContext(Dispatchers.IO) {
                synchronized(lock) { runCatching { persistLocked() } }
            }
        }
    }

    private fun scheduleSave() {
        scope.launch {
            saveMutex.withLock {
                withContext(Dispatchers.IO) {
                    synchronized(lock) {
                        runCatching { persistLocked() }
                    }
                }
            }
        }
    }

    private fun loadLocked() {
        if (!file.isFile) return
        try {
            val root = json.parseToJsonElement(file.readText()).jsonObject
            val saved = root["entries"] as? JsonObject ?: return
            for ((key, element) in saved) {
                if (entries.containsKey(key)) continue
                val obj = element as? JsonObject ?: continue
                val gcid = obj["gcid"]?.jsonPrimitive?.contentOrNull ?: continue
                val mediaId = obj["mediaId"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() && it != PikPakRef.ORIGIN }
                entries[key] = PikPakMediaMeta(
                    gcid = gcid,
                    fileId = obj["fileId"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    mediaId = mediaId,
                    size = obj["size"]?.jsonPrimitive?.longOrNull ?: 0L,
                    streamSize = obj["streamSize"]?.jsonPrimitive?.longOrNull,
                    width = obj["width"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
                    height = obj["height"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
                    bitRate = obj["bitRate"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
                    durationMs = obj["durationMs"]?.jsonPrimitive?.longOrNull ?: 0L,
                )
            }
        } catch (_: Exception) {
            // Rebuildable metadata; corrupt files fall back to a fresh map.
        }
    }

    private fun persistLocked() {
        val parent = file.parentFile
        if (parent != null && !parent.isDirectory && !parent.mkdirs()) throw IOException("cannot create metadata directory")
        val root = buildJsonObject {
            put("version", 1)
            put("entries", buildJsonObject {
                for ((key, meta) in entries) {
                    put(key, buildJsonObject {
                        put("gcid", meta.gcid)
                        put("fileId", meta.fileId)
                        put("mediaId", meta.mediaId ?: PikPakRef.ORIGIN)
                        put("size", meta.size)
                        meta.streamSize?.let { put("streamSize", it) }
                        put("width", meta.width)
                        put("height", meta.height)
                        put("bitRate", meta.bitRate)
                        put("durationMs", meta.durationMs)
                    })
                }
            })
        }
        val temp = File(parent, file.name + ".tmp")
        temp.writeText(root.toString())
        if (!temp.renameTo(file)) {
            if (file.exists()) file.delete()
            if (!temp.renameTo(file)) {
                temp.delete()
                throw IOException("cannot commit PikPak metadata")
            }
        }
    }

    companion object {
        fun contentKey(gcid: String, mediaId: String?): String =
            "${canonicalGcid(gcid)}/${mediaId ?: "origin"}"

        private fun canonicalGcid(gcid: String): String = gcid.trim().uppercase()
    }
}

internal object PikPakSeekPlan {
    /**
     * A first open has no prior range to withdraw; opening the same offset
     * again (for example after pause/resume or player rebind) shares the
     * existing epoch. Container index jumps during initial WAITING are not
     * user seeks either. Only moving away from an established PLAYING or
     * PAUSED position starts a fresh ReadTicket epoch.
     */
    fun advancesEpoch(
        previousOpenPosition: Long,
        nextPosition: Long,
        establishedPlayback: Boolean = true,
    ): Boolean = establishedPlayback && previousOpenPosition >= 0L && previousOpenPosition != nextPosition
}

internal enum class PikPakSessionState {
    PREFETCH,
    WAITING,
    PLAYING,
    PAUSED,
}

/**
 * One content session shared by the warm player, Media3 Range source and
 * prefetch scheduler. All byte readers use the same TransferDemand and
 * PikPakFileCache, so selecting an item promotes queued requests in place.
 */
internal class PikPakSession(
    val gcid: String,
    val fileId: String,
    val mediaId: String?,
    val handle: PikPakFileHandle,
    val cache: PikPakFileCache,
    val demand: TransferDemand,
    val bitRate: Int,
) : AutoCloseable {
    val key: String = PikPakSlots.key(gcid, mediaId)
    val contentKey: String get() = handle.contentKey
    val size: Long get() = cache.size

    private val lock = Any()
    private var epoch: Long = 0L
    private var sample: PlaybackBufferSnapshot? = null
    private var closed = false
    private var lastOpenPosition: Long = -1L

    @Volatile
    var state: PikPakSessionState = PikPakSessionState.PREFETCH
        private set

    @Volatile
    var active: Boolean = false

    @Volatile
    var pinned: Boolean = false

    @Volatile
    var activeReaders: Int = 0
        private set

    val isClosed: Boolean get() = closed

    fun markPinned(value: Boolean) {
        pinned = value
    }

    fun beginRange(): Boolean = synchronized(lock) {
        if (closed) return false
        activeReaders++
        true
    }

    fun endRange() {
        synchronized(lock) {
            if (activeReaders > 0) activeReaders--
        }
    }

    fun prefetchIntent() {
        synchronized(lock) {
            if (closed || active) return
            state = PikPakSessionState.PREFETCH
            submitLocked(ServiceIntent.PREFETCH, PREFETCH_BUDGET)
        }
    }

    /**
     * Promote a warm session to the visible item without discarding queued
     * prefetch claims. This is idempotent: returning to an already active
     * session must not reset a PLAYING session to WAITING or advance its seek
     * epoch, because an open ReadTicket is still bound to that epoch.
     */
    fun activate() {
        synchronized(lock) {
            if (closed) return
            if (active && (state == PikPakSessionState.WAITING || state == PikPakSessionState.PLAYING)) {
                return
            }
            val wasActive = active
            active = true
            state = PikPakSessionState.WAITING
            if (!wasActive) sample = null
            submitLocked(ServiceIntent.WAITING, PLAYBACK_BUDGET)
        }
    }

    fun deactivate() {
        synchronized(lock) {
            if (closed) return
            if (active) {
                active = false
                if (state == PikPakSessionState.WAITING || state == PikPakSessionState.PLAYING) {
                    state = PikPakSessionState.PAUSED
                    sample = null
                    submitLocked(ServiceIntent.PAUSED, BufferBudget.NONE)
                }
            }
        }
    }

    fun waiting() {
        synchronized(lock) {
            if (closed || !active) return
            state = PikPakSessionState.WAITING
            submitLocked(ServiceIntent.WAITING, PLAYBACK_BUDGET)
        }
    }

    fun playing() {
        synchronized(lock) {
            if (closed || !active) return
            state = PikPakSessionState.PLAYING
            submitLocked(ServiceIntent.PLAYING, PLAYBACK_BUDGET)
        }
    }

    fun paused() {
        synchronized(lock) {
            if (closed || !active) return
            state = PikPakSessionState.PAUSED
            // Keep the playback sample: its generation is still valid until a
            // real seek/reposition advances epoch, and resuming can use the
            // same transfer rate immediately.
            submitLocked(ServiceIntent.PAUSED, BufferBudget.NONE)
        }
    }

    /**
     * A new Range starts at [position]. Only a reposition to a different
     * offset starts a new epoch, and that intent update must be submitted
     * before the caller opens the next ReadTicket so the ticket captures the
     * new epoch instead of immediately becoming stale.
     */
    fun onRangeOpen(position: Long): Long {
        synchronized(lock) {
            if (closed) return epoch
            val previous = lastOpenPosition
            lastOpenPosition = position
            val established = active &&
                (state == PikPakSessionState.PLAYING || state == PikPakSessionState.PAUSED)
            if (PikPakSeekPlan.advancesEpoch(previous, position, established)) {
                epoch++
                sample = null
            }
            if (!active) return epoch
            state = PikPakSessionState.WAITING
            submitLocked(ServiceIntent.WAITING, PLAYBACK_BUDGET)
            return epoch
        }
    }

    fun reportBuffer(positionMs: Long, bufferedMs: Long, durationMs: Long, bitRate: Int = this.bitRate) {
        synchronized(lock) {
            if (closed || !active) return
            val ahead = (bufferedMs - positionMs).coerceAtLeast(0L)
            val mark = TimeSource.Monotonic.markNow()
            val next = PlaybackBufferSnapshot(
                generation = epoch,
                bufferedDuration = if (durationMs > 0L || bufferedMs > 0L) ahead.milliseconds else null,
                sampledAt = mark,
                mediaBytesPerSecond = (if (bitRate > 0) bitRate else this.bitRate)
                    .takeIf { it > 0 }
                    ?.let { (it / 8).toLong().takeIf { value -> value > 0L } },
            )
            sample = next
            demand.reportPlaybackBuffer(next)
        }
    }

    private fun submitLocked(service: ServiceIntent, budget: BufferBudget) {
        if (closed) return
        val intent = ConsumerIntent(
            epoch = epoch,
            service = service,
            bufferBudget = budget,
            playbackSample = sample?.takeIf { it.generation == epoch },
        )
        demand.submitIntent(intent)
    }

    override fun close() {
        synchronized(lock) {
            if (closed) return
            closed = true
            active = false
            activeReaders = 0
        }
        runCatching { demand.close() }
        runCatching { cache.close() }
        runCatching { handle.close() }
    }

    companion object {
        val PLAYBACK_BUDGET = BufferBudget(
            targetBuffer = 20.seconds,
            maxReadAheadBytes = 32L * 1024 * 1024,
            waitingReadAheadBytes = 10L * 256 * 1024,
        )
        val PREFETCH_BUDGET = BufferBudget(
            targetBuffer = 20.seconds,
            maxReadAheadBytes = 32L * 1024 * 1024,
            waitingReadAheadBytes = 0L,
        )
    }
}

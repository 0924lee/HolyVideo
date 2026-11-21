package com.holyvideo.app.telegram

import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Latest TDLib file window for this process. Playback reads it while the
 * download continues. File ids here are session-scoped and are not exported.
 */
object TelegramFiles {
    private val lock = ReentrantLock()
    private val changed = lock.newCondition()
    private val slots = HashMap<Int, TelegramFileSnapshot>()
    private val parts = HashMap<Int, TelegramParts>()

    /** Player thread asks the active download to cover this byte. */
    @Volatile
    var onGap: ((fileId: Int, position: Long) -> Unit)? = null

    fun update(snapshot: TelegramFileSnapshot) {
        if (snapshot.fileId <= 0) return
        lock.withLock {
            val previous = slots[snapshot.fileId]
            val path = snapshot.path.ifBlank { previous?.path.orEmpty() }
            val expected = when {
                snapshot.expected > 0L -> snapshot.expected
                previous?.expected ?: 0L > 0L -> previous?.expected ?: 0L
                else -> 0L
            }
            val sameCursor = previous == null || previous.downloadOffset == snapshot.downloadOffset
            val prefix = if (sameCursor) maxOf(snapshot.prefix, previous?.prefix ?: 0L) else snapshot.prefix
            val complete = snapshot.complete || previous?.complete == true
            val known = parts.getOrPut(snapshot.fileId) { TelegramParts() }
            known.add(snapshot.downloadOffset, prefix)
            if (complete && expected > 0L) known.add(0L, expected)
            slots[snapshot.fileId] = snapshot.copy(
                path = path,
                downloadOffset = snapshot.downloadOffset,
                expected = expected,
                prefix = prefix,
                complete = complete,
            )
            changed.signalAll()
        }
    }

    fun notePrefix(fileId: Int, offset: Long, size: Long) {
        if (fileId <= 0 || size <= 0L) return
        lock.withLock {
            parts.getOrPut(fileId) { TelegramParts() }.add(offset, size)
            changed.signalAll()
        }
    }

    fun localBytes(fileId: Int, position: Long): Long {
        lock.withLock {
            return parts[fileId]?.available(position) ?: 0L
        }
    }

    fun peek(fileId: Int): TelegramFileSnapshot {
        lock.withLock {
            return slots[fileId] ?: TelegramFileSnapshot(fileId = fileId)
        }
    }

    fun awaitChange(fileId: Int, waitMs: Long): TelegramFileSnapshot {
        lock.withLock {
            changed.await(waitMs.coerceAtLeast(1L), java.util.concurrent.TimeUnit.MILLISECONDS)
            return slots[fileId] ?: TelegramFileSnapshot(fileId = fileId)
        }
    }

    /**
     * Returns when [position] can be read, the file is exhausted, or the wait ends.
     * Caller is the player loader thread.
     */
    fun awaitLocal(fileId: Int, position: Long, waitMs: Long): Long {
        val deadline = System.nanoTime() + waitMs.coerceAtLeast(1L) * 1_000_000L
        lock.withLock {
            while (true) {
                val ready = parts[fileId]?.available(position) ?: 0L
                if (ready > 0L) return ready
                val snapshot = slots[fileId]
                if (snapshot != null && snapshot.expected > 0L && position >= snapshot.expected) return 0L
                val left = deadline - System.nanoTime()
                if (left <= 0L) return parts[fileId]?.available(position) ?: 0L
                changed.await(left, java.util.concurrent.TimeUnit.NANOSECONDS)
            }
        }
    }

    fun awaitReadable(fileId: Int, position: Long, waitMs: Long): TelegramFileSnapshot {
        val deadline = System.nanoTime() + waitMs.coerceAtLeast(1L) * 1_000_000L
        lock.withLock {
            while (true) {
                val snapshot = slots[fileId] ?: TelegramFileSnapshot(fileId = fileId)
                if (TelegramPlayback.readableBytes(snapshot, position) > 0L || TelegramPlayback.isExhausted(snapshot, position)) {
                    return snapshot
                }
                val left = deadline - System.nanoTime()
                if (left <= 0L) return snapshot
                changed.await(left, java.util.concurrent.TimeUnit.NANOSECONDS)
            }
        }
    }

    fun clear() {
        lock.withLock {
            slots.clear()
            parts.clear()
            changed.signalAll()
        }
    }
}

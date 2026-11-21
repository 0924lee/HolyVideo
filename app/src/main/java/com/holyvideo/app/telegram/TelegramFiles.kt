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
            val prefix = maxOf(snapshot.prefix, previous?.prefix ?: 0L)
            val complete = snapshot.complete || previous?.complete == true
            slots[snapshot.fileId] = snapshot.copy(
                path = path,
                expected = expected,
                prefix = prefix,
                complete = complete,
            )
            changed.signalAll()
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
            changed.signalAll()
        }
    }
}

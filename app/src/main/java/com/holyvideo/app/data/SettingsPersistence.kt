package com.holyvideo.app.data

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Remembers the snapshot a control was showing and the value the user produced
 * from it. A later disk read is merged in instead of replacing the edit, and
 * an edit made before that read does not replace the unread fields.
 */
internal class SettingLatch<T>(
    private val merge: (base: T, edited: T, loaded: T) -> T,
) {
    private var base: T? = null
    private var edited: T? = null

    fun edit(shown: T, next: T): T {
        base = shown
        edited = next
        return next
    }

    /**
     * @return the value to show, and whether it differs from [loaded] and
     * therefore has to be written back.
     */
    fun offer(loaded: T): Pair<T, Boolean> {
        val edit = edited
        val from = base
        if (edit == null || from == null) return loaded to false
        val merged = merge(from, edit, loaded)
        edited = merged
        base = loaded
        return merged to (merged != loaded)
    }
}

/**
 * Concurrent callers share one write of whatever value is newest when the
 * lock is held. An older snapshot cannot land after a newer one.
 */
internal class LatestWrite<T>(private val write: suspend (T) -> Unit) {
    private val mutex = Mutex()

    @Volatile
    private var latest: T? = null
    private var written: T? = null

    suspend fun submit(value: T) {
        latest = value
        mutex.withLock {
            while (true) {
                val pending = latest ?: return@withLock
                if (pending == written) return@withLock
                write(pending)
                written = pending
            }
        }
    }
}

package com.holyvideo.app.park

/**
 * LeePark keeps a source runtime after the screen that started it is gone.
 * Idle ones leave after five minutes. A runtime with a call in flight stays.
 */
object ParkRuntimePool {
    const val MAX = 6
    const val IDLE_MS = 5 * 60 * 1000L
    const val EXCESS_GRACE_MS = 20_000L

    data class Runtime(val key: String, val lastUsedMs: Long, val busy: Boolean)

    fun victims(runtimes: List<Runtime>, nowMs: Long): List<String> {
        val idle = runtimes.filter { !it.busy }.sortedBy { it.lastUsedMs }
        var excess = runtimes.size - MAX
        val released = mutableListOf<String>()
        for (runtime in idle) {
            val age = nowMs - runtime.lastUsedMs
            val stale = age > IDLE_MS
            val over = excess > 0 && age > EXCESS_GRACE_MS
            if (!stale && !over) continue
            excess--
            released += runtime.key
        }
        return released
    }
}

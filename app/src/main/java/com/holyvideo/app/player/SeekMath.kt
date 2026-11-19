package com.holyvideo.app.player

object SeekMath {
    fun barMax(durationMs: Long): Int {
        if (durationMs <= 0L) return 1_000
        return durationMs.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    }

    fun positionMs(progress: Int, max: Int, durationMs: Long): Long {
        if (durationMs <= 0L || max <= 0) return 0L
        val clamped = progress.coerceIn(0, max).toLong()
        return (clamped * durationMs / max.toLong()).coerceIn(0L, durationMs)
    }

    fun progressFor(positionMs: Long, max: Int, durationMs: Long): Int {
        if (durationMs <= 0L || max <= 0) return 0
        val clamped = positionMs.coerceIn(0L, durationMs)
        return (clamped * max.toLong() / durationMs).toInt().coerceIn(0, max)
    }
}

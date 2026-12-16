package com.holyvideo.app.player

/**
 * How many bytes of an HTTP neighbor to put in the shared Media3 cache.
 *
 * The player built by GSY is Media3's default DefaultLoadControl:
 * playback does not start until about [PLAYER_START_MS] of media is buffered. A fixed 768KB
 * window is shorter than that at the high bitrates X stores for the default highest rung,
 * so the next swipe still waits on the network after the cache is "full".
 *
 * The next item gets a longer window than the previous one. Both are capped so a high
 * bitrate cannot turn one neighbor into a full-file download. Unknown bitrate keeps the
 * old 768KB floor instead of inventing a rate.
 */
internal object NeighborStartup {
    const val FLOOR_BYTES = 768L * 1024L
    const val AHEAD_CAP_BYTES = 8L * 1024L * 1024L
    const val BEHIND_CAP_BYTES = 3L * 1024L * 1024L

    /** Media3 DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_MS in 1.10.1. */
    const val PLAYER_START_MS = 1_000L

    /**
     * Next item. Media3's short-video sample loads 3000ms ahead; this is a little
     * shorter and then capped in bytes.
     */
    const val AHEAD_MS = 4_000L

    /** Previous item. The same sample loads 1000ms behind. */
    const val BEHIND_MS = 1_500L

    fun bytes(bitRate: Int, ahead: Boolean): Long {
        val cap = if (ahead) AHEAD_CAP_BYTES else BEHIND_CAP_BYTES
        if (bitRate <= 0) return minOf(FLOOR_BYTES, cap)
        val windowMs = if (ahead) AHEAD_MS else BEHIND_MS
        val estimated = bitRate.toLong() * windowMs / 8_000L
        return estimated.coerceIn(FLOOR_BYTES, cap)
    }

    /** Network bytes still required so [wanted] bytes from the start are in cache. */
    fun hole(cachedBytes: Long, wanted: Long): Long {
        return (wanted - cachedBytes.coerceAtLeast(0L)).coerceAtLeast(0L)
    }
}

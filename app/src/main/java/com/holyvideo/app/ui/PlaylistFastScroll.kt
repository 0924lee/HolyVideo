package com.holyvideo.app.ui

import kotlin.math.roundToInt

/**
 * Thumb, bubble and jump math for the import playlist sheet.
 * The list index is 0-based and matches the row label, which is shown from 1.
 */
object PlaylistFastScroll {
    const val THUMB_WIDTH_DP = 6
    const val THUMB_MIN_HEIGHT_DP = 48
    const val EDGE_INSET_DP = 6
    const val HIT_WIDTH_DP = 32
    const val TRACK_INSET_DP = 8
    const val CONTENT_END_DP = 10
    const val FADE_IN_MS = 150L
    const val FADE_OUT_MS = 300L
    const val IDLE_DELAY_MS = 1_000L

    fun shown(range: Int, extent: Int): Boolean = extent > 0 && range > extent

    fun thumbHeight(trackPx: Float, range: Int, extent: Int, minPx: Float): Float {
        if (trackPx <= 0f) return 0f
        val floor = minPx.coerceAtMost(trackPx)
        if (range <= 0 || extent <= 0) return floor
        val proportional = trackPx * extent.toFloat() / range.toFloat()
        return proportional.coerceIn(floor, trackPx)
    }

    fun progress(offset: Int, range: Int, extent: Int): Float {
        val span = range - extent
        if (span <= 0) return 0f
        return (offset.toFloat() / span.toFloat()).coerceIn(0f, 1f)
    }

    fun offsetFor(progress: Float, range: Int, extent: Int): Int {
        val span = (range - extent).coerceAtLeast(0)
        return (progress.coerceIn(0f, 1f) * span).roundToInt()
    }

    fun thumbTop(trackTop: Float, trackPx: Float, thumbPx: Float, progress: Float): Float {
        val travel = (trackPx - thumbPx).coerceAtLeast(0f)
        return trackTop + progress.coerceIn(0f, 1f) * travel
    }

    fun progressForCenter(centerY: Float, trackTop: Float, trackPx: Float, thumbPx: Float): Float {
        val travel = (trackPx - thumbPx).coerceAtLeast(1f)
        val top = (centerY - thumbPx / 2f - trackTop).coerceIn(0f, travel)
        return top / travel
    }

    fun indexAt(progress: Float, count: Int): Int {
        if (count <= 1) return 0
        return (progress.coerceIn(0f, 1f) * (count - 1)).roundToInt().coerceIn(0, count - 1)
    }

    fun label(index: Int, count: Int): String {
        val shown = if (count <= 0) 0 else index.coerceIn(0, count - 1) + 1
        return "$shown / $count"
    }
}

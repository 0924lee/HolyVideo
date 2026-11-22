package com.holyvideo.app.player

import com.holyvideo.app.catalog.FrameFit

/** Pixel size of the X surface inside the page. Cover may be larger than the page and is clipped. */
internal object XFramePlacement {
    fun size(viewW: Int, viewH: Int, videoW: Int, videoH: Int, fit: FrameFit): Pair<Int, Int> {
        if (viewW <= 0 || viewH <= 0 || videoW <= 0 || videoH <= 0) return viewW.coerceAtLeast(0) to viewH.coerceAtLeast(0)
        val scale = if (fit == FrameFit.COVER) {
            maxOf(viewW.toFloat() / videoW, viewH.toFloat() / videoH)
        } else {
            minOf(viewW.toFloat() / videoW, viewH.toFloat() / videoH)
        }
        return (videoW * scale).toInt().coerceAtLeast(1) to (videoH * scale).toInt().coerceAtLeast(1)
    }
}

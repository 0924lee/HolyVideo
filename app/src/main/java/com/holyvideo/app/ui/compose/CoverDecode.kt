package com.holyvideo.app.ui.compose

/** Decode a cover to the card that will show it, not a fixed 720-wide bitmap. */
internal object CoverDecode {
    const val MIN_PX = 96
    const val MAX_PX = 1080

    fun box(cardWidthPx: Int, widthOverHeight: Float): Pair<Int, Int> {
        val aspect = widthOverHeight.coerceIn(0.2f, 5f)
        val width = cardWidthPx.coerceIn(MIN_PX, MAX_PX)
        val height = (width / aspect).toInt().coerceIn(MIN_PX, MAX_PX)
        return width to height
    }
}

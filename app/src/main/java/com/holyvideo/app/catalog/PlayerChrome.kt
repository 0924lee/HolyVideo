package com.holyvideo.app.catalog

/**
 * When the feed chrome is shown, and how the action buttons are arranged.
 * Landscape uses one horizontal row because a vertical stack is taller than the screen.
 */
object PlayerChrome {
    const val AUTO_HIDE_MS = 4_000L
    const val MIN_BUTTON_DP = 48
    const val PORTRAIT_BUTTON_DP = 48
    const val PORTRAIT_GAP_DP = 10

    fun autoHideDelayMs(landscape: Boolean, chromeVisible: Boolean, scrubbing: Boolean): Long? {
        if (!landscape || !chromeVisible || scrubbing) return null
        return AUTO_HIDE_MS
    }

    /**
     * Landscape with the chrome hidden: a tap only brings the chrome back.
     * Otherwise the tap still pauses or resumes.
     */
    fun videoTapTogglesPlayback(chromeVisible: Boolean, landscape: Boolean): Boolean {
        return chromeVisible || !landscape
    }

    fun seekShown(chromeVisible: Boolean, scrubbing: Boolean): Boolean = chromeVisible || scrubbing

    fun showChromeOnEnterLandscape(): Boolean = true

    fun minLandscapeRowWidthDp(buttonCount: Int): Int {
        if (buttonCount <= 0) return 0
        return buttonCount * MIN_BUTTON_DP
    }

    fun portraitRailHeightDp(buttonCount: Int): Int {
        if (buttonCount <= 0) return 0
        return buttonCount * PORTRAIT_BUTTON_DP + (buttonCount - 1) * PORTRAIT_GAP_DP
    }

    fun railFits(
        landscape: Boolean,
        availableWidthDp: Int,
        availableHeightDp: Int,
        buttonCount: Int,
    ): Boolean {
        return if (landscape) {
            availableWidthDp >= minLandscapeRowWidthDp(buttonCount)
        } else {
            availableHeightDp >= portraitRailHeightDp(buttonCount)
        }
    }
}

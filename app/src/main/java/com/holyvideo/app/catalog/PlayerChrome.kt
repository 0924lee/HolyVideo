package com.holyvideo.app.catalog

/**
 * Feed chrome timing and how landscape menus and side controls fit on a short screen.
 * Action icons stay in a vertical rail on the side. The seek bar stays at the bottom.
 */
object PlayerChrome {
    const val AUTO_HIDE_MS = 4_000L
    const val MIN_BUTTON_DP = 48
    const val BUTTON_BLOCK_DP = 56
    const val LANDSCAPE_GAP_DP = 4
    const val PORTRAIT_GAP_DP = 10

    data class PanelFrame(
        val widthDp: Int,
        val heightDp: Int,
        val anchorEnd: Boolean,
    )

    fun autoHideDelayMs(
        landscape: Boolean,
        chromeVisible: Boolean,
        scrubbing: Boolean,
        menuOpen: Boolean = false,
        hideAfterMs: Long = AUTO_HIDE_MS,
    ): Long? {
        if (!landscape || !chromeVisible || scrubbing || menuOpen) return null
        if (hideAfterMs <= 0L) return null
        return hideAfterMs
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

    fun sideContentHeightDp(buttonCount: Int, landscape: Boolean): Int {
        if (buttonCount <= 0) return 0
        val gap = if (landscape) LANDSCAPE_GAP_DP else PORTRAIT_GAP_DP
        return buttonCount * BUTTON_BLOCK_DP + (buttonCount - 1) * gap
    }

    fun sideViewportHeightDp(availableHeightDp: Int, contentHeightDp: Int): Int {
        if (contentHeightDp <= 0) return 0
        if (availableHeightDp <= 0) return contentHeightDp
        return minOf(availableHeightDp, contentHeightDp)
    }

    fun sideRailScrolls(availableHeightDp: Int, contentHeightDp: Int): Boolean {
        return availableHeightDp > 0 && contentHeightDp > availableHeightDp
    }

    /**
     * Width and the maximum height of the quality sheet. The window itself wraps
     * its content and only reaches [PanelFrame.heightDp] when the list is longer
     * than the safe area. There is no fixed fraction and no tall minimum.
     */
    fun qualityPanel(
        landscape: Boolean,
        screenWidthDp: Int,
        screenHeightDp: Int,
        topInsetDp: Int,
        bottomInsetDp: Int,
        startInsetDp: Int,
        endInsetDp: Int,
    ): PanelFrame {
        val safeW = (screenWidthDp - startInsetDp - endInsetDp - 16).coerceAtLeast(160)
        val safeH = (screenHeightDp - topInsetDp - bottomInsetDp - 8).coerceAtLeast(0)
        return if (landscape) {
            val width = minOf(340, (safeW * 0.46f).toInt()).coerceIn(200, safeW)
            PanelFrame(widthDp = width, heightDp = safeH, anchorEnd = true)
        } else {
            PanelFrame(widthDp = safeW, heightDp = safeH, anchorEnd = false)
        }
    }

    /** Content height, capped by the safe area. A short list stays short. */
    fun qualityWindowHeightPx(contentPx: Int, capPx: Int): Int {
        val content = contentPx.coerceAtLeast(0)
        if (capPx <= 0) return content
        return content.coerceAtMost(capPx)
    }

    /**
     * Settings uses the full safe height so the groups scroll inside the screen
     * instead of opening as a sheet that peeks below the fold.
     */
    fun settingsPanel(
        landscape: Boolean,
        screenWidthDp: Int,
        screenHeightDp: Int,
        topInsetDp: Int,
        bottomInsetDp: Int,
        startInsetDp: Int,
        endInsetDp: Int,
    ): PanelFrame {
        val safeW = (screenWidthDp - startInsetDp - endInsetDp - 16).coerceAtLeast(160)
        val safeH = (screenHeightDp - topInsetDp - bottomInsetDp - 8).coerceAtLeast(120)
        return if (landscape) {
            val width = minOf(420, (safeW * 0.54f).toInt()).coerceIn(260, safeW)
            PanelFrame(widthDp = width, heightDp = safeH, anchorEnd = true)
        } else {
            PanelFrame(widthDp = safeW, heightDp = safeH, anchorEnd = false)
        }
    }
}

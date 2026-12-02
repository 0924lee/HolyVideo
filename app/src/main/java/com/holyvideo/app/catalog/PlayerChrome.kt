package com.holyvideo.app.catalog

/**
 * Feed chrome timing and how landscape menus and side controls fit on a short screen.
 * Action icons stay in a vertical rail on the side. The seek bar stays at the bottom.
 */
enum class SurfaceTap { Chrome, Playback, None }

object PlayerChrome {
    const val AUTO_HIDE_MS = 4_000L
    const val MIN_BUTTON_DP = 48
    const val BUTTON_BLOCK_DP = 56
    const val LANDSCAPE_GAP_DP = 4
    const val PORTRAIT_GAP_DP = 10
    const val SEEK_BAR_DP = 48
    const val SEEK_COLUMN_PADDING_BOTTOM_DP = 4
    const val PORTRAIT_TOP_BAR_DP = 56
    const val LANDSCAPE_TOP_BAR_DP = 60
    /** Gap between the portrait scrub time and the top of the seek bar. */
    const val PORTRAIT_TIME_GAP_DP = 10
    /** Reserved row used to park the portrait rail while the time label is hidden. */
    const val PORTRAIT_TIME_SLOT_DP = 28
    const val RAIL_BUTTON_COUNT = 5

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
     * One confirmed tap shows or hides the chrome. The second tap pauses or resumes.
     * A finger on the seek bar, or a long-press boost, does not take either action.
     */
    fun surfaceTap(taps: Int, scrubbing: Boolean, boosting: Boolean): SurfaceTap {
        if (scrubbing || boosting) return SurfaceTap.None
        return when (taps) {
            1 -> SurfaceTap.Chrome
            2 -> SurfaceTap.Playback
            else -> SurfaceTap.None
        }
    }

    fun seekShown(chromeVisible: Boolean, scrubbing: Boolean): Boolean = chromeVisible || scrubbing

    /** Both orientations show the clock only while the finger is on the seek bar. */
    fun elapsedShown(landscape: Boolean, scrubbing: Boolean): Boolean = scrubbing

    /** Both orientations tuck the account block away while that clock is showing. */
    fun metaShown(landscape: Boolean, chromeVisible: Boolean, scrubbing: Boolean): Boolean {
        if (!chromeVisible) return false
        return !scrubbing
    }

    fun topBarShown(landscape: Boolean): Boolean = false

    fun soundButtonShown(landscape: Boolean): Boolean = false

    /**
     * Distance from the bottom of the screen to the bottom of the scrub clock.
     * The clock stays above the seek bar in both orientations. The account
     * block does not use this inset; its last line follows the direction label.
     */
    fun portraitMetaBottomPx(
        bottomInsetPx: Int,
        seekBarPx: Int,
        seekPaddingBottomPx: Int,
        gapPx: Int,
    ): Int {
        return bottomInsetPx.coerceAtLeast(0) +
            seekPaddingBottomPx.coerceAtLeast(0) +
            seekBarPx.coerceAtLeast(0) +
            gapPx.coerceAtLeast(0)
    }

    /** Keep the hide button in the sound slot after the actions below it are gone. */
    fun portraitHiddenRailBottomPx(alignedBottomPx: Int, tailPx: Int): Int {
        return alignedBottomPx.coerceAtLeast(0) + tailPx.coerceAtLeast(0)
    }

    /**
     * How far a full-width label's center moves when its box is inset.
     * Unequal insets pull the center off the frame. Zero insets stay put.
     */
    fun horizontalCenterShiftPx(frameWidthPx: Int, startMarginPx: Int, endMarginPx: Int): Int {
        if (frameWidthPx <= 0) return 0
        val start = startMarginPx.coerceAtLeast(0)
        val end = endMarginPx.coerceAtLeast(0)
        val inner = (frameWidthPx - start - end).coerceAtLeast(0)
        val boxCenter = start + inner / 2
        return boxCenter - frameWidthPx / 2
    }

    /**
     * Padding that puts a bottom-aligned block's last line on [labelBottomPx]
     * inside a frame of [parentHeightPx]. Negative means the label is not measured.
     */
    fun portraitInfoPaddingBottomPx(parentHeightPx: Int, labelBottomPx: Int): Int {
        if (parentHeightPx <= 0 || labelBottomPx <= 0 || labelBottomPx > parentHeightPx) return -1
        return parentHeightPx - labelBottomPx
    }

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
     * How far the side rail sits above the bottom of the screen.
     * The last action is centered on the elapsed/total label when that still
     * leaves the button above the seek bar. Otherwise the button rests on the
     * top of the seek bar, which is the bottom of that label.
     */
    fun sideRailBottomMarginPx(
        bottomInsetPx: Int,
        seekBarPx: Int,
        seekPaddingBottomPx: Int,
        timeRowPx: Int,
        lastButtonPx: Int,
    ): Int {
        val seekTop = bottomInsetPx.coerceAtLeast(0) +
            seekPaddingBottomPx.coerceAtLeast(0) +
            seekBarPx.coerceAtLeast(0)
        val centered = seekTop + timeRowPx.coerceAtLeast(0) / 2 - lastButtonPx.coerceAtLeast(0) / 2
        return maxOf(centered, seekTop)
    }

    data class SideRailFrame(
        val topMarginPx: Int,
        val bottomMarginPx: Int,
        val heightPx: Int,
        val scrolls: Boolean,
    )

    /**
     * Bottom-align the rail on [bottomMarginPx]. When the actions do not fit
     * between the top bar and the time row, the viewport scrolls inside that band
     * and the bottom edge stays put.
     */
    fun sideRailFrame(
        parentPx: Int,
        topInsetPx: Int,
        topBarPx: Int,
        bottomMarginPx: Int,
        contentPx: Int,
    ): SideRailFrame {
        val top = topInsetPx.coerceAtLeast(0) + topBarPx.coerceAtLeast(0)
        val bottom = bottomMarginPx.coerceAtLeast(0)
        val available = (parentPx - top - bottom).coerceAtLeast(0)
        val scrolls = contentPx > available && available > 0
        return SideRailFrame(
            topMarginPx = if (scrolls) top else 0,
            bottomMarginPx = bottom,
            heightPx = if (scrolls) available else 0,
            scrolls = scrolls,
        )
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

package com.holyvideo.app.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerChromeTest {
    @Test
    fun onlyLandscapeAutoHidesAndMenusHoldTheTimer() {
        assertEquals(
            4_000L,
            PlayerChrome.autoHideDelayMs(landscape = true, chromeVisible = true, scrubbing = false, menuOpen = false),
        )
        assertNull(PlayerChrome.autoHideDelayMs(landscape = false, chromeVisible = true, scrubbing = false))
        assertNull(PlayerChrome.autoHideDelayMs(landscape = true, chromeVisible = false, scrubbing = false))
        assertNull(PlayerChrome.autoHideDelayMs(landscape = true, chromeVisible = true, scrubbing = true))
        assertNull(PlayerChrome.autoHideDelayMs(landscape = true, chromeVisible = true, scrubbing = false, menuOpen = true))
    }

    @Test
    fun hiddenLandscapeTapRevealsWithoutPausing() {
        assertEquals(SurfaceTap.Chrome, PlayerChrome.surfaceTap(1, scrubbing = false, boosting = false))
        assertEquals(SurfaceTap.Playback, PlayerChrome.surfaceTap(2, scrubbing = false, boosting = false))
        assertEquals(SurfaceTap.None, PlayerChrome.surfaceTap(1, scrubbing = true, boosting = false))
        assertEquals(SurfaceTap.None, PlayerChrome.surfaceTap(2, scrubbing = false, boosting = true))
        assertEquals(SurfaceTap.None, PlayerChrome.surfaceTap(3, scrubbing = false, boosting = false))
    }

    @Test
    fun portraitClockAppearsOnlyWhileScrubbingAndLinesUpWithTheMeta() {
        assertFalse(PlayerChrome.elapsedShown(landscape = false, scrubbing = false))
        assertTrue(PlayerChrome.elapsedShown(landscape = false, scrubbing = true))
        assertFalse(PlayerChrome.elapsedShown(landscape = true, scrubbing = false))
        assertTrue(PlayerChrome.elapsedShown(landscape = true, scrubbing = true))
        assertTrue(PlayerChrome.metaShown(landscape = false, chromeVisible = true, scrubbing = false))
        assertFalse(PlayerChrome.metaShown(landscape = false, chromeVisible = true, scrubbing = true))
        assertFalse(PlayerChrome.metaShown(landscape = false, chromeVisible = false, scrubbing = false))
        assertFalse(PlayerChrome.metaShown(landscape = false, chromeVisible = false, scrubbing = true))
        assertFalse(PlayerChrome.metaShown(landscape = true, chromeVisible = true, scrubbing = true))
        assertTrue(PlayerChrome.metaShown(landscape = true, chromeVisible = true, scrubbing = false))
        assertFalse(PlayerChrome.topBarShown(landscape = false))
        assertFalse(PlayerChrome.topBarShown(landscape = true))
        assertFalse(PlayerChrome.soundButtonShown(landscape = false))
        assertFalse(PlayerChrome.soundButtonShown(landscape = true))
        val seekTop = 120 + 12 + 144
        val bottom = PlayerChrome.portraitMetaBottomPx(
            bottomInsetPx = 120,
            seekBarPx = 144,
            seekPaddingBottomPx = 12,
            gapPx = 30,
        )
        assertEquals(seekTop + 30, bottom)
        assertTrue(bottom > 120)
        assertEquals(bottom + 400, PlayerChrome.portraitHiddenRailBottomPx(bottom, 400))
        assertEquals(20, PlayerChrome.portraitHiddenRailBottomPx(-5, 20))
        assertEquals(0, PlayerChrome.horizontalCenterShiftPx(1080, 0, 0))
        assertEquals(0, PlayerChrome.horizontalCenterShiftPx(1080, 48, 48))
        assertTrue(PlayerChrome.horizontalCenterShiftPx(1080, 48, 240) < 0)
        assertEquals(1920 - 1600, PlayerChrome.portraitInfoPaddingBottomPx(1920, 1600))
        assertEquals(-1, PlayerChrome.portraitInfoPaddingBottomPx(0, 1600))
        assertEquals(-1, PlayerChrome.portraitInfoPaddingBottomPx(1920, 0))
        assertEquals(-1, PlayerChrome.portraitInfoPaddingBottomPx(1920, 2000))
    }

    @Test
    fun seekStaysAvailableWhileScrubbing() {
        assertTrue(PlayerChrome.seekShown(chromeVisible = true, scrubbing = false))
        assertTrue(PlayerChrome.seekShown(chromeVisible = false, scrubbing = true))
        assertFalse(PlayerChrome.seekShown(chromeVisible = false, scrubbing = false))
        assertTrue(PlayerChrome.showChromeOnEnterLandscape())
    }

    @Test
    fun sideRailRestsOnTheTimeRowWithoutCoveringTheSeekBar() {
        val seekTop = PlayerChrome.sideRailBottomMarginPx(
            bottomInsetPx = 48,
            seekBarPx = 144,
            seekPaddingBottomPx = 12,
            timeRowPx = 40,
            lastButtonPx = 160,
        )
        assertEquals(48 + 12 + 144, seekTop)

        val tallLabel = PlayerChrome.sideRailBottomMarginPx(
            bottomInsetPx = 48,
            seekBarPx = 144,
            seekPaddingBottomPx = 12,
            timeRowPx = 200,
            lastButtonPx = 160,
        )
        assertEquals(48 + 12 + 144 + 100 - 80, tallLabel)
        assertTrue(tallLabel > seekTop)

        val unmeasured = PlayerChrome.sideRailBottomMarginPx(
            bottomInsetPx = 48,
            seekBarPx = 144,
            seekPaddingBottomPx = 12,
            timeRowPx = 0,
            lastButtonPx = 160,
        )
        assertEquals(seekTop, unmeasured)
        assertEquals(
            156,
            PlayerChrome.sideRailBottomMarginPx(
                bottomInsetPx = -4,
                seekBarPx = 144,
                seekPaddingBottomPx = 12,
                timeRowPx = -8,
                lastButtonPx = -1,
            ),
        )
    }

    @Test
    fun sideRailScrollsInsideTheBandAboveTheSeekBar() {
        val short = PlayerChrome.sideRailFrame(
            parentPx = 500,
            topInsetPx = 20,
            topBarPx = 100,
            bottomMarginPx = 220,
            contentPx = 800,
        )
        assertTrue(short.scrolls)
        assertEquals(120, short.topMarginPx)
        assertEquals(220, short.bottomMarginPx)
        assertEquals(160, short.heightPx)

        val tall = PlayerChrome.sideRailFrame(
            parentPx = 2000,
            topInsetPx = 20,
            topBarPx = 100,
            bottomMarginPx = 220,
            contentPx = 800,
        )
        assertFalse(tall.scrolls)
        assertEquals(0, tall.topMarginPx)
        assertEquals(220, tall.bottomMarginPx)

        val cramped = PlayerChrome.sideRailFrame(
            parentPx = 200,
            topInsetPx = 40,
            topBarPx = 80,
            bottomMarginPx = 220,
            contentPx = 800,
        )
        assertFalse(cramped.scrolls)
        assertEquals(220, cramped.bottomMarginPx)
        assertEquals(5 * 56 + 4 * 10, PlayerChrome.sideContentHeightDp(PlayerChrome.RAIL_BUTTON_COUNT, landscape = false))
        assertEquals(5 * 56 + 4 * 4, PlayerChrome.sideContentHeightDp(PlayerChrome.RAIL_BUTTON_COUNT, landscape = true))
    }

    @Test
    fun sideRailScrollsInsteadOfLeavingTheScreen() {
        val content = PlayerChrome.sideContentHeightDp(buttonCount = 5, landscape = true)
        assertEquals(296, content)
        val available = 184
        assertTrue(PlayerChrome.sideRailScrolls(available, content))
        assertEquals(available, PlayerChrome.sideViewportHeightDp(available, content))
        assertFalse(PlayerChrome.sideRailScrolls(availableHeightDp = 400, contentHeightDp = content))
        assertEquals(content, PlayerChrome.sideViewportHeightDp(400, content))
    }

    @Test
    fun landscapeQualityPanelStaysInsideTheSafeArea() {
        val landscape = PlayerChrome.qualityPanel(
            landscape = true,
            screenWidthDp = 800,
            screenHeightDp = 360,
            topInsetDp = 24,
            bottomInsetDp = 24,
            startInsetDp = 0,
            endInsetDp = 48,
        )
        assertTrue(landscape.anchorEnd)
        assertEquals(360 - 24 - 24 - 8, landscape.heightDp)
        assertTrue(landscape.widthDp <= 800 - 48)
        assertTrue(landscape.widthDp >= 200)

        val portrait = PlayerChrome.qualityPanel(
            landscape = false,
            screenWidthDp = 360,
            screenHeightDp = 800,
            topInsetDp = 24,
            bottomInsetDp = 48,
            startInsetDp = 0,
            endInsetDp = 0,
        )
        assertFalse(portrait.anchorEnd)
        assertEquals(800 - 24 - 48 - 8, portrait.heightDp)
        assertTrue(portrait.widthDp <= 360)

        val short = PlayerChrome.qualityPanel(
            landscape = false,
            screenWidthDp = 320,
            screenHeightDp = 200,
            topInsetDp = 40,
            bottomInsetDp = 80,
            startInsetDp = 0,
            endInsetDp = 0,
        )
        assertEquals(72, short.heightDp)
    }

    @Test
    fun qualityWindowWrapsShortListsAndCapsLongOnes() {
        assertEquals(0, PlayerChrome.qualityWindowHeightPx(contentPx = 0, capPx = 720))
        assertEquals(96, PlayerChrome.qualityWindowHeightPx(contentPx = 96, capPx = 720))
        assertEquals(280, PlayerChrome.qualityWindowHeightPx(contentPx = 280, capPx = 720))
        assertEquals(720, PlayerChrome.qualityWindowHeightPx(contentPx = 2400, capPx = 720))
        assertEquals(200, PlayerChrome.qualityWindowHeightPx(contentPx = 400, capPx = 200))
        assertEquals(40, PlayerChrome.qualityWindowHeightPx(contentPx = 40, capPx = 720))
    }
}

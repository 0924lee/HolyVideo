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
        assertFalse(PlayerChrome.videoTapTogglesPlayback(chromeVisible = false, landscape = true))
        assertTrue(PlayerChrome.videoTapTogglesPlayback(chromeVisible = true, landscape = true))
        assertTrue(PlayerChrome.videoTapTogglesPlayback(chromeVisible = false, landscape = false))
        assertTrue(PlayerChrome.videoTapTogglesPlayback(chromeVisible = true, landscape = false))
    }

    @Test
    fun seekStaysAvailableWhileScrubbing() {
        assertTrue(PlayerChrome.seekShown(chromeVisible = true, scrubbing = false))
        assertTrue(PlayerChrome.seekShown(chromeVisible = false, scrubbing = true))
        assertFalse(PlayerChrome.seekShown(chromeVisible = false, scrubbing = false))
        assertTrue(PlayerChrome.showChromeOnEnterLandscape())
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
        assertTrue(landscape.heightDp >= 120)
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
        assertTrue(portrait.heightDp <= 800 - 24 - 48)
        assertTrue(portrait.widthDp <= 360)
    }
}

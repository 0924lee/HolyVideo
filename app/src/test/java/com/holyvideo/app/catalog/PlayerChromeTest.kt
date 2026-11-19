package com.holyvideo.app.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerChromeTest {
    @Test
    fun onlyLandscapeAutoHides() {
        assertEquals(4_000L, PlayerChrome.autoHideDelayMs(landscape = true, chromeVisible = true, scrubbing = false))
        assertNull(PlayerChrome.autoHideDelayMs(landscape = false, chromeVisible = true, scrubbing = false))
        assertNull(PlayerChrome.autoHideDelayMs(landscape = true, chromeVisible = false, scrubbing = false))
        assertNull(PlayerChrome.autoHideDelayMs(landscape = true, chromeVisible = true, scrubbing = true))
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
    fun landscapeRowFitsWhereAVerticalStackDoesNot() {
        assertTrue(PlayerChrome.railFits(landscape = true, availableWidthDp = 640, availableHeightDp = 320, buttonCount = 5))
        assertTrue(PlayerChrome.railFits(landscape = true, availableWidthDp = 280, availableHeightDp = 240, buttonCount = 5))
        assertFalse(PlayerChrome.railFits(landscape = false, availableWidthDp = 280, availableHeightDp = 240, buttonCount = 5))
        assertTrue(PlayerChrome.railFits(landscape = false, availableWidthDp = 400, availableHeightDp = 640, buttonCount = 5))
        assertEquals(240, PlayerChrome.minLandscapeRowWidthDp(5))
        assertTrue(PlayerChrome.portraitRailHeightDp(5) > 240)
    }
}

package com.holyvideo.app.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerSettingsTest {
    @Test
    fun defaultsMatchThePreviousPlayer() {
        val settings = PlayerSettings()
        assertEquals(1f, settings.speed)
        assertTrue(settings.loop)
        assertFalse(settings.longPressSpeed)
        assertTrue(settings.autoplay)
        assertFalse(settings.resumePosition)
        assertTrue(settings.prefetch)
        assertTrue(settings.rememberQuality)
        assertFalse(settings.followSensor)
        assertFalse(settings.keepScreenOn)
        assertFalse(settings.confirmMobileData)
        assertEquals(ScaleMode.AUTO, settings.scale)
        assertEquals(4_000L, settings.landscapeHideMs)
        assertEquals(256, settings.cacheLimitMb)
        assertTrue(settings.releaseOnAudioFocusLoss)
    }

    @Test
    fun speedHideAndCacheSnapToSupportedValues() {
        assertEquals(1f, PlayerSettings.coerceSpeed(1.1f))
        assertEquals(2f, PlayerSettings.coerceSpeed(9f))
        assertEquals(0L, PlayerSettings.coerceHideMs(100L))
        assertEquals(6_000L, PlayerSettings.coerceHideMs(6_400L))
        assertEquals(256, PlayerSettings.coerceCacheMb(200))
        assertEquals(512, PlayerSettings.coerceCacheMb(9_999))
    }

    @Test
    fun resumeSkipsTheStartAndTheCredits() {
        assertEquals(0L, PlayerSettings.resumeSeek(12_000L, 60_000L, enabled = false))
        assertEquals(0L, PlayerSettings.resumeSeek(2_000L, 60_000L, enabled = true))
        assertEquals(12_000L, PlayerSettings.resumeSeek(12_000L, 60_000L, enabled = true))
        assertEquals(0L, PlayerSettings.resumeSeek(59_000L, 60_000L, enabled = true))
        assertEquals(12_000L, PlayerSettings.resumeSeek(12_000L, 0L, enabled = true))
    }

    @Test
    fun resumeMapKeepsTheNewestPositions() {
        var map = emptyMap<String, Long>()
        repeat(3) { index ->
            map = PlayerSettings.rememberPosition(map, "c\u001f$index", 4_000L + index)
        }
        val restored = PlayerSettings.decodeResumeMap(PlayerSettings.encodeResumeMap(map))
        assertEquals(4_002L, restored["c\u001f2"])
        assertEquals(listOf("c\u001f2", "c\u001f1", "c\u001f0"), restored.keys.toList())
        val capped = (0 until 90).fold(emptyMap<String, Long>()) { current, index ->
            PlayerSettings.rememberPosition(current, "k$index", 5_000L)
        }
        assertEquals(PlayerSettings.RESUME_LIMIT, capped.size)
        assertEquals(5_000L, capped["k89"])
        assertFalse(capped.containsKey("k0"))
    }

    @Test
    fun explicitScaleOverridesTheAutomaticRule() {
        assertEquals(FrameFit.CONTAIN, PlaybackFrame.fit(720, 1280, screenLandscape = false, ScaleMode.CONTAIN))
        assertEquals(FrameFit.COVER, PlaybackFrame.fit(1920, 1080, screenLandscape = true, ScaleMode.COVER))
        assertEquals(FrameFit.CONTAIN, PlaybackFrame.fit(1920, 1080, screenLandscape = false, ScaleMode.AUTO))
        assertEquals(ScaleMode.AUTO, ScaleMode.decode("nope"))
        assertEquals(ScaleMode.COVER, ScaleMode.decode("cover"))
    }

    @Test
    fun landscapeHideCanBeTurnedOffAndSettingsStayOnScreen() {
        assertEquals(
            6_000L,
            PlayerChrome.autoHideDelayMs(
                landscape = true,
                chromeVisible = true,
                scrubbing = false,
                hideAfterMs = 6_000L,
            ),
        )
        assertNull(
            PlayerChrome.autoHideDelayMs(
                landscape = true,
                chromeVisible = true,
                scrubbing = false,
                hideAfterMs = 0L,
            ),
        )
        assertNull(
            PlayerChrome.autoHideDelayMs(
                landscape = true,
                chromeVisible = true,
                scrubbing = false,
                menuOpen = true,
                hideAfterMs = 4_000L,
            ),
        )
        val landscape = PlayerChrome.settingsPanel(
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
        val portrait = PlayerChrome.settingsPanel(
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
        val sixButtons = PlayerChrome.sideContentHeightDp(buttonCount = 6, landscape = true)
        assertTrue(PlayerChrome.sideRailScrolls(availableHeightDp = 184, contentHeightDp = sixButtons))
    }
}

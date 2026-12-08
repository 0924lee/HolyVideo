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
        assertTrue(settings.autoNext)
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
        assertTrue(settings.xWarm)
        assertFalse(settings.debugLog)
    }

    @Test
    fun discreteStopsKeepTheirLabelsAndDoNotHideIsAStop() {
        assertEquals(
            listOf("0.5×", "0.75×", "1×", "1.25×", "1.5×", "2×"),
            PlayerSettings.SPEEDS.map { PlayerSettings.speedLabel(it) },
        )
        assertEquals("1×", PlayerSettings.speedLabel(PlayerSettings().speed))
        assertEquals(
            listOf("3 秒", "4 秒", "6 秒", "8 秒", "不隐藏"),
            PlayerSettings.HIDE_OPTIONS_MS.map { PlayerSettings.hideLabel(it) },
        )
        assertEquals("不隐藏", PlayerSettings.hideLabel(0L))
        assertEquals("4 秒", PlayerSettings.hideLabel(PlayerSettings().landscapeHideMs))
        assertEquals(0L, PlayerSettings.HIDE_OPTIONS_MS.last())
        assertEquals(listOf(ScaleMode.AUTO, ScaleMode.CONTAIN, ScaleMode.COVER).size, 3)
    }

    @Test
    fun speedHideAndCacheSnapToSupportedValues() {
        assertEquals(1f, PlayerSettings.coerceSpeed(1.1f))
        assertEquals(2f, PlayerSettings.coerceSpeed(9f))
        assertEquals(0L, PlayerSettings.coerceHideMs(100L))
        assertEquals(6_000L, PlayerSettings.coerceHideMs(6_400L))
        assertEquals(256, PlayerSettings.coerceCacheMb(200))
        assertEquals(9_984, PlayerSettings.coerceCacheMb(9_999))
    }

    @Test
    fun cacheSliderUsesEightyStepsFrom128MbTo10Gb() {
        assertEquals(80, PlayerSettings.CACHE_STEP_COUNT)
        assertEquals(128, PlayerSettings.cacheMbForStep(0))
        assertEquals(10_240, PlayerSettings.cacheMbForStep(79))
        assertEquals(10_240, PlayerSettings.cacheMbForStep(200))
        assertEquals(128, PlayerSettings.cacheMbForStep(-4))
        val steps = (0 until PlayerSettings.CACHE_STEP_COUNT).map { PlayerSettings.cacheMbForStep(it) }
        assertEquals(80, steps.toSet().size)
        steps.zipWithNext().forEach { (lower, upper) -> assertEquals(128, upper - lower) }
        assertEquals(0, PlayerSettings.cacheStepIndex(128))
        assertEquals(1, PlayerSettings.cacheStepIndex(256))
        assertEquals(3, PlayerSettings.cacheStepIndex(512))
        assertEquals(79, PlayerSettings.cacheStepIndex(10_240))
        assertEquals("128 MB", PlayerSettings.cacheLabel(128))
        assertEquals("512 MB", PlayerSettings.cacheLabel(512))
        assertEquals("1 GB", PlayerSettings.cacheLabel(1_024))
        assertEquals("1152 MB", PlayerSettings.cacheLabel(1_152))
        assertEquals("10 GB", PlayerSettings.cacheLabel(10_240))
    }

    @Test
    fun oldCacheChoicesStayAndTenGigabytesDoesNotOverflow() {
        listOf(128, 256, 512).forEach { legacy ->
            assertEquals(legacy, PlayerSettings.coerceCacheMb(legacy))
            assertEquals(legacy, PlayerSettings.readCacheMb(legacy))
        }
        assertEquals(256, PlayerSettings.readCacheMb(null))
        assertEquals(128, PlayerSettings.coerceCacheMb(0))
        assertEquals(128, PlayerSettings.coerceCacheMb(-20))
        assertEquals(256, PlayerSettings.coerceCacheMb(192))
        assertEquals(10_240, PlayerSettings.coerceCacheMb(10_240))
        assertEquals(10_240, PlayerSettings.coerceCacheMb(Int.MAX_VALUE))
        val stored = PlayerSettings.coerceCacheMb(10_240)
        assertEquals(stored, PlayerSettings.readCacheMb(stored))
        val bytes = PlayerSettings.cacheBytes(10_240)
        assertEquals(10_240L * 1024L * 1024L, bytes)
        assertEquals(10L * 1024L * 1024L * 1024L, bytes)
        assertTrue(bytes > Int.MAX_VALUE.toLong())
        assertTrue(10_240 * 1024 * 1024 < 0)
        assertEquals(bytes, PlayerSettings.cacheBytes(Int.MAX_VALUE))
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

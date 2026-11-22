package com.holyvideo.app.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackDebugLogTest {
    private val info = DebugExportInfo(
        versionName = "1.7.14",
        versionCode = 38,
        manufacturer = "OnePlus",
        model = "PJZ110",
        androidRelease = "17",
    )

    @Test
    fun closedSwitchWritesNothing() {
        val log = PlaybackDebugLog(clock = { "2026-11-22 08:00:00.000" })
        log.note("secret-event", "url" to "https://video.twimg.com/a.mp4?auth_token=SECRETVALUE")
        assertEquals(0, log.lineCount())
        val text = log.export(info)
        assertFalse(text.contains("secret-event"))
        assertFalse(text.contains("SECRETVALUE"))
        assertTrue(text.contains("events: none"))
        assertTrue(text.contains("logging: off"))
    }

    @Test
    fun exportIsReadableAndOmitsForbiddenFields() {
        val log = PlaybackDebugLog(clock = { "2026-11-22 13:05:09.010" })
        log.enabled = true
        log.note(
            "warm-start",
            "url" to "https://video.twimg.com/ext_tw_video/123/pu/vid/avc1/720x720/abc.mp4?auth_token=SECRETVALUE&ct0=csrfvalue",
        )
        log.note("telegram-prepare", "url" to "holyvideo-tg://99?token=abc")
        log.note("error", "phone" to "13800138000", "hash" to "api_hash=deadbeef")
        log.note("playing-state", "clip" to "18880001", "meaning" to "playback-state-not-a-rendered-frame")
        val text = log.export(info)
        assertTrue(text.contains("HolyVideo debug log"))
        assertTrue(text.contains("version: 1.7.14 (38)"))
        assertTrue(text.contains("device: OnePlus PJZ110"))
        assertTrue(text.contains("android: 17"))
        assertTrue(text.contains("timezone: Asia/Shanghai"))
        assertTrue(text.contains("2026-11-22 13:05:09.010 playing-state"))
        assertTrue(text.contains("playback-state-not-a-rendered-frame"))
        assertTrue(text.contains("https://video.twimg.com/ext_tw_video/123/pu/vid/avc1/720x720/abc.mp4"))
        assertFalse(text.contains("SECRETVALUE"))
        assertFalse(text.contains("csrfvalue"))
        assertFalse(text.contains("auth_token"))
        assertFalse(text.contains("ct0"))
        assertFalse(text.contains("holyvideo-tg"))
        assertFalse(text.contains("13800138000"))
        assertFalse(text.contains("deadbeef"))
        assertFalse(text.contains("api_hash"))
        assertFalse(text.contains("?"))
    }

    @Test
    fun shanghaiClockUsesUtcPlusEight() {
        assertEquals("1970-01-01 08:00:00.000", PlaybackDebugLog.formatShanghai(0))
    }

    @Test
    fun linesRotateAtTheCap() {
        val log = PlaybackDebugLog(clock = { "2026-11-22 08:00:00.000" }, maxLines = 3)
        log.enabled = true
        log.note("e", "n" to "0")
        log.note("e", "n" to "1")
        log.note("e", "n" to "2")
        log.note("e", "n" to "3")
        assertEquals(3, log.lineCount())
        val saved = log.snapshot().joinToString("\n")
        assertFalse(saved.contains("n=0"))
        assertTrue(saved.contains("n=3"))
    }
}

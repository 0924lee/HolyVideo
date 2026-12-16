package com.holyvideo.app.telegram

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class TelegramImportTest {
    @Test
    fun searchCursorStopsAtZeroOrRepeat() {
        assertEquals(50L, TelegramImport.nextCursor(0L, 50L))
        assertNull(TelegramImport.nextCursor(50L, 0L))
        assertNull(TelegramImport.nextCursor(50L, 50L))
    }

    @Test
    fun shortFloodsFitInTheBudgetAndALongOneStops() {
        assertTrue(TelegramImport.allowFlood(5, 0))
        assertTrue(TelegramImport.allowFlood(20, 40))
        assertFalse(TelegramImport.allowFlood(21, 0))
        assertFalse(TelegramImport.allowFlood(5, 56))
    }

    @Test
    fun emptyVideoSearchFallsBackToHistory() {
        assertTrue(TelegramImport.historyFallback(0))
        assertFalse(TelegramImport.historyFallback(12))
    }

    @Test
    fun timeoutsAreRecoverableAndDoNotClaimACatalogWrite() {
        assertTrue(TelegramImport.openTimeout().contains("可以再试"))
        assertTrue(TelegramImport.openTimeout().contains("没有改目录"))
        assertTrue(TelegramImport.pageTimeout(400).contains("400"))
        assertTrue(TelegramImport.pageTimeout(400).contains("没有改目录"))
        assertEquals("正在读取，已有 400 条", TelegramImport.reading(400))
        assertEquals("正在读取", TelegramImport.reading(0))
    }

    @Test
    fun telegramCoverStaysUntilAFrameAndDoesNotReloadTheSameImage() {
        assertFalse(TelegramSurface.hideCover(stream = true, keepCover = true, rendered = false))
        assertTrue(TelegramSurface.hideCover(stream = true, keepCover = true, rendered = true))
        assertTrue(TelegramSurface.hideCover(stream = false, keepCover = false, rendered = false))
        assertFalse(TelegramSurface.hideCover(stream = false, keepCover = true, rendered = false))
        assertTrue(TelegramSurface.hideCover(stream = false, keepCover = true, rendered = true))
        assertTrue(TelegramSurface.sameCover("/cache/a.jpg", "/cache/a.jpg"))
        assertFalse(TelegramSurface.sameCover("/cache/a.jpg", "/cache/b.jpg"))
        assertFalse(TelegramSurface.sameCover(null, null))
        assertFalse(TelegramSurface.revealCover(frameVisible = true))
        assertTrue(TelegramSurface.revealCover(frameVisible = false))
        assertFalse(TelegramSurface.retainPlaybackWaiter(stillReady = true))
        assertTrue(TelegramSurface.retainPlaybackWaiter(stillReady = false))
    }

    @Test
    fun timingOverlayFollowsTheDebugSwitch() {
        assertFalse(DebugOverlay.visible(enabled = false, line = "会话 12ms"))
        assertFalse(DebugOverlay.visible(enabled = true, line = ""))
        assertTrue(DebugOverlay.visible(enabled = true, line = "会话 12ms"))
    }

    @Test
    fun importCoverIsTheNewestMessage() {
        val older = video(chatId = 4L, messageId = 1L, date = 10L)
        val newer = video(chatId = 4L, messageId = 8L, date = 30L)
        val sameDayLaterId = video(chatId = 4L, messageId = 9L, date = 30L)
        assertEquals("4:9", TelegramCatalog.coverMediaKey(listOf(older, newer, sameDayLaterId)))
        assertEquals("", TelegramCatalog.coverMediaKey(emptyList()))
        assertTrue(source("TelegramClient.kt").contains("TelegramCatalog.coverMediaKey"))
    }

    @Test
    fun feedUsesTheCoverAndOverlayRules() {
        val source = source("FeedAdapter.kt")
        assertTrue(source.contains("TelegramSurface.hideCover"))
        assertTrue(source.contains("TelegramSurface.showIncoming"))
        assertTrue(source.contains("TelegramSurface.sameCover"))
        assertTrue(source.contains("DebugOverlay.visible"))
        assertTrue(source.contains("scheduleFrameReveal"))
        assertTrue(source.contains("postOnAnimation"))
        assertTrue(source("TelegramClient.kt").contains("onResolved"))
        assertTrue(source("XFeedEngine.kt").contains("resetRendered"))
        assertTrue(source("FeedActivity.kt").contains("offerTelegramWarmSlot"))
        assertTrue(source.contains("release-before-prepare") || source("FeedActivity.kt").contains("release-before-prepare"))
    }

    private fun video(chatId: Long, messageId: Long, date: Long) = TelegramVideoMessage(
        chatId = chatId,
        messageId = messageId,
        dateUnix = date,
        caption = "",
        width = 0,
        height = 0,
        durationSec = 1,
        mime = "video/mp4",
        albumId = 0L,
        protectedContent = false,
        username = "",
    )

    private fun source(name: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(6) {
            val current = dir ?: return@repeat
            val nested = File(current, "app/src/main/java")
            val local = File(current, "src/main/java")
            val root = when {
                nested.isDirectory -> nested
                local.isDirectory -> local
                else -> null
            }
            if (root != null) {
                val found = root.walkTopDown().firstOrNull { it.isFile && it.name == name }
                if (found != null) return found.readText()
            }
            dir = current.parentFile
        }
        error("$name not found from ${System.getProperty("user.dir")}")
    }
}

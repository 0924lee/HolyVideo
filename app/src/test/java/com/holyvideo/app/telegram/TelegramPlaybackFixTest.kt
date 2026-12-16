package com.holyvideo.app.telegram

import com.holyvideo.app.catalog.QualityTier
import com.holyvideo.app.catalog.SourceVariants
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TelegramPlaybackFixTest {
    @Test
    fun savedLoginDoesNotAuthorizeTheFirstRequest() {
        assertFalse(TelegramRead.requestsAllowed(persistedReady = true, authorizationReady = false))
        assertTrue(TelegramRead.requestsAllowed(persistedReady = true, authorizationReady = true))
        assertFalse(TelegramRead.requestsAllowed(persistedReady = false, authorizationReady = false))
        assertTrue(TelegramRead.missingMessage(404, "Not Found"))
        assertTrue(TelegramRead.missingMessage(400, "MESSAGE_NOT_FOUND"))
        assertFalse(TelegramRead.missingMessage(500, "Connection refused"))
        assertTrue(TelegramRead.sessionNotReady(401, "Unauthorized"))
        assertTrue(TelegramRead.sessionNotReady(400, "AUTHORIZATION_STATE"))
        assertFalse(TelegramRead.sessionNotReady(404, "MESSAGE_NOT_FOUND"))
        assertTrue(TelegramRead.UNREADABLE.contains("没有改目录"))
    }

    @Test
    fun qualitiesComeFromTheMessageAndDoNotInventRungs() {
        val options = TelegramQualities.build(
            listOf(
                TelegramQualityInput(fileId = 7, width = 1920, height = 1080, original = true, expected = 20_000_000),
                TelegramQualityInput(fileId = 8, width = 1280, height = 720, original = false, expected = 8_000_000),
                TelegramQualityInput(fileId = 0, width = 640, height = 360, original = false),
                TelegramQualityInput(fileId = 8, width = 1280, height = 720, original = false, expected = 8_000_000),
            ),
        )
        assertEquals(listOf(7, 8), options.map { it.fileId })
        assertEquals(7, TelegramQualities.select(options, QualityTier.HIGHEST)?.fileId)
        assertEquals(8, TelegramQualities.select(options, QualityTier(QualityTier.SIDE, 720))?.fileId)
        assertEquals("1080p", TelegramQualities.compact(options.first()))
        assertEquals("720p", TelegramQualities.compact(options.last()))
        val variants = TelegramQualities.asVariants(options)
        assertTrue(variants.all { it.url.startsWith("holyvideo-tg://") })
        assertFalse(variants.any { it.url.startsWith("http") })
        assertEquals("原文件", variants.first().label)
        assertEquals(variants.first().url, SourceVariants.choose(variants, QualityTier.HIGHEST)?.url)
        assertNull(SourceVariants.select(variants, QualityTier.HIGHEST))
        val only = TelegramQualities.build(
            listOf(TelegramQualityInput(fileId = 3, width = 1080, height = 1920, original = true)),
        )
        assertEquals(1, only.size)
        val note = SourceVariants.limitation(TelegramQualities.asVariants(only), QualityTier.HIGHEST, telegram = true)
        assertTrue(note.contains("不会编造"))
        assertFalse(note.contains("凭据"))
        val none = SourceVariants.limitation(emptyList(), QualityTier.HIGHEST, telegram = true)
        assertTrue(none.contains("不会编造"))
        val json = TelegramCatalog.document("演示", "demo", -1005L, listOf(sample()))
        assertFalse(json.contains("holyvideo-tg"))
        assertFalse(json.contains("\"file_id\""))
    }

    @Test
    fun currentPlaybackKeepsBytesUntilTheNextItemCanStart() {
        val fileSize = 20_000_000L
        assertFalse(TelegramPlayback.shouldYield(3L * 1024L * 1024L, fileSize, nextReady = false))
        assertTrue(TelegramPlayback.shouldYield(TelegramPlayback.PLAY_AHEAD, fileSize, nextReady = false))
        assertFalse(TelegramPlayback.shouldYield(TelegramPlayback.PLAY_AHEAD, fileSize, nextReady = true))
        assertEquals(8L * 1024L * 1024L, TelegramPlayback.PLAY_AHEAD)
        assertEquals(256L * 1024L, TelegramPlayback.START_PREFIX)
        assertFalse(TelegramPlayback.neighborWarmed(512L * 1024L, fileSize, complete = false))
        assertTrue(TelegramPlayback.neighborWarmed(TelegramPlayback.NEIGHBOR_READY, fileSize, complete = false))
        assertEquals(1L * 1024L * 1024L, TelegramPlayback.NEIGHBOR_READY)
        assertTrue(TelegramPlayback.canStart(
            TelegramFileSnapshot(path = "/cache/tdlib/a", prefix = TelegramPlayback.START_PREFIX, expected = fileSize),
        ))
        assertFalse(TelegramPlayback.canStart(
            TelegramFileSnapshot(path = "/cache/tdlib/a", prefix = 64L * 1024L, expected = fileSize),
        ))
    }

    @Test
    fun prefetchesBorrowABiggerWindowForTheNextItemOnly() {
        val size = 60_000_000L
        assertEquals(TelegramPlayback.NEIGHBOR_PREFIX, TelegramPlayback.downloadLimit(TelegramSlot.Next, size))
        assertEquals(TelegramPlayback.NEIGHBOR_BEHIND_PREFIX, TelegramPlayback.downloadLimit(TelegramSlot.Previous, size))
        assertEquals(TelegramPlayback.NEIGHBOR_BEHIND_PREFIX, TelegramPlayback.downloadLimit(TelegramSlot.Ahead, size))
        assertEquals(0L, TelegramPlayback.downloadLimit(TelegramSlot.Current, size))
        assertEquals(1_000_000L, TelegramPlayback.downloadLimit(TelegramSlot.Previous, 1_000_000L))
    }

    private fun sample(): TelegramVideoMessage = TelegramVideoMessage(
        chatId = -1005L,
        messageId = 42L,
        dateUnix = 1_700_000_000L,
        caption = "演示",
        width = 720,
        height = 1280,
        durationSec = 12,
        mime = "video/mp4",
        albumId = 0L,
        protectedContent = false,
        username = "demo",
    )
}

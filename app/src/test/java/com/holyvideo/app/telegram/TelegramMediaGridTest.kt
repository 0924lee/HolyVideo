package com.holyvideo.app.telegram

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TelegramMediaGridTest {
    @Test
    fun visibleCellsComeBeforeNearbyRows() {
        assertTrue(TelegramMediaGrid.usesGrid(listOf("telegram", "telegram")))
        assertFalse(TelegramMediaGrid.usesGrid(listOf("telegram", "video")))
        assertFalse(TelegramMediaGrid.usesGrid(emptyList()))
        val focus = TelegramMediaGrid.focus(529, firstVisible = 48, lastVisible = 56)
        assertEquals((48..56).toList(), focus.visible)
        assertEquals(47, focus.nearby.first())
        assertTrue(42 in focus.nearby)
        assertFalse(41 in focus.nearby)
        assertFalse(63 in focus.nearby)
        val ordered = focus.ordered()
        assertEquals(focus.visible, ordered.take(focus.visible.size))
        assertEquals(21, ordered.size)
        assertTrue(ordered.size < 40)
        assertTrue(ordered.none { it !in 42..62 })
    }

    @Test
    fun thumbnailsStayBehindThePlayingFileUntilItCanSpareBandwidth() {
        assertEquals(10, TelegramMediaGrid.thumbPriority(onScreen = true, playbackHeld = false))
        assertTrue(TelegramMediaGrid.thumbPriority(onScreen = true, playbackHeld = false) < TelegramPlayback.PRIORITY_YIELD)
        val held = TelegramMediaGrid.thumbPriority(onScreen = true, playbackHeld = true)
        assertTrue(held < TelegramPlayback.PRIORITY_CURRENT)
        assertTrue(held > TelegramPlayback.slotPriority(TelegramSlot.Next, yielding = false, gridOpen = true))
        assertEquals(
            TelegramPlayback.priority(TelegramSlot.Next, yielding = false),
            TelegramPlayback.slotPriority(TelegramSlot.Next, yielding = false, gridOpen = false),
        )
        assertEquals(0L, TelegramPlayback.gridHoldLimit(1024L * 1024L, 20_000_000L, holding = true))
        assertEquals(0L, TelegramPlayback.gridHoldLimit(TelegramPlayback.PLAY_AHEAD, 20_000_000L, holding = false))
        assertEquals(
            TelegramPlayback.PLAY_AHEAD + 2L * 1024L * 1024L,
            TelegramPlayback.gridHoldLimit(TelegramPlayback.PLAY_AHEAD, 50_000_000L, holding = true),
        )
        assertEquals(0L, TelegramPlayback.gridHoldLimit(TelegramPlayback.PLAY_AHEAD, TelegramPlayback.PLAY_AHEAD, holding = true))
    }

    @Test
    fun miniPreviewUpgradesWithoutEnteringTheCatalog() {
        val dir = java.nio.file.Files.createTempDirectory("tg-grid").toFile()
        try {
            val mini = TelegramThumbs.destination(dir, "-1005:7", "jpg")
            val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xD9.toByte())
            mini.writeBytes(jpeg + ByteArray(80))
            assertEquals(ThumbStage.MINI, TelegramThumbs.stage(dir, "-1005:7"))
            TelegramThumbs.noteStill(dir, "-1005:7")
            assertEquals(ThumbStage.STILL, TelegramThumbs.stage(dir, "-1005:7"))
            assertEquals(ThumbStage.NONE, TelegramThumbs.stage(dir, "-1005:8"))
        } finally {
            dir.deleteRecursively()
        }
        val json = TelegramCatalog.document("演示", "demo", -1005L, listOf(sample()))
        assertFalse(json.contains("holyvideo-tg"))
        assertFalse(json.contains("preview_image_url"))
        assertFalse(json.contains("api_hash"))
    }

    private fun sample() = TelegramVideoMessage(
        chatId = -1005L,
        messageId = 7L,
        dateUnix = 1_700_000_000L,
        caption = "格子",
        width = 720,
        height = 1280,
        durationSec = 12,
        mime = "video/mp4",
        albumId = 0L,
        protectedContent = false,
        username = "demo",
    )
}

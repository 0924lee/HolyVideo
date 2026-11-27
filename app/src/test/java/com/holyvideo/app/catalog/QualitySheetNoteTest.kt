package com.holyvideo.app.catalog

import com.holyvideo.app.ui.compose.qualityTierForRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QualitySheetNoteTest {
    private fun http(width: Int, height: Int, rate: Int, name: String) = SourceVariant(
        url = "https://video.example/$name.mp4",
        width = width,
        height = height,
        bitRate = rate,
        contentType = "video/mp4",
    )

    @Test
    fun emptyOneAndManyStayAccurateAndShort() {
        val none = SourceVariants.sheetNote(emptyList(), QualityTier.HIGHEST)
        assertTrue(none.contains("没有可播放的地址"))
        assertFalse(none.contains("http"))

        val only = listOf(http(1280, 720, 2_200_000, "720"))
        val one = SourceVariants.sheetNote(only, QualityTier.HIGHEST)
        assertTrue(one.contains("不会编造"))
        assertFalse(one.contains("720"))

        val many = listOf(
            http(1280, 720, 2_200_000, "720"),
            http(640, 360, 832_000, "360"),
            http(480, 270, 256_000, "270"),
        )
        val note = SourceVariants.sheetNote(many, QualityTier.HIGHEST)
        assertTrue(note.contains("真实地址"))
        assertTrue(note.contains("进度"))
        assertFalse(note.contains("凭据"))
        assertTrue(note.length < 80)

        val missed = SourceVariants.sheetNote(many, QualityTier(QualityTier.SIDE, 1080))
        assertTrue(missed.contains("最接近"))
    }

    @Test
    fun telegramDoesNotInventASecondFile() {
        val empty = SourceVariants.sheetNote(emptyList(), QualityTier.HIGHEST, telegram = true)
        assertTrue(empty.contains("不会编造"))
        val only = SourceVariant("holyvideo-tg://3/1", width = 1080, height = 1920, label = "原文件")
        val one = SourceVariants.sheetNote(listOf(only), QualityTier.HIGHEST, telegram = true)
        assertTrue(one.contains("一个视频文件"))
        assertTrue(one.contains("不会编造"))
        assertFalse(one.contains("holyvideo-tg"))
        val second = SourceVariant("holyvideo-tg://8/1", width = 1280, height = 720)
        val many = SourceVariants.sheetNote(listOf(only, second), QualityTier.HIGHEST, telegram = true)
        assertTrue(many.contains("这条消息里的文件"))
        assertFalse(many.contains("凭据"))
    }

    @Test
    fun oneFileStaysOnTheHighestTierAndAListedFileKeepsItsRow() {
        val only = http(1280, 720, 2_200_000, "720")
        assertEquals(QualityTier.HIGHEST, qualityTierForRow(listOf(only), only))
        val low = http(640, 360, 832_000, "360")
        assertEquals(QualityTier.forVariant(low), qualityTierForRow(listOf(only, low), low))
    }

    @Test
    fun pickingAListedVariantKeepsPositionAndPause() {
        val high = http(1280, 720, 2_200_000, "720")
        val low = http(640, 360, 832_000, "360")
        val paused = PlaybackPlan.switchQuality(listOf(high, low), QualityTier.forVariant(low), 12_000L, true)
        assertEquals(low.url, paused?.url)
        assertEquals(12_000L, paused?.seekMs)
        assertEquals(true, paused?.stayPaused)
        val playing = PlaybackPlan.switchQuality(listOf(high), QualityTier.HIGHEST, 3_000L, false)
        assertEquals(high.url, playing?.url)
        assertEquals(3_000L, playing?.seekMs)
        assertEquals(false, playing?.stayPaused)
    }
}
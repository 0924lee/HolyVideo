package com.holyvideo.app.pikpak

import com.holyvideo.app.catalog.QualityTier
import com.holyvideo.app.catalog.SourceVariant
import com.holyvideo.app.catalog.SourceVariants
import com.holyvideo.app.data.ClipEntity
import com.holyvideo.app.data.canPlay
import com.holyvideo.app.data.playbackUrl
import com.holyvideo.app.player.PlaybackAddress
import com.holyvideo.app.ui.compose.importMotionMs
import com.holyvideo.app.ui.compose.importSwitchMotionMs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PikPakPlaybackAddressTest {
    @Test
    fun importedClipStaysPlayableAndThePlayerOpensTheFileAddress() {
        val ref = PikPakRef("gcid", "file", null, "folder")
        val stream = PikPakPlayback.streamUrl(ref.gcid, ref.fileId, ref.mediaId)
        val clip = clip(ref.mediaKey(), stream)
        assertTrue(clip.canPlay())
        assertEquals("", clip.playbackUrl(QualityTier.HIGHEST))
        assertEquals(stream, PlaybackAddress.resolve(stream, clip.playbackUrl(QualityTier.HIGHEST)))
        assertEquals(stream, PlaybackAddress.resolve("", stream))
    }

    @Test
    fun anXPostWithoutAnMp4StillHasNoPlayerAddress() {
        assertNull(PlaybackAddress.resolve("", ""))
        assertNull(PlaybackAddress.resolve("x://post/1", ""))
        assertEquals(
            "https://cdn.example/a.mp4",
            PlaybackAddress.resolve("", "https://cdn.example/a.mp4"),
        )
    }

    @Test
    fun importMotionMatchesTheTelegramStepAndStopsWhenScaleIsZero() {
        assertEquals(0, importMotionMs(0f))
        assertEquals(0, importMotionMs(-1f))
        assertEquals(220, importMotionMs(1f))
        assertEquals(220, importMotionMs(0.5f))
        assertEquals(0, importSwitchMotionMs(0f))
        assertEquals(0, importSwitchMotionMs(-1f))
        assertEquals(330, importSwitchMotionMs(1f))
        assertEquals(330, importSwitchMotionMs(0.5f))
    }

    private fun clip(mediaKey: String, stream: String) = ClipEntity(
        catalogId = "pack",
        itemKey = "item",
        postId = "post",
        mediaKey = mediaKey,
        account = "aaHCb1AiewNLCuc5",
        postUrl = "",
        caption = "温暖你芯",
        createdAtShanghai = "",
        createdAtEpochMs = 0L,
        possiblySensitive = false,
        mediaType = "pikpak",
        durationMs = 302_000L,
        durationLabel = "5:02",
        width = 1080,
        height = 1920,
        previewImageUrl = "https://thumb.example/cover.jpg",
        mp4Url = "",
        bitRate = 0,
        sortIndex = 0,
        variantsJson = SourceVariants.encode(
            listOf(SourceVariant(stream, 1080, 1920, 0, "video/mp4", "原文件")),
        ),
    )
}

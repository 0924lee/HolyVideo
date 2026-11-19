package com.holyvideo.app.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackFrameTest {
    @Test
    fun portraitClipsFillThePortraitScreen() {
        assertEquals(FrameFit.COVER, PlaybackFrame.fit(1080, 1920, screenLandscape = false))
        assertEquals(FrameFit.COVER, PlaybackFrame.fit(720, 1280, screenLandscape = false))
        assertEquals(FrameFit.COVER, PlaybackFrame.fit(1080, 1080, screenLandscape = false))
    }

    @Test
    fun widescreenClipsStayCompleteInPortrait() {
        assertEquals(FrameFit.CONTAIN, PlaybackFrame.fit(1920, 1080, screenLandscape = false))
        assertEquals(FrameFit.CONTAIN, PlaybackFrame.fit(1280, 720, screenLandscape = false))
        assertEquals(FrameFit.CONTAIN, PlaybackFrame.fit(3840, 2160, screenLandscape = false))
        assertTrue(PlaybackFrame.isWidescreen(1280, 720))
        assertFalse(PlaybackFrame.isWidescreen(720, 1280))
    }

    @Test
    fun landscapeScreenNeverCrops() {
        assertEquals(FrameFit.CONTAIN, PlaybackFrame.fit(1920, 1080, screenLandscape = true))
        assertEquals(FrameFit.CONTAIN, PlaybackFrame.fit(1080, 1920, screenLandscape = true))
        assertEquals(FrameFit.CONTAIN, PlaybackFrame.fit(0, 0, screenLandscape = true))
    }

    @Test
    fun unknownSizeUsesCoverUntilThePlayerReports() {
        assertEquals(FrameFit.COVER, PlaybackFrame.fit(0, 0, screenLandscape = false))
        assertEquals(FrameFit.COVER, PlaybackFrame.fit(1920, 0, screenLandscape = false))
    }

    @Test
    fun rotationTurnsACodedLandscapeFramePortrait() {
        assertEquals(1080 to 1920, PlaybackFrame.displaySize(1920, 1080, 90))
        assertEquals(1080 to 1920, PlaybackFrame.displaySize(1920, 1080, -270))
        assertEquals(1920 to 1080, PlaybackFrame.displaySize(1920, 1080, 180))
        assertEquals(
            FrameFit.COVER,
            PlaybackFrame.fit(
                PlaybackFrame.displaySize(1920, 1080, 90).first,
                PlaybackFrame.displaySize(1920, 1080, 90).second,
                screenLandscape = false,
            ),
        )
    }

    @Test
    fun playingVariantSizeWinsOverTheClipRecord() {
        assertEquals(1280 to 720, PlaybackFrame.resolveSize(3840, 2160, 1280, 720))
        assertEquals(3840 to 2160, PlaybackFrame.resolveSize(3840, 2160, 0, 0))
        assertEquals(0 to 0, PlaybackFrame.resolveSize(0, 0, 0, 720))
    }
}

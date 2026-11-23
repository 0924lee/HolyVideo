package com.holyvideo.app.player

import com.holyvideo.app.catalog.FrameFit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class XFramePlacementTest {
    @Test
    fun containFitsInsideAndCoverFills() {
        val contain = XFramePlacement.size(1000, 2000, 1920, 1080, FrameFit.CONTAIN)
        assertTrue(contain.first <= 1000)
        assertTrue(contain.second <= 2000)
        val cover = XFramePlacement.size(1000, 2000, 1920, 1080, FrameFit.COVER)
        assertTrue(cover.first >= 1000)
        assertTrue(cover.second >= 2000)
    }

    @Test
    fun missingSizeKeepsTheView() {
        assertEquals(1000 to 2000, XFramePlacement.size(1000, 2000, 0, 0, FrameFit.CONTAIN))
    }
}

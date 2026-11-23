package com.holyvideo.app.ui

import com.holyvideo.app.shell.FloatingBarSpec
import com.holyvideo.app.ui.compose.liquid.liquidRimPx
import com.holyvideo.app.ui.compose.liquid.pillDrawScale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Geometry of the short-capsule lens. This does not render glass or sample a video frame. */
class LiquidRimTest {
    @Test
    fun rimStaysInsideAnEighthOfTheCapsule() {
        val density = 3f
        val capsulePx = FloatingBarSpec.CAPSULE_DP * density
        val oldLensPx = 24f * density
        val requestedPx = 8f * density
        val rim = liquidRimPx(capsulePx, requestedPx)
        assertEquals(requestedPx, rim)
        assertTrue(rim <= capsulePx * 0.125f)
        assertTrue(rim < oldLensPx / 2f)
        assertEquals(0f, liquidRimPx(0f, requestedPx))
        val tiny = liquidRimPx(40f, requestedPx)
        assertEquals(5f, tiny)
    }

    @Test
    fun pressedPillCannotGrowPastTheCapsule() {
        val limit = FloatingBarSpec.CAPSULE_DP.toFloat() / FloatingBarSpec.PILL_DP.toFloat() * 0.96f
        assertEquals(1f, pillDrawScale(1f))
        val pressed = pillDrawScale(78f / 56f)
        assertEquals(limit, pressed, 0.001f)
        assertTrue(pressed * FloatingBarSpec.PILL_DP < FloatingBarSpec.CAPSULE_DP)
        assertTrue(pillDrawScale(2f) <= limit)
    }
}

package com.holyvideo.app.ui

import com.holyvideo.app.shell.DockedBarSpec
import com.holyvideo.app.shell.FloatingBarSpec
import com.holyvideo.app.ui.compose.liquid.PILL_PRESS_SCALE
import com.holyvideo.app.ui.compose.liquid.liquidRimPx
import com.holyvideo.app.ui.compose.liquid.pillDrawGutterDp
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
    fun pressedLiquidPillGrowsPastTheCapsuleAndTheGutterHoldsIt() {
        assertEquals(78f / 56f, PILL_PRESS_SCALE, 0.0001f)
        val pressedHeight = FloatingBarSpec.PILL_DP * pillDrawScale(PILL_PRESS_SCALE)
        assertTrue(pressedHeight > FloatingBarSpec.CAPSULE_DP)
        val limit = PILL_PRESS_SCALE / 0.8f
        assertEquals(limit, pillDrawScale(4f), 0.001f)
        assertEquals(1f, pillDrawScale(1f), 0.001f)
        val gutter = pillDrawGutterDp()
        val past = (pressedHeight - FloatingBarSpec.CAPSULE_DP) / 2f
        assertTrue("gutter $gutter must clear the press overflow $past", gutter > past)
        assertTrue(gutter < FloatingBarSpec.CAPSULE_DP)
        val wideCapsule = DockedBarSpec.CAPSULE_DP.toFloat()
        val widePill = DockedBarSpec.PILL_DP.toFloat()
        val wideGutter = pillDrawGutterDp(wideCapsule, widePill)
        val widePressed = widePill * pillDrawScale(PILL_PRESS_SCALE)
        val widePast = (widePressed - wideCapsule) / 2f
        assertTrue("wide gutter $wideGutter must clear $widePast", wideGutter > widePast)
        val density = 3f
        val requestedPx = 8f * density
        val wideRim = liquidRimPx(wideCapsule * density, requestedPx)
        assertTrue(wideRim < requestedPx)
        assertEquals(wideCapsule * density * 0.125f, wideRim, 0.01f)
    }
}

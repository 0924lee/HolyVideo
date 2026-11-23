package com.holyvideo.app.shell

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BarHitTest {
    private val width = 100f
    private val pad = 4f
    private val count = 3
    private val tab = (300f - pad * 2f) / count

    @Test
    fun shortPressUsesTheWholeCellIncludingPaddingPastTheIcon() {
        val iconStart = pad + tab * 0.5f - 12f
        val cases = listOf(
            pad + 2f to 0,
            iconStart to 0,
            pad + tab * 0.9f to 0,
            pad + tab + 2f to 1,
            pad + tab * 1.5f to 1,
            pad + tab * 2f + tab - 3f to 2,
        )
        cases.forEach { (x, cell) ->
            assertEquals(
                "x=$x",
                cell,
                BarHit.indexOnRelease(x, x, slopPx = 8f, tab, 300f, pad, true, count, released = true),
            )
        }
    }

    @Test
    fun dragFollowsTheFingerFromTheDrawnPosition() {
        val tab = 200f
        assertEquals(1f, BarHit.dragIndex(1f, 0f, tab, true, 2f), 0.001f)
        assertEquals(1.1f, BarHit.dragIndex(1f, 20f, tab, true, 2f), 0.001f)
        assertEquals(0.9f, BarHit.dragIndex(1f, -20f, tab, true, 2f), 0.001f)
        assertEquals(0.9f, BarHit.dragIndex(1f, 20f, tab, false, 2f), 0.001f)
        assertEquals(0f, BarHit.dragIndex(0.05f, -40f, tab, true, 2f), 0.001f)
        assertEquals(2f, BarHit.dragIndex(1.9f, 80f, tab, true, 2f), 0.001f)
        val centerGrab = 1.5f
        val firstStep = BarHit.dragIndex(1f, -12f, tab, true, 2f)
        assertTrue(firstStep < 1f)
        assertTrue(kotlin.math.abs(firstStep - centerGrab) > 0.3f)
    }

    @Test
    fun dragPastTheSlopSelectsOnlyTheCellUnderTheFinger() {
        val start = pad + 8f
        val end = pad + tab * 2f + 10f
        assertEquals(
            2,
            BarHit.indexOnRelease(start, end, slopPx = 8f, tab, 300f, pad, true, count, released = true),
        )
        assertEquals(
            0,
            BarHit.indexOnRelease(start, start + 4f, slopPx = 8f, tab, 300f, pad, true, count, released = true),
        )
    }

    @Test
    fun aLostPointerSelectsNothingAndASameFrameUpStillSelects() {
        assertNull(BarHit.indexOnRelease(10f, 10f, 8f, tab, 300f, pad, true, count, released = false))
        assertEquals(false, BarHit.releasedUp(pointerPresent = false, pressed = false))
        assertEquals(true, BarHit.releasedUp(pointerPresent = true, pressed = false))
        assertEquals(false, BarHit.releasedUp(pointerPresent = true, pressed = true))
        val cell = BarHit.indexOnRelease(
            downX = pad + tab + 6f,
            upX = pad + tab + 6f,
            slopPx = 8f,
            tabWidthPx = tab,
            totalWidthPx = 300f,
            paddingPx = pad,
            isLtr = true,
            count = count,
            released = BarHit.releasedUp(pointerPresent = true, pressed = false),
        )
        assertEquals(1, cell)
    }

    @Test
    fun draggedPillSettlesOnItsOwnPositionWithoutSpeedOrGrabOffset() {
        assertEquals(0, BarHit.settleIndex(0.49f, 3))
        assertEquals(1, BarHit.settleIndex(0.5f, 3))
        assertEquals(1, BarHit.settleIndex(1.49f, 3))
        assertEquals(2, BarHit.settleIndex(1.5f, 3))
        assertEquals(1, BarHit.settleIndex(0.5f, 3))
        assertEquals(0, BarHit.settleIndex(-0.2f, 3))
        assertEquals(2, BarHit.settleIndex(2.8f, 3))
        val tab = 228f
        assertEquals(1, BarHit.settleIndex(BarHit.dragIndex(1f, tab * 0.35f, tab, true, 2f), 3))
        assertEquals(2, BarHit.settleIndex(BarHit.dragIndex(1f, tab * 0.65f, tab, true, 2f), 3))
        assertEquals(0, BarHit.settleIndex(BarHit.dragIndex(1f, -tab * 0.65f, tab, true, 2f), 3))
        assertEquals(1, BarHit.settleIndex(BarHit.dragIndex(1f, -tab * 0.5f, tab, true, 2f), 3))
        assertEquals(1, BarHit.settleIndex(BarHit.dragIndex(1f, -tab * 0.35f, tab, false, 2f), 3))
        assertEquals(2, BarHit.settleIndex(BarHit.dragIndex(1.4f, tab * 0.2f, tab, true, 2f), 3))
        assertEquals(1, BarHit.settleIndex(BarHit.dragIndex(1.4f, -tab * 0.2f, tab, true, 2f), 3))
        val continued = BarHit.dragIndex(1.4f, -12f, tab, true, 2f)
        assertTrue(continued < 1.4f)
        assertTrue(continued > 1.3f)
    }

    @Test
    fun rightToLeftMirrorsTheCell() {
        val x = pad + 8f
        assertEquals(0, BarHit.cellIndex(x, tab, 300f, pad, isLtr = true, count))
        assertEquals(2, BarHit.cellIndex(x, tab, 300f, pad, isLtr = false, count))
    }
}

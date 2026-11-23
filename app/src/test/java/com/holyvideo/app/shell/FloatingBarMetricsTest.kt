package com.holyvideo.app.shell

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FloatingBarMetricsTest {
    @Test
    fun threeTabsKeepTheFourTabItemWidthAndCenter() {
        val wide = FloatingBarMetrics.phone(411f)
        assertEquals(76f, wide.itemDp, 0.01f)
        assertEquals(4f, wide.innerDp, 0.01f)
        assertEquals(76f * 3f + 8f, wide.capsuleDp, 0.01f)
        assertEquals((411f - wide.capsuleDp) / 2f, wide.sideDp, 0.01f)
        assertTrue(wide.sideDp > FloatingBarSpec.SIDE_DP)
        val scaled = 0.75f * (411f - FloatingBarSpec.SIDE_DP * 2)
        assertTrue(kotlin.math.abs(wide.capsuleDp - scaled) > 1f)
    }

    @Test
    fun aNarrowScreenShrinksItemsAndKeepsTheInnerInset() {
        val narrow = FloatingBarSpec.metrics(3, 320f, 0f)
        val reference = FloatingBarSpec.referenceItemDp(320f, 0f)
        assertEquals(reference, narrow.itemDp, 0.01f)
        assertEquals((320f - 28f * 2f - 4f * 2f) / 4f, reference, 0.01f)
        assertEquals(4f, narrow.innerDp, 0.01f)
        assertEquals(reference * 3f + 8f, narrow.capsuleDp, 0.01f)
        assertTrue(narrow.capsuleDp < 320f)
        assertEquals((320f - narrow.capsuleDp) / 2f, narrow.sideDp, 0.01f)
    }

    @Test
    fun aLargeLabelGrowsItemsUntilTheScreenRunsOut() {
        val grown = FloatingBarSpec.metrics(3, 480f, 90f)
        assertEquals(90f, grown.itemDp, 0.01f)
        assertEquals(90f * 3f + 8f, grown.capsuleDp, 0.01f)
        val squeezed = FloatingBarSpec.metrics(3, 360f, 90f)
        assertEquals((360f - 28f * 2f - 8f) / 4f, squeezed.itemDp, 0.01f)
        assertTrue(squeezed.itemDp < 90f)
        assertEquals(4f, squeezed.innerDp, 0.01f)
    }

    @Test
    fun iconAndTypeStayOnTheReferenceSizes() {
        assertEquals(24, FloatingBarSpec.ICON_DP)
        assertEquals(11, FloatingBarSpec.LABEL_SP)
        assertEquals(14, FloatingBarSpec.LABEL_LINE_SP)
        assertEquals(1, FloatingBarSpec.LABEL_GAP_DP)
        assertEquals(64, FloatingBarSpec.CAPSULE_DP)
        assertEquals(56, FloatingBarSpec.PILL_DP)
        assertEquals(8, FloatingBarSpec.bottomGapDp(24))
        assertEquals(28, FloatingBarSpec.bottomGapDp(0))
    }
}

private object FloatingBarMetrics {
    fun phone(widthDp: Float) = FloatingBarSpec.metrics(3, widthDp, 0f)
}

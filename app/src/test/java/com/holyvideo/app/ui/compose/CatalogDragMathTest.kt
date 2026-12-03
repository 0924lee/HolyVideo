package com.holyvideo.app.ui.compose

import org.junit.Assert.assertEquals
import org.junit.Test

class CatalogDragMathTest {
    @Test
    fun insertUsesLayoutMidsAndCanLandAtEitherEnd() {
        val ids = listOf("a", "b", "c")
        val tops = mapOf("a" to 0f, "b" to 100f, "c" to 200f)
        val heights = mapOf("a" to 100f, "b" to 100f, "c" to 100f)
        val mids = CatalogDragMath.otherMids(ids, "b", tops, heights)
        assertEquals(listOf(50f, 250f), mids)
        assertEquals(0, CatalogDragMath.insertIndex(10f, mids))
        assertEquals(1, CatalogDragMath.insertIndex(80f, mids))
        assertEquals(2, CatalogDragMath.insertIndex(400f, mids))
        assertEquals(listOf("b", "a", "c"), CatalogDragMath.order(ids, "b", 0))
        assertEquals(listOf("a", "c", "b"), CatalogDragMath.order(ids, "b", 2))
        val shifts = CatalogDragMath.shifts(ids, "b", 2, heights)
        assertEquals(0f, shifts.getValue("a"))
        assertEquals(-100f, shifts.getValue("c"))
        assertEquals(100f, shifts.getValue("b"))
    }

    @Test
    fun insertFollowsTheShiftedVisualMidpoint() {
        val ids = listOf("a", "b", "c")
        val tops = mapOf("a" to 0f, "b" to 100f, "c" to 200f)
        val heights = mapOf("a" to 100f, "b" to 100f, "c" to 100f)
        val shifted = CatalogDragMath.visualMids(ids, "b", slot = 2, tops, heights)
        assertEquals(listOf(50f, 150f), shifted)
        assertEquals(2, CatalogDragMath.insertIndex(180f, shifted))
        assertEquals(1, CatalogDragMath.insertIndex(140f, shifted))
        val layout = CatalogDragMath.otherMids(ids, "b", tops, heights)
        assertEquals(1, CatalogDragMath.insertIndex(180f, layout))
    }
}

package com.holyvideo.app.ui.compose

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class DeveloperWallGeometryTest {
    @Test
    fun emptyAndOneAndManyStayInsideTheCluster() {
        val empty = developerWallGeometry(0, avatarSize = 56f, gap = 6f)
        assertTrue(empty.centers.isEmpty())
        val one = developerWallGeometry(1, 56f, 6f)
        assertEquals(1, one.centers.size)
        assertEquals(Offset.Zero, one.centers.single())
        val many = developerWallGeometry(24, 56f, 6f)
        assertEquals(24, many.centers.size)
        many.centers.forEach { center ->
            assertTrue(abs(center.x) <= many.contentSize.width)
            assertTrue(abs(center.y) <= many.contentSize.height)
        }
        val limit = many.panLimit(Size(200f, 200f), scale = 1f)
        assertTrue(limit.x > 0f || limit.y > 0f)
        val fitted = constrainWallOffset(Offset(10_000f, -10_000f), many.panLimit(Size(400f, 400f), 1f))
        val cap = many.panLimit(Size(400f, 400f), 1f)
        assertTrue(abs(fitted.x) <= cap.x + 0.1f)
        assertTrue(abs(fitted.y) <= cap.y + 0.1f)
    }

    @Test
    fun zoomStaysInsideTheWallBounds() {
        assertEquals(DeveloperWallMinZoom, developerWallZoom(0.6f, 0.1f), 0.001f)
        assertEquals(DeveloperWallMaxZoom, developerWallZoom(2f, 4f), 0.001f)
        assertEquals(1.5f, developerWallZoom(1f, 1.5f), 0.001f)
    }

    @Test
    fun tapPinchAndVerticalDragStayDistinct() {
        assertEquals(WallGesture.Tap, classifyWallGesture(1, Offset(2f, 2f), slop = 8f, verticalLimit = 0f, verticalOffset = 0f))
        assertEquals(WallGesture.Pinch, classifyWallGesture(2, Offset(1f, 1f), slop = 8f, verticalLimit = 0f, verticalOffset = 0f))
        assertEquals(
            WallGesture.YieldScroll,
            classifyWallGesture(1, Offset(0f, 40f), slop = 8f, verticalLimit = 0f, verticalOffset = 0f),
        )
        assertEquals(
            WallGesture.Pan,
            classifyWallGesture(1, Offset(40f, 4f), slop = 8f, verticalLimit = 0f, verticalOffset = 0f),
        )
        assertEquals(
            WallGesture.Pan,
            classifyWallGesture(1, Offset(0f, 40f), slop = 8f, verticalLimit = 100f, verticalOffset = 0f),
        )
        assertEquals(
            WallGesture.YieldScroll,
            classifyWallGesture(1, Offset(0f, 40f), slop = 8f, verticalLimit = 100f, verticalOffset = 100f),
        )
    }

    @Test
    fun wordmarkUsesHolyVideoAndDeveloperCharacters() {
        assertEquals(listOf("HOLY", "VIDEO"), developerWordmarkLines())
        assertEquals(listOf("0", "9", "2", "4", "l", "e", "e"), wordmarkCharacters(listOf("0924lee")))
        assertTrue(wordmarkCharacters(listOf("name with spaces")).none { it.contains(" ") })
        val limit = wordmarkPanLimit(androidx.compose.ui.unit.IntSize(260, 100), zoom = 1f)
        assertEquals(0f, limit.y, 0.1f)
        assertTrue(wordmarkPanLimit(androidx.compose.ui.unit.IntSize(260, 100), zoom = 4f).y > 0f)
    }
}

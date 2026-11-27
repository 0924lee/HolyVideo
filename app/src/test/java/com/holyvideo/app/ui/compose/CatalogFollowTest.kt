package com.holyvideo.app.ui.compose

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CatalogFollowTest {
    @Test
    fun aNewerRequestDropsThePageACancelledScrollWouldSettleOn() {
        val follow = CatalogFollow(start = 1)
        val first = follow.request(0)
        val second = follow.request(1)
        assertEquals(false, follow.isCurrent(first))
        assertEquals(true, follow.isCurrent(second))
        follow.beginGesture()
        follow.request(0)
        assertNull(follow.gestureSettled(1))
        assertEquals(0, follow.requested)
    }

    @Test
    fun aSwipePublishesOnlyWhenNoBarRequestArrivedAfterItBegan() {
        val follow = CatalogFollow(start = 0)
        follow.beginGesture()
        assertEquals(true, follow.ownsGesture())
        assertEquals(1, follow.gestureSettled(1))
        assertEquals(false, follow.ownsGesture())
        assertEquals(1, follow.requested)
        assertNull(follow.gestureSettled(0))
    }

    @Test
    fun aProgrammaticSettleDoesNotPublish() {
        val follow = CatalogFollow(start = 1)
        follow.request(0)
        assertNull(follow.gestureSettled(0))
        assertNull(follow.gestureSettled(1))
        assertEquals(0, follow.requested)
    }
}

package com.holyvideo.app.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedWarmPlanTest {
    @Test
    fun directionalNeighborsComeFirstOnBothSides() {
        assertEquals(listOf(4, 2, 5, 1, 6, 0), FeedWarmPlan.neighborhood(3, 7, direction = 1, radius = 3))
        assertEquals(listOf(2, 4, 1, 5, 0, 6), FeedWarmPlan.neighborhood(3, 7, direction = -1, radius = 3))
    }

    @Test
    fun neighborhoodStaysInsideTheList() {
        assertEquals(listOf(1, 2), FeedWarmPlan.neighborhood(0, 3, direction = 1, radius = 3))
        assertEquals(listOf(1, 0), FeedWarmPlan.neighborhood(2, 3, direction = 1, radius = 3))
        assertTrue(FeedWarmPlan.neighborhood(0, 0, direction = 1, radius = 3).isEmpty())
        assertTrue(FeedWarmPlan.neighborhood(5, 3, direction = 1, radius = 3).isEmpty())
    }
}

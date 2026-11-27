package com.holyvideo.app.data

import org.junit.Assert.assertEquals
import org.junit.Test

class CatalogBackgroundStoreTest {
    @Test
    fun sampleSizeKeepsTheLongEdgeNearTheCap() {
        assertEquals(1, CatalogBackgroundStore.sampleSize(1000, 800))
        assertEquals(1, CatalogBackgroundStore.sampleSize(2048, 1080))
        assertEquals(2, CatalogBackgroundStore.sampleSize(4000, 3000))
        assertEquals(4, CatalogBackgroundStore.sampleSize(5000, 3000))
        assertEquals(8, CatalogBackgroundStore.sampleSize(10000, 8000))
        assertEquals(1, CatalogBackgroundStore.sampleSize(0, 100))
    }
}

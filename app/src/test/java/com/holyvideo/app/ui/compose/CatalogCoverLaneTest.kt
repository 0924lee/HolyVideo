package com.holyvideo.app.ui.compose

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogCoverLaneTest {
    @Test
    fun laneKeepsAReadableTextColumn() {
        val wide = catalogCoverSide(360.dp)
        assertTrue("wide lane $wide", wide in 120.dp..180.dp)
        assertTrue(360.dp - wide >= 168.dp)

        val phone = catalogCoverSide(320.dp)
        assertTrue(phone <= 320.dp * 0.42f)
        assertTrue(320.dp - phone >= 168.dp)

        val narrow = catalogCoverSide(220.dp)
        assertTrue(narrow > 48.dp)
        assertTrue(220.dp - narrow >= 120.dp)
        assertTrue(catalogCoverSide(0.dp) == 0.dp)
    }

    @Test
    fun playStaysOnTheRowUntilFourWidthsDoNotFit() {
        val four = listOf(80, 80, 80, 80)
        assertTrue(catalogPlayFits(80 * 4 + 4 * 3, four, 4))
        assertFalse(catalogPlayFits(80 * 4 + 4 * 3 - 1, four, 4))
        assertFalse(catalogPlayFits(0, four, 4))
        assertTrue(catalogPlayFits(10, listOf(80, 80, 80), 4))
    }
}

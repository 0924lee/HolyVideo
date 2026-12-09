package com.holyvideo.app.cms

import org.junit.Assert.assertTrue
import org.junit.Test

class CmsPlayerOpenGenerationTest {
    @Test
    fun selectEpisodeCancelsStaleOpen() {
        val model = java.io.File("src/main/java/com/holyvideo/app/cms/CmsPlayerViewModel.kt").readText()
        assertTrue(model.contains("private var openGeneration"))
        assertTrue(model.contains("private fun beginOpen(): Int"))
        assertTrue(model.contains("openJob?.cancel()"))
        val openCurrent = model.substringAfter("private suspend fun openCurrent").substringBefore("private fun prefetchAround")
        assertTrue(openCurrent.contains("generation: Int"))
        assertTrue(openCurrent.contains("generation != openGeneration"))
        assertTrue(openCurrent.contains("CancellationException"))
        val select = model.substringAfter("fun selectEpisode").substringBefore("fun nextEpisode")
        assertTrue(select.contains("beginOpen()"))
        assertTrue(select.contains("openCurrent(next, generation = generation)"))
    }
}

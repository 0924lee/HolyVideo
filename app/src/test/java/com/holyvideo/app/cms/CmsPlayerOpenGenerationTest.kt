package com.holyvideo.app.cms

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CmsPlayerOpenGenerationTest {
    @Test
    fun selectEpisodeCancelsStaleOpen() {
        val model = java.io.File("src/main/java/com/holyvideo/app/cms/CmsPlayerViewModel.kt").readText()
        assertTrue(model.contains("private var openGeneration"))
        assertTrue(model.contains("private fun beginOpen("))
        assertTrue(model.contains("openJob?.cancel()"))
        val openCurrent = model.substringAfter("private suspend fun openCurrent").substringBefore("private fun prefetchAround")
        assertTrue(openCurrent.contains("generation: Int"))
        assertTrue(openCurrent.contains("generation != openGeneration"))
        assertTrue(openCurrent.contains("CancellationException"))
        val select = model.substringAfter("fun selectEpisode").substringBefore("fun nextEpisode")
        assertTrue(select.contains("beginOpen(keepWarmEpisode = index)"))
        assertTrue(select.contains("openCurrentOrRetry(next, generation = generation)"))
        assertTrue(select.contains("standbyAdoptPending"))
        assertTrue(select.contains("standbyPreparing == index"))
        // Cold episode open must pause (keep last frame), not stop() which clears the surface.
        assertTrue(select.contains("playback.pause()"))
        assertFalse(select.contains("playback.player.stop()"))
        // Must adopt even after prepareStandby's job finished (open returned, not yet BUFFERING).
        assertFalse(select.contains("standbyJob?.isActive == true"))
        val idle = model.substringAfter("fun onEpisodePagerIdle").substringBefore("fun nextEpisode")
        assertTrue(idle.contains("scheduleStandby(loaded)"))
        assertFalse(idle.contains("STATE_READY"))
        val schedule = model.substringAfter("private fun scheduleStandby").substringBefore("private suspend fun prepareStandby")
        assertTrue(schedule.contains("if (standbyPreparing == next) return"))
        assertFalse(schedule.contains("standbyJob?.isActive == true"))
        val prepare = model.substringAfter("private suspend fun prepareStandby").substringBefore("private fun publishStandbyIfPrepared")
        assertTrue(prepare.contains("standbyStillWanted"))
        assertFalse(prepare.contains("if (generation != openGeneration) return"))
        val watchdog = model.substringAfter("private fun armOpenWatchdog").substringBefore("private fun armPromotedWatchdog")
        assertTrue(watchdog.contains("watchdogHasProgress"))
        assertTrue(watchdog.contains("OPEN_WATCHDOG_PROGRESS_CAP_MS"))
        assertTrue(watchdog.contains("OPEN_WATCHDOG_STALL_MS"))
        assertTrue(watchdog.contains("sliceMs"))
        assertTrue(watchdog.contains("bufferedPosition"))
        val promoted = model.substringAfter("private fun armPromotedWatchdog").substringBefore("private suspend fun openCurrentOrRetry")
        assertTrue(promoted.contains("healthyPlaySlices"))
        assertFalse(promoted.trimStart().startsWith("if (playback.player.isPlaying) return"))
        assertTrue(promoted.contains("scheduleSilentRetry"))
    }

    @Test
    fun standbyAdoptFallsBackToColdOpen() {
        val model = java.io.File("src/main/java/com/holyvideo/app/cms/CmsPlayerViewModel.kt").readText()
        assertTrue(model.contains("armStandbyAdoptTimeout"))
        assertTrue(model.contains("STANDBY_ADOPT_TIMEOUT_MS"))
        assertTrue(model.contains("CmsPlayPreheat"))
        val adopt = model.substringAfter("private fun armStandbyAdoptTimeout").substringBefore("private fun armOpenWatchdog")
        assertTrue(adopt.contains("openCurrentOrRetry"))
        assertTrue(adopt.contains("standbyAdoptPending = false"))
    }


    @Test
    fun autoNextPagerJumpDefersFrontSurfaceSync() {
        val screen = java.io.File("src/main/java/com/holyvideo/app/ui/compose/CmsPlayerScreen.kt").readText()
        assertTrue(screen.contains("CmsEpisodeAttach.canSyncFront"))
        assertTrue(screen.contains("pager.setCurrentItem(safe, false)"))
        // Must not sync frontSlot while pager still shows the previous episode.
        val update = screen.substringAfter("update = { pager ->").substringBefore("onRelease =")
        assertTrue(update.contains("canSyncFront"))
        assertTrue(update.indexOf("canSyncFront") < update.indexOf("pager.setCurrentItem(safe, false)"))
        assertTrue(update.contains("pages.syncVisibleAttachments(pager)"))
        assertTrue(update.contains("model.onEpisodePagerIdle()"))
    }

}

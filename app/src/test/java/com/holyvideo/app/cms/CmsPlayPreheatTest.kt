package com.holyvideo.app.cms

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CmsPlayPreheatTest {
    @Test
    fun detailScreenWarmsBeforeLaunch() {
        val browse = java.io.File("src/main/java/com/holyvideo/app/ui/compose/CmsBrowseScreens.kt").readText()
        assertTrue(browse.contains("CmsPlayPreheat.preheatEpisode"))
        assertTrue(browse.contains("Warm the continue-play"))
        assertTrue(browse.contains("Dispatchers.IO"))
        assertTrue(browse.contains("withContext(Dispatchers.IO)"))
        // The play tap must not claim the URL: it launches a warm right after, and that
        // warm (or the detail auto-warm) would be skipped / cancelled by its own tap.
        assertFalse(browse.contains("CmsPlayPreheat.playerTaking"))
        val preheat = java.io.File("src/main/java/com/holyvideo/app/cms/CmsPlayPreheat.kt").readText()
        assertTrue(preheat.contains("CmsMediaHeadCache.warm") || preheat.contains("CmsCencSessions.warm"))
        assertTrue(preheat.contains("resolveOrRun"))
        assertTrue(preheat.contains("CmsTransfer.suppressing"))
        assertTrue(preheat.contains("playerTaking"))
        assertTrue(preheat.contains("warming.putIfAbsent"))
        assertTrue(preheat.contains("awaitWarmHead"))
        val model = java.io.File("src/main/java/com/holyvideo/app/cms/CmsPlayerViewModel.kt").readText()
        val resolve = model.substringAfter("private suspend fun resolveLazy").substringBefore("private fun flushPendingSeek")
        assertTrue(resolve.contains("CmsPlayPreheat.peek"))
        assertTrue(resolve.contains("CmsPlayPreheat.resolveOrRun"))
        val http = java.io.File("src/main/java/com/holyvideo/app/cms/CmsHttpDataSourceFactory.kt").readText()
        assertTrue(http.contains("CmsPlayPreheat.playerTaking"))
    }

    @Test
    fun warmBytesDoNotInflatePlayerThroughput() {
        CmsTransfer.reset()
        CmsTransfer.note(100_000, 1_000L)
        assertTrue(CmsTransfer.throughput.perSecond(1_000L) != null)
        CmsTransfer.reset()
        CmsTransfer.suppressing {
            CmsTransfer.note(100_000, 2_000L)
        }
        assertTrue(CmsTransfer.throughput.perSecond(2_000L) == null)
        CmsTransfer.note(50_000, 3_000L)
        assertTrue(CmsTransfer.throughput.perSecond(3_000L) != null)
    }

    @Test
    fun playerTakingBlocksNewWarmOwnershipCheck() {
        val url = "https://example.test/play-preheat-owned.mp4"
        assertFalse(CmsPlayPreheat.playerOwns(url))
        CmsPlayPreheat.playerTaking(url)
        assertTrue(CmsPlayPreheat.playerOwns(url))
    }

    @Test
    fun playerSessionEndReleasesClaimedUrls() {
        val session = Any()
        val url = "https://example.test/play-preheat-session-end.mp4"
        CmsPlayPreheat.playerSessionStarted(session)
        CmsPlayPreheat.playerTaking(url)
        assertTrue(CmsPlayPreheat.playerOwns(url))
        CmsPlayPreheat.playerSessionEnded(session)
        assertFalse(CmsPlayPreheat.playerOwns(url))
    }

    @Test
    fun playerSessionEndKeepsUrlClaimedByAnotherLivePlayer() {
        val first = Any()
        val second = Any()
        val url = "https://example.test/play-preheat-two-players.mp4"
        CmsPlayPreheat.playerSessionStarted(first)
        CmsPlayPreheat.playerSessionStarted(second)
        CmsPlayPreheat.playerTaking(url)
        CmsPlayPreheat.playerSessionEnded(first)
        assertTrue(CmsPlayPreheat.playerOwns(url))
        CmsPlayPreheat.playerReleased(url)
        assertTrue(CmsPlayPreheat.playerOwns(url))
        CmsPlayPreheat.playerSessionEnded(second)
        assertFalse(CmsPlayPreheat.playerOwns(url))
    }

    @Test
    fun exoDataSourcesClaimAndPlayerViewModelReleases() {
        val cenc = java.io.File("src/main/java/com/holyvideo/app/cms/CmsCencDataSource.kt").readText()
        assertTrue(cenc.contains("CmsPlayPreheat.playerTaking(url)"))
        val model = java.io.File("src/main/java/com/holyvideo/app/cms/CmsPlayerViewModel.kt").readText()
        val cleared = model.substringAfter("override fun onCleared()").substringBefore("private enum class")
        assertTrue(cleared.contains("CmsPlayPreheat.playerSessionEnded(this)"))
        assertTrue(model.contains("CmsPlayPreheat.playerSessionStarted(this)"))
    }

    @Test
    fun openCurrentAwaitsWarmHeadBeforeExoOpen() {
        val model = java.io.File("src/main/java/com/holyvideo/app/cms/CmsPlayerViewModel.kt").readText()
        val openCurrent = model.substringAfter("private suspend fun openCurrent").substringBefore("private fun prefetchAround")
        assertTrue(openCurrent.contains("CmsPlayPreheat.awaitWarmHead"))
        assertTrue(openCurrent.contains("OPEN_WARM_HEAD_WAIT_MS"))
        assertTrue(openCurrent.contains("CmsPlayPreheat.kickWarmMedia"))
        // Wait cue before plugin resolve so the first cold open is not a blank black page.
        val beforeResolve = openCurrent.substringBefore("resolveLazy")
        assertTrue(beforeResolve.contains("markWait(CmsWaitEvent.Open)"))
    }

    @Test
    fun awaitWarmHeadReturnsWhenPrefixCached() {
        val url = "https://example.test/await-warm-head.m3u8"
        CmsRangeCache.put(url, 0L, "#EXTM3U\n".toByteArray(), null, "application/vnd.apple.mpegurl")
        try {
            assertTrue(CmsPlayPreheat.warmHeadReady(url))
            assertTrue(CmsPlayPreheat.awaitWarmHead(url, 500L))
        } finally {
            CmsRangeCache.clear()
        }
    }

    @Test
    fun awaitWarmHeadReturnsFalseWhenNothingWarming() {
        val url = "https://example.test/await-warm-missing.m3u8"
        assertFalse(CmsPlayPreheat.warmHeadReady(url))
        assertFalse(CmsPlayPreheat.awaitWarmHead(url, 200L))
    }
}

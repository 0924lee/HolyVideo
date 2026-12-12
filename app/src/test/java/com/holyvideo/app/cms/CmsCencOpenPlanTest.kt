package com.holyvideo.app.cms

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class CmsCencOpenPlanTest {
    @Test
    fun moovCompleteUsesPrefixIndexNotWholeFile() {
        val layout = CmsMp4Cenc.Layout.MoovComplete(start = 8L, end = 40_000L)
        val material = CmsCencOpenPlan.material(layout, probeBytes = 512 * 1024, totalLength = 12_000_000L)
        assertTrue(material is CmsCencOpenPlan.Material.PrefixIndex)
        assertEquals(40_000L, (material as CmsCencOpenPlan.Material.PrefixIndex).endExclusive)
    }

    @Test
    fun tinyProbeWholeObjectStillWholeFile() {
        val layout = CmsMp4Cenc.Layout.MoovComplete(start = 8L, end = 900L)
        val material = CmsCencOpenPlan.material(layout, probeBytes = 2_000, totalLength = 2_000L)
        assertTrue(material is CmsCencOpenPlan.Material.WholeFile)
    }

    @Test
    fun needMoovAtEndUsesMoovSlice() {
        val layout = CmsMp4Cenc.Layout.NeedMoovRange(start = 9_000_000L, endExclusive = 9_200_000L)
        val material = CmsCencOpenPlan.material(layout, probeBytes = 512 * 1024, totalLength = 10_000_000L)
        val slice = material as CmsCencOpenPlan.Material.MoovSliceIndex
        assertEquals(9_000_000L, slice.start)
        assertEquals(9_200_000L, slice.endExclusive)
    }

    @Test
    fun fragmentedOverLimitThrows() {
        try {
            CmsCencOpenPlan.material(
                CmsMp4Cenc.Layout.Fragmented,
                probeBytes = 512 * 1024,
                totalLength = CmsCencOpenPlan.WHOLE_FILE_LIMIT + 1,
            )
            fail("expected limit error")
        } catch (error: IllegalStateException) {
            assertTrue(error.message!!.contains("上限"))
        }
    }

    @Test
    fun warmIndicesPreferAheadThenBehindUpToRadiusTwo() {
        assertEquals(listOf(3, 4, 1, 0), CmsCencOpenPlan.warmIndices(current = 2, episodeCount = 5, ahead = 2, behind = 2))
        assertEquals(listOf(1), CmsCencOpenPlan.warmIndices(current = 0, episodeCount = 2, ahead = 2, behind = 2))
        assertEquals(emptyList<Int>(), CmsCencOpenPlan.warmIndices(current = 0, episodeCount = 1, ahead = 2, behind = 2))
    }

    @Test
    fun warmIndicesDefaultAheadSixBehindTwo() {
        assertEquals(
            listOf(3, 4, 5, 6, 7, 8, 1, 0),
            CmsCencOpenPlan.warmIndices(current = 2, episodeCount = 10),
        )
        assertEquals(CmsCencOpenPlan.WARM_AHEAD, 6)
        assertEquals(CmsCencOpenPlan.WARM_BEHIND, 2)
        assertEquals(8L * 1024L * 1024L, CmsCencOpenPlan.WARM_HEAD_BYTES)
        assertEquals(1, CmsCencOpenPlan.WARM_CONCURRENCY)
    }

    @Test
    fun warmMediaTargetsSkipNextAndKeepPriorityOrder() {
        // Next (3) is skipped for standby; remaining ahead then behind.
        assertEquals(
            listOf(4, 5, 6, 7, 8, 1, 0),
            CmsCencOpenPlan.warmMediaTargets(current = 2, episodeCount = 10),
        )
        assertEquals(
            listOf(3, 4, 5, 6, 7, 8, 1, 0),
            CmsCencOpenPlan.warmMediaTargets(current = 2, episodeCount = 10, skipNext = false),
        )
        // On the last episode there is no next to skip.
        assertEquals(
            listOf(8, 7),
            CmsCencOpenPlan.warmMediaTargets(current = 9, episodeCount = 10),
        )
        // Priority after skipping next: farther ahead, then behind.
        assertEquals(
            listOf(3, 0),
            CmsCencOpenPlan.warmMediaTargets(current = 1, episodeCount = 5, ahead = 2, behind = 1),
        )
        assertEquals(
            listOf(2, 3, 0),
            CmsCencOpenPlan.warmMediaTargets(
                current = 1,
                episodeCount = 5,
                ahead = 2,
                behind = 1,
                skipNext = false,
            ),
        )
    }

    @Test
    fun warmOutOfWindowDropsRolledAwayIndices() {
        assertEquals(
            listOf(1, 9),
            CmsCencOpenPlan.warmOutOfWindow(
                active = listOf(3, 4, 1, 9),
                window = listOf(3, 4, 5, 2),
            ),
        )
        assertEquals(
            emptyList<Int>(),
            CmsCencOpenPlan.warmOutOfWindow(active = listOf(3, 4), window = listOf(3, 4, 5)),
        )
    }

    @Test
    fun openSpanLengthIgnoresFetchChunk() {
        // ExoPlayer left length unset: report the whole remainder, not OPEN_CHUNK.
        assertEquals(
            10_000_000L,
            CmsCencOpenPlan.openSpanLength(0L, -1L, 10_000_000L),
        )
        assertEquals(
            8_000_000L,
            CmsCencOpenPlan.openSpanLength(2_000_000L, -1L, 10_000_000L),
        )
        assertEquals(
            1_000_000L,
            CmsCencOpenPlan.openSpanLength(0L, 1_000_000L, 10_000_000L),
        )
        assertTrue(CmsCencOpenPlan.openSpanLength(0L, -1L, 10_000_000L) > CmsCencSessions.OPEN_CHUNK)
    }

    @Test
    fun cencDataSourceRefillsInsteadOfEofAtChunk() {
        val source = java.io.File("src/main/java/com/holyvideo/app/cms/CmsCencDataSource.kt").readText()
        assertTrue(source.contains("fillMemory"))
        assertTrue(source.contains("openSpanLength"))
        // Must not return the fetch chunk as the open() length.
        assertTrue(!source.contains("remaining = clear.size.toLong()"))
        assertTrue(source.contains("remaining = span"))
    }

    @Test
    fun networkPlaylistIsRegisteredForLookahead() {
        val http = java.io.File("src/main/java/com/holyvideo/app/cms/CmsHttpDataSourceFactory.kt").readText()
        assertTrue(http.contains("maybeBufferPlaylist"))
        assertTrue(http.contains("rememberPlaylist"))
        assertTrue(http.contains("CmsHlsPreheat.onAssetAccess"))
        val model = java.io.File("src/main/java/com/holyvideo/app/cms/CmsPlayerViewModel.kt").readText()
        assertTrue(model.contains("showPoster: Boolean = false"))
        assertTrue(model.contains("showPoster = showPoster"))
        assertFalse(model.substring(model.indexOf("private fun publish"), model.indexOf("private fun publish")+500).contains("settings.coverPreviews"))
    }

    @Test
    fun httpWarmContinuesPastCachedPrefix() {
        val http = java.io.File("src/main/java/com/holyvideo/app/cms/CmsHttpDataSourceFactory.kt").readText()
        assertTrue(http.contains("openNetworkContinue"))
        assertTrue(http.contains("warmUrl"))
        assertTrue(http.contains("LENGTH_UNSET"))
        val range = java.io.File("src/main/java/com/holyvideo/app/cms/CmsRangeCache.kt").readText()
        assertTrue(range.contains("MAX_BYTES = 512"))
        assertTrue(range.contains("MAX_ITEMS = 2048"))
        assertTrue(range.contains("MAX_SLICE_BYTES = 32"))
    }

    @Test
    fun sessionSourceUsesOpenPlanAndHeadCache() {
        val source = java.io.File("src/main/java/com/holyvideo/app/cms/CmsCencDataSource.kt").readText()
        assertTrue(source.contains("CmsCencOpenPlan.material"))
        assertTrue(source.contains("PrefixIndex"))
        assertTrue(source.contains("headClear"))
        assertTrue(source.contains("fun warm("))
        // Must not reintroduce the old "always fetch whole file when length <= 32MB" branch.
        assertTrue(!source.contains("else if (length <= WHOLE_FILE_LIMIT)"))
    }

    @Test
    fun viewModelWarmsNeighborsOnReady() {
        val model = java.io.File("src/main/java/com/holyvideo/app/cms/CmsPlayerViewModel.kt").readText()
        assertTrue(model.contains("warmMedia = true"))
        assertTrue(model.contains("CmsCencOpenPlan.warmIndices"))
        assertTrue(model.contains("CmsCencOpenPlan.warmMediaTargets"))
        assertTrue(model.contains("CmsCencOpenPlan.warmOutOfWindow"))
        assertTrue(model.contains("warmGate"))
        assertTrue(model.contains("warmCancelFlags"))
        assertTrue(model.contains("WARM_CONCURRENCY"))
        assertTrue(!model.contains("radius = 2"))
        // Neighbor media warm goes through CmsPlayPreheat (CENC / HLS / progressive).
        assertTrue(model.contains("CmsPlayPreheat.warmMedia"))
        assertTrue(model.contains("warmPlayMedia"))
        assertTrue(model.contains("resolveNeighbors"))
        assertTrue(model.contains("warmNeighbors"))
        assertTrue(model.contains("scheduleStandby"))
        assertTrue(model.contains("standbyStillWanted"))
        assertTrue(model.contains("keepWarmEpisode"))
        assertTrue(model.contains("healthyPlaySlices"))
        assertTrue(!model.contains("prefetchJob"))
        val preheatSrc = java.io.File("src/main/java/com/holyvideo/app/cms/CmsPlayPreheat.kt").readText()
        assertTrue(preheatSrc.contains("cancelIf: () -> Boolean = { false }"))
        assertTrue(preheatSrc.contains("playerOwns(play.url) || cancelIf()"))
        val preheat = java.io.File("src/main/java/com/holyvideo/app/cms/CmsPlayPreheat.kt").readText()
        assertTrue(preheat.contains("CmsCencSessions.warm"))
        assertTrue(preheat.contains("CmsMediaHeadCache.warm"))
        assertTrue(preheat.contains("CmsHlsPreheat"))
    }

    @Test
    fun viewModelPrefetchIsNotPluginOnly() {
        val model = java.io.File("src/main/java/com/holyvideo/app/cms/CmsPlayerViewModel.kt").readText()
        val prefetch = model.substringAfter("private fun ensureWarmEpisode").substringBefore("private fun warmPlayMedia")
        // Must not bail out for ordinary MacCMS / direct-URL sessions.
        assertTrue(!prefetch.contains("if (!loaded.lazyPlayback) return"))
        assertTrue(prefetch.contains("loaded.lazyPlayback"))
        assertTrue(prefetch.contains("PluginPlayResult(url = it)"))
        assertTrue(model.contains("CmsPlayPreheat.warmMedia"))
    }

    @Test
    fun clearHeadCacheIsWiredIntoHttpDataSource() {
        val http = java.io.File("src/main/java/com/holyvideo/app/cms/CmsHttpDataSourceFactory.kt").readText()
        assertTrue(http.contains("CmsMediaHeadCache.takePrefix"))
        val cache = java.io.File("src/main/java/com/holyvideo/app/cms/CmsMediaHeadCache.kt").readText()
        assertTrue(cache.contains("fun warm("))
        assertTrue(cache.contains("CmsMediaKind.Hls"))
    }
}

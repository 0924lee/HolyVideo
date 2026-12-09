package com.holyvideo.app.cms

import org.junit.Assert.assertEquals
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
        assertEquals(listOf(3, 4, 1, 0), CmsCencOpenPlan.warmIndices(current = 2, episodeCount = 5, radius = 2))
        assertEquals(listOf(1), CmsCencOpenPlan.warmIndices(current = 0, episodeCount = 2, radius = 2))
        assertEquals(emptyList<Int>(), CmsCencOpenPlan.warmIndices(current = 0, episodeCount = 1, radius = 2))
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
        assertTrue(model.contains("radius = 2"))
        assertTrue(model.contains("CmsCencSessions.warm"))
        assertTrue(model.contains("CmsMediaHeadCache.warm"))
        assertTrue(model.contains("Drop the cover once media"))
    }

    @Test
    fun viewModelPrefetchIsNotPluginOnly() {
        val model = java.io.File("src/main/java/com/holyvideo/app/cms/CmsPlayerViewModel.kt").readText()
        val prefetch = model.substringAfter("private fun prefetchAround").substringBefore("private suspend fun resolveLazy")
        // Must not bail out for ordinary MacCMS / direct-URL sessions.
        assertTrue(!prefetch.contains("if (!loaded.lazyPlayback) return"))
        assertTrue(prefetch.contains("loaded.lazyPlayback"))
        assertTrue(prefetch.contains("PluginPlayResult(url = it)"))
        assertTrue(prefetch.contains("CmsMediaHeadCache.warm") || model.contains("CmsMediaHeadCache.warm"))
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

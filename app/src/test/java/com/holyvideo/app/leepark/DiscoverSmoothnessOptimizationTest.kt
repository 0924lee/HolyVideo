package com.holyvideo.app.leepark

import android.os.Looper
import com.hentaipark.hentai_park.DownloadChanges
import com.hentaipark.hentai_park.bucketDecodePx
import com.hentaipark.hentai_park.calculateCropSampleSize
import com.hentaipark.hentai_park.projectDiscoverPreviewRows
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class DiscoverSmoothnessOptimizationTest {
    /** 写入全局 Compose Snapshot 状态后需排空主线程调度，避免污染 Compose 静态 AndroidUiDispatcher。 */
    @After
    fun flushComposeSnapshotDispatch() {
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun previewProjectionShortCircuitsAfterLimit() {
        val items = (1..20).map { JSONObject().put("id", "w$it") }
        var scanned = 0
        val result = projectDiscoverPreviewRows(
            source = "demo",
            items = items,
            limit = 3,
            showBlocked = false,
            hasBlockRules = true,
        ) { _, item ->
            scanned++
            if (item.getString("id") == "w2") "blocked" else null
        }
        assertEquals(listOf("w1", "w3", "w4"), result.map { it.getString("id") })
        assertEquals(4, scanned)
    }

    @Test
    fun previewProjectionSkipsFilterWhenNoRulesOrShowBlocked() {
        val items = (1..10).map { JSONObject().put("id", "w$it") }
        var scanned = 0
        val noRules = projectDiscoverPreviewRows("demo", items, 2, showBlocked = false, hasBlockRules = false) { _, _ ->
            scanned++
            "blocked"
        }
        val showBlocked = projectDiscoverPreviewRows("demo", items, 2, showBlocked = true, hasBlockRules = true) { _, _ ->
            scanned++
            "blocked"
        }
        assertEquals(listOf("w1", "w2"), noRules.map { it.getString("id") })
        assertEquals(listOf("w1", "w2"), showBlocked.map { it.getString("id") })
        assertEquals(0, scanned)
    }

    @Test
    fun previewProjectionScansAllWhenAllBlocked() {
        val items = (1..6).map { JSONObject().put("id", "w$it") }
        var scanned = 0
        val result = projectDiscoverPreviewRows("demo", items, 3, showBlocked = false, hasBlockRules = true) { _, _ ->
            scanned++
            "blocked"
        }
        assertTrue(result.isEmpty())
        assertEquals(6, scanned)
    }

    @Test
    fun cropSampleSizeCoversTargetAndRespectsMaxPixels() {
        assertEquals(0, bucketDecodePx(0))
        assertEquals(64, bucketDecodePx(1))
        assertEquals(192, bucketDecodePx(162))
        assertEquals(256, bucketDecodePx(243))

        // 3000x4000 针对 256x192 目标缩略图：/8 => 375x500（覆盖目标），/16 => 187x250（不够覆盖）。
        assertEquals(8, calculateCropSampleSize(3000, 4000, 256, 192))
        // 小原图不放大解码，返回 1。
        assertEquals(1, calculateCropSampleSize(200, 150, 256, 192))
        // 极端长图仍受 maxPixels 上限保护。
        val sampleLong = calculateCropSampleSize(2000, 20000, 100, 100, maxPixels = 2_000_000L)
        assertTrue(2000L * 20000 / sampleLong / sampleLong <= 2_000_000L)
    }

    @Test
    fun downloadChangesSeparatesQueueStateFromFavorites() {
        val revBefore = DownloadChanges.revision
        val queueBefore = DownloadChanges.queueRevision
        DownloadChanges.notifyQueueState()
        assertEquals(revBefore, DownloadChanges.revision)
        assertEquals(queueBefore + 1, DownloadChanges.queueRevision)
        DownloadChanges.notifyQueued()
        assertEquals(revBefore + 1, DownloadChanges.revision)
        assertEquals(queueBefore + 2, DownloadChanges.queueRevision)
    }

    @Test
    fun samplePlanDistinguishesSmallAndBudgetCappedImagesAsFullQuality() {
        val small = com.hentaipark.hentai_park.calculateSamplePlan(200, 150, 256, 192)
        assertEquals(1, small.sampleSize)
        assertEquals(false, small.cappedByBudget)
        assertTrue(small.sampleSize <= 1 || small.cappedByBudget)

        val large = com.hentaipark.hentai_park.calculateSamplePlan(3000, 4000, 256, 192)
        assertEquals(8, large.sampleSize)
        assertEquals(false, large.cappedByBudget)

        val longCapped = com.hentaipark.hentai_park.calculateSamplePlan(2000, 20000, 1000, 1000, maxPixels = 2_000_000L)
        assertTrue(longCapped.cappedByBudget)
        assertTrue(2000L * 20000 / longCapped.sampleSize / longCapped.sampleSize <= 2_000_000L)
    }

    @Test
    fun safeProjectionOnlyKeptWhenSessionRulesVisibilityAndColumnsMatch() {
        val sessionA = com.hentaipark.hentai_park.HomeFeed("[]", null)
        val sessionB = com.hentaipark.hentai_park.HomeFeed("[]", null)
        val prev = com.hentaipark.hentai_park.DiscoverCommittedProjection(
            session = sessionA,
            filterJson = """{"tags":["x"]}""",
            showBlocked = false,
            columns = 3,
            batchVersion = 1,
            rows = listOf(JSONObject().put("id", "w1")),
        )
        assertTrue(com.hentaipark.hentai_park.canKeepPreviousProjection(prev, sessionA, """{"tags":["x"]}""", false, 3))
        assertEquals(false, com.hentaipark.hentai_park.canKeepPreviousProjection(prev, sessionB, """{"tags":["x"]}""", false, 3))
        assertEquals(false, com.hentaipark.hentai_park.canKeepPreviousProjection(prev, sessionA, """{"tags":["x","y"]}""", false, 3))
        assertEquals(false, com.hentaipark.hentai_park.canKeepPreviousProjection(prev, sessionA, """{"tags":["x"]}""", true, 3))
        assertEquals(false, com.hentaipark.hentai_park.canKeepPreviousProjection(prev, sessionA, """{"tags":["x"]}""", false, 2))
        assertEquals(false, com.hentaipark.hentai_park.canKeepPreviousProjection(null, sessionA, """{"tags":["x"]}""", false, 3))
    }

    @Test
    fun reuseEquivalentRowsPreservesReferenceOnlyWhenVisualFieldsMatch() {
        val oldSame = JSONObject().put("id", "a").put("title", "T1").put("cover", "https://e.com/1.jpg").put("coverBlurred", false)
        val newSame = JSONObject().put("id", "a").put("title", "T1").put("cover", "https://e.com/1.jpg").put("coverBlurred", false)
        val oldBlur = JSONObject().put("id", "b").put("title", "T2").put("cover", "https://e.com/2.jpg").put("coverBlurred", false)
        val newBlur = JSONObject().put("id", "b").put("title", "T2").put("cover", "https://e.com/2.jpg").put("coverBlurred", true)
        val merged = com.hentaipark.hentai_park.reuseEquivalentRows(listOf(oldSame, oldBlur), listOf(newSame, newBlur))
        assertTrue(merged[0] === oldSame)
        assertTrue(merged[1] === newBlur)
    }

    @Test
    fun discoverTopBarAndOnlinePicturePreserveRound2Contracts() {
        val bitmap = android.graphics.Bitmap.createBitmap(100, 100, android.graphics.Bitmap.Config.ARGB_8888)
        val covers = com.hentaipark.hentai_park.DecodedCovers()
        assertTrue(covers.isFullQuality(bitmap))
        covers.clear()
        assertTrue(covers.isFullQuality(bitmap))
    }
}

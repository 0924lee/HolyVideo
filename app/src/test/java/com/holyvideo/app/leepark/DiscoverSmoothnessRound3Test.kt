package com.holyvideo.app.leepark

import android.os.Looper
import androidx.compose.runtime.MutableIntState
import com.hentaipark.hentai_park.HomeFeed
import com.hentaipark.hentai_park.RuntimeJournal
import com.hentaipark.hentai_park.coverBindingKey
import com.hentaipark.hentai_park.isSameDiscoverWorkVisual
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class)
class DiscoverSmoothnessRound3Test {

    @Before
    fun setup() {
        RuntimeJournal.start(RuntimeEnvironment.getApplication())
    }

    /** HomeFeed 状态为 Compose Snapshot 状态，用例结束前排空主线程调度，避免污染后续 Compose 用例。 */
    @After
    fun flushComposeSnapshotDispatch() {
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun baseRow(): JSONObject = JSONObject()
        .put("id", "w1")
        .put("title", "Sample Work")
        .put("cover", "https://example.com/cover.jpg")
        .put("coverBlurred", false)
        .put("views", "731")

    @Test
    fun sameContentWithoutArraysMatchesVisualAndCoverKey() {
        val a = baseRow()
        val b = baseRow()
        assertTrue(isSameDiscoverWorkVisual(a, b))
        assertEquals(coverBindingKey("demo", a), coverBindingKey("demo", b))
    }

    @Test
    fun viewsChangeMarksVisualDifferentButKeepsCoverKeyStable() {
        val a = baseRow()
        val b = baseRow().put("views", "732")
        assertFalse(isSameDiscoverWorkVisual(a, b))
        assertEquals(coverBindingKey("demo", a), coverBindingKey("demo", b))
    }

    @Test
    fun snapshotEmptyArrayAndLiveMissingArrayKeepCoverKeyStable() {
        val snapshot = baseRow().put("tags", JSONArray())
        val live = baseRow()
        assertEquals(coverBindingKey("demo", snapshot), coverBindingKey("demo", live))
    }

    @Test
    fun snapshotAndLiveExplicitEmptyArraysMatchVisualAndCoverKey() {
        val snapshot = baseRow().put("tags", JSONArray()).put("authors", JSONArray())
        val live = baseRow().put("tags", JSONArray()).put("authors", JSONArray())
        assertTrue(isSameDiscoverWorkVisual(snapshot, live))
        assertEquals(coverBindingKey("demo", snapshot), coverBindingKey("demo", live))
    }

    @Test
    fun objectTagAndNormalizedStringTagKeepCoverKeyStable() {
        val live = baseRow().put("tags", JSONArray().put(JSONObject().put("name", "sky")))
        val snapshot = baseRow().put("tags", JSONArray().put("sky"))
        assertEquals(coverBindingKey("demo", live), coverBindingKey("demo", snapshot))
    }

    @Test
    fun versionChangeIsDetectedWhileCoverKeyStaysStable() {
        val a = baseRow().put("version", "v1")
        val b = baseRow().put("version", "v2")
        assertFalse(isSameDiscoverWorkVisual(a, b))
        assertEquals(coverBindingKey("demo", a), coverBindingKey("demo", b))
    }

    @Test
    fun editionsAndPlatformsChangesAreDetectedWhileCoverKeyStaysStable() {
        val a = baseRow()
            .put("editions", JSONArray().put("old"))
            .put("platforms", JSONArray().put("android"))
            .put("platform", "android")
        val b = baseRow()
            .put("editions", JSONArray().put("new"))
            .put("platforms", JSONArray().put("android"))
            .put("platform", "android")
        val c = baseRow()
            .put("editions", JSONArray().put("old"))
            .put("platforms", JSONArray().put("linux"))
            .put("platform", "linux")
        assertFalse(isSameDiscoverWorkVisual(a, b))
        assertFalse(isSameDiscoverWorkVisual(a, c))
        assertEquals(coverBindingKey("demo", a), coverBindingKey("demo", b))
        assertEquals(coverBindingKey("demo", a), coverBindingKey("demo", c))
    }

    @Test
    fun coverBlurredOrUrlChangeInvalidatesCoverBindingKey() {
        val clear = baseRow().put("coverBlurred", false)
        val blurred = baseRow().put("coverBlurred", true)
        val otherUrl = baseRow().put("cover", "https://example.com/other.jpg")
        assertFalse(isSameDiscoverWorkVisual(clear, blurred))
        assertNotEquals(coverBindingKey("demo", clear), coverBindingKey("demo", blurred))
        assertNotEquals(coverBindingKey("demo", clear), coverBindingKey("demo", otherUrl))
    }

    @Test
    fun cancelledLoadStillExitingHandsOffPendingDemandViaDemandRevision() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val feed = HomeFeed("""["demo",{}]""", null)
        val started = CompletableDeferred<Unit>()
        val allowExit = CompletableDeferred<Unit>()

        val jobA = launch {
            feed.loadWithFetcher(
                context = context,
                source = "demo",
                retry = false,
                replacingPreview = {},
            ) { _, _, _, _ ->
                started.complete(Unit)
                withContext(NonCancellable) {
                    allowExit.await()
                }
                """{"items":[],"hasNext":false}"""
            }
        }
        started.await()
        assertTrue(feed.loading)
        assertEquals(0, feed.demandRevision)

        // 模拟离屏取消：A 被取消但仍被 NonCancellable 阻塞在退出路径上。
        jobA.cancel()
        assertTrue(feed.loading)

        // 模拟快速回滑：B 在 A 彻底退出前调用 load(false)，必须登记 pendingDemand。
        feed.loadWithFetcher(
            context = context,
            source = "demo",
            retry = false,
            replacingPreview = {},
        ) { _, _, _, _ -> error("should not fetch while A is still exiting") }
        assertEquals(0, feed.demandRevision)

        // 放行 A 退出，确认 demandRevision 递增且无丢失需求。
        allowExit.complete(Unit)
        jobA.join()
        assertFalse(feed.loading)
        assertEquals(1, feed.demandRevision)
        assertFalse(feed.consumePendingRetry())
    }

    @Test
    fun pendingInteractiveRetryIsPreservedAcrossCancellationExit() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val feed = HomeFeed("""["demo",{}]""", null)
        val started = CompletableDeferred<Unit>()
        val allowExit = CompletableDeferred<Unit>()

        val jobA = launch {
            feed.loadWithFetcher(
                context = context,
                source = "demo",
                retry = false,
                replacingPreview = {},
            ) { _, _, _, _ ->
                started.complete(Unit)
                withContext(NonCancellable) {
                    allowExit.await()
                }
                throw IllegalStateException("boom")
            }
        }
        started.await()

        // 即使 A 最终出错退出，待处理的交互式 retry 仍应交接给存活订阅者。
        feed.loadWithFetcher(
            context = context,
            source = "demo",
            retry = true,
            replacingPreview = {},
        ) { _, _, _, _ -> error("should not fetch while A is still exiting") }

        allowExit.complete(Unit)
        jobA.join()
        assertFalse(feed.loading)
        assertEquals(1, feed.demandRevision)
        assertTrue(feed.consumePendingRetry())
        assertFalse(feed.consumePendingRetry())
    }

    @Test
    fun automaticDemandDoesNotLoopWhenExitingLoadFailed() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val feed = HomeFeed("""["demo",{}]""", null)
        val started = CompletableDeferred<Unit>()
        val allowExit = CompletableDeferred<Unit>()

        val jobA = launch {
            feed.loadWithFetcher(
                context = context,
                source = "demo",
                retry = false,
                replacingPreview = {},
            ) { _, _, _, _ ->
                started.complete(Unit)
                withContext(NonCancellable) {
                    allowExit.await()
                }
                throw IllegalStateException("network down")
            }
        }
        started.await()

        feed.loadWithFetcher(
            context = context,
            source = "demo",
            retry = false,
            replacingPreview = {},
        ) { _, _, _, _ -> error("should not fetch while A is still exiting") }

        allowExit.complete(Unit)
        jobA.join()
        assertFalse(feed.loading)
        assertEquals(0, feed.demandRevision)
    }

    @Test
    fun replacingPreviewWithFreshItemsBumpsBatchVersionOnce() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val feed = HomeFeed("""["demo",{}]""", null)
        val previewField = HomeFeed::class.java.getDeclaredField("previewing").apply { isAccessible = true }
        val firstBatchDelegate = HomeFeed::class.java.getDeclaredField("firstBatchSize\$delegate").apply { isAccessible = true }

        feed.items.add(baseRow().put("id", "snap1"))
        (firstBatchDelegate.get(feed) as MutableIntState).intValue = 1
        previewField.setBoolean(feed, true)
        val before = feed.batchVersion

        var replacedCallbacks = 0
        feed.loadWithFetcher(
            context = context,
            source = "demo",
            retry = false,
            replacingPreview = { replacedCallbacks++ },
        ) { _, _, _, _ ->
            """{"items":[{"id":"live1","title":"Live 1","cover":"https://example.com/1.jpg"}],"hasNext":false}"""
        }

        assertEquals(1, replacedCallbacks)
        assertEquals(before + 1, feed.batchVersion)
        assertEquals(listOf("live1"), feed.items.map { it.getString("id") })
        assertFalse(previewField.getBoolean(feed))

        // 验证 discardPreview(bumpVersion = false) 与 true 的语义边界。
        feed.items.clear()
        feed.items.add(baseRow().put("id", "snap2"))
        previewField.setBoolean(feed, true)
        feed.discardPreview(bumpVersion = false)
        assertEquals(before + 1, feed.batchVersion)
        assertTrue(feed.items.isEmpty())

        feed.items.add(baseRow().put("id", "snap3"))
        previewField.setBoolean(feed, true)
        feed.discardPreview(bumpVersion = true)
        assertEquals(before + 2, feed.batchVersion)
        assertTrue(feed.items.isEmpty())
    }
}

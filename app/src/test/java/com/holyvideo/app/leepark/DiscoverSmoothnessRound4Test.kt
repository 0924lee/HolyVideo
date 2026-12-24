package com.holyvideo.app.leepark

import android.os.Looper
import com.hentaipark.hentai_park.DiscoverShelfSlot
import com.hentaipark.hentai_park.HomeFeed
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class)
class DiscoverSmoothnessRound4Test {
    /** HomeFeed 状态为 Compose Snapshot 状态，用例结束前排空主线程调度，避免污染后续 Compose 用例。 */
    @After
    fun flushComposeSnapshotDispatch() {
        shadowOf(Looper.getMainLooper()).idle()
    }

    private class Entry : JSONObject() {
        var reads = 0
        override fun optJSONArray(name: String): JSONArray? {
            if (name == "options") reads++
            return super.optJSONArray(name)
        }
    }

    @Test
    fun lazyLookupsDoNotBuildRequestsAndFirstLoadKeepsFeedDefaults() {
        val feed = Entry()
        feed.put("key", "popular").put("options", JSONArray("""[{"key":"sort","default":"day"}]"""))
        val site = JSONObject().put("key", "demo").put("entryFeed", feed)
        val wide = DiscoverShelfSlot(site, "feed", false)
        val tall = DiscoverShelfSlot(site, "novel", false)
        val live = DiscoverShelfSlot(site, "live", false)
        val saver = DiscoverShelfSlot(site, "feed", true)
        val header = DiscoverShelfSlot(JSONObject().put("key", "directory"), "feed", false)
        repeat(128) {
            assertEquals("site/demo", wide.key)
            assertEquals(wide.key, saver.key)
            assertNotEquals(wide.contentType, tall.contentType)
            assertNotEquals(wide.contentType, live.contentType)
            assertEquals(header.contentType, saver.contentType)
            assertNotEquals(header.contentType, wide.contentType)
        }
        assertNull(saver.arguments)
        assertNull(header.arguments)
        assertEquals(0, feed.reads)
        repeat(3) {
            val request = JSONArray(requireNotNull(wide.arguments))
            assertEquals("popular", request.getString(0))
            assertEquals("day", request.getJSONObject(1).getJSONObject("options").getString("sort"))
        }
        assertEquals(1, feed.reads)
    }

    @Test
    fun overlappingDemandDoesNotReplaySuccessfulPreviewOrFetchAnotherPage() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        for (interactive in listOf(false, true)) {
            for (hasNext in listOf(false, true)) {
                val feed = HomeFeed("""["main",{}]""", null)
                val started = CompletableDeferred<Unit>()
                val resume = CompletableDeferred<Unit>()
                val first = launch {
                    feed.loadWithFetcher(context, "demo", true, {}) { _, _, _, _ ->
                        started.complete(Unit)
                        resume.await()
                        """{"items":[{"id":"w1"}],"hasNext":$hasNext}"""
                    }
                }
                started.await()
                feed.loadWithFetcher(context, "demo", interactive, {}) { _, _, _, _ ->
                    error("must not start a concurrent fetch")
                }
                resume.complete(Unit)
                first.join()
                assertEquals("w1", feed.items.single().getString("id"))
                assertFalse(feed.consumePendingRetry())
                assertEquals(0, feed.demandRevision)
            }
        }
    }
}

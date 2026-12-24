package com.holyvideo.app.ui

import android.app.Application
import androidx.recyclerview.widget.RecyclerView
import com.holyvideo.app.data.ClipEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class FeedAdapterDiffTest {
    private fun clip(id: String, caption: String = "caption") = ClipEntity(
        catalogId = "catalog",
        itemKey = id,
        postId = "post-$id",
        mediaKey = "media-$id",
        account = "account",
        postUrl = "https://example.com/$id",
        caption = caption,
        createdAtShanghai = "2026-12-24 00:00",
        createdAtEpochMs = 1L,
        possiblySensitive = false,
        mediaType = "video",
        durationMs = 1000L,
        durationLabel = "0:01",
        width = 720,
        height = 1280,
        previewImageUrl = "https://example.com/$id.jpg",
        mp4Url = "https://example.com/$id.mp4",
        bitRate = 1_000_000,
        sortIndex = 0,
    )

    @Test
    fun appendAndContentUpdateOnlyNotifyAffectedItems() {
        val adapter = FeedAdapter({}, {}, {}, {}, {}, {}, {}, {}, {}, {})
        val events = mutableListOf<String>()
        adapter.registerAdapterDataObserver(object : RecyclerView.AdapterDataObserver() {
            override fun onChanged() { events += "all" }
            override fun onItemRangeInserted(positionStart: Int, itemCount: Int) {
                events += "insert:$positionStart:$itemCount"
            }
            override fun onItemRangeChanged(positionStart: Int, itemCount: Int) {
                events += "change:$positionStart:$itemCount"
            }
            override fun onItemRangeRemoved(positionStart: Int, itemCount: Int) {
                events += "remove:$positionStart:$itemCount"
            }
            override fun onItemRangeMoved(fromPosition: Int, toPosition: Int, itemCount: Int) {
                events += "move:$fromPosition:$toPosition"
            }
        })
        val first = clip("1")
        val second = clip("2")
        adapter.submit(listOf(first, second), "sig-1")
        events.clear()

        // Appending a page must not issue a full refresh or rebind the playing first item.
        adapter.submit(listOf(first, second, clip("3")), "sig-2")
        assertEquals(listOf("insert:2:1"), events)

        // Same-key content update must produce a targeted change notification.
        events.clear()
        val changed = second.copy(caption = "new caption")
        adapter.submit(listOf(first, changed, clip("3")), "sig-3")
        assertEquals(listOf("change:1:1"), events)
        assertEquals(3, adapter.itemCount)
        assertTrue(adapter.signature == "sig-3")
    }
}

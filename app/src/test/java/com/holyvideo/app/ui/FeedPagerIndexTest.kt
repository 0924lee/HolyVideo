package com.holyvideo.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class FeedPagerIndexTest {
    @Test
    fun emptyListDoesNotCoerce() {
        assertNull(feedPagerIndex(0, 0))
        assertNull(feedPagerIndex(3, 0))
        assertNull(feedPagerIndex(-1, 0))
    }

    @Test
    fun nonEmptyClamps() {
        assertEquals(0, feedPagerIndex(-1, 3))
        assertEquals(0, feedPagerIndex(0, 3))
        assertEquals(2, feedPagerIndex(9, 3))
        assertEquals(1, feedPagerIndex(1, 3))
    }

    @Test
    fun renderHandlesEmptyListChangeWithoutCoerceInOnMinusOne() {
        val feed = repoFile("app/src/main/java/com/holyvideo/app/ui/FeedActivity.kt")
        assertTrue(feed.contains("feedPagerIndex(keep, state.clips.size)"))
        assertTrue(feed.contains("资源卡删光后 lastIndex 为 -1"))
        val listChanged = feed.substring(feed.indexOf("} else if (listChanged) {"), feed.indexOf("} else {", feed.indexOf("} else if (listChanged) {")))
        assertTrue(listChanged.contains("index == null"))
        assertTrue(!listChanged.contains("coerceIn(0, state.clips.lastIndex)"))
        assertTrue(listChanged.contains("GSYVideoManager.releaseAllVideos()"))
    }

    private fun repoFile(path: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(6) {
            val current = dir ?: return@repeat
            val file = File(current, path)
            if (file.isFile) return file.readText()
            dir = current.parentFile
        }
        error("$path not found")
    }
}

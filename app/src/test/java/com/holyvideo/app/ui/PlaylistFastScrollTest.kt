package com.holyvideo.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PlaylistFastScrollTest {
    @Test
    fun shortListsStayHiddenAndLongListsJumpByIndex() {
        assertFalse(PlaylistFastScroll.shown(range = 400, extent = 400))
        assertFalse(PlaylistFastScroll.shown(range = 0, extent = 0))
        assertTrue(PlaylistFastScroll.shown(range = 8_000, extent = 700))
        assertEquals(48f, PlaylistFastScroll.thumbHeight(200f, 8_000, 200, 48f))
        assertEquals(100f, PlaylistFastScroll.thumbHeight(200f, 400, 200, 48f))
        assertEquals(0f, PlaylistFastScroll.progress(0, 1_000, 100))
        assertEquals(1f, PlaylistFastScroll.progress(900, 1_000, 100))
        assertEquals(0, PlaylistFastScroll.offsetFor(0f, 1_000, 100))
        assertEquals(900, PlaylistFastScroll.offsetFor(1f, 1_000, 100))
        assertEquals(0, PlaylistFastScroll.indexAt(0f, 503))
        assertEquals(502, PlaylistFastScroll.indexAt(1f, 503))
        assertEquals(11, PlaylistFastScroll.indexAt(11f / 502f, 503))
        assertEquals("1 / 503", PlaylistFastScroll.label(0, 503))
        assertEquals("12 / 503", PlaylistFastScroll.label(11, 503))
        assertEquals("503 / 503", PlaylistFastScroll.label(502, 503))
        assertEquals(8f, PlaylistFastScroll.thumbTop(8f, 200f, 48f, 0f))
        assertEquals(160f, PlaylistFastScroll.thumbTop(8f, 200f, 48f, 1f))
        val layout = text("app/src/main/res/layout/dialog_playlist.xml")
        assertTrue(layout.contains("PlaylistFastScroller"))
        assertTrue(layout.contains("android:paddingEnd=\"${PlaylistFastScroll.CONTENT_END_DP}dp\""))
        val sheet = text("app/src/main/java/com/holyvideo/app/ui/PlaylistSheet.kt")
        assertTrue(sheet.contains("fastScroller.attach"))
        assertTrue(sheet.contains("scrollToPositionWithOffset"))
        assertFalse(sheet.contains("smoothScrollToPosition"))
        val scroller = text("app/src/main/java/com/holyvideo/app/ui/PlaylistFastScroller.kt")
        assertTrue(scroller.contains("requestDisallowInterceptTouchEvent(true)"))
        assertTrue(scroller.contains("scrollBy(0, delta)"))
        assertFalse(scroller.contains("smoothScroll"))
    }

    private fun text(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(6) {
            val current = dir ?: return@repeat
            val found = File(current, relative)
            if (found.isFile) return found.readText()
            dir = current.parentFile
        }
        error("$relative not found")
    }
}

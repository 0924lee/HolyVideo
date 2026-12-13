package com.holyvideo.app.cms

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CmsCommentTimeTest {
    @Test
    fun formatsUnixSecondsInShanghai() {
        // 1796928914 seconds -> 2026-12-11 02:55 Asia/Shanghai (UTC+8)
        val label = CmsCommentTime.display("1796928914")
        assertEquals("2026-12-11 02:55", label)
    }

    @Test
    fun formatsUnixMillis() {
        val label = CmsCommentTime.display("1796928914000")
        assertEquals("2026-12-11 02:55", label)
    }

    @Test
    fun keepsAlreadyFormattedStrings() {
        assertEquals("2026-12-11 00:07", CmsCommentTime.display("2026-12-11 00:07:33"))
        assertEquals("2026-12-11 00:07", CmsCommentTime.display("2026-12-11T00:07:33"))
    }

    @Test
    fun blankAndUnknownPassThrough() {
        assertEquals("", CmsCommentTime.display("  "))
        assertEquals("刚刚", CmsCommentTime.display("刚刚"))
    }

    @Test
    fun playerUsesFormatter() {
        val player = source("CmsPlayerScreen.kt")
        assertTrue(player.contains("CmsCommentTime.display"))
        assertTrue(player.contains("enterDone"))
        assertTrue(player.contains("GroupedSurface.page"))
        assertTrue(player.contains("catalogPageGlass"))
        assertTrue(player.contains(".height(maxList)"))
    }

    private fun source(name: String): String {
        val candidates = listOf(
            java.io.File("src/main/java/com/holyvideo/app/ui/compose", name),
            java.io.File("app/src/main/java/com/holyvideo/app/ui/compose", name),
            java.io.File("../app/src/main/java/com/holyvideo/app/ui/compose", name),
        )
        val file = candidates.firstOrNull { it.isFile } ?: error("missing " + name)
        return file.readText()
    }
}

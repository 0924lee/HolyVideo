package com.holyvideo.app.cms

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DramaSpaceTest {
    @Test
    fun episodeProgressUsesDurationNotEpisodeCount() {
        assertEquals("第18集 · 75%", DramaProgressLabel.episodeLine(17, 75_000L, 100_000L))
        assertEquals("第3集", DramaProgressLabel.episodeLine(2, 0L, 100_000L))
        assertEquals("第3集", DramaProgressLabel.episodeLine(2, 10_000L, 0L))
        assertEquals(0.75f, DramaProgressLabel.fraction(75_000L, 100_000L), 0.001f)
    }

    @Test
    fun formatCountHidesZero() {
        assertNull(DramaProgressLabel.formatCount(0))
        assertEquals("9999", DramaProgressLabel.formatCount(9999))
        assertTrue(DramaProgressLabel.formatCount(12_000)!!.endsWith("万"))
    }

    @Test
    fun pluginPagesReadsCountsAndComments() {
        val detail = com.holyvideo.app.plugin.PluginPages.detail(
            """
            {"id":"1","name":"甲","counts":{"like":10,"collect":20,"comment":30},"is_finished":false,"total_episodes":12,
             "episodes":[{"name":"1"},{"name":"2"}]}
            """.trimIndent(),
            "1",
        )
        assertEquals(20L, detail.counts.collect)
        assertEquals(30L, detail.counts.comment)
        assertEquals(0, detail.finished)
        assertEquals(12, detail.totalEpisodes)

        val page = com.holyvideo.app.plugin.PluginPages.comments(
            """{"ep":1,"items":[{"id":"c1","nickname":"观众","text":"好看"}],"pagination":{"page":1,"pages":1,"total":1}}""",
            1,
        )
        assertEquals(1, page.items.size)
        assertEquals("好看", page.items.single().text)
    }

    @Test
    fun historyResumeCarriesPositionIntoSession() {
        val session = CmsSessions.create(
            catalogId = "plugin.test",
            vodId = "v1",
            title = "甲",
            poster = "",
            apiOrigin = "",
            lines = listOf(CmsLine("播放", listOf(CmsEpisode("第1集", "", "1")))),
            lineIndex = 0,
            episodeIndex = 0,
            startPositionMs = 42_000L,
        )
        try {
            assertEquals(42_000L, CmsSessions.get(session.id)?.startPositionMs)
        } finally {
            CmsSessions.remove(session.id)
        }
        val plain = CmsSessions.create(
            catalogId = "plugin.test",
            vodId = "v2",
            title = "乙",
            poster = "",
            apiOrigin = "",
            lines = listOf(CmsLine("播放", listOf(CmsEpisode("第1集", "", "1")))),
            lineIndex = 0,
            episodeIndex = 0,
        )
        try {
            assertEquals(0L, plain.startPositionMs)
        } finally {
            CmsSessions.remove(plain.id)
        }
    }

    @Test
    fun playerCommentsAndDramaSpaceUiContracts() {
        val player = source("CmsPlayerScreen.kt")
        val drama = source("DramaSpaceScreen.kt")
        assertTrue(player.contains(".align(Alignment.BottomEnd)"))
        assertTrue(player.contains("0xFFFFD60A"))
        assertTrue(player.contains(".size(28.dp)"))
        assertFalse(player.contains("加载更多"))
        assertTrue(player.contains("Hairline()"))
        assertTrue(player.contains("HolyTheme(appearance)"))
        assertTrue(player.contains("rememberLazyListState"))
        assertTrue(player.contains("CmsCommentAvatar"))
        val comments = player.substring(player.indexOf("private fun CmsCommentsSheet"))
        assertTrue(comments.contains("GlassBottomSheet("))
        assertTrue(comments.contains("GroupedSurface.page"))
        assertTrue(comments.contains("catalogPageGlass"))
        assertTrue(comments.contains("CommentResourcePageRecording"))
        assertTrue(comments.contains("rememberCommentSheetBackdrop"))
        assertTrue(comments.contains("GlassBottomSheetDefaults.material()"))
        assertTrue(comments.contains("GlassBottomSheetDefaults.stroke()"))
        assertTrue(comments.contains("rememberNavigationEventDispatcherOwner(parent = null)"))
        assertTrue(comments.contains("enterDone"))
        assertTrue(comments.contains("CmsMotionClock.panelMs"))
        assertTrue(comments.contains(".height(maxList)"))
        assertTrue(comments.contains("CmsCommentTime.display"))
        assertTrue(comments.contains("CatalogBackgroundStore"))
        assertFalse(comments.contains("cmsBottomCard"))
        assertFalse(comments.contains("containerColor = plate"))
        assertFalse(comments.contains("val plate = CatalogWashTone.plate"))
        assertFalse(comments.contains("containerColor = CatalogWashTone.plate"))
        assertFalse(comments.contains("onReadyToShow"))
        assertFalse(comments.contains("withTimeoutOrNull"))
        val row = player.substring(player.indexOf("private fun CmsCommentRow"), player.indexOf("private fun CmsCommentAvatar"))
        assertFalse(row.contains("align(Alignment.End)"))
        assertTrue(drama.contains("ic_bookmark"))
        assertTrue(drama.contains("ic_history_clock"))
        assertFalse(drama.contains("\"收藏 \" + favoriteCount"))
        assertTrue(drama.contains("GroupedSurface.page"))
        assertTrue(drama.contains("CmsPosterFrame.FRAME_ASPECT"))
        assertFalse(drama.contains(".height(250.dp)"))
    }

    private fun source(name: String): String {
        val candidates = listOf(
            java.io.File("src/main/java/com/holyvideo/app/ui/compose", name),
            java.io.File("app/src/main/java/com/holyvideo/app/ui/compose", name),
            java.io.File("../app/src/main/java/com/holyvideo/app/ui/compose", name),
        )
        val file = candidates.firstOrNull { it.isFile }
            ?: error("missing " + name)
        return file.readText()
    }

}

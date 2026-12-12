package com.holyvideo.app.cms

import org.junit.Assert.assertEquals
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
}

package com.holyvideo.app.plugin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginSearchHotParseTest {
    @Test
    fun parsesHongguoShape() {
        val json = """
            {"items":[
              {"video_id":"1","title":"自掏腰包，修整空地办停车场","plays":"5898万热度"},
              {"video_id":"2","title":"八零猎王遇旺妻","plays":"热搜"}
            ]}
        """.trimIndent()
        val rows = PluginPages.searchHot(json)
        assertEquals(2, rows.size)
        assertEquals("自掏腰包，修整空地办停车场", rows[0].title)
        assertEquals("1", rows[0].videoId)
    }

    @Test
    fun emptyWhenMissing() {
        assertTrue(PluginPages.searchHot("{}").isEmpty())
        assertTrue(PluginPages.searchHot("""{"items":[]}""").isEmpty())
    }
}

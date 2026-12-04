package com.holyvideo.app.plugin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginRouteTest {
    @Test
    fun videoChannelsStayOnCategoryAndPostsUsePostCategory() {
        val video = PluginChannel("new", "最新", emptyList())
        val videoPlan = PluginRoutes.plan(PluginRoutes.chip(video, ""))
        assertFalse(videoPlan.post)
        assertEquals("category", videoPlan.method)
        assertEquals("new", videoPlan.channelId)
        assertEquals(
            """{"cate":"new","page":1,"size":20,"sort":null}""",
            PluginRoutes.args(false, "new", "", 1, ::quote),
        )
        val post = PluginChannel("feed", "动态", listOf(PluginSort("hot", "热门", true)), "post", "feed-route")
        val plan = PluginRoutes.plan(PluginRoutes.chip(post, "hot"))
        assertTrue(plan.post)
        assertEquals("postCategory", plan.method)
        assertEquals("feed", plan.channelId)
        assertEquals("hot", plan.sort)
        assertEquals(
            """{"route":"feed-route","page":2,"size":20,"sort":"hot"}""",
            PluginRoutes.args(true, "feed-route", "hot", 2, ::quote),
        )
    }

    @Test
    fun manifestKindAndPreviewRouteAreRead() {
        val document = PluginPackageParser.parse(packageJson())
        val video = document.channels.first { it.id == "clips" }
        val posts = document.channels.first { it.id == "notes" }
        assertFalse(video.posts)
        assertEquals("", video.route)
        assertTrue(posts.posts)
        assertEquals("notes-route", posts.route)
        assertEquals("postCategory", PluginRoutes.plan(PluginRoutes.chip(posts, "")).method)
    }

    @Test
    fun picturesUseAliasesAndStayOnHttps() {
        val item = PluginPages.page(
            """{"items":[{"id":"1","title":"示例","image":"/covers/a.jpg","thumb":"ignored"}]}""",
            1,
        ).items.single()
        assertEquals("/covers/a.jpg", item.pic)
        assertEquals("https://cdn.example/covers/a.jpg", PluginCover.absolute(item.pic, "https://cdn.example"))
        assertEquals("https://cdn.example/a.jpg", PluginCover.absolute("//cdn.example/a.jpg", ""))
        assertEquals("https://cdn.example/a.jpg", PluginCover.absolute("http://cdn.example/a.jpg", ""))
        assertEquals("", PluginCover.absolute("http://10.0.0.1/a.jpg", "https://cdn.example"))
        assertEquals("", PluginCover.absolute("http://127.0.0.1/a.jpg", "https://cdn.example"))
        val related = PluginPages.related("""{"items":[{"id":"2","title":"相关","poster":"thumb.jpg"}]}""")
        assertEquals("thumb.jpg", related.single().pic)
        assertEquals("https://cdn.example/base/thumb.jpg", PluginCover.absolute(related.single().pic, "https://cdn.example/base"))
        val thumb = PluginPages.page("""{"items":[{"id":"3","title":"示例","thumb":"https://cdn.example/t.jpg"}]}""", 1)
        assertEquals("https://cdn.example/t.jpg", thumb.items.single().pic)
    }

    private fun quote(text: String): String = "\"$text\""

    private fun packageJson(): String {
        return """
            {
              "schemaVersion": 1,
              "manifest": {
                "id": "com.example.source",
                "name": "示例源",
                "version": "1.0.0",
                "apiVersion": "1",
                "runtime": {"kind": "quickjs", "entry": "inline"},
                "network": {"origins": ["https://cdn.example"]},
                "catalog": {
                  "channels": [
                    {"id": "clips", "label": "视频", "kind": "video"},
                    {"id": "notes", "label": "动态", "kind": "post", "preview": {"cate": "notes-route"}}
                  ]
                }
              },
              "code": "module.exports = {}",
              "updateUrls": ["https://cdn.example/pack.json"]
            }
        """.trimIndent()
    }
}

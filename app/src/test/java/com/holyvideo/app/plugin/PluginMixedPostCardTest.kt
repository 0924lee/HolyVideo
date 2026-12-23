package com.holyvideo.app.plugin

import androidx.room.Room
import com.holyvideo.app.data.HolyVideoDatabase
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class)
class PluginMixedPostCardTest {
    @Test
    fun mixedSearchCardsParseKindAndRoutePostPlayback() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val document = PluginPackageParser.parse(packageJson())
        val db = Room.inMemoryDatabaseBuilder(context, HolyVideoDatabase::class.java).build()
        val calls = mutableListOf<String>()
        try {
            val runtime = FakeRuntime { method, _ ->
                calls += method
                when (method) {
                    "init" -> PluginCall.Value("""{"ok":true}""")
                    "search" -> PluginCall.Value(
                        """{"items":[
                          {"id":"v1","title":"视频条目","cover":"/v.jpg"},
                          {"id":"p1","title":"图文帖子","kind":"post","cover":"/p.jpg"},
                          {"id":"v2","title":"显式视频","kind":"video"}
                        ],"pagination":{"page":1,"pages":1,"size":20,"total":3}}""",
                    )
                    "postPlayback" -> PluginCall.Value("""{"videos":[{"index":1,"url":"https://cdn.example/post.mp4"}]}""")
                    "playback" -> PluginCall.Value("""{"streams":{"main":"https://cdn.example/video.m3u8"}}""")
                    else -> PluginCall.Missing
                }
            }
            val plugins = PluginRepository(context, db, PluginWire { error("cards need no network") }) { runtime }
            plugins.install(listOf(document), "")
            val page = plugins.search(document.catalogId, "混合", 1)
            assertEquals(3, page.items.size)
            assertEquals("", page.items[0].kind)
            assertEquals("", page.items[0].stream)
            assertEquals("post", page.items[1].kind)
            assertEquals(PluginRoutes.POST, page.items[1].stream)
            assertEquals("video", page.items[2].kind)
            assertEquals("", page.items[2].stream)

            val post = plugins.resolvePlay(document.catalogId, "p1", "1", page.items[1].stream)
            assertEquals("https://cdn.example/post.mp4", post.url)
            assertTrue("postPlayback" in calls)
            assertFalse("playback" in calls)
            val video = plugins.resolvePlay(document.catalogId, "v1", "1", page.items[0].stream)
            assertEquals("https://cdn.example/video.m3u8", video.url)
            assertTrue("playback" in calls)
        } finally {
            db.close()
        }
    }

    @Test
    fun cardsWithoutKindKeepOldVideoBehavior() {
        val page = PluginPages.page(
            """{"items":[{"id":"1","title":"旧视频","episode_count":3},{"id":"2","title":"旧图文"}]}""",
            1,
        )
        assertTrue(page.items.all { it.kind == "" })
        assertTrue(page.items.all { it.stream == "" })
        val post = PluginPages.page("""{"items":[{"id":"3","title":"新帖子","kind":"post"}]}""", 1).items.single()
        assertEquals("post", post.kind)
        assertEquals(PluginRoutes.POST, post.stream)
        assertEquals("新帖子", post.name)
    }

    @Test
    fun postCardsShowPostBadgeAndKeepStreamOnOpen() {
        val browse = source("app/src/main/java/com/holyvideo/app/ui/compose/CmsBrowseScreens.kt")
        val cell = browse.substringAfter("private fun CmsCoverCell(").substringBefore("private fun CmsCountBadge(")
        assertTrue(cell.contains("val post = item.kind == PluginRoutes.POST"))
        assertTrue(cell.contains("if (post) \"帖子\""))
        assertTrue(browse.contains("onOpenDetail(item.vodId, item.name, item.pic, item.stream)"))
        assertTrue(browse.contains("onOpenDetail(related.vodId, related.name, related.pic, related.stream)"))
    }

    private fun source(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(6) {
            val current = dir ?: return@repeat
            val found = File(current, relative)
            if (found.isFile) return found.readText()
            dir = current.parentFile
        }
        error("$relative not found")
    }

    private fun packageJson(): String = """
        {
          "schemaVersion": 1,
          "manifest": {
            "id": "com.example.mixed",
            "name": "混排源",
            "version": "1.0.0",
            "apiVersion": "1",
            "runtime": {"kind": "quickjs", "entry": "inline"},
            "network": {"origins": ["https://example.com"], "mediaOrigins": ["https://cdn.example"]},
            "capabilities": {"home": true, "search": true, "playback": {"hls": true}, "detail": {"episodes": true}, "posts": true},
            "catalog": {"categories": true}
          },
          "code": "module.exports = {}",
          "updateUrls": ["https://cdn.example/pack.json"]
        }
    """.trimIndent()

    private class FakeRuntime(
        private val response: (String, String) -> PluginCall,
    ) : PluginRuntime {
        override fun install(code: String, timeoutMs: Int) = Unit
        override fun call(method: String, argsJson: String, timeoutMs: Int): PluginCall = response(method, argsJson)
        override fun close() = Unit
    }
}

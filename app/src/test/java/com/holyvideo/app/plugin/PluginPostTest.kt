package com.holyvideo.app.plugin

import androidx.room.Room
import com.holyvideo.app.data.HolyVideoDatabase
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
class PluginPostTest {
    @Test
    fun postSegmentsPlayWithoutEpisodeArguments() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val runtime = RecordingRuntime(
            post = """{"id":42,"title":"示例","tags":["甲"],"video_url":"https://cdn.example/fallback.m3u8","content":"<p>可见正文</p><img data-src=\"/body.jpg\">","episodes":[{"title":"空","ep":"1"}]}""",
            postPlayback = """{"mode":1,"videos":[{"index":1,"url":"https://cdn.example/a.m3u8"},{"index":2,"url":"/b.m3u8"}]}""",
        )
        val db = database(context)
        val plugins = PluginRepository(context, db, runtimeOf = { runtime })
        plugins.install(listOf(PluginPackageParser.parse(packageJson())), "")
        val channel = plugins.categories("plugin.com.example.source", false).single { it.typeName == "动态" }
        val page = plugins.browse("plugin.com.example.source", channel.typeId, 1, true)
        assertEquals("post", page.items.single().stream)
        val detail = plugins.detail("plugin.com.example.source", "42", "post")
        assertEquals("可见正文", detail.item.blurb)
        assertEquals(listOf("https://cdn.example/body.jpg"), detail.bodyImages)
        assertEquals(listOf("https://cdn.example/a.m3u8", "https://cdn.example/b.m3u8"), detail.lines.single().episodes.map { it.url })
        assertTrue(detail.lines.single().episodes.none { it.url.isBlank() })
        val postCall = runtime.calls.first { it.first == "post" }
        val playbackCall = runtime.calls.first { it.first == "postPlayback" }
        assertEquals("""{"id":42}""", postCall.second)
        assertEquals("""{"id":42}""", playbackCall.second)
        assertFalse(playbackCall.second.contains("ep"))
        val second = plugins.resolvePlayback("plugin.com.example.source", "42", "2", "post")
        assertEquals("https://cdn.example/b.m3u8", second)
        assertTrue(runtime.calls.filter { it.first == "postPlayback" }.all { it.second == """{"id":42}""" })
        db.close()
    }

    @Test
    fun postFallsBackToVideoUrlAndVideoPlaybackStaysOnEp() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val runtime = RecordingRuntime(
            post = """{"id":"note","title":"示例","video_url":"https://cdn.example/post.m3u8"}""",
            postPlayback = """{"videos":[{"index":1,"url":"http://127.0.0.1/local.m3u8"}]}""",
            playback = """{"streams":{"main":"https://cdn.example/video.m3u8"}}""",
        )
        val db = database(context)
        val plugins = PluginRepository(context, db, runtimeOf = { runtime })
        plugins.install(listOf(PluginPackageParser.parse(packageJson())), "")
        val detail = plugins.detail("plugin.com.example.source", "note", "post")
        assertEquals("https://cdn.example/post.m3u8", detail.lines.single().episodes.single().url)
        assertFalse(runtime.calls.any { it.first == "playback" })
        runtime.missing += "postPlayback"
        val again = plugins.resolvePlayback("plugin.com.example.source", "note", "1", "post")
        assertEquals("https://cdn.example/post.m3u8", again)
        assertFalse(runtime.calls.any { it.first == "playback" })
        val video = plugins.resolvePlayback("plugin.com.example.source", "note", "3", "")
        assertEquals("https://cdn.example/video.m3u8", video)
        val videoCall = runtime.calls.last { it.first == "playback" }
        assertTrue(videoCall.second.contains(""""ep":"3""""))
        db.close()
    }

    private fun database(context: android.content.Context): HolyVideoDatabase {
        return Room.databaseBuilder(context, HolyVideoDatabase::class.java, "plugin-post-${System.nanoTime()}.db")
            .addMigrations(
                HolyVideoDatabase.MIGRATION_1_2,
                HolyVideoDatabase.MIGRATION_2_3,
                HolyVideoDatabase.MIGRATION_3_4,
                HolyVideoDatabase.MIGRATION_4_5,
                HolyVideoDatabase.MIGRATION_5_6,
                HolyVideoDatabase.MIGRATION_6_7,
                HolyVideoDatabase.MIGRATION_7_8,
                HolyVideoDatabase.MIGRATION_8_9,
            )
            .allowMainThreadQueries()
            .build()
    }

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
                "catalog": {"channels": [{"id": "notes", "label": "动态", "kind": "post"}]}
              },
              "code": "module.exports = {}",
              "updateUrls": ["https://cdn.example/pack.json"]
            }
        """.trimIndent()
    }

    private class RecordingRuntime(
        private val post: String,
        private val postPlayback: String,
        private val playback: String = """{"streams":{"main":"https://cdn.example/video.m3u8"}}""",
    ) : PluginRuntime {
        val calls = mutableListOf<Pair<String, String>>()
        var missing = mutableSetOf<String>()

        override fun install(code: String, timeoutMs: Int) = Unit

        override fun call(method: String, argsJson: String, timeoutMs: Int): PluginCall {
            calls += method to argsJson
            if (method in missing) return PluginCall.Missing
            return when (method) {
                "init" -> PluginCall.Value("""{"ok":true}""")
                "postCategory" -> PluginCall.Value("""{"items":[{"id":"42","title":"示例","image":"/a.jpg"}]}""")
                "post" -> PluginCall.Value(post)
                "postPlayback" -> PluginCall.Value(postPlayback)
                "playback" -> PluginCall.Value(playback)
                "detail" -> PluginCall.Value("""{"id":"note","title":"示例"}""")
                else -> PluginCall.Missing
            }
        }

        override fun close() = Unit
    }
}

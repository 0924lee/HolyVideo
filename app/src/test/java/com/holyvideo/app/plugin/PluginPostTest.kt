package com.holyvideo.app.plugin

import androidx.room.Room
import com.holyvideo.app.data.HolyVideoDatabase
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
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
    fun postChannelListsAndPlaysWithoutTheVideoMethods() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val runtime = RecordingRuntime()
        val db = database(context)
        val plugins = PluginRepository(context, db, runtimeOf = { runtime })
        plugins.install(listOf(PluginPackageParser.parse(packageJson())), "")
        val channel = plugins.categories("plugin.com.example.source", false).single { it.typeName == "动态" }
        val page = plugins.browse("plugin.com.example.source", channel.typeId, 1, true)
        assertEquals("post", page.items.single().stream)
        assertEquals("https://cdn.example/a.jpg", page.items.single().pic)
        assertTrue(runtime.calls.any { it.first == "postCategory" && it.second.contains("\"route\":\"notes\"") })
        val detail = plugins.detail("plugin.com.example.source", "p1", "post")
        assertEquals("post", detail.item.stream)
        assertTrue(runtime.calls.any { it.first == "post" })
        val url = plugins.resolvePlayback("plugin.com.example.source", "p1", "1", "post")
        assertEquals("https://cdn.example/post.m3u8", url)
        assertTrue(runtime.calls.any { it.first == "postPlayback" })
        runtime.missing += "postPlayback"
        val fallback = plugins.resolvePlayback("plugin.com.example.source", "p1", "1", "post")
        assertEquals("https://cdn.example/video.m3u8", fallback)
        assertTrue(runtime.calls.any { it.first == "playback" })
        db.close()
    }

    private fun database(context: android.content.Context): HolyVideoDatabase {
        return Room.databaseBuilder(context, HolyVideoDatabase::class.java, "plugin-post.db")
            .addMigrations(
                HolyVideoDatabase.MIGRATION_1_2,
                HolyVideoDatabase.MIGRATION_2_3,
                HolyVideoDatabase.MIGRATION_3_4,
                HolyVideoDatabase.MIGRATION_4_5,
                HolyVideoDatabase.MIGRATION_5_6,
                HolyVideoDatabase.MIGRATION_6_7,
                HolyVideoDatabase.MIGRATION_7_8,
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

    private class RecordingRuntime : PluginRuntime {
        val calls = mutableListOf<Pair<String, String>>()
        var missing = mutableSetOf<String>()

        override fun install(code: String, timeoutMs: Int) = Unit

        override fun call(method: String, argsJson: String, timeoutMs: Int): PluginCall {
            calls += method to argsJson
            if (method in missing) return PluginCall.Missing
            return when (method) {
                "init" -> PluginCall.Value("""{"ok":true}""")
                "postCategory" -> PluginCall.Value("""{"items":[{"id":"p1","title":"示例","image":"/a.jpg"}]}""")
                "post" -> PluginCall.Value("""{"id":"p1","title":"示例","episodes":[{"title":"一","ep":"1"}]}""")
                "postPlayback" -> PluginCall.Value("""{"streams":{"main":"https://cdn.example/post.m3u8"}}""")
                "playback" -> PluginCall.Value("""{"streams":{"main":"https://cdn.example/video.m3u8"}}""")
                else -> PluginCall.Missing
            }
        }

        override fun close() = Unit
    }
}

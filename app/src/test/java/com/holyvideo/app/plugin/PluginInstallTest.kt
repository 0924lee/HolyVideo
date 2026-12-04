package com.holyvideo.app.plugin

import androidx.room.Room
import com.holyvideo.app.data.HolyVideoDatabase
import com.holyvideo.app.data.LibraryRepository
import com.holyvideo.app.data.SettingsStore
import com.holyvideo.app.xcollect.XSession
import com.holyvideo.app.xcollect.XTransport
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class)
class PluginInstallTest {
    @Test
    fun sourceDirectoriesTryAliasesAndOpenWorksByUsername() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val document = PluginPackageParser.parse(packageJson("1.0.0", "com.example.directories"))
        val db = Room.inMemoryDatabaseBuilder(context, HolyVideoDatabase::class.java).build()
        try {
            val plugins = PluginRepository(context, db, PluginWire { error("目录样例不需要网络") }) {
                FakeRuntime { method, argsJson ->
                    val args = Json.parseToJsonElement(argsJson).jsonObject
                    when (method) {
                        "rankings", "authors" -> PluginCall.Value("""{"items":[]}""")
                        "hot" -> PluginCall.Value("""{"items":[{}]}""")
                        "api_rank" -> if (args["kind"] == JsonPrimitive("recommend")) {
                            PluginCall.Value("""{"type":"recommend","items":[{"video_id":7,"title":"推荐作品","cover":"/rank.jpg"}]}""")
                        } else {
                            PluginCall.Value("""{"type":"hot","items":[]}""")
                        }
                        "api_popular_authors" -> {
                            assertEquals(JsonPrimitive(1), args["page"])
                            assertEquals(JsonPrimitive(80), args["size"])
                            PluginCall.Value("""{"items":[{"username":"alice","nickname":"小艾","avatar":"/alice.jpg","counts":{"fans":42}}]}""")
                        }
                        "authorVideos" -> {
                            assertEquals(JsonPrimitive("alice"), args["author"])
                            assertEquals(JsonPrimitive("alice"), args["username"])
                            PluginCall.Value("""{"items":[{"video_id":8,"title":"作者作品"}]}""")
                        }
                        else -> PluginCall.Missing
                    }
                }
            }
            plugins.install(listOf(document), "")
            try {
                val ranked = plugins.rankings(document.catalogId, 1)!!.items.single()
                assertEquals("7", ranked.vodId)
                assertEquals("https://example.com/rank.jpg", ranked.pic)
                val person = plugins.authorDirectory(document.catalogId).people.single()
                assertEquals("小艾", person.name)
                assertEquals("42", person.fans)
                assertEquals("https://example.com/alice.jpg", person.avatar)
                val work = plugins.authorVideos(document.catalogId, person.worksKey, 1).items.single()
                assertEquals("8", work.vodId)
                assertEquals("作者作品", work.name)
            } finally {
                plugins.categories(document.catalogId, force = true)
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun installOverwritesSameIdAndStaysOutOfClipsAndRefresh() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val name = "plugin-install.db"
        context.deleteDatabase(name)
        var remote = packageJson("1.1.0")
        val wire = PluginWire {
            PluginHttpResponse(true, 200, it.url, emptyMap(), remote.toByteArray())
        }
        val db = database(context, name)
        val plugins = PluginRepository(context, db, wire) { FakeRuntime() }
        plugins.install(listOf(PluginPackageParser.parse(packageJson("1.0.0"))), "")
        plugins.install(listOf(PluginPackageParser.parse(packageJson("1.1.0"))), "")
        assertEquals(setOf("com.example.source"), plugins.installedIds())
        assertEquals("已是最新 v1.1.0", plugins.update("plugin.com.example.source"))
        remote = packageJson("1.0.0")
        assertEquals("远端版本更旧，没有更换。", plugins.update("plugin.com.example.source"))
        remote = packageJson("9.0.0", id = "com.example.other")
        assertEquals("这不是同一个插件。", plugins.update("plugin.com.example.source"))
        db.close()
        val settings = SettingsStore(context)
        val repo = LibraryRepository(context, settings, name)
        repo.start()
        repo.awaitReady()
        assertTrue(repo.clips("", "").isEmpty())
        assertTrue(repo.clips("plugin.com.example.source", "").isEmpty())
        assertTrue(repo.catalogList().any { it.sourcePlatform == "plugin" && it.clipCount == 0 })
        val refreshed = repo.refreshCatalog(
            "plugin.com.example.source",
            XSession("token", "ct0"),
            XTransport { _, _ -> error("不应该请求 X") },
        )
        assertTrue(refreshed.message.contains("插件请在卡片上检查更新"))
    }

    private fun database(context: android.content.Context, name: String): HolyVideoDatabase {
        return Room.databaseBuilder(context, HolyVideoDatabase::class.java, name)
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

    private fun packageJson(version: String, id: String = "com.example.source"): String {
        return """
            {
              "schemaVersion": 1,
              "manifest": {
                "id": "$id",
                "name": "示例源",
                "version": "$version",
                "apiVersion": "1",
                "runtime": {"kind": "quickjs", "entry": "inline"},
                "network": {"origins": ["https://example.com"], "mediaOrigins": ["https://cdn.example"]},
                "capabilities": {"home": true, "search": true}
              },
              "code": "module.exports = { init: function(){ return {ok:true}; } };",
              "updateUrls": ["https://cdn.example/pack.json"]
            }
        """.trimIndent()
    }

    private class FakeRuntime(
        private val response: (String, String) -> PluginCall = { _, _ -> PluginCall.Value("""{"ok":true}""") },
    ) : PluginRuntime {
        override fun install(code: String, timeoutMs: Int) = Unit
        override fun call(method: String, argsJson: String, timeoutMs: Int): PluginCall = response(method, argsJson)
        override fun close() = Unit
    }
}

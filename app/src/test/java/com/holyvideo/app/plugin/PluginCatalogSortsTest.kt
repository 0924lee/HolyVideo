package com.holyvideo.app.plugin

import androidx.room.Room
import com.holyvideo.app.cms.CmsAuthorRef
import com.holyvideo.app.cms.CmsTopicRef
import com.holyvideo.app.data.HolyVideoDatabase
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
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
class PluginCatalogSortsTest {
    @Test
    fun manifestReadsTopLevelCatalogSortsAndOmitsWhenAbsent() {
        val document = PluginPackageParser.parse(packageJson(withSorts = true))
        assertEquals(listOf("hot" to true, "new" to false), document.catalogSorts.map { it.key to it.default })
        assertEquals(listOf("热门", "最新"), document.catalogSorts.map { it.name })
        val plain = PluginPackageParser.parse(packageJson(withSorts = false))
        assertTrue(plain.catalogSorts.isEmpty())
        val channel = document.channels.single()
        assertEquals(listOf("latest", "hot"), channel.sorts.map { it.key })
        assertTrue(channel.sorts.first().default)
    }

    @Test
    fun tagTopicAndAuthorRequestsCarrySelectedSortOnlyWhenProvided() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val document = PluginPackageParser.parse(packageJson(withSorts = true))
        val db = Room.inMemoryDatabaseBuilder(context, HolyVideoDatabase::class.java).build()
        val calls = mutableListOf<Pair<String, JsonObject>>()
        try {
            val runtime = object : PluginRuntime {
                override fun install(code: String, timeoutMs: Int) = Unit
                override fun close() = Unit
                override fun call(method: String, argsJson: String, timeoutMs: Int): PluginCall {
                    val args = Json.parseToJsonElement(argsJson).jsonObject
                    calls += method to args
                    return when (method) {
                        "init" -> PluginCall.Value("""{"ok":true}""")
                        "tagVideos" -> PluginCall.Value(items("标签项"))
                        "topic" -> PluginCall.Value("""{"topic":{"id":"1","slug":"alpha","title":"专题"},"videos":${items("专题项")}}""")
                        "authorVideos" -> PluginCall.Value(items("作者项"))
                        "userVideos" -> PluginCall.Value(items("主页项"))
                        else -> PluginCall.Missing
                    }
                }
            }
            val plugins = PluginRepository(context, db, PluginWire { error("sorts need no network") }) { runtime }
            plugins.install(listOf(document), "")
            val catalogId = document.catalogId

            plugins.tagVideosFlow(catalogId, "动作", 1, force = true, sort = "hot").toList()
            var last = calls.last { it.first == "tagVideos" }.second
            assertEquals("hot", last["sort"].toString().trim('"'))
            plugins.tagVideosFlow(catalogId, "动作", 1, force = true, sort = "").toList()
            last = calls.last { it.first == "tagVideos" }.second
            assertFalse(last.containsKey("sort"))
            assertEquals("动作", last["tag"].toString().trim('"'))

            plugins.topicVideosFlow(catalogId, CmsTopicRef.pack("1", "alpha"), 1, force = true, sort = "new").toList()
            last = calls.last { it.first == "topic" }.second
            assertEquals("new", last["sort"].toString().trim('"'))
            plugins.topicVideosFlow(catalogId, CmsTopicRef.pack("1", "alpha"), 1, force = true, sort = "").toList()
            last = calls.last { it.first == "topic" }.second
            assertFalse(last.containsKey("sort"))
            assertEquals("alpha", last["slug"].toString().trim('"'))

            plugins.authorVideosFlow(catalogId, "alice", 1, force = true, sort = "hot").toList()
            last = calls.last { it.first == "authorVideos" }.second
            assertEquals("hot", last["sort"].toString().trim('"'))
            plugins.authorVideosFlow(catalogId, "alice", 1, force = true, sort = "").toList()
            last = calls.last { it.first == "authorVideos" }.second
            assertFalse(last.containsKey("sort"))
            assertEquals("alice", last["author"].toString().trim('"'))

            plugins.authorVideosFlow(catalogId, CmsAuthorRef.pack("42", "alice"), 1, force = true, sort = "hot").toList()
            last = calls.last { it.first == "userVideos" }.second
            assertEquals("hot", last["sort"].toString().trim('"'))
            assertEquals("42", last["id"].toString().trim('"'))
            plugins.authorVideosFlow(catalogId, CmsAuthorRef.pack("42", "alice"), 1, force = true, sort = "").toList()
            last = calls.last { it.first == "userVideos" }.second
            assertFalse(last.containsKey("sort"))
        } finally {
            db.close()
        }
    }

    private fun items(prefix: String): String = """{"items":[{"id":"1","title":"$prefix","cover":"/a.jpg"}],"pagination":{"page":1,"pages":1,"size":20,"total":1}}"""

    private fun packageJson(withSorts: Boolean): String {
        val sorts = if (withSorts) {
            ""","sorts":[{"key":"hot","name":"热门","default":true},{"key":"new","name":"最新"}]"""
        } else {
            ""
        }
        return """
            {
              "schemaVersion": 1,
              "manifest": {
                "id": "com.example.sorts",
                "name": "排序源",
                "version": "1.0.0",
                "apiVersion": "1",
                "runtime": {"kind": "quickjs", "entry": "inline"},
                "network": {"origins": ["https://example.com"]},
                "capabilities": {"home": true, "search": true, "catalog": {"tags": true, "topics": true, "authors": true}},
                "catalog": {
                  "channels": [{"id":"clips","label":"频道","sorts":[{"key":"latest","name":"最新"},{"key":"hot","name":"热门"}]}]$sorts
                }
              },
              "code": "module.exports = {}",
              "updateUrls": ["https://example.com/pack.json"]
            }
        """.trimIndent()
    }
}

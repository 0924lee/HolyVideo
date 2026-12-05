package com.holyvideo.app.plugin

import androidx.room.Room
import com.holyvideo.app.data.HolyVideoDatabase
import com.holyvideo.app.data.LibraryRepository
import com.holyvideo.app.data.SettingsStore
import com.holyvideo.app.xcollect.XSession
import com.holyvideo.app.xcollect.XTransport
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicInteger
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
                            assertEquals(JsonPrimitive(100), args["size"])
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
    fun contractExportsServeRankingAuthorsWorksTopicsAndShortcuts() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val catalog = """, "catalog": {"shortcuts": [{"id": "hot-picks", "label": "热门推荐"}]}"""
        val document = PluginPackageParser.parse(packageJson("1.2.0", "com.example.contract", catalog))
        val db = Room.inMemoryDatabaseBuilder(context, HolyVideoDatabase::class.java).build()
        val calls = mutableListOf<String>()
        fun works(prefix: String, page: Int, pages: Int): String {
            val items = (1..20).joinToString(",") { """{"id":${page * 100 + it},"title":"$prefix$it","cover":"/w$it.jpg","hot":${5000 + it}}""" }
            return """{"items":[$items],"pagination":{"page":$page,"pages":$pages,"size":20,"total":${pages * 20}}}"""
        }
        try {
            val plugins = PluginRepository(context, db, PluginWire { error("契约样例不需要网络") }) {
                FakeRuntime { method, argsJson ->
                    calls += method
                    val args = Json.parseToJsonElement(argsJson).jsonObject
                    when (method) {
                        "rank" -> if (args["kind"] == JsonPrimitive("hot")) {
                            PluginCall.Value("""{"type":"hot","items":[{"rank":1,"video_id":11,"title":"榜一","cover":"/r.jpg","metric_value":9}]}""")
                        } else {
                            PluginCall.Value("""{"type":"other","items":[]}""")
                        }
                        "popularAuthors" -> {
                            assertEquals(JsonPrimitive(100), args["size"])
                            val page = args["page"].toString().toInt()
                            val count = if (page < 3) 100 else 30
                            val people = (1..count).joinToString(",") { index ->
                                val id = (page - 1) * 100 + index + 41
                                """{"id":$id,"username":"u$id","nickname":"作者$id","avatar":"/a$id.jpg","counts":{"followers":${1000 + id},"video_count":3}}"""
                            }
                            PluginCall.Value("""{"items":[$people],"pagination":{"page":$page,"pages":3,"size":100,"total":230}}""")
                        }
                        "userVideos" -> {
                            assertEquals(JsonPrimitive(42), args["id"])
                            PluginCall.Value(works("作品", args["page"].toString().toInt(), 2))
                        }
                        "topic" -> {
                            assertEquals(JsonPrimitive("alpha"), args["slug"])
                            PluginCall.Value("""{"topic":{"id":1,"slug":"alpha","title":"专题"},"videos":${works("专题", 1, 1)}}""")
                        }
                        "category" -> {
                            assertEquals(JsonPrimitive("hot-picks"), args["cate"])
                            assertEquals(JsonNull, args["sort"])
                            PluginCall.Value(works("热门", args["page"].toString().toInt(), 4))
                        }
                        else -> PluginCall.Missing
                    }
                }
            }
            plugins.install(listOf(document), "")
            try {
                val ranked = plugins.rankings(document.catalogId, 1)!!.items.single()
                assertEquals("11", ranked.vodId)
                assertEquals("https://example.com/r.jpg", ranked.pic)

                val directory = plugins.authorDirectory(document.catalogId)
                assertEquals(230, directory.people.size)
                assertEquals(230, directory.total)
                assertEquals(3, calls.count { it == "popularAuthors" })
                val person = directory.people.first()
                assertEquals("作者42", person.name)
                assertEquals("https://example.com/a42.jpg", person.avatar)
                assertEquals("1042", person.fans)
                assertEquals("3", person.works)

                val worksPage = plugins.authorVideos(document.catalogId, person.worksRoute, 1)
                assertEquals(20, worksPage.items.size)
                assertEquals(2, worksPage.pageCount)
                assertEquals("5001", worksPage.items.first().hits)
                assertFalse("authorVideos" in calls)
                assertFalse("search" in calls)

                val topic = plugins.topicVideos(document.catalogId, com.holyvideo.app.cms.CmsTopicRef.pack("1", "alpha"), 1)
                assertEquals(20, topic.items.size)

                val hot = plugins.browse(document.catalogId, "hot-picks", 1, force = true)
                assertEquals(20, hot.items.size)
                assertEquals(4, hot.pageCount)
                assertEquals(80, hot.total)
                assertTrue(calls.none { it.startsWith("api_") })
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

    @Test
    fun playbackRefererFallsBackToThePluginSiteNotItsId() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val db = Room.inMemoryDatabaseBuilder(context, HolyVideoDatabase::class.java).build()
        try {
            val plugins = PluginRepository(context, db, PluginWire { error("取站点地址不需要网络") }) { FakeRuntime() }
            val document = PluginPackageParser.parse(packageJson("1.0.0", "com.example.site"))
            plugins.install(listOf(document), "")
            assertEquals("", com.holyvideo.app.cms.CmsUrls.origin("com.example.site"))
            val site = plugins.siteOrigin(document.catalogId)
            assertEquals("https://example.com", site)
            assertEquals("", plugins.siteOrigin("plugin.com.example.missing"))
            val play = "https://cdn.example/v/playlist.m3u8"
            listOf("", "com.example.site", "plugin.com.example.site").forEach { sessionOrigin ->
                val opening = com.holyvideo.app.cms.CmsPlaybackOpening.plan(sessionOrigin, plugin = true, siteOrigin = site)
                assertEquals(com.holyvideo.app.cms.CmsRefererStep.ApiOrigin, opening.step)
                val headers = opening.headers(play)
                assertEquals("https://example.com", headers["Referer"])
                assertEquals("https://example.com", headers["Origin"])
                val wire = com.holyvideo.app.cms.CmsHeaderPolicy.sanitize(headers)
                assertEquals("https://example.com", wire["Referer"])
                assertEquals("https://example.com", wire["Origin"])
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun authorDirectoryShowsTheFirstPageBeforeLaterPages() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val document = PluginPackageParser.parse(packageJson("1.0.0", "com.example.authors"))
        val db = Room.inMemoryDatabaseBuilder(context, HolyVideoDatabase::class.java).build()
        val inflight = AtomicInteger(0)
        val peak = AtomicInteger(0)
        try {
            val plugins = PluginRepository(context, db, PluginWire { error("作者目录不需要网络") }) {
                FakeRuntime { method, argsJson ->
                    val now = inflight.incrementAndGet()
                    peak.updateAndGet { maxOf(it, now) }
                    try {
                        val args = Json.parseToJsonElement(argsJson).jsonObject
                        if (method != "popularAuthors") {
                            PluginCall.Missing
                        } else if (args["page"].toString().toInt() >= 2) {
                            error("后页失败")
                        } else {
                            val people = (1..3).joinToString(",") { index ->
                                """{"id":$index,"username":"u$index","nickname":"作者$index","head":{"url":"/h$index.jpg"}}"""
                            }
                            PluginCall.Value("""{"items":[$people],"pagination":{"page":1,"pages":4,"total":2}}""")
                        }
                    } finally {
                        inflight.decrementAndGet()
                    }
                }
            }
            plugins.install(listOf(document), "")
            val emitted = mutableListOf<com.holyvideo.app.cms.CmsAuthorDirectory>()
            plugins.authorDirectoryFlow(document.catalogId).toList(emitted)
            assertTrue(emitted.size >= 2)
            assertEquals(3, emitted.first().people.size)
            assertTrue(emitted.first().pending)
            assertEquals(3, emitted.first().total)
            assertEquals("https://example.com/h1.jpg", emitted.first().people.first().avatar)
            val last = plugins.authorDirectory(document.catalogId)
            assertEquals(3, last.people.size)
            assertEquals(3, last.total)
            assertFalse(last.pending)
            assertFalse(last.missing)
            assertEquals(1, peak.get())
        } finally {
            db.close()
        }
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

    private fun packageJson(version: String, id: String = "com.example.source", catalog: String = ""): String {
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
                "capabilities": {"home": true, "search": true}$catalog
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

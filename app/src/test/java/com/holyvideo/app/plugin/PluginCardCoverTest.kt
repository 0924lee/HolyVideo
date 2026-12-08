package com.holyvideo.app.plugin

import androidx.room.Room
import com.holyvideo.app.data.HolyVideoDatabase
import com.holyvideo.app.data.PluginListingCacheEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class)
class PluginCardCoverTest {
    private fun packageJson(id: String): String = """
        {
          "schemaVersion": 1,
          "manifest": {
            "id": "$id",
            "name": "示例源",
            "version": "1.0.0",
            "apiVersion": "1",
            "runtime": {"kind": "quickjs", "entry": "inline"},
            "network": {"origins": ["https://example.com"], "mediaOrigins": ["https://cdn.example"]},
            "capabilities": {"home": true, "search": true}
          },
          "code": "module.exports = { init: function(){ return {ok:true}; } };",
          "updateUrls": []
        }
    """.trimIndent()

    private class FakeRuntime(
        private val response: (String) -> PluginCall,
    ) : PluginRuntime {
        val calls = mutableListOf<String>()
        override fun install(code: String, timeoutMs: Int) = Unit
        override fun call(method: String, argsJson: String, timeoutMs: Int): PluginCall {
            if (method == "init") return PluginCall.Value("""{"ok":true}""")
            calls += method
            return response(method)
        }
        override fun close() = Unit
    }

    @Test
    fun ensureCoverUsesCachedListingWithoutRunningTheScript() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val db = Room.inMemoryDatabaseBuilder(context, HolyVideoDatabase::class.java).build()
        try {
            val runtime = FakeRuntime { error("缓存补封面不该跑脚本") }
            val plugins = PluginRepository(context, db, PluginWire { error("缓存补封面不需要网络") }) { runtime }
            val document = PluginPackageParser.parse(packageJson("com.example.cached"))
            plugins.install(listOf(document), "")
            val id = document.catalogId
            assertEquals("", db.catalogs().get(id)?.coverUrl)
            db.plugins().upsertListing(
                PluginListingCacheEntity(
                    catalogId = id,
                    kind = "home",
                    query = "",
                    page = 1,
                    payload = """{"items":[{"id":"1","title":"无图"},{"id":"2","title":"有图","cover":"https://cdn.example/b.jpg"}]}""",
                    fetchedAt = System.currentTimeMillis(),
                ),
            )
            assertEquals("https://cdn.example/b.jpg", plugins.ensureCover(id))
            assertEquals("https://cdn.example/b.jpg", db.catalogs().get(id)?.coverUrl)
            assertEquals(emptyList<String>(), runtime.calls)
        } finally {
            db.close()
        }
    }

    @Test
    fun ensureCoverFetchesHomeWhenNothingIsCached() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val db = Room.inMemoryDatabaseBuilder(context, HolyVideoDatabase::class.java).build()
        try {
            val plugins = PluginRepository(context, db, PluginWire { error("首页由脚本桩返回") }) {
                FakeRuntime { method ->
                    if (method == "home") {
                        PluginCall.Value("""{"items":[{"id":"9","title":"首页第一条","pic":"/home.jpg"}]}""")
                    } else {
                        PluginCall.Missing
                    }
                }
            }
            val document = PluginPackageParser.parse(packageJson("com.example.home"))
            plugins.install(listOf(document), "")
            val id = document.catalogId
            assertEquals("https://example.com/home.jpg", plugins.ensureCover(id))
            assertEquals("https://example.com/home.jpg", db.catalogs().get(id)?.coverUrl)
        } finally {
            db.close()
        }
    }

    @Test
    fun browsingWritesCardCoverFromLaterItemAndKeepsAGoodOne() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val db = Room.inMemoryDatabaseBuilder(context, HolyVideoDatabase::class.java).build()
        try {
            var home = """{"items":[{"id":"1","title":"无图"},{"id":"2","title":"有图","pic":"https://cdn.example/second.jpg"}]}"""
            val plugins = PluginRepository(context, db, PluginWire { error("首页由脚本桩返回") }) {
                FakeRuntime { method -> if (method == "home") PluginCall.Value(home) else PluginCall.Missing }
            }
            val document = PluginPackageParser.parse(packageJson("com.example.browse"))
            plugins.install(listOf(document), "")
            val id = document.catalogId
            plugins.browse(id, null, 1, force = true)
            assertEquals("https://cdn.example/second.jpg", db.catalogs().get(id)?.coverUrl)
            home = """{"items":[{"id":"3","title":"换了","pic":"https://cdn.example/other.jpg"}]}"""
            plugins.browse(id, null, 1, force = true)
            assertEquals("https://cdn.example/second.jpg", db.catalogs().get(id)?.coverUrl)
            assertEquals("https://cdn.example/second.jpg", plugins.ensureCover(id))
        } finally {
            db.close()
        }
    }

    @Test
    fun ensureCoverIgnoresNonPluginCatalogs() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val db = Room.inMemoryDatabaseBuilder(context, HolyVideoDatabase::class.java).build()
        try {
            val plugins = PluginRepository(context, db, PluginWire { error("不需要网络") }) { FakeRuntime { PluginCall.Missing } }
            assertEquals("", plugins.ensureCover("plugin.missing"))
        } finally {
            db.close()
        }
    }
}

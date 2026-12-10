package com.holyvideo.app.plugin

import androidx.room.Room
import com.holyvideo.app.data.HolyVideoDatabase
import com.holyvideo.app.data.PluginListingCacheEntity
import java.io.File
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
class PluginCardCoverTest {
    private val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xD9.toByte())

    private fun packageJson(id: String): String = """
        {
          "schemaVersion": 1,
          "manifest": {
            "id": "$id",
            "name": "示例源",
            "version": "1.0.0",
            "apiVersion": "1",
            "runtime": {"kind": "quickjs", "entry": "inline"},
            "network": {"origins": ["https://example.com"], "mediaOrigins": ["https://cdn.example", "https://pic.gwvoos.com"]},
            "capabilities": {"home": true, "search": true},
            "media": {"imageDecrypt": {"algorithm": "aes-128-cbc", "key": "f5d965df75336270", "iv": "97b60394abc2fbe1"}}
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

    private suspend fun <T> withCoverBridge(block: suspend () -> T): T {
        val previousWire = PluginCoverBridge.wire
        val previousSpec = PluginCoverBridge.spec
        // 默认探针立刻失败，ensureCover 退回第一张合法 https（单测不联网）。
        PluginCoverBridge.bind(
            PluginWire { request ->
                PluginHttpResponse(false, 404, request.url, emptyMap(), ByteArray(0))
            },
        ) { null }
        try {
            return block()
        } finally {
            PluginCoverBridge.bind(previousWire, previousSpec)
        }
    }

    @Test
    fun ensureCoverUsesCachedListingWithoutRunningTheScript() = runBlocking {
        withCoverBridge {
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
    }

    @Test
    fun ensureCoverFetchesHomeWhenNothingIsCached() = runBlocking {
        withCoverBridge {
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
    }

    @Test
    fun huangguoShapedHomeJsonWritesHttpsCdnCover() = runBlocking {
        withCoverBridge {
            val context = RuntimeEnvironment.getApplication()
            val db = Room.inMemoryDatabaseBuilder(context, HolyVideoDatabase::class.java).build()
            try {
                val cover = "https://pic.gwvoos.com/cover/demo-aes.jpg"
                val plugins = PluginRepository(context, db, PluginWire { error("首页由脚本桩返回") }) {
                    FakeRuntime { method ->
                        if (method == "home") {
                            // 黄果真实形态：cover/pic 双写，CDN https。
                            PluginCall.Value(
                                """{"items":[{"id":"1001","name":"短剧A","cover":"$cover","pic":"$cover"},{"id":"1002","name":"短剧B","cover":"","pic":""}],"page":1,"size":20}""",
                            )
                        } else {
                            PluginCall.Missing
                        }
                    }
                }
                val document = PluginPackageParser.parse(packageJson("local.av.huangguo"))
                plugins.install(listOf(document), "")
                val id = document.catalogId
                assertEquals(cover, plugins.ensureCover(id))
                assertEquals(cover, db.catalogs().get(id)?.coverUrl)
            } finally {
                db.close()
            }
        }
    }

    @Test
    fun cachedBrowsePathWritesCoverEvenIfNetworkRefreshIsSkipped() = runBlocking {
        withCoverBridge {
            val context = RuntimeEnvironment.getApplication()
            val db = Room.inMemoryDatabaseBuilder(context, HolyVideoDatabase::class.java).build()
            try {
                val cover = "https://cdn.example/cached-home.jpg"
                val runtime = FakeRuntime { error("缓存命中后 .first() 不应再跑脚本刷新") }
                val plugins = PluginRepository(context, db, PluginWire { error("不需要网络") }) { runtime }
                val document = PluginPackageParser.parse(packageJson("com.example.browse-cache"))
                plugins.install(listOf(document), "")
                val id = document.catalogId
                db.plugins().upsertListing(
                    PluginListingCacheEntity(
                        catalogId = id,
                        kind = "home",
                        query = "",
                        page = 1,
                        payload = """{"items":[{"id":"1","title":"缓存条目","cover":"$cover","pic":"$cover"}]}""",
                        fetchedAt = System.currentTimeMillis(),
                    ),
                )
                // browse().first() 只吃缓存 emit；封面必须在 emit 前由缓存路径写入。
                plugins.browse(id, null, 1, force = false)
                assertEquals(cover, db.catalogs().get(id)?.coverUrl)
                assertEquals(emptyList<String>(), runtime.calls)
            } finally {
                db.close()
            }
        }
    }

    @Test
    fun browsingWritesCardCoverFromLaterItemAndKeepsAGoodOne() = runBlocking {
        withCoverBridge {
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
    }

    @Test
    fun preferWorkingCoverKeepsDecryptableCandidate() = runBlocking {
        val previousWire = PluginCoverBridge.wire
        val previousSpec = PluginCoverBridge.spec
        val good = "https://pic.gwvoos.com/good.jpg"
        val bad = "https://pic.gwvoos.com/bad.jpg"
        PluginCoverBridge.bind(
            PluginWire { request ->
                when (request.url) {
                    bad -> PluginHttpResponse(true, 200, request.url, emptyMap(), "not-an-image".toByteArray())
                    good -> PluginHttpResponse(true, 200, request.url, emptyMap(), jpeg)
                    else -> PluginHttpResponse(false, 404, request.url, emptyMap(), ByteArray(0))
                }
            },
        ) { null }
        try {
            val context = RuntimeEnvironment.getApplication()
            val db = Room.inMemoryDatabaseBuilder(context, HolyVideoDatabase::class.java).build()
            try {
                val plugins = PluginRepository(context, db, PluginWire { error("首页由脚本桩返回") }) {
                    FakeRuntime { method ->
                        if (method == "home") {
                            PluginCall.Value(
                                """{"items":[{"id":"1","title":"坏图","pic":"$bad"},{"id":"2","title":"好图","pic":"$good"}]}""",
                            )
                        } else {
                            PluginCall.Missing
                        }
                    }
                }
                val document = PluginPackageParser.parse(packageJson("com.example.verify"))
                plugins.install(listOf(document), "")
                val id = document.catalogId
                assertEquals(good, plugins.ensureCover(id))
                assertEquals(good, db.catalogs().get(id)?.coverUrl)
            } finally {
                db.close()
            }
        } finally {
            PluginCoverBridge.bind(previousWire, previousSpec)
        }
    }

    @Test
    fun oversizedFirstCandidateIsNotPinned() = runBlocking {
        val previousWire = PluginCoverBridge.wire
        val previousSpec = PluginCoverBridge.spec
        val huge = "https://cdn.example/huge.jpg"
        val small = "https://cdn.example/small.jpg"
        PluginCoverBridge.bind(
            PluginWire { request ->
                if (request.url == huge) throw PluginInputException("响应太大。")
                PluginHttpResponse(true, 200, request.url, emptyMap(), jpeg)
            },
        ) { null }
        try {
            val context = RuntimeEnvironment.getApplication()
            val db = Room.inMemoryDatabaseBuilder(context, HolyVideoDatabase::class.java).build()
            try {
                val plugins = PluginRepository(context, db, PluginWire { error("首页由脚本桩返回") }) {
                    FakeRuntime { method ->
                        if (method == "home") {
                            PluginCall.Value(
                                """{"items":[{"id":"1","title":"过大","pic":"$huge"},{"id":"2","title":"可显示","pic":"$small"}]}""",
                            )
                        } else {
                            PluginCall.Missing
                        }
                    }
                }
                val document = PluginPackageParser.parse(packageJson("com.example.oversize"))
                plugins.install(listOf(document), "")
                val id = document.catalogId
                assertEquals(small, plugins.ensureCover(id))
                assertEquals(small, db.catalogs().get(id)?.coverUrl)
            } finally {
                db.close()
            }
        } finally {
            PluginCoverBridge.bind(previousWire, previousSpec)
        }
    }

    @Test
    fun storedOversizedCoverIsReplaced() = runBlocking {
        val previousWire = PluginCoverBridge.wire
        val previousSpec = PluginCoverBridge.spec
        val huge = "https://cdn.example/pinned.jpg"
        val small = "https://cdn.example/next.jpg"
        PluginCoverBridge.bind(
            PluginWire { request ->
                if (request.url == huge) throw PluginInputException("响应太大。")
                PluginHttpResponse(true, 200, request.url, emptyMap(), jpeg)
            },
        ) { null }
        try {
            val context = RuntimeEnvironment.getApplication()
            val db = Room.inMemoryDatabaseBuilder(context, HolyVideoDatabase::class.java).build()
            try {
                val plugins = PluginRepository(context, db, PluginWire { error("首页由脚本桩返回") }) {
                    FakeRuntime { PluginCall.Missing }
                }
                val document = PluginPackageParser.parse(packageJson("com.example.pinned"))
                plugins.install(listOf(document), "")
                val id = document.catalogId
                val catalog = db.catalogs().get(id)!!
                db.catalogs().upsert(catalog.copy(coverUrl = huge))
                db.plugins().upsertListing(
                    PluginListingCacheEntity(
                        catalogId = id,
                        kind = "home",
                        query = "",
                        page = 1,
                        payload = """{"items":[{"id":"1","pic":"$huge"},{"id":"2","pic":"$small"}]}""",
                        fetchedAt = System.currentTimeMillis(),
                    ),
                )
                assertEquals(small, plugins.repairCover(id, huge))
                assertEquals(small, db.catalogs().get(id)?.coverUrl)
            } finally {
                db.close()
            }
        } finally {
            PluginCoverBridge.bind(previousWire, previousSpec)
        }
    }

    @Test
    fun networkFailureDoesNotReplaceAStoredCover() = runBlocking {
        val previousWire = PluginCoverBridge.wire
        val previousSpec = PluginCoverBridge.spec
        val current = "https://cdn.example/current.jpg"
        val other = "https://cdn.example/other.jpg"
        PluginCoverBridge.bind(PluginWire { throw java.io.IOException("reset") }) { null }
        try {
            val context = RuntimeEnvironment.getApplication()
            val db = Room.inMemoryDatabaseBuilder(context, HolyVideoDatabase::class.java).build()
            try {
                val plugins = PluginRepository(context, db, PluginWire { error("首页由脚本桩返回") }) {
                    FakeRuntime { PluginCall.Missing }
                }
                val document = PluginPackageParser.parse(packageJson("com.example.keep"))
                plugins.install(listOf(document), "")
                val id = document.catalogId
                val catalog = db.catalogs().get(id)!!
                db.catalogs().upsert(catalog.copy(coverUrl = current))
                db.plugins().upsertListing(
                    PluginListingCacheEntity(
                        catalogId = id,
                        kind = "home",
                        query = "",
                        page = 1,
                        payload = """{"items":[{"id":"1","pic":"$current"},{"id":"2","pic":"$other"}]}""",
                        fetchedAt = System.currentTimeMillis(),
                    ),
                )
                assertEquals(current, plugins.repairCover(id, current))
                assertEquals(current, db.catalogs().get(id)?.coverUrl)
            } finally {
                db.close()
            }
        } finally {
            PluginCoverBridge.bind(previousWire, previousSpec)
        }
    }

    @Test
    fun undecodablePrimaryYieldsToFallback() = runBlocking {
        val previousWire = PluginCoverBridge.wire
        val previousSpec = PluginCoverBridge.spec
        val primary = "https://cdn.example/cipher.webp"
        val fallback = "https://cdn.example/plain.jpg"
        PluginCoverBridge.bind(
            PluginWire { request ->
                val body = if (request.url == fallback) jpeg else "ciphertext".toByteArray()
                PluginHttpResponse(true, 200, request.url, emptyMap(), body)
            },
        ) { null }
        try {
            val context = RuntimeEnvironment.getApplication()
            val db = Room.inMemoryDatabaseBuilder(context, HolyVideoDatabase::class.java).build()
            try {
                val plugins = PluginRepository(context, db, PluginWire { error("首页由脚本桩返回") }) {
                    FakeRuntime { PluginCall.Missing }
                }
                val document = PluginPackageParser.parse(packageJson("com.example.fallback"))
                plugins.install(listOf(document), "")
                val id = document.catalogId
                // 包里带了 imageDecrypt，但这段正文解不出图；下一张明文图应该顶上。
                val catalog = db.catalogs().get(id)!!
                db.catalogs().upsert(catalog.copy(coverUrl = primary))
                db.plugins().upsertListing(
                    PluginListingCacheEntity(
                        catalogId = id,
                        kind = "home",
                        query = "",
                        page = 1,
                        payload = """{"items":[{"id":"1","pic":"$primary","cover_fallbacks":["$fallback"]}]}""",
                        fetchedAt = System.currentTimeMillis(),
                    ),
                )
                assertEquals(fallback, plugins.repairCover(id, primary))
                assertEquals(fallback, db.catalogs().get(id)?.coverUrl)
            } finally {
                db.close()
            }
        } finally {
            PluginCoverBridge.bind(previousWire, previousSpec)
        }
    }

    @Test
    fun ensureCoverIgnoresNonPluginCatalogs() = runBlocking {
        withCoverBridge {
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

    @Test
    fun pluginCoverHintAndFailedRetryKeysAreDocumentedInCard() {
        // 编译期契约：资源卡用 pluginCoverHint 即时喂 URL；failed 钉死后按 remote 有限重试。
        val root = java.io.File(".").canonicalFile.let { dir ->
            generateSequence(dir) { it.parentFile }.first { File(it, "app/src/main/java/com/holyvideo/app").isDirectory }
        }
        val screen = File(root, "app/src/main/java/com/holyvideo/app/ui/compose/LibraryScreen.kt").readText()
        assertTrue(screen.contains("pluginCoverHint"))
        assertTrue(screen.contains("pluginReload"))
        assertTrue(screen.contains("pluginReload >= 3"))
        assertTrue(screen.contains("onPluginCoverRepair"))
        val vm = File(root, "app/src/main/java/com/holyvideo/app/ui/LibraryViewModel.kt").readText()
        assertTrue(vm.contains("pluginCardCovers"))
        assertTrue(vm.contains("repairPluginCover"))
    }
}

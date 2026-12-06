package com.holyvideo.app.park

import com.holyvideo.app.cms.CmsPlayRoute
import com.holyvideo.app.ui.compose.ImportMethod
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

class ParkHostTest {
    @Test
    fun catalogKeepsEveryScriptAndOnlyOpensVideoAndImages() {
        val root = repoRoot()
        val index = ParkCatalog.parse(File(root, "app/src/main/assets/park/sources/index.json").readText())
        assertEquals(2, index.apiVersion)
        assertEquals(101, index.sources.size)
        val files = index.sources.map { it.file }.toSet()
        assertEquals(index.sources.size, files.size)
        index.sources.forEach { entry ->
            assertTrue(entry.file, File(root, "app/src/main/assets/park/sources/${entry.file}").isFile)
        }
        val groups = index.groups()
        val later = setOf("feed", "asmr", "novel", "tavern", "game", "onlineGame", "other")
        assertTrue(groups.none { it.id in later })
        assertEquals(listOf("三次元美图", "二次元美图", "漫画"), groups.take(3).map { it.label })
        assertEquals("gallery", index.find("pixibb")?.category)
        assertEquals("三次元美图", ParkCatalog.label("gallery"))
        assertTrue(index.find("chub") != null)
        assertFalse(groups.any { group -> group.sources.any { it.key == "chub" } })
        assertTrue(ParkCatalog.enabled("doujin"))
        assertFalse(ParkCatalog.enabled("feed"))
        assertTrue(File(root, "app/src/main/assets/park/runtime/park_runtime.js").isFile)
        val notice = File(root, "app/src/main/assets/park/LICENSE").readText()
        assertTrue(notice.contains("MIT"))
        assertFalse(notice.contains("AGPL"))
    }

    @Test
    fun pagesDetailsChaptersAndVideosFollowTheContract() {
        val page = ParkModels.page(
            Json.parseToJsonElement(
                """{"sections":[{"title":"热门","items":[{"id":"1","title":"封面","cover":"https://cdn.example/a.jpg"}]}]}""",
            ),
            2,
        )
        assertEquals("1", page.items.single().id)
        assertEquals(2, page.page)
        val detail = ParkModels.detail(
            Json.parseToJsonElement("""{"id":"9","title":"作品","chapters":null,"singleChapterId":"_","tags":[{"name":"分组","tags":[{"name":"标签"}]}]}"""),
            "9",
        )
        assertTrue(detail.chapters.isEmpty())
        assertEquals("_", detail.readId())
        assertEquals(listOf("标签"), detail.tags)
        val chapter = ParkModels.chapter(
            Json.parseToJsonElement("""{"pages":[{"token":"tok","transform":{"type":"unscramble-strips","segments":8}}]}"""),
        )
        assertEquals("tok", chapter.pages.single().token)
        assertEquals(8, chapter.pages.single().segments)
        val videos = ParkModels.videos(
            Json.parseToJsonElement("""[{"url":"https://cdn.example/a.m3u8","format":"hls","preferred":true,"headers":{"Referer":"https://site.example/play"}}]"""),
        )
        assertEquals("https://site.example/play", videos.single().headers["Referer"])
        val lines = ParkPlayback.lines(videos)
        assertEquals("https://cdn.example/a.m3u8", lines.single().episodes.single().url)
        assertEquals(0, ParkPlayback.preferred(videos, lines))
        assertEquals("https://site.example/", ParkPlayback.origin("https://site.example/play"))
        val progressive = ParkModels.videos(
            Json.parseToJsonElement("""[{"url":"https://cdn.example/a.mp4","format":"mp4","label":"原片"}]"""),
        )
        assertEquals("mp4", progressive.single().format)
        assertEquals("原片", ParkPlayback.lines(progressive).single().name)
        val manifest = ParkModels.manifest(
            Json.parseToJsonElement(
                """{"key":"pix","name":"Pix","type":"comic","category":"gallery","imageNetwork":{"mode":"browser","origin":"https://cdn.example"}}""",
            ),
        )
        assertTrue(manifest.imageBrowser)
        assertEquals("https://cdn.example", manifest.imageOrigin)
        assertTrue(manifest.imageSource())
    }

    @Test
    fun browserDocumentMatchesTheRequestedPageAndSurvivesASplit() {
        assertTrue(
            ParkDocument.sameDocument(
                "https://missav.ai/cn/today-hot",
                "https://missav.ai/cn/today-hot?__cf_chl_tk=abc&__cf_chl_f_tk=def",
            ),
        )
        assertTrue(ParkDocument.sameDocument("https://missav.ai/cn/release/", "https://missav.ai/cn/release"))
        assertFalse(ParkDocument.sameDocument("https://missav.ai/cn/tcd-359", "https://missav.ai/cn/release"))
        assertFalse(ParkDocument.sameHost("https://missav.ai/cn/tcd-359", "https://example.com/"))
        assertTrue(ParkDocument.challenge("Just a moment...", "<html>"))
        assertFalse(ParkDocument.challenge("TCD-359", "<html><h1>TCD-359</h1>"))
        assertFalse(ParkDocument.accept("loading", 8000, 4, false))
        assertFalse(ParkDocument.accept("interactive", 8000, 1, false))
        assertTrue(ParkDocument.accept("interactive", 8000, 2, false))
        assertFalse(ParkDocument.accept("interactive", 8000, 2, true))
        assertTrue(ParkDocument.accept("complete", 400, 1, false))
        val packed = "playlist.m3u8".repeat(20_000)
        val parts = ParkDocument.chunks(packed)
        assertTrue(parts.size > 1)
        assertTrue(parts.all { it.length <= ParkDocument.CHUNK })
        assertEquals(packed, ParkDocument.assemble(parts))
        assertTrue(packed.length > ParkDocument.INLINE_BODY)
    }

    @Test
    fun leavingTheCompositionIsNotShownAsALoadFailure() {
        val left = CancellationException("The coroutine was canceled because it left the composition")
        assertEquals(null, ParkLoads.failureMessage(left, "加载失败"))
        val timedOut = runBlocking {
            runCatching { withTimeout(1) { delay(5_000) } }.exceptionOrNull()
        }
        assertEquals("页面响应超时", ParkLoads.failureMessage(timedOut ?: error("timeout missing"), "加载失败"))
        assertEquals("页面响应超时", ParkLoads.failureMessage(ParkException("页面响应超时", "NETWORK"), "加载失败"))
        assertEquals("加载失败", ParkLoads.failureMessage(IllegalStateException(" "), "加载失败"))
        val screens = File(repoRoot(), "app/src/main/java/com/holyvideo/app/ui/compose/ParkScreens.kt").readText()
        assertTrue(screens.contains("ParkLoads.failureMessage"))
        assertFalse(screens.contains("error = it.message"))
        val browser = File(repoRoot(), "app/src/main/java/com/holyvideo/app/park/ParkBrowser.kt").readText()
        assertFalse(browser.contains("decorView"))
        assertFalse(browser.contains("addView"))
        val engine = File(repoRoot(), "app/src/main/java/com/holyvideo/app/park/ParkEngine.kt").readText()
        assertTrue(engine.contains("__parkEpoch"))
        assertTrue(engine.contains("closedEvals"))
    }

    @Test
    fun stripsStayContiguousAndCookiesStayPartitioned() {
        val strips = ParkStrips.layout(10, 3)
        assertEquals(10, strips.sumOf { it.height })
        assertEquals(listOf(0, 4, 7), strips.map { it.dstY })
        assertEquals(listOf(6, 3, 0), strips.map { it.srcY })
        val cookies = ParkCookies(File.createTempFile("park-cookies", "").apply { delete(); mkdirs() })
        cookies.set("alpha", "https://example.com/a", mapOf("sid" to "one"))
        cookies.set("beta", "https://example.com/b", mapOf("sid" to "two"))
        assertEquals("one", cookies.get("alpha", "https://example.com/other")["sid"])
        assertEquals("two", cookies.get("beta", "https://example.com/other")["sid"])
        assertFalse(cookies.get("alpha", "https://example.com/other").containsValue("two"))
    }

    @Test
    fun cryptoMatchesTheRuntimeOperations() {
        val md5 = ParkCrypto.call("md5Hex", mapOf("text" to kotlinx.serialization.json.JsonPrimitive("abc")))
        assertEquals("900150983cd24fb0d6963f7d28e17f72", md5.jsonPrimitive.content)
        val batch = ParkCrypto.call(
            "md5Hex",
            mapOf("text" to Json.parseToJsonElement("""["a","b"]""") as JsonArray),
        ) as JsonArray
        assertEquals(2, batch.size)
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec("key".toByteArray(), "HmacSHA256"))
        val expected = mac.doFinal("The quick brown fox jumps over the lazy dog".toByteArray()).joinToString("") { "%02x".format(it) }
        val hmac = ParkCrypto.call(
            "hmacSha256Hex",
            mapOf(
                "key" to kotlinx.serialization.json.JsonPrimitive("key"),
                "text" to kotlinx.serialization.json.JsonPrimitive("The quick brown fox jumps over the lazy dog"),
            ),
        )
        assertEquals(expected, hmac.jsonPrimitive.content)
        val key = "0123456789abcdef"
        val iv = "abcdef0123456789"
        val cipher = javax.crypto.Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(
            javax.crypto.Cipher.ENCRYPT_MODE,
            javax.crypto.spec.SecretKeySpec(key.toByteArray(), "AES"),
            javax.crypto.spec.IvParameterSpec(iv.toByteArray()),
        )
        val plain = "cover-bytes".toByteArray()
        assertEquals("cover-bytes", ParkCrypto.aesCbcPkcs7(cipher.doFinal(plain), key, iv).toString(Charsets.UTF_8))
    }

    @Test
    fun websiteUsesTheExistingResourceRouteAndLeavesQuickJsAlone() {
        assertTrue(CmsPlayRoute.opensSource("park"))
        assertTrue(CmsPlayRoute.opensSource("plugin"))
        assertFalse(CmsPlayRoute.opensSource("x"))
        assertEquals(ImportMethod.Website, ImportMethod.fromIndex(5))
        val root = repoRoot()
        val plugins = File(root, "app/src/main/java/com/holyvideo/app/plugin/PluginPackage.kt").readText()
        assertTrue(plugins.contains("只接受接口版本 1。"))
        val shell = File(root, "app/src/main/java/com/holyvideo/app/ui/compose/AppShell.kt").readText()
        assertTrue(shell.contains("ParkBrowseScreen"))
        assertTrue(shell.contains("CmsSourceScreen"))
        val importer = File(root, "app/src/main/java/com/holyvideo/app/ui/compose/ImportScreen.kt").readText()
        assertTrue(importer.contains("ParkSitesForm"))
        assertTrue(File(root, "gradle/libs.versions.toml").readText().contains("miuix = \"0.9.5-rc01\""))
        assertEquals("https://k636174616c6f672d66616e7a61.source.park.invalid/", ParkEngine.origin("catalog-fanza"))
    }

    private fun repoRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(6) {
            val current = dir ?: return@repeat
            if (File(current, "app/src/main/assets/park/sources/index.json").isFile) return current
            dir = current.parentFile
        }
        error("park index not found")
    }
}

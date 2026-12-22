package com.holyvideo.app.park

import com.holyvideo.app.cms.CmsPlayRoute
import com.holyvideo.app.ui.compose.ImportMethod
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonObject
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
        assertFalse(ParkDocument.settled("complete", 400, 400, false))
        assertTrue(ParkDocument.settled("complete", 400, 500, false))
        assertTrue(ParkDocument.settled("interactive", 2_000, 500, false))
        assertFalse(ParkDocument.settled("interactive", 2_000, 500, true))
        assertTrue(ParkDocument.settled("loading", 2_000, 800, false))
        assertFalse(ParkDocument.settled("loading", 80, 800, false))
        assertFalse(ParkDocument.settled("loading", 2_000, 200, false))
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
        assertTrue(engine.contains("ParkRuntimePool"))
        assertFalse(screens.contains("CmsPlayerActivity"))
        assertFalse(screens.contains("ParkPlayerActivity"))
        assertTrue(screens.contains("ParkStage"))
        assertTrue(screens.contains("重试"))
        assertTrue(screens.contains("ParkLayout.columns"))
        assertFalse(screens.contains("GridCells.Adaptive"))
        assertTrue(screens.contains("登录后可使用原站账号功能"))
        assertTrue(screens.contains("继续播放"))
        assertTrue(screens.contains("相关推荐"))
        assertTrue(screens.contains("站内查找版本"))
        assertTrue(screens.contains("跨站查找版本"))
        assertTrue(screens.contains("已经到底了"))
        val manifest = File(repoRoot(), "app/src/main/AndroidManifest.xml").readText()
        assertFalse(manifest.contains("sensorLandscape"))
    }

    @Test
    fun browserSessionKeepsTheWebViewAgentAndShowsTheHttpStatus() {
        val http = ParkMessages.format("HTTP {status}", mapOf("status" to "403"), null)
        assertEquals("HTTP 403", http)
        assertFalse(http.contains("{"))
        val missav = ParkMessages.format("MissAV 返回 HTTP {value0}", mapOf("value0" to "403"), 403)
        assertEquals("MissAV 返回 HTTP 403", missav)
        assertFalse(missav.contains("{value0}"))
        assertFalse(missav.contains("{status}"))
        val parsed = Json.parseToJsonElement(
            """{"code":"HTTP","message":"HTTP {status}","status":403,"params":{"status":"403"},"body":"denied","diagnostics":{"transport":"browser"}}""",
        ).jsonObject
        val error = ParkMessages.failure(parsed, "加载失败")
        assertEquals("HTTP", error.code)
        assertEquals(403, error.status)
        assertEquals("403", error.params["status"])
        assertEquals("browser", error.diagnostics["transport"])
        assertEquals("denied", error.diagnostics["body"])
        assertEquals("HTTP 403", error.message)
        assertEquals("HTTP 403", ParkLoads.failureMessage(error, "加载失败"))
        val shown = ParkMessages.format("MissAV 返回 HTTP {value0}", emptyMap(), 403)
        assertTrue(shown.contains("403"))
        assertFalse(shown.contains("{"))
        val agent = ParkUserAgent.remember(
            "Mozilla/5.0 (Linux; Android 15; CPH2653; wv) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36",
        )
        assertFalse(agent.contains("wv"))
        assertTrue(agent.contains("Android 15"))
        assertEquals(agent, ParkUserAgent.current())
        listOf(
            "ParkBrowser.kt",
            "ParkEngine.kt",
            "ParkHttp.kt",
            "ParkNativeMedia.kt",
            "ParkBrowserMedia.kt",
            "ParkImages.kt",
        ).forEach { name ->
            val text = File(repoRoot(), "app/src/main/java/com/holyvideo/app/park/$name").readText()
            assertFalse(name, text.contains("CmsHeaderPolicy.USER_AGENT"))
            assertTrue(name, text.contains("ParkUserAgent"))
        }
        val browser = File(repoRoot(), "app/src/main/java/com/holyvideo/app/park/ParkBrowser.kt").readText()
        assertTrue(browser.contains("浏览器窗口没有挂上"))
        assertTrue(browser.contains("clicks < 3"))
        assertTrue(browser.contains("requiredCookies"))
        val engine = File(repoRoot(), "app/src/main/java/com/holyvideo/app/park/ParkEngine.kt").readText()
        assertTrue(engine.contains("parkError"))
        assertTrue(engine.contains("params"))
        val window = File(repoRoot(), "app/src/main/java/com/holyvideo/app/park/ParkWebWindow.kt").readText()
        assertTrue(window.contains("fun attach(web: WebView): Boolean"))
        assertFalse(window.contains("alpha = 0"))
        assertFalse(window.contains("-4000"))
        assertTrue(window.contains("PAGE_WIDTH = 1024"))
        assertTrue(window.contains("PAGE_HEIGHT = 768"))
        assertTrue(window.contains("alpha = 1f"))
        assertTrue(window.contains("WebView(window)"))
        assertFalse(window.contains("View.GONE"))
        val missavScript = File(repoRoot(), "app/src/main/assets/park/sources/missav.js").readText()
        val jableScript = File(repoRoot(), "app/src/main/assets/park/sources/jable.js").readText()
        assertEquals("browser", ParkMessages.networkMode(missavScript))
        assertEquals("browser", ParkMessages.networkMode(jableScript))
        val gate = ParkGate.fromNetwork(
            Json.parseToJsonElement(
                """{"confirmation":{"selector":"#age","readySelector":"#feed","requiredCookies":["cf_clearance"],"auto":{"clickSelector":"#enter"}}}""",
            ).jsonObject,
        )
        assertEquals(listOf("cf_clearance"), gate?.requiredCookies)
        assertEquals(null, ParkGate.fromNetwork(Json.parseToJsonElement("""{"mode":"browser"}""").jsonObject))
        assertTrue(ParkDocument.settled("loading", 2_000, 800, false))
        val screens = File(repoRoot(), "app/src/main/java/com/holyvideo/app/ui/compose/ParkScreens.kt").readText()
        assertFalse(screens.contains("CmsPlayerActivity"))
        val listing = "<html><title>最新上市</title>" + "card ".repeat(80) + "</html>"
        assertTrue(ParkChallenge.deliver(200, listing, "最新上市"))
        val legal = "<html><title>Access denied</title>unavailable for legal reasons error 451 cloudflare " + "x".repeat(180) + "</html>"
        assertTrue(ParkChallenge.pendingHard(451, legal, "Access denied"))
        assertFalse(ParkChallenge.deliver(451, legal, "Access denied"))
        assertFalse(ParkChallenge.deliver(403, legal, "Access denied"))
        val blocked = "<html>cf-error-details you have been blocked error code: 1020 " + "x".repeat(180) + "</html>"
        assertTrue(ParkChallenge.firewall(blocked))
        assertFalse(ParkChallenge.markers(blocked, "Attention Required"))
        assertFalse(ParkChallenge.deliver(451, blocked, "Attention Required"))
        val mentioned = "<html><title>最新上市</title>cloudflare " + "card ".repeat(80) + "</html>"
        assertTrue(ParkChallenge.deliver(200, mentioned, "最新上市"))
        assertFalse(ParkChallenge.pendingHard(200, mentioned, "最新上市"))
        val point = ParkChallengeInput.locate(2048, 1536, 1024.0, 768.0, 100.0, 40.0)
        assertEquals(200f, point!!.first, 0.01f)
        assertEquals(80f, point.second, 0.01f)
        assertEquals(null, ParkChallengeInput.locate(1024, 100, 1024.0, 768.0, 100.0, 40.0))
        assertEquals(null, ParkChallengeInput.locate(1024, 768, 1024.0, 768.0, -1.0, 40.0))
        assertTrue(ParkChallenge.allowNavigation("about:blank", false, false))
        assertTrue(ParkChallenge.allowNavigation("https://challenges.cloudflare.com/cdn-cgi/challenge", false, false))
        assertFalse(ParkChallenge.allowNavigation("https://evil.example/a", false, false))
        assertFalse(ParkChallenge.allowNavigation("https://user:pass@challenges.cloudflare.com/a", false, false))
        assertFalse(ParkChallenge.allowNavigation("https://missav.ai/cn/new", true, false))
        assertTrue(ParkChallenge.allowNavigation("https://missav.ai/cn/new", true, true))
        assertTrue(browser.contains("ParkChallenge.markers"))
        assertTrue(browser.contains("ParkChallenge.deliver"))
        assertTrue(browser.contains("shouldOverrideUrlLoading"))
        assertTrue(browser.contains("ParkWebWindow.create"))
        assertFalse(browser.contains("WebView(application)"))
        assertFalse(browser.contains("just a moment|attention required"))
    }

    @Test
    fun runtimeStaysWhileACallIsRunningAndLeavesAfterItIsIdle() {
        val now = 1_000_000L
        val warm = listOf(
            ParkRuntimePool.Runtime("missav", now - 1_000, busy = true),
            ParkRuntimePool.Runtime("jable", now - 10_000, busy = false),
        )
        assertEquals(emptyList<String>(), ParkRuntimePool.victims(warm, now))
        val idle = List(ParkRuntimePool.MAX + 1) { index ->
            ParkRuntimePool.Runtime("s$index", now - 30_000 - index, busy = false)
        }
        val excess = ParkRuntimePool.victims(idle, now)
        assertEquals("s${ParkRuntimePool.MAX}", excess.single())
        val stale = listOf(ParkRuntimePool.Runtime("old", now - ParkRuntimePool.IDLE_MS - 1, busy = false))
        assertEquals(listOf("old"), ParkRuntimePool.victims(stale, now))
        val held = listOf(ParkRuntimePool.Runtime("old", now - ParkRuntimePool.IDLE_MS - 1, busy = true))
        assertEquals(emptyList<String>(), ParkRuntimePool.victims(held, now))
    }

    @Test
    fun mediaPolicySplitsBrowserAndNativeAndRejectsAForeignAddress() {
        val browser = ParkMediaPolicy.fromManifest(
            Json.parseToJsonElement(
                """{"key":"missav","homepage":"https://missav.ai/","media":{"mode":"browser","scope":"session","origin":"https://missav.ai"}}""",
            ).jsonObject,
            "https://missav.ai/video.m3u8",
        )
        assertTrue(browser.browser())
        assertEquals("https://missav.ai", browser.origin)
        browser.validate("https://missav.ai/video.m3u8")
        try {
            browser.validate("https://cdn.example/a.ts")
            error("unauthorized media was accepted")
        } catch (failure: ParkException) {
            assertEquals("CONFIG", failure.code)
        }
        val native = ParkMediaPolicy.fromManifest(
            Json.parseToJsonElement(
                """{"key":"demo","homepage":"https://demo.example/","domains":["demo.example"],"media":{"mode":"native","origin":"https://demo.example","domains":["cdn.demo.example"]}}""",
            ).jsonObject,
        )
        assertFalse(native.browser())
        native.validate("https://cdn.demo.example/a.mp4")
        try {
            native.validate("https://evil.example/a.mp4")
            error("foreign media was accepted")
        } catch (failure: ParkException) {
            assertEquals("CONFIG", failure.code)
        }
        val headers = native.requestHeaders(mapOf("Referer" to "https://demo.example/play"))
        assertEquals("https://demo.example/play", headers["Referer"])
        try {
            native.requestHeaders(mapOf("Cookie" to "sid=1"))
            error("cookie header was accepted")
        } catch (failure: ParkException) {
            assertEquals("CONFIG", failure.code)
        }
    }

    @Test
    fun challengeIsNotAFirewallBlockAndALongTsListIsRecognized() {
        assertTrue(ParkChallenge.markers("<html>", "Just a moment..."))
        assertFalse(ParkChallenge.markers("<html>cf-error-details you have been blocked error code: 1006</html>", "Attention Required"))
        assertTrue(ParkChallenge.frameAllowed("https://challenges.cloudflare.com/cdn-cgi/challenge", false))
        assertFalse(ParkChallenge.frameAllowed("https://challenges.cloudflare.com/cdn-cgi/challenge", true))
        assertFalse(ParkChallenge.firewall("<html>Just a moment</html>"))
        val playlist = """
            #EXTM3U
            #EXT-X-TARGETDURATION:6
            #EXTINF:6,
            https://cdn.example/a.ts
            #EXTINF:6,
            seg-1.ts
        """.trimIndent()
        val media = ParkHls.media(playlist, "https://cdn.example/list.m3u8")
        assertEquals(listOf("https://cdn.example/a.ts", "https://cdn.example/seg-1.ts"), media.segments)
        val local = ParkHls.local(media) { index -> "s/$index" }
        assertTrue(local.contains("s/0"))
        assertTrue(local.contains("s/1"))
        assertFalse(local.contains("#EXT-X-ENDLIST"))
        assertFalse(local.contains("https://cdn.example/a.ts"))
        val mapped = ParkHls.media(
            """
            #EXTM3U
            #EXT-X-MAP:URI="init.mp4"
            #EXTINF:6,
            https://cdn.example/a.m4s
            #EXT-X-ENDLIST
            """.trimIndent(),
            "https://cdn.example/list.m3u8",
        )
        assertEquals("https://cdn.example/init.mp4", mapped.mapUrl)
        val rewrittenMap = ParkHls.local(mapped) { index -> "s/$index" }
        assertTrue(rewrittenMap.contains("#EXT-X-MAP:URI=\"map.bin\""))
        assertFalse(rewrittenMap.contains("https://cdn.example/init.mp4"))
        assertTrue(rewrittenMap.contains("#EXT-X-PLAYLIST-TYPE:VOD"))
        assertTrue(rewrittenMap.contains("#EXT-X-ENDLIST"))
        val many = (0 until 121).joinToString("\n") { index -> "#EXTINF:6,\nhttps://cdn.example/$index.ts" }
        val longList = ParkHls.media("#EXTM3U\n$many\n#EXT-X-ENDLIST\n", "https://cdn.example/list.m3u8")
        val longLocal = ParkHls.local(longList) { index -> "s/$index" }
        assertEquals(121, longList.segments.size)
        assertTrue(longLocal.contains("s/0"))
        assertTrue(longLocal.contains("s/120"))
        assertTrue(longList.ended)
        val encrypted = """
            #EXTM3U
            #EXT-X-TARGETDURATION:6
            #EXT-X-KEY:METHOD=AES-128,URI="https://cdn.example/key"
            #EXTINF:6,
            https://cdn.example/a.ts
            #EXT-X-ENDLIST
        """.trimIndent()
        val locked = ParkHls.media(encrypted, "https://cdn.example/list.m3u8")
        assertEquals("https://cdn.example/key", locked.keys.single()?.url)
        assertEquals(16, locked.keys.single()?.iv?.size)
        val rewritten = ParkHls.local(locked) { index -> "s/$index" }
        assertTrue(rewritten.contains("s/0"))
        assertFalse(rewritten.contains("#EXT-X-KEY"))
        assertFalse(rewritten.contains("https://cdn.example/key"))
        val cipher = javax.crypto.Cipher.getInstance("AES/CBC/PKCS5Padding")
        val secret = ByteArray(16) { (it + 1).toByte() }
        val vector = ByteArray(16)
        cipher.init(
            javax.crypto.Cipher.ENCRYPT_MODE,
            javax.crypto.spec.SecretKeySpec(secret, "AES"),
            javax.crypto.spec.IvParameterSpec(vector),
        )
        val plain = "segment-bytes!!".toByteArray()
        assertEquals("segment-bytes!!", ParkHls.clear(cipher.doFinal(plain), secret, vector).toString(Charsets.UTF_8))
        assertTrue(ParkRemux.singleTransportStream("ts", "https://cdn.example/a.ts", 1))
        assertFalse(ParkRemux.singleTransportStream("ts", "https://cdn.example/a.ts", 40))
        assertTrue(ParkRemux.longTransportPlaylist(121, "https://cdn.example/a.ts"))
        assertFalse(ParkRemux.longTransportPlaylist(121, "https://cdn.example/a.m4s"))
        assertFalse(ParkRemux.singleTransportStream("hls", "https://cdn.example/a.m3u8", 40))
        assertEquals("xvsr-912", ParkIds.work("https://missav.ai/dm18/cn/xvsr-912"))
        assertEquals("xvsr-912", ParkIds.work("xvsr-912"))
        assertEquals(ParkLayout.Kind.Grid, ParkLayout.kind("video", "", listOf("work"), 0))
        assertEquals(ParkLayout.Kind.List, ParkLayout.kind("video", "list", listOf("work"), 0))
        assertEquals(ParkLayout.Kind.Posts, ParkLayout.kind("video", "grid", listOf("post"), 0))
        assertEquals(ParkLayout.Kind.Sections, ParkLayout.kind("comic", "", listOf("work"), 2))
        val grouped = ParkModels.page(
            Json.parseToJsonElement(
                """{"sections":[{"title":"推荐","items":[{"id":"1","title":"甲"}]},{"title":"最新","items":[{"id":"2","title":"乙","cover":""}]}],"page":1,"hasNext":false}""",
            ),
            1,
        )
        assertEquals(2, grouped.sections.size)
        assertEquals(ParkLayout.Kind.Sections, ParkLayout.kind("comic", "", grouped.items.map { it.presentation }, grouped.sections.size))
        assertEquals("", grouped.sections[1].items.single().cover)
        assertEquals(3, ParkLayout.columns(390f))
        assertEquals(2, ParkLayout.columns(320f))
        assertEquals(4, ParkLayout.columns(600f))
        assertEquals(5, ParkLayout.columns(900f))
        assertEquals(7, ParkLayout.columns(1200f))
        assertEquals(16f / 9f, ParkLayout.aspect(emptyList(), true))
        assertEquals(0.7f, ParkLayout.aspect(emptyList(), false))
        assertEquals(ParkLayout.Kind.Grid, ParkLayout.kind("video", "", listOf("media"), 0))
        val marked = ParkModels.page(
            Json.parseToJsonElement("""{"items":[{"id":"dldss-592","title":"作品","duration":"2:35:22","badge":"4K","coverAspect":1.77,"workCode":"DLDSS-592","editions":["中文字幕"]}],"page":1,"hasNext":false}"""),
            1,
        ).items.single()
        assertEquals("2:35:22", marked.duration)
        assertEquals("4K", marked.badge)
        assertEquals("DLDSS-592", marked.workCode)
        assertEquals(listOf("中文字幕"), marked.editions)
        val unmarked = ParkModels.page(
            Json.parseToJsonElement("""{"items":[{"id":"plain","title":"无角标"}],"page":1,"hasNext":false}"""),
            1,
        ).items.single()
        assertEquals("", unmarked.badge)
        assertEquals("", unmarked.duration)
        val detail = ParkModels.detail(
            Json.parseToJsonElement(
                """{"id":"dldss-592","title":"完整标题","uploaded":"2026-12-05","workCode":"DLDSS-592","tags":[{"namespace":"genre","label":"类型","tags":[{"name":"人妻"}]}],"variants":[{"id":"dldss-592-uncensored","title":"无码","editions":["无码"]}],"related":[{"id":"other","title":"相关"}]}""",
            ),
            "dldss-592",
        )
        assertEquals("2026-12-05", detail.uploaded)
        assertEquals("人妻", detail.tags.single())
        assertEquals("无码", detail.variants.single().editions.single())
        assertEquals("other", detail.related.single().id)
        val manifest = ParkModels.manifest(
            Json.parseToJsonElement(
                """{"key":"missav","name":"MissAV","type":"video","category":"jav","browseLayout":"","defaultFeed":"today-hot","feeds":[{"key":"new","label":"最近更新"},{"key":"categories","label":"分类","options":[{"key":"category","label":"分类","dynamic":true,"values":[]}]}],"searchFilters":[{"key":"sort","label":"排序","values":[{"value":"released_at","label":"发行日期"}]}],"account":{"type":"cookies","loginUrl":"https://missav.ai","required":false},"capabilities":{"search":true,"videos":true,"related":true,"filterOptions":true,"interaction":true}}""",
            ),
        )
        assertTrue(manifest.hasAccount)
        assertFalse(manifest.accountRequired)
        assertEquals("https://missav.ai", manifest.accountLoginUrl)
        assertTrue(manifest.feeds.first { it.key == "categories" }.options.single().dynamic)
        assertEquals("发行日期", manifest.searchFilters.single().values.single().label)
        assertEquals(ParkLayout.Kind.Grid, ParkLayout.kind(manifest.type, manifest.browseLayout, listOf("work"), 0))
        val root = repoRoot()
        val missav = File(root, "app/src/main/assets/park/sources/missav.js").readText()
        val jm = File(root, "app/src/main/assets/park/sources/jm.js").readText()
        val posts = File(root, "app/src/main/assets/park/sources/x.js").readText()
        val listed = File(root, "app/src/main/assets/park/sources/literotica_audio.js").readText()
        assertTrue(missav.contains("duration"))
        assertFalse(missav.contains("browseLayout"))
        assertEquals(ParkLayout.Kind.Grid, ParkLayout.kind("video", "", listOf("work"), 0))
        assertTrue(jm.contains("sections"))
        assertEquals(ParkLayout.Kind.Sections, ParkLayout.kind("comic", "", listOf("work"), 2))
        assertTrue(posts.contains("presentation:'post'") || posts.contains("presentation: 'post'"))
        assertEquals(ParkLayout.Kind.Posts, ParkLayout.kind("video", "", listOf("post"), 0))
        assertTrue(listed.contains("browseLayout: 'list'"))
        assertEquals(ParkLayout.Kind.List, ParkLayout.kind("voice", "list", listOf("work"), 0))
        val cacheKey = ParkHomeCache.key("park-missav", "feed", "today-hot", 1, null)
        val cached = ParkModels.page(Json.parseToJsonElement("""{"items":[{"id":"a","title":"甲","duration":"1:00"}],"page":1,"hasNext":false}"""), 1)
        ParkHomeCache.save(cacheKey, cached, now = 1_000L)
        assertEquals("1:00", ParkHomeCache.fresh(cacheKey, now = 1_000L + 60_000)?.items?.single()?.duration)
        assertEquals(null, ParkHomeCache.fresh(cacheKey, now = 1_000L + ParkHomeCache.FRESH_MS + 1))
        assertEquals("甲", ParkHomeCache.any(cacheKey)?.items?.single()?.title)
        ParkHomeCache.drop(cacheKey)
        assertEquals(null, ParkHomeCache.any(cacheKey))
        val emptyKey = ParkHomeCache.key("park-missav", "feed", "empty", 1, null)
        ParkHomeCache.save(emptyKey, ParkModels.page(Json.parseToJsonElement("""{"items":[],"page":1,"hasNext":false}"""), 1), now = 5L)
        assertEquals(null, ParkHomeCache.any(emptyKey))
        ParkWatch.mark("park-missav", "dldss-592", 6_000L)
        assertTrue(ParkWatch.resumed("park-missav", "dldss-592"))
        assertFalse(ParkWatch.resumed("park-missav", "other"))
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
        assertEquals(ImportMethod.X, ImportMethod.fromIndex(5))
        val root = repoRoot()
        val plugins = File(root, "app/src/main/java/com/holyvideo/app/plugin/PluginPackage.kt").readText()
        assertTrue(plugins.contains("只接受接口版本 1。"))
        val shell = File(root, "app/src/main/java/com/holyvideo/app/ui/compose/AppShell.kt").readText()
        assertTrue(shell.contains("openLeePark"))
        assertFalse(shell.contains("ParkBrowseScreen"))
        assertTrue(shell.contains("CmsSourceScreen"))
        val importer = File(root, "app/src/main/java/com/holyvideo/app/ui/compose/ImportScreen.kt").readText()
        assertFalse(importer.contains("ImportMethod.Website"))
        assertFalse(importer.contains("\"网站\""))
        assertFalse(importer.contains("ParkSitesForm"))
        val library = File(root, "app/src/main/java/com/holyvideo/app/ui/compose/LibraryScreen.kt").readText()
        val menu = library.substring(library.indexOf("GlassTransformPopup("), library.indexOf("CatalogReorderColumn("))
        assertTrue(menu.indexOf("资源导出") < menu.indexOf("秘密基地"))
        assertTrue(menu.contains("openLeePark(context)"))
        val entry = File(root, "app/src/main/java/com/holyvideo/app/ui/compose/LeeParkEntry.kt").readText()
        // 秘密基地入口改为原生 Compose + Miuix（:leepark）；旧 Flutter MainActivity 只作回退保留。
        assertTrue(entry.contains("com.holyvideo.app.leepark.LeeParkNativeActivity"))
        assertFalse(entry.contains("CmsPlayerActivity"))
        val legacy = File(root, "app/src/main/java/com/holyvideo/app/leepark/ParkApp.kt").readText()
        assertTrue(legacy.contains("com.Leepark.Lee_park.MainActivity"))
        assertTrue(File(root, "gradle/libs.versions.toml").readText().contains("miuix = \"0.9.5-rc06\""))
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

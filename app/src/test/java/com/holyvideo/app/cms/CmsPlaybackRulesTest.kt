package com.holyvideo.app.cms

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CmsPlaybackRulesTest {
    @Test
    fun detailChipsNumberEpisodesAndPagingFollowsTheImportPager() {
        assertEquals("第1集", CmsPlayerGestures.episodeChipLabel(0))
        assertEquals("第2集", CmsPlayerGestures.episodeChipLabel(1))
        assertTrue(CmsEpisodePagerPolicy.enabled(landscape = false, scrubbing = false, count = 3, gestures = true))
        assertFalse(CmsEpisodePagerPolicy.enabled(landscape = true, scrubbing = false, count = 3, gestures = true))
        assertFalse(CmsEpisodePagerPolicy.enabled(landscape = false, scrubbing = true, count = 3, gestures = true))
        assertFalse(CmsEpisodePagerPolicy.enabled(landscape = false, scrubbing = false, count = 1, gestures = true))
        assertFalse(CmsEpisodePagerPolicy.enabled(landscape = false, scrubbing = false, count = 3, gestures = false))
    }

    @Test
    fun preferredLineScoresHttpsM3u8AheadOfCleartext() {
        val lines = PlayUrlParser.parse(
            "明文\$\$\$直链\$\$\$切片",
            "第1集\$http://cdn.example/a.m3u8#" +
                "\$\$\$第1集\$https://cdn.example/a.mp4#" +
                "\$\$\$第1集\$https://cdn.example/a.m3u8#第2集\$http://cdn.example/b.mp4",
        )
        assertEquals(3, lines.size)
        assertEquals(2, PlayUrlParser.preferred(lines))
        assertTrue(lines[2].episodes[1].cleartext)
        assertTrue(PlayUrlParser.score(lines[2]) > PlayUrlParser.score(lines[0]))
        assertTrue(PlayUrlParser.score(lines[0]) > PlayUrlParser.score(lines[1]))
    }

    @Test
    fun earlierLineWinsATie() {
        val lines = PlayUrlParser.parse(
            "甲\$\$\$乙",
            "1\$https://a.example/a.m3u8\$\$\$1\$https://b.example/b.m3u8",
        )
        assertEquals(0, PlayUrlParser.preferred(lines))
    }

    @Test
    fun snifferUsesThePathThenTheHead() {
        assertEquals(CmsMediaKind.Hls, CmsContentSniffer.classify("https://cdn.example/play.m3u8?token=1"))
        assertEquals(CmsMediaKind.Progressive, CmsContentSniffer.classify("https://cdn.example/file.mp4"))
        assertEquals(CmsMediaKind.Hls, CmsContentSniffer.classify("https://cdn.example/play?x=1", "#EXTM3U\n".toByteArray()))
        val head = ByteArray(8)
        head[4] = 'f'.code.toByte()
        head[5] = 't'.code.toByte()
        head[6] = 'y'.code.toByte()
        head[7] = 'p'.code.toByte()
        assertEquals(CmsMediaKind.Progressive, CmsContentSniffer.classify("https://cdn.example/play", head))
        assertEquals(CmsMediaKind.Unknown, CmsContentSniffer.classify("https://cdn.example/play"))
    }

    @Test
    fun cmsHeadersNeverCarryAnXReferer() {
        val forbidden = CmsHeaderPolicy.requestHeaders("https://x.com/")
        assertFalse(forbidden.values.any { it.contains("x.com") })
        assertEquals(CmsHeaderPolicy.USER_AGENT, forbidden["User-Agent"])
        val kept = CmsHeaderPolicy.sanitize(
            mapOf(
                "Referer" to "https://x.com/",
                "Origin" to "https://twitter.com",
                "Accept" to "application/json",
            ),
        )
        assertEquals(mapOf("Accept" to "application/json"), kept)
        val first = CmsReferer.headers(CmsRefererStep.None, "https://api.example", "https://cdn.example/a.m3u8")
        assertFalse(first.containsKey("Referer"))
        val second = CmsReferer.headers(CmsRefererStep.ApiOrigin, "https://api.example", "https://cdn.example/a.m3u8")
        assertEquals("https://api.example", second["Referer"])
        assertFalse(second.containsKey("Origin"))
        assertEquals(
            CmsRefererStep.PlayOrigin,
            CmsReferer.next(CmsRefererStep.ApiOrigin, "https://api.example", "https://cdn.example/a.m3u8"),
        )
        assertEquals(
            null,
            CmsReferer.next(CmsRefererStep.ApiOrigin, "https://cdn.example", "https://cdn.example/a.m3u8"),
        )
    }

    @Test
    fun pluginPlaybackStartsOnTheSiteWithRefererAndOrigin() {
        val play = "https://surrit.com/2e65c3db-09dc-4d91-91a0-fe64e20dae9b/playlist.m3u8"
        listOf("", "local.missav.ai", "plugin.local.missav.ai").forEach { sessionOrigin ->
            val opening = CmsPlaybackOpening.plan(sessionOrigin, plugin = true, siteOrigin = "https://missav.ai")
            assertEquals(sessionOrigin, CmsRefererStep.ApiOrigin, opening.step)
            val headers = opening.headers(play)
            assertEquals("https://missav.ai", headers["Referer"])
            assertEquals("https://missav.ai", headers["Origin"])
            val wire = CmsHeaderPolicy.sanitize(headers)
            assertEquals("https://missav.ai", wire["Referer"])
            assertEquals("https://missav.ai", wire["Origin"])
            assertEquals(
                CmsRefererStep.PlayOrigin,
                CmsReferer.next(opening.step, opening.origin, play),
            )
        }
        val page = CmsPlaybackOpening.plan("https://missav.ai/dm247/cn/item", plugin = true, siteOrigin = "https://other.example")
        assertEquals("https://missav.ai", page.headers(play)["Referer"])
        assertEquals("https://missav.ai", page.headers(play)["Origin"])
        val nowhere = CmsPlaybackOpening.plan("local.missav.ai", plugin = true, siteOrigin = "not a url")
        assertEquals(CmsRefererStep.None, nowhere.step)
        assertFalse(nowhere.headers(play).containsKey("Referer"))
        assertFalse(nowhere.headers(play).containsKey("Origin"))
        val blocked = CmsPlaybackOpening.plan("https://x.com/i", plugin = true, siteOrigin = "")
        assertFalse(blocked.headers(play).values.any { it.contains("x.com") })
        val cms = CmsPlaybackOpening.plan("https://api.example/api.php", plugin = false, siteOrigin = "https://missav.ai")
        assertEquals(CmsRefererStep.None, cms.step)
        assertEquals("https://api.example/api.php", cms.origin)
        assertFalse(cms.attachOrigin)
        assertFalse(cms.headers(play).containsKey("Referer"))
        assertFalse(cms.headers(play).containsKey("Origin"))
        val cmsRetry = CmsReferer.headers(CmsReferer.next(cms.step, cms.origin, play)!!, cms.origin, play, cms.attachOrigin)
        assertEquals("https://api.example/api.php", cmsRetry["Referer"])
        assertFalse(cmsRetry.containsKey("Origin"))
    }

    @Test
    fun thePlayerUsesThatOpeningForTheFirstRequestAndForRetry() {
        val model = text("app/src/main/java/com/holyvideo/app/cms/CmsPlayerViewModel.kt")
        val openCurrent = model.substringAfter("private suspend fun openCurrent").substringBefore("private fun prefetchAround")
        assertTrue(openCurrent.contains("CmsPlaybackOpening.plan"))
        assertTrue(openCurrent.contains("plugin = loaded.lazyPlayback"))
        assertTrue(openCurrent.contains("plugins.siteOrigin"))
        assertTrue(openCurrent.contains("playback.open(episode.url, opening, saved)"))
        assertFalse(openCurrent.contains("apiOrigin.ifBlank"))
        val playback = text("app/src/main/java/com/holyvideo/app/cms/CmsExoPlayback.kt")
        val open = playback.substringAfter("fun open(target: String, opening: CmsPlaybackOpening").substringBefore("fun retry()")
        assertTrue(open.contains("step = opening.step"))
        assertFalse(open.contains("CmsRefererStep.None"))
        val retry = playback.substringAfter("fun retry()").substringBefore("fun onPlaybackError")
        assertTrue(retry.contains("step = opening.step"))
        assertFalse(retry.contains("CmsRefererStep.None"))
        val prepare = playback.substringAfter("private fun prepare").substringBefore("private fun resolveKind")
        assertTrue(prepare.contains("opening.attachOrigin"))
        assertTrue(prepare.contains("HlsMediaSource.Factory(factory)"))
    }

    @Test
    fun detailParsesCategoriesCoversAndPlayLines() {
        val api = "https://api.example/api.php"
        val categories = MacCmsJson.categories(
            """{"class":[{"type_id":1,"type_name":"电影"},{"type_id":"2","type_name":"剧集"}]}""",
        )
        assertEquals(listOf("电影", "剧集"), categories.map { it.typeName })
        val page = MacCmsJson.page(
            """
            {"page":1,"pagecount":3,"total":40,"list":[
              {"vod_id":"9","vod_name":"示例","vod_pic":"/cover.jpg","vod_blurb":"简介"}
            ]}
            """.trimIndent(),
            api,
        )
        assertEquals("https://api.example/cover.jpg", page.items.single().pic)
        val detail = MacCmsJson.detail(
            """
            {"list":[{"vod_id":"9","vod_name":"示例","vod_play_from":"主线",
              "vod_play_url":"第1集${'$'}https://cdn.example/a.m3u8"}]}
            """.trimIndent(),
            api,
            "9",
        )
        assertEquals("https://cdn.example/a.m3u8", detail.lines.single().episodes.single().url)
        assertEquals(0, detail.lineIndex)
    }

    @Test
    fun emptySearchDoesNotCallTheTransport() {
        var called = false
        val client = MacCmsClient { _, _ ->
            called = true
            "{}"
        }
        val error = runCatching { client.search("https://api.example/api.php", "  ", 1) }.exceptionOrNull()
        assertTrue(error is CmsError.Protocol)
        assertFalse(called)
        val url = client.endpoint("https://api.example/api.php", mapOf("ac" to "list"))
        assertEquals("https://api.example/api.php?ac=list", url)
        val proxied = client.endpoint("https://proxy.example/api.php?from=1", mapOf("ac" to "list"))
        assertTrue(proxied.startsWith("https://proxy.example/api.php?from=1&ac=list"))
        assertFalse(proxied.contains("?ac="))
    }

    @Test
    fun importMergesByApiAndKeepsACustomName() {
        val existing = listOf(
            CmsCardSeed("maccms.example.com", "https://example.com/api.php", "旧名", "我的名字"),
            CmsCardSeed("maccms.other.example", "https://other.example/api.php", "别的", ""),
        )
        val sites = listOf(
            SubscriptionSite("one", "新名", "https://example.com/api.php", "example.com"),
            SubscriptionSite("two", "同名展示", "https://cdn.example/api.php", "cdn.example"),
        )
        val writes = CmsImportPlan.plan(existing, sites, existing.map { it.id }.toSet())
        val update = writes[0] as CmsWrite.Update
        assertEquals("maccms.example.com", update.id)
        assertTrue(update.keepName)
        val insert = writes[1] as CmsWrite.Insert
        assertTrue(insert.id.startsWith("maccms.cdn.example"))
        assertEquals("订阅 · example.com", CmsCardCopy.subtitle("example.com"))
        assertEquals("可搜索·可分类", CmsCardCopy.stats(0))
        assertEquals("3 个分类", CmsCardCopy.stats(3))
        assertTrue(CmsPlayRoute.opensSource("maccms"))
        assertFalse(CmsPlayRoute.opensSource("x"))
        assertTrue(CmsProgress.key("c", "v", "主线", 1).startsWith("cms\u001f"))
    }

    @Test
    @OptIn(UnstableApi::class)
    fun pluginPlaybackRunsOnTheSystemStackWhileCmsKeepsRustls() {
        val wire = PluginHttpDataSourceFactory(
            mapOf(
                "User-Agent" to CmsHeaderPolicy.USER_AGENT,
                "Referer" to "https://missav.ai",
                "Origin" to "https://missav.ai",
            ),
        )
        assertTrue(wire.createDataSource() is OkHttpDataSource)
        assertTrue(CmsHttpDataSourceFactory(emptyMap()).createDataSource() is CmsRustlsDataSource)
        val pluginOn = CmsPlaybackOpening.plan("https://missav.ai/dm1", plugin = true, siteOrigin = "https://missav.ai")
        assertTrue(pluginOn.plugin)
        assertEquals("https://missav.ai", pluginOn.headers("https://surrit.com/a/playlist.m3u8")["Referer"])
        assertEquals("https://missav.ai", pluginOn.headers("https://surrit.com/a/playlist.m3u8")["Origin"])
        val noSite = CmsPlaybackOpening.plan("", plugin = true, siteOrigin = "not a url")
        assertEquals(CmsRefererStep.None, noSite.step)
        assertTrue("a plugin with no resolvable site still plays on the system stack", noSite.plugin)
        assertFalse(noSite.headers("https://surrit.com/a/playlist.m3u8").containsKey("Referer"))
        val cmsOff = CmsPlaybackOpening.plan("https://api.example/api.php", plugin = false, siteOrigin = "https://missav.ai")
        assertFalse(cmsOff.plugin)

        val playback = text("app/src/main/java/com/holyvideo/app/cms/CmsExoPlayback.kt")
        val prepare = playback.substringAfter("private fun prepare").substringBefore("private fun resolveKind")
        assertTrue(prepare.contains("if (opening.plugin)"))
        assertTrue(prepare.contains("PluginHttpDataSourceFactory(headers)"))
        assertTrue(prepare.contains("CmsHttpDataSourceFactory(headers)"))
        assertTrue(prepare.contains("resolvePluginKind(url)"))
        assertTrue(prepare.contains("HlsMediaSource.Factory(factory)"))
        // 插件路径不能在 prepare() 里做阻塞嗅探：既会退回 rustls，也会卡住 UI 线程。
        assertFalse(playback.contains("pluginHead("))
        assertTrue(playback.contains("RustlsHeadReader()")) // CMS 仍用原有嗅探
        assertTrue(playback.substringAfter("private fun resolvePluginKind").substringBefore("companion object").contains("return CmsMediaKind.Hls"))
        assertFalse(playback.substringAfter("private fun resolvePluginKind").substringBefore("companion object").contains("Rustls"))

        val pluginFactory = text("app/src/main/java/com/holyvideo/app/cms/PluginHttpDataSourceFactory.kt")
        assertTrue(pluginFactory.contains("OkHttpDataSource.Factory(PluginWire.client)"))
        assertTrue(pluginFactory.contains("Protocol.HTTP_2"))
        assertTrue(pluginFactory.contains("CookieJar.NO_COOKIES"))
        assertTrue(pluginFactory.contains("setDefaultRequestProperties(defaults)"))
        // HttpURLConnection 只会发 HTTP/1.1，不能作为插件取流通道。
        assertFalse(pluginFactory.contains("DefaultHttpDataSource.Factory()"))
        assertFalse(pluginFactory.contains("import androidx.media3.datasource.DefaultHttpDataSource"))
        assertFalse(pluginFactory.contains("CmsRustls"))
        // 认证 Cookie 不能从这个通道带出去：既不读 WebView 的 CookieManager，也不自己塞 Cookie 头。
        assertFalse(pluginFactory.contains("android.webkit"))
        assertFalse(pluginFactory.contains("CookieManager"))
        assertFalse(pluginFactory.contains("getCookie"))
        assertFalse(pluginFactory.contains("\"Cookie\""))

        val rustlsFactory = text("app/src/main/java/com/holyvideo/app/cms/CmsHttpDataSourceFactory.kt")
        assertTrue(rustlsFactory.contains("override fun createDataSource(): DataSource = CmsRustlsDataSource(headers)"))
        val gradle = text("app/build.gradle.kts")
        assertTrue(gradle.contains("libs.media3.datasource.okhttp"))
        val keep = text("app/src/main/keepRules/app.keep")
        assertTrue(keep.contains("androidx.media3.datasource.okhttp.OkHttpDataSource\$Factory"))

        assertEquals(403, httpStatusOf(RuntimeException("Response code: 403 Forbidden")))
        assertNull(httpStatusOf(RuntimeException("连接被重置")))
    }

    private fun text(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(6) {
            val current = dir ?: return@repeat
            val found = File(current, relative)
            if (found.isFile) return found.readText()
            dir = current.parentFile
        }
        error("$relative not found")
    }
}

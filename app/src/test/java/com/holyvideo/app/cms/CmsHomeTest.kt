package com.holyvideo.app.cms

import com.holyvideo.app.plugin.PluginCall
import com.holyvideo.app.plugin.PluginCapabilities
import com.holyvideo.app.plugin.PluginChannel
import com.holyvideo.app.plugin.PluginDocument
import com.holyvideo.app.plugin.PluginHostCompat
import com.holyvideo.app.plugin.PluginPackageParser
import com.holyvideo.app.plugin.PluginSort
import kotlinx.coroutines.runBlocking
import com.holyvideo.app.shell.ShellNavigation
import com.holyvideo.app.shell.ShellPage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class CmsHomeTest {
    @Test
    fun doorsStayHiddenUntilTheSourceHasThatCapability() {
        val none = caps()
        assertTrue(CmsHomePlan.doors(none).isEmpty())
        val home = CmsHomePlan.doors(caps(home = true, tags = true))
        assertEquals(listOf(CmsDoorKind.Latest, CmsDoorKind.Tags), home.map { it.kind })
        assertFalse(home.any { it.kind == CmsDoorKind.Topics })
        assertFalse(home.any { it.kind == CmsDoorKind.Authors })
        assertFalse(home.any { it.kind == CmsDoorKind.Ranking })
    }

    @Test
    fun subscriptionHomeKeepsLatestAndCategoriesOnly() {
        val plan = CmsHomePlan.subscription(
            listOf(
                CmsCategory("1", "甲"),
                CmsCategory("", "空"),
                CmsCategory("2", "乙"),
            ),
        )
        assertEquals(listOf(CmsDoorKind.Latest), plan.doors.map { it.kind })
        assertEquals(listOf("最近上新", "甲", "乙"), plan.rails.map { it.title })
    }

    @Test
    fun channelRailsKeepSortsAndDoNotInventTopicRows() {
        val plan = CmsHomePlan.rails(
            caps(home = true),
            listOf(PluginChannel("clips", "片段", listOf(PluginSort("new", "最新", true)), route = "clips-route")),
        )
        assertEquals(listOf(CmsRailKind.Latest, CmsRailKind.Channel), plan.map { it.kind })
        assertEquals("clips-route", plan.last().route)
        assertEquals("最新", plan.last().sorts.single().name)
    }

    @Test
    fun doorTilesStayEvenWhenADoorIsMissing() {
        assertEquals(listOf(listOf(1, 1), listOf(2, 1, 1)), CmsDoorLayout.rows(5))
        assertEquals(listOf(listOf(1, 1), listOf(1, 1)), CmsDoorLayout.rows(4))
        assertEquals(listOf(listOf(1, 1), listOf(1)), CmsDoorLayout.rows(3))
        assertEquals(listOf(listOf(1, 1)), CmsDoorLayout.rows(2))
        assertEquals(listOf(listOf(1)), CmsDoorLayout.rows(1))
        assertTrue(CmsDoorLayout.rows(0).isEmpty())
        assertTrue(CmsDoorLayout.rows(4).all { row -> row.all { it == row.first() } })
    }

    @Test
    fun shelfShowsAboutTwoAndAQuarterCards() {
        val card = CmsShelf.cardWidthDp(328f, 12f)
        val visible = (328f + 12f) / (card + 12f)
        assertTrue(visible in 2.1f..2.4f)
        assertTrue(card < 328f / 2f)
    }

    @Test
    fun lightDissolveIsTheLightPageAndDarkIsNotAResidue() {
        assertEquals(0xFFF3F5F8.toInt(), CmsHeroTone.LIGHT)
        assertEquals(0xFF07080C.toInt(), CmsHeroTone.DARK)
        assertEquals(CmsHeroTone.LIGHT, CmsHeroTone.argb(false))
        assertEquals(CmsHeroTone.DARK, CmsHeroTone.argb(true))
        assertTrue(CmsHeroTone.usesLiveBlur(true))
        assertFalse(CmsHeroTone.usesLiveBlur(false))
        val light = CmsHeroTone.LIGHT
        val red = (light shr 16) and 0xFF
        val green = (light shr 8) and 0xFF
        val blue = light and 0xFF
        assertTrue(red > 200 && green > 200 && blue > 200)
        assertTrue(((CmsHeroTone.DARK shr 16) and 0xFF) < 40)
    }

    @Test
    fun missingScoreAndMarksStayOffTheCard() {
        assertNull(CmsPosterCopy.scoreText(""))
        assertNull(CmsPosterCopy.scoreText("0"))
        assertEquals("8.3", CmsPosterCopy.scoreText("8.30"))
        assertEquals("8.3分 · 甲类", CmsPosterCopy.metaLine("8.3", "甲类,乙类", "电影", "大陆"))
        assertEquals("电影 · 大陆", CmsPosterCopy.metaLine("", "", "电影", "大陆"))
        assertEquals("2.4万", CmsPosterCopy.hitsText("24000"))
        assertNull(CmsPosterCopy.hitsText("0"))
        assertNull(CmsPosterCopy.hitsText(""))
        assertTrue(CmsPosterCopy.marks(emptyList()).isEmpty())
    }

    @Test
    fun episodeWindowsPageByTwenty() {
        val ranges = CmsEpisodeWindows.ranges(45)
        assertEquals(listOf(0..19, 20..39, 40..44), ranges)
        assertEquals("21-40", CmsEpisodeWindows.label(ranges[1]))
        assertEquals(1, CmsEpisodeWindows.indexFor(21, 45))
        assertTrue(CmsEpisodeWindows.ranges(0).isEmpty())
    }

    @Test
    fun continueUsesTheSavedEpisodeAndFallsBackToResume() {
        val fresh = CmsWatch.choose(null, emptyMap(), "cat", "vod", listOf("主线"), listOf(10))
        assertEquals("播放", fresh.label)
        assertFalse(fresh.continued)
        val saved = CmsWatchMark(0, 5, 0L, "主线")
        val next = CmsWatch.choose(saved, emptyMap(), "cat", "vod", listOf("主线"), listOf(10))
        assertEquals("继续播放", next.label)
        assertEquals("第6集", next.episodeLabel)
        assertEquals(5, next.episodeIndex)
        val key = CmsProgress.key("cat", "vod", "主线", 3)
        val fromResume = CmsWatch.choose(null, mapOf(key to 4_000L), "cat", "vod", listOf("主线"), listOf(10))
        assertTrue(fromResume.continued)
        assertEquals(3, fromResume.episodeIndex)
        val round = CmsWatch.decode(CmsWatch.encode(saved))
        assertEquals(saved, round)
    }

    @Test
    fun listBackReturnsToDetailOrSource() {
        val source = ShellNavigation.openCms("catalog")
        val detail = ShellNavigation.openCmsDetail(source, "7", "示例", "https://cdn.example/a.jpg")
        val tags = ShellNavigation.openCmsList(detail, "tag", "甲类", "甲类")
        assertEquals(ShellPage.CmsDetail, ShellNavigation.back(tags)?.page)
        assertEquals("", ShellNavigation.back(tags)?.cmsListKind)
        val fromSource = ShellNavigation.openCmsList(source, "latest", "", "最近上新")
        val opened = ShellNavigation.openCmsDetail(fromSource, "8", "下一则", "https://cdn.example/b.jpg")
        val backToList = ShellNavigation.back(opened)
        assertEquals(ShellPage.CmsList, backToList?.page)
        assertEquals("latest", backToList?.cmsListKind)
        assertEquals(ShellPage.CmsSource, ShellNavigation.back(backToList!!)?.page)
    }

    @Test
    fun manifestReadsTopicFlagsAndMoreLabel() {
        val document = PluginPackageParser.parse(packageJson())
        assertTrue(document.capabilities.topics)
        assertTrue(document.capabilities.authors)
        assertTrue(document.capabilities.rankings)
        assertFalse(document.capabilities.posts)
        val channel = document.channels.single()
        assertEquals("片段", channel.label)
        assertEquals("route-1", channel.route)
        assertEquals("post", channel.kind)
        assertTrue(channel.posts)
        val doors = CmsHomePlan.plugin(document).doors.map { it.kind }
        assertEquals(
            listOf(CmsDoorKind.Latest, CmsDoorKind.Ranking, CmsDoorKind.Topics, CmsDoorKind.Authors),
            doors,
        )
    }

    @Test
    fun parserKeepsScoreHitsAndExplicitMarksOnly() {
        val page = com.holyvideo.app.plugin.PluginPages.page(
            """{"items":[{"id":"1","title":"甲","vod_score":"9.1","vod_hits":"1200","vod_tag":"都市","original":true}]}""",
            1,
        )
        val item = page.items.single()
        assertEquals("9.1", item.score)
        assertEquals("1200", item.hits)
        assertEquals("都市", item.tag)
        assertEquals(listOf("原创"), item.marks)
        val plain = com.holyvideo.app.plugin.PluginPages.page(
            """{"items":[{"id":"2","title":"乙"}]}""",
            1,
        ).items.single()
        assertEquals("", plain.score)
        assertTrue(plain.marks.isEmpty())
        assertFalse(CmsHomePlan.videoList(com.holyvideo.app.cms.CmsPage(listOf(plain.copy(pic = "")), 1, 1, 1)))
    }

    @Test
    fun directoriesKeepOnlyFieldsThePayloadHas() {
        val authors = com.holyvideo.app.plugin.PluginPages.authorDirectory(
            """{"total":2,"items":[{"id":"a","name":"甲","fans":24000,"group":"一组"},{"name":"乙"},{"name":"丙","pic":"https://cdn.example/c.jpg","playUrl":"https://cdn.example/c.m3u8"}]}""",
        )
        assertEquals(2, authors.total)
        assertEquals(2, authors.people.size)
        assertEquals("2.4万", authors.people[0].fans)
        assertEquals("一组", authors.people[0].group)
        assertNull(authors.people[1].fans)
        val tags = com.holyvideo.app.plugin.PluginPages.tagDirectory(
            """{"total":3,"groupCount":1,"groups":[{"name":"一组","tags":[{"name":"甲","heat":12},"乙"]}]}""",
        )
        assertEquals(3, tags.total)
        assertEquals(1, tags.groupCount)
        assertEquals("12", tags.groups.single().tags[0].heat)
        assertNull(tags.groups.single().tags[1].heat)
        val hot = com.holyvideo.app.plugin.PluginPages.tagDirectory("""{"tags":["甲"]}""")
        val merged = CmsTagDirectory.mergeHot(tags, hot)
        assertEquals(listOf("一组"), merged.groups.map { it.title })
        assertTrue(merged.names().contains("甲"))
        assertTrue(merged.names().contains("乙"))
        val same = CmsTagDirectory.mergeHot(tags, tags)
        assertEquals(tags.groups.map { it.title }, same.groups.map { it.title })
        val supplemented = CmsTagDirectory.mergeHot(CmsTagDirectory(missing = true), hot)
        assertEquals(listOf("热门"), supplemented.groups.map { it.title })
        assertEquals(listOf("甲"), supplemented.names())
    }

    @Test
    fun alternateFieldsKeepPeopleAlbumsAndTagGroups() {
        val authors = com.holyvideo.app.plugin.PluginPages.authorDirectory(
            """{"items":[{"nickname":"甲","avatar":"https://cdn.example/a.jpg","counts":{"fans":1200}},{"username":"乙"}]}""",
        )
        assertEquals(listOf("甲", "乙"), authors.people.map { it.name })
        assertEquals("1200", authors.people[0].fans)
        assertNull(authors.people[1].fans)
        val ranked = com.holyvideo.app.plugin.PluginPages.page(
            """{"items":[{"video_id":"9","title":"丙"}]}""",
            1,
        )
        assertEquals("9", ranked.items.single().vodId)
        val albums = com.holyvideo.app.plugin.PluginPages.page(
            """{"data":{"items":[{"id":"t1","title":"丁","slug":"ding","video_count":12}]}}""",
            1,
            albums = true,
        )
        assertEquals("t1", albums.items.single().vodId)
        assertEquals("ding", albums.items.single().slug)
        assertEquals("12 部", albums.items.single().remarks)
        assertEquals("12 部", CmsPosterCopy.episodeBadge("12 部"))
        val tags = com.holyvideo.app.plugin.PluginPages.tagDirectory(
            """{"categories":[{"cate_name":"一组","tags":[{"slug":"戊","hot_score":4}]}]}""",
        )
        assertEquals("一组", tags.groups.single().title)
        assertEquals("戊", tags.groups.single().tags.single().name)
        assertEquals("4", tags.groups.single().tags.single().heat)
    }

    @Test
    fun missingMethodTriesTheNextNameAndAValueStopsTheWalk() = runBlocking {
        val tried = mutableListOf<String>()
        val alias = PluginHostCompat.firstValue(PluginHostCompat.topicList) { method ->
            tried += method
            if (method == "topics") PluginCall.Missing else PluginCall.Value("""{"items":[]}""")
        }
        assertEquals("""{"items":[]}""", alias)
        assertEquals(listOf("topics", "api_topics"), tried)
        val stopped = mutableListOf<String>()
        val empty = PluginHostCompat.firstValue(PluginHostCompat.authors) { method ->
            stopped += method
            PluginCall.Value("{}")
        }
        assertEquals("{}", empty)
        assertEquals(listOf("authors"), stopped)
        val kinds = mutableListOf<String>()
        val ranked = PluginHostCompat.firstRank(
            PluginHostCompat.rank,
            PluginHostCompat.rankKinds,
            { method, kind ->
                kinds += "$method:$kind"
                if (method == "rankings") PluginCall.Missing else PluginCall.Value("""{"kind":"$kind"}""")
            },
        ) { json -> json.contains("recommend") }
        assertEquals("""{"kind":"recommend"}""", ranked)
        assertEquals(listOf("rankings:hot", "hot:hot", "hot:recommend"), kinds)
    }

    @Test
    fun omittedTopicsProbeOnlyWhenCategoriesExist() {
        val omitted = PluginPackageParser.parse(
            packageJson().replace(
                """"catalog": {"topics": true, "authors": true, "rankings": true}""",
                """"catalog": {"categories": true, "authors": true}""",
            ),
        ).capabilities
        assertFalse(omitted.topics)
        assertFalse(omitted.topicsDeclared)
        assertTrue(CmsHomePlan.topicsProbe(omitted))
        assertFalse(CmsHomePlan.doors(omitted).any { it.kind == CmsDoorKind.Topics })
        val explicit = PluginPackageParser.parse(
            packageJson().replace(
                """"catalog": {"topics": true, "authors": true, "rankings": true}""",
                """"catalog": {"categories": true, "topics": false}""",
            ),
        ).capabilities
        assertTrue(explicit.topicsDeclared)
        assertFalse(explicit.topics)
        assertFalse(CmsHomePlan.topicsProbe(explicit))
        val shown = CmsHomePlan.withTopics(CmsHomePlan.doors(omitted))
        assertEquals(
            listOf(CmsDoorKind.Latest, CmsDoorKind.Topics, CmsDoorKind.Authors),
            shown.map { it.kind },
        )
        assertFalse(CmsHomePlan.albumReady(null))
        assertFalse(CmsHomePlan.albumReady(CmsPage(emptyList(), 1, 0, 0)))
        assertTrue(CmsHomePlan.albumReady(CmsPage(listOf(CmsItem("1", "甲", "", "", "", "", "", "")), 1, 1, 1)))
        val (topic, slug) = CmsTopicRef.unpack(CmsTopicRef.pack("t1", "ding"))
        assertEquals("t1", topic)
        assertEquals("ding", slug)
        assertEquals("t1", CmsTopicRef.pack("t1", "t1"))
    }

    @Test
    fun sourceMenusKeepFixedLabelsAndMeasureTheirOwnText() {
        assertEquals(listOf("线路", "镜像", "更新", "刷新"), CmsSourceMenu.labels(true, "channel", false, false))
        assertEquals(listOf("线路", "镜像", "更新", "刷新"), CmsSourceMenu.labels(true, "", false, false))
        assertEquals(listOf("刷新"), CmsSourceMenu.labels(true, "ranking", false, false))
        assertEquals(listOf("刷新"), CmsSourceMenu.labels(true, "authors", true, false))
        assertEquals(listOf("刷新"), CmsSourceMenu.labels(true, "tags", false, true))
        assertEquals(listOf("刷新"), CmsSourceMenu.labels(false, "latest", false, false))
        assertFalse(CmsSourceMenu.sourceActions.any { it.contains("检测") || it.contains("获取") || it.endsWith("中") })
        val browse = source("app/src/main/java/com/holyvideo/app/ui/compose/CmsBrowseScreens.kt")
        val menu = browse.substring(browse.indexOf("GlassTransformPopup("), browse.indexOf("private fun ColumnScope.CmsSourceHome"))
        assertTrue(menu.contains("catalogMenuWidth("))
        assertTrue(menu.contains("GlassPopupItem"))
        assertFalse(menu.contains("检测中"))
        assertFalse(menu.contains("获取中"))
        assertFalse(menu.contains("更新中"))
        assertFalse(menu.contains("刷新中"))
        val detail = slice(browse, "fun CmsDetailScreen(")
        assertTrue(detail.contains("GroupedSurface.page"))
        assertFalse(detail.contains("CmsHeroTone.argb"))
        assertFalse(detail.contains("07080C"))
        val card = slice(browse, "private fun CmsDetailCard(")
        val glass = card.indexOf("CatalogGlassCard")
        val plate = card.indexOf("background(page)")
        assertTrue(glass in 0 until plate)
        assertFalse(card.substring(glass, plate).contains("onPlay"))
        val hero = slice(browse, "private fun CmsHeroCover(")
        assertTrue(hero.contains("fillMaxHeight(CmsHeroTone.SHARP_END)"))
    }

    @Test
    fun heroBlurAndGlassSamplingStayOnSeparateApis() {
        val browse = source("app/src/main/java/com/holyvideo/app/ui/compose/CmsBrowseScreens.kt")
        val hero = slice(browse, "private fun CmsHeroCover(")
        val door = slice(browse, "private fun CmsDoorChip(")
        val cover = slice(browse, "private fun CmsCoverCell(")
        assertTrue(hero.contains("isRenderEffectSupported()"))
        assertFalse(hero.contains("isRuntimeShaderSupported"))
        assertTrue(door.contains("isRuntimeShaderSupported()"))
        assertFalse(door.contains("isRenderEffectSupported"))
        assertTrue(hero.contains("CmsHeroTone"))
        assertTrue(hero.contains("cmsBlurMask()"))
        val mask = slice(browse, "private fun Modifier.cmsBlurMask")
        assertTrue(mask.contains("BlendMode.DstIn"))
        assertTrue(hero.contains("ContentScale.Crop"))
        assertFalse(hero.contains("ContentScale.Fit"))
        assertTrue(cover.contains("ContentScale.Crop"))
        assertFalse(cover.contains("ContentScale.Fit"))
        assertFalse(cover.contains("surfaceContainer"))
        assertTrue(cover.contains("padding(top = 8.dp)"))
        assertTrue(cover.contains("padding(top = 2.dp)"))
        val versions = source("gradle/libs.versions.toml")
        assertTrue(versions.contains("miuix = \"0.9.5-rc01\""))
        assertFalse(versions.contains("miuix-nav"))
    }

    private fun slice(text: String, start: String): String {
        val from = text.indexOf(start)
        assertTrue(from >= 0)
        val next = text.indexOf("\nprivate fun ", from + start.length)
        return text.substring(from, if (next < 0) text.length else next)
    }

    private fun source(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(6) {
            val current = dir ?: return@repeat
            val found = File(current, relative)
            if (found.isFile) return found.readText()
            dir = current.parentFile
        }
        error("$relative not found")
    }

    private fun caps(
        home: Boolean = false,
        tags: Boolean = false,
    ) = PluginCapabilities(
        home = home,
        search = false,
        categories = false,
        tags = tags,
        episodes = false,
        related = false,
        hls = false,
        mp4 = false,
        lines = false,
    )

    private fun packageJson(): String = """
        {
          "schemaVersion": 1,
          "manifest": {
            "id": "com.example.source",
            "name": "示例源",
            "version": "1.0.0",
            "apiVersion": "1",
            "runtime": {"kind": "quickjs", "entry": "inline"},
            "network": {"origins": ["https://cdn.example"]},
            "capabilities": {
              "home": true,
              "catalog": {"topics": true, "authors": true, "rankings": true}
            },
            "catalog": {
              "channels": [
                {"id": "clips", "moreLabel": "片段", "moreKind": "post", "moreCate": "route-1"}
              ]
            }
          },
          "code": "module.exports = {}",
          "updateUrls": ["https://cdn.example/pack.json"]
        }
    """.trimIndent()
}

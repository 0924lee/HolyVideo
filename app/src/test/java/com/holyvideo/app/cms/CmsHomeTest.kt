package com.holyvideo.app.cms

import com.holyvideo.app.plugin.PluginCall
import com.holyvideo.app.plugin.PluginCapabilities
import com.holyvideo.app.plugin.PluginChannel
import com.holyvideo.app.plugin.PluginHostCompat
import com.holyvideo.app.plugin.PluginPackageParser
import com.holyvideo.app.plugin.PluginPages
import com.holyvideo.app.plugin.PluginRoutes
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
        assertEquals(listOf(2, 3), CmsDoorLayout.rows(5))
        assertEquals(listOf(2, 2), CmsDoorLayout.rows(4))
        assertEquals(listOf(2, 1), CmsDoorLayout.rows(3))
        assertEquals(listOf(2), CmsDoorLayout.rows(2))
        assertEquals(listOf(1), CmsDoorLayout.rows(1))
        assertTrue(CmsDoorLayout.rows(0).isEmpty())
    }

    @Test
    fun shelfShowsAboutTwoAndAQuarterCards() {
        val card = CmsShelf.cardWidthDp(328f, 12f)
        val visible = (328f + 12f) / (card + 12f)
        assertTrue(visible in 2.1f..2.4f)
        assertTrue(card < 328f / 2f)
    }

    @Test
    fun heroDissolveEndsInsideTheCardPaddingEvenOnTallScreens() {
        for (height in listOf(320, 420, 800, 1200)) {
            val cardTop = height * CmsHeroTone.SHARP_END
            val end = cardTop + CmsHeroTone.CARD_OVERLAP_DP
            assertTrue(end * CmsHeroTone.DISSOLVE_START < cardTop)
            assertTrue(end > cardTop)
            assertTrue(end < cardTop + 32) // Top and bottom padding alone, before counting the title.
        }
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
    fun runningTimeIsShownAsWrittenOrFromSeconds() {
        assertEquals("2:07:22", CmsPosterCopy.durationText(" 2:07:22 "))
        assertEquals("12:05", CmsPosterCopy.durationText("12:05"))
        assertEquals("12:05", CmsPosterCopy.durationText("725"))
        assertEquals("1:00:00", CmsPosterCopy.durationText("3600"))
        assertNull(CmsPosterCopy.durationText(""))
        assertNull(CmsPosterCopy.durationText("0"))
        assertNull(CmsPosterCopy.durationText("HD"))
        assertNull(CmsPosterCopy.durationText("更新至8集"))
        assertNull(CmsPosterCopy.durationText("2:7"))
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
    fun rankingShortcutOpensRankingEvenWithoutTheCapabilityFlag() {
        val document = PluginPackageParser.parse(
            packageJson().replace(
                """"catalog": {"topics": true, "authors": true, "rankings": true}""",
                """"catalog": {"topics": true, "authors": true}""",
            ).replace(
                """"channels": [""",
                """"shortcuts":[{"id":"featured","label":"热门推荐","sorts":[{"key":"week","name":"本周"}]},{"id":"other","label":"其他"}],"channels": [""",
            ),
        )
        assertFalse(document.capabilities.rankings)
        val home = CmsHomePlan.plugin(document)
        val door = home.doors.single { it.kind == CmsDoorKind.Ranking }
        val rail = home.rails.single { it.kind == CmsRailKind.Ranking }
        assertEquals("热门推荐", door.label)
        assertEquals("热门推荐", rail.title)
        assertFalse(CmsHomePlan.plugin(document.copy(shortcuts = document.shortcuts.drop(1))).doors.any { it.kind == CmsDoorKind.Ranking })
    }

    @Test
    fun rankingShortcutPagesThroughItsCategoryInsteadOfAnEmptyRank() {
        val document = PluginPackageParser.parse(
            packageJson().replace(
                """"channels": [""",
                """"shortcuts":[{"id":"featured","label":"热门推荐","sorts":[{"key":"week","name":"本周"}]}],"channels": [""",
            ),
        )
        val home = CmsHomePlan.plugin(document)
        val door = home.doors.single { it.kind == CmsDoorKind.Ranking }
        val rail = home.rails.single { it.kind == CmsRailKind.Ranking }
        assertEquals("channel" to "featured", CmsHomePlan.target(door))
        assertEquals("channel" to "featured", CmsHomePlan.target(rail))
        val channel = document.channel("featured")!!
        assertEquals("热门推荐", channel.label)
        assertEquals(listOf("week"), channel.sorts.map { it.key })
        assertTrue(channel.sorts.single().default)
        assertEquals("""{"cate":"featured","page":1,"size":20,"sort":null}""", PluginRoutes.args(false, "featured", "", 1) { "\"$it\"" })
        val ranked = CmsHomePlan.plugin(document.copy(shortcuts = emptyList()))
        assertEquals("ranking" to "", CmsHomePlan.target(ranked.doors.single { it.kind == CmsDoorKind.Ranking }))
        assertEquals("ranking" to "rank", CmsHomePlan.target(ranked.rails.single { it.kind == CmsRailKind.Ranking }))
        assertEquals("authors" to "", CmsHomePlan.target(ranked.doors.single { it.kind == CmsDoorKind.Authors }))
        assertNull(document.channel("missing"))
    }

    @Test
    fun videoCardFieldsReachTheCard() {
        val items = PluginPages.page(
            """{"items":[
              {"id":1,"title":"甲","cate_name":"短剧","hot":125000,"is_original":1,"is_hot":true,"episode_count":12,"total_episodes":24,"is_finished":false},
              {"id":2,"title":"乙","hot":true,"episode_count":8,"total_episodes":8,"is_finished":true},
              {"video_id":3,"title":"丙","metrics":{"play":4200},"episode_count":5},
              {"id":4,"title":"丁","hot":1,"is_finished":false}
            ]}""",
            1,
        ).items
        assertEquals("短剧", items[0].typeName)
        assertEquals("125000", items[0].hits)
        assertEquals(listOf("原创", "热播"), items[0].marks)
        assertEquals("更新至 12 集", CmsPosterCopy.episodeBadge(items[0].remarks))
        assertEquals("", items[1].hits)
        assertEquals(listOf("热播"), items[1].marks)
        assertEquals("全 8 集", CmsPosterCopy.episodeBadge(items[1].remarks))
        assertEquals("4200", items[2].hits)
        assertEquals("全 5 集", CmsPosterCopy.episodeBadge(items[2].remarks))
        assertEquals("", items[3].hits)
        assertEquals("", items[3].remarks)
    }

    @Test
    fun topicDetailReadsTheNestedWorksPage() {
        val page = PluginPages.page(
            """{"topic":{"id":1,"slug":"a","title":"专题"},"videos":{"items":[{"id":7,"title":"甲"},{"id":8,"title":"乙"}],"pagination":{"page":1,"pages":3,"size":2,"total":6}},"related":[{"id":2,"title":"别的专题"}]}""",
            1,
            albums = true,
        )
        assertEquals(listOf("7", "8"), page.items.map { it.vodId })
        assertEquals(3, page.pageCount)
        assertEquals(6, page.total)
    }

    @Test
    fun authorDirectoryKeepsIdsCountsAndPagination() {
        val directory = PluginPages.authorDirectory(
            """{"items":[
              {"user_id":42,"username":"alice","nickname":"甲","avatar":"/a.jpg","sign":"简介","counts":{"following":9,"followers":24000,"video_count":12}},
              {"id":"b7","name":"乙","counts":{"following":3}}
            ],"pagination":{"page":1,"pages":3,"size":2,"total":6}}""",
        )
        assertEquals(3, directory.pages)
        assertEquals(6, directory.total)
        val first = directory.people[0]
        assertEquals("42", first.id)
        assertEquals("2.4万", first.fans)
        assertEquals("12", first.works)
        assertEquals("简介", first.bio)
        assertEquals("2.4万 粉丝 · 12 部", CmsAuthorCopy.counts(first))
        assertEquals("42" to "alice", CmsAuthorRef.unpack(first.worksRoute))
        val second = directory.people[1]
        assertNull(second.fans)
        assertNull(second.works)
        assertEquals("", CmsAuthorCopy.counts(second))
        assertEquals("b7" to "乙", CmsAuthorRef.unpack(second.worksRoute))
        val nameOnly = PluginPages.authorDirectory("""{"items":[{"name":"丙"}]}""").people.single()
        assertEquals("丙", nameOnly.worksRoute)
        assertEquals("" to "丙", CmsAuthorRef.unpack(nameOnly.worksRoute))
        assertEquals(1, PluginPages.authorDirectory("""{"items":[{"name":"丙"}]}""").pages)
        assertEquals(6, CmsAuthorCopy.headcount(6, 2))
        assertEquals(100, CmsAuthorCopy.headcount(21, 100))
        assertNull(CmsAuthorCopy.headcount(null, 0))
        val grown = CmsAuthorCopy.absorb(
            directory,
            PluginPages.authorDirectory("""{"items":[{"id":"c8","name":"丁"}],"pagination":{"pages":3,"total":21}}"""),
        )
        assertEquals(listOf("42", "b7", "c8"), grown.people.map { it.id })
        assertEquals(21, grown.total)
        val again = CmsAuthorCopy.absorb(grown, directory)
        assertEquals(3, again.people.size)
        assertEquals(21, again.total)
    }

    @Test
    fun authorPortraitsUsePersonPicturesAndIgnorePosters() {
        val directory = PluginPages.authorDirectory(
            """{"items":[
              {"username":"a","name":"甲","pic":"https://cdn.example/a.jpg"},
              {"username":"b","name":"乙","head":{"url":"https://cdn.example/b.jpg"}},
              {"username":"c","name":"丙","logo":"/c.png"},
              {"username":"d","name":"丁","icon":"true","avatar":"https://cdn.example/d.jpg"},
              {"name":"戊","pic":"https://cdn.example/poster.jpg"},
              {"name":"己","icon":"true"}
            ]}""",
        )
        assertEquals(listOf("甲", "乙", "丙", "丁", "己"), directory.people.map { it.name })
        assertEquals("https://cdn.example/a.jpg", directory.people[0].avatar)
        assertEquals("https://cdn.example/b.jpg", directory.people[1].avatar)
        assertEquals("/c.png", directory.people[2].avatar)
        assertEquals("https://cdn.example/d.jpg", directory.people[3].avatar)
        assertEquals("", directory.people[4].avatar)
    }

    @Test
    fun replacedAuthorListReturnsToTheSourceHome() {
        val source = ShellNavigation.openCms("catalog")
        val authors = ShellNavigation.openCmsList(source, "authors", "", "作者")
        val works = ShellNavigation.openCmsList(authors, "author", "route", "某人")
        val back = ShellNavigation.back(works)
        assertEquals(ShellPage.CmsSource, back?.page)
        assertEquals("", back?.cmsListKind)
        assertEquals("", back?.cmsListId)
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
        assertEquals("", plain.duration)
        val timed = com.holyvideo.app.plugin.PluginPages.page(
            """{"items":[{"id":"3","title":"丙","duration":"1:59:38","badges":["无码影片","中文字幕"]},{"id":"4","title":"丁","vod_duration":725,"vod_hits":"30"}]}""",
            1,
        ).items
        assertEquals("1:59:38", timed[0].duration)
        assertEquals(listOf("无码影片", "中文字幕"), timed[0].marks)
        assertEquals("1:59:38", CmsPosterCopy.hitsText(timed[0].hits) ?: CmsPosterCopy.durationText(timed[0].duration))
        assertEquals("30", CmsPosterCopy.hitsText(timed[1].hits) ?: CmsPosterCopy.durationText(timed[1].duration))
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
    fun authorCompatibilityTriesAliasesAfterEmptyOrUnusableItems() = runBlocking {
        for (primary in listOf(PluginCall.Missing, PluginCall.Value("""{"items":[]}"""), PluginCall.Value("""{"items":[{},{"id":5}]}"""))) {
            val tried = mutableListOf<String>()
            val authors = PluginHostCompat.firstValue(
                PluginHostCompat.authors, PluginPages::authorDirectory, { it.people.isNotEmpty() },
            ) { method ->
                tried += method
                when (method) {
                    "popularAuthors" -> primary
                    "authors" -> PluginCall.Missing
                    else -> PluginCall.Value(
                        """{"authors":[],"items":[{"id":42,"username":"alice","nickname":"甲","avatar":"/a.jpg","counts":{"followers":1234}},{"name":"","username":"bob"},{"name":"丙","id":"c"}]}""",
                    )
                }
            }!!
            assertEquals(listOf("popularAuthors", "authors", "api_popular_authors"), tried)
            assertEquals(listOf("甲", "bob", "丙"), authors.people.map { it.name })
            assertEquals(listOf("42", "bob", "c"), authors.people.map { it.id })
            assertEquals(listOf("alice", "bob", "丙"), authors.people.map { it.worksKey })
            assertEquals("/a.jpg", authors.people.first().avatar)
            assertEquals("1234", authors.people.first().fans)
        }
    }

    @Test
    fun populatedPrimaryStopsAndEmptyIsNotMissing() = runBlocking {
        val tried = mutableListOf<String>()
        val primary = PluginHostCompat.firstValue(
            PluginHostCompat.authors, PluginPages::authorDirectory, { it.people.isNotEmpty() },
        ) { method ->
            tried += method
            PluginCall.Value("""{"items":[{"username":"主方法"}]}""")
        }
        assertEquals("主方法", primary?.people?.single()?.name)
        assertEquals(listOf("popularAuthors"), tried)
        val empty = PluginHostCompat.firstValue(
            PluginHostCompat.authors, PluginPages::authorDirectory, { it.people.isNotEmpty() },
        ) { method ->
            if (method == "authors") PluginCall.Value("""{"items":[]}""") else PluginCall.Missing
        }
        assertEquals(CmsAuthorDirectory(), empty)
        val missing = PluginHostCompat.firstValue(
            PluginHostCompat.authors, PluginPages::authorDirectory, { it.people.isNotEmpty() },
        ) { PluginCall.Missing }
        assertNull(missing)
    }

    @Test
    fun rankingTriesBothKindsThenTheNextMethodAndKeepsAllValidItems() = runBlocking {
        val kinds = mutableListOf<String>()
        val items = (1..23).joinToString(",") { """{"video_id":$it,"title":"第${it}部","cover":"/$it.jpg"}""" }
        val ranked = PluginHostCompat.firstRank(
            PluginHostCompat.rank,
            PluginHostCompat.rankKinds,
            { PluginPages.works(it, 1) },
            { it.items.isNotEmpty() },
        ) { method, kind ->
            kinds += "$method:$kind"
            when {
                method == "rank" || method == "hot" -> PluginCall.Missing
                method == "api_rank" && kind == "recommend" -> PluginCall.Value(
                    """{"type":"recommend","items":[{"id":"x","name":"甲","cover":"/x.jpg"},$items,{}]}""",
                )
                kind == "hot" -> PluginCall.Value("""{"type":"hot","items":[]}""")
                else -> PluginCall.Value("""{"items":[{},{"id":9},{"title":"缺编号"}]}""")
            }
        }!!
        assertEquals(
            listOf("rank:hot", "rankings:hot", "rankings:recommend", "rankings:potential", "hot:hot", "api_rank:hot", "api_rank:recommend"),
            kinds,
        )
        assertEquals(listOf("x") + (1..23).map(Int::toString), ranked.items.map { it.vodId })
        assertEquals("甲", ranked.items.first().name)
        assertEquals("/23.jpg", ranked.items.last().pic)
    }

    @Test
    fun rankExportAnswersFirstAndKeepsRankItemFields() = runBlocking {
        val kinds = mutableListOf<String>()
        val ranked = PluginHostCompat.firstRank(
            PluginHostCompat.rank,
            PluginHostCompat.rankKinds,
            { PluginPages.works(it, 1) },
            { it.items.isNotEmpty() },
        ) { method, kind ->
            kinds += "$method:$kind"
            if (method != "rank") error("别名不该被调用：$method")
            when (kind) {
                "hot" -> PluginCall.Value("""{"type":"hot","items":[]}""")
                "recommend" -> PluginCall.Value("""{"type":"recommend","items":[]}""")
                else -> PluginCall.Value(
                    """{"type":"potential","items":[{"rank":1,"video_id":5,"title":"甲","cover":"/5.jpg","cate_name":"短剧","score":8.5,"episode_count":6,"is_finished":true,"metric_label":"热度","metric_value":900,"metrics":{"play":12000}}]}""",
                )
            }
        }!!
        assertEquals(listOf("rank:hot", "rank:recommend", "rank:potential"), kinds)
        val item = ranked.items.single()
        assertEquals("5", item.vodId)
        assertEquals("短剧", item.typeName)
        assertEquals("8.5", item.score)
        assertEquals("12000", item.hits)
        assertEquals("全 6 集", CmsPosterCopy.episodeBadge(item.remarks))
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
        val menu = browse.substring(browse.indexOf("GlassTransformPopup("), browse.indexOf("private fun CmsSourceHome("))
        assertTrue(menu.contains("catalogMenuWidth("))
        assertTrue(menu.contains("GlassPopupItem"))
        assertFalse(menu.contains("检测中"))
        assertFalse(menu.contains("获取中"))
        assertFalse(menu.contains("更新中"))
        assertFalse(menu.contains("刷新中"))
    }

    @Test
    fun heroRevealsTheSamePagePlateAndDoorsShareTheResourceCardGlass() {
        val browse = source("app/src/main/java/com/holyvideo/app/ui/compose/CmsBrowseScreens.kt")
        val detail = slice(browse, "fun CmsDetailScreen(")
        val card = slice(browse, "private fun CmsDetailCard(")
        val hero = slice(browse, "private fun CmsHeroCover(")
        val door = slice(browse, "private fun CmsDoorChip(")
        val doors = slice(browse, "private fun CmsDoorBoard(")
        val cover = slice(browse, "private fun CmsCoverCell(")
        val glass = source("app/src/main/java/com/holyvideo/app/ui/compose/CatalogGlass.kt")
        val panel = glass.substringAfter("internal fun CatalogGlassPanel(").substringBefore("internal fun CatalogGlassHeader(")
        assertTrue(slice(browse, "fun CmsSourceScreen(").contains("pageGlass = true"))
        assertTrue(detail.contains("pageGlass = true"))
        assertTrue(detail.contains("heroHeight = cardTop + CmsHeroTone.CARD_OVERLAP_DP.dp"))
        assertFalse(detail.contains(".background("))
        assertFalse(card.contains(".background(page)"))
        assertTrue(hero.contains("isRenderEffectSupported()"))
        assertFalse(hero.contains("isRuntimeShaderSupported"))
        assertTrue(hero.contains("CompositingStrategy.Offscreen"))
        assertTrue(hero.contains("1f to Color.Transparent"))
        assertTrue(door.contains("CatalogGlassPanel"))
        assertFalse(door.contains("glassPanel("))
        assertTrue(doors.contains("Modifier.weight(1f)"))
        assertTrue(panel.contains("isRuntimeShaderSupported()"))
        assertTrue(panel.contains("GroupCard(modifier, content)"))
        assertTrue(panel.contains("RoundedCornerShape(GlassCardDefaults.CornerRadius)"))
        assertTrue(panel.contains("overscanGlass(16.dp)"))
        assertTrue(panel.contains("GlassShape(0.dp)"))
        assertTrue(panel.contains("shadow = null"))
        assertTrue(panel.contains("rememberUnboundedBackdrop(backdrop)"))
        assertTrue(panel.contains("backdrop = sample"))
        val unbounded = glass.substringAfter("private class UnboundedBackdrop(").substringBefore("@Composable")
        assertFalse(unbounded.contains("backdropCoordinates"))
        assertTrue(unbounded.contains("drawBackdrop(density, coordinates, layerBlock, downscaleFactor)"))
        val page = glass.substringAfter("internal fun Modifier.catalogPageGlass(").substringBefore("internal fun CatalogGlassCard(")
        assertTrue(page.contains("backdrop = rememberUnboundedBackdrop(backdrop)"))
        val mask = slice(browse, "private fun Modifier.cmsHeroMask")
        assertTrue(mask.contains("BlendMode.DstIn"))
        assertTrue(hero.contains("ContentScale.Crop"))
        assertFalse(hero.contains("ContentScale.Fit"))
        assertTrue(cover.contains("ContentScale.Crop"))
        assertFalse(cover.contains("ContentScale.Fit"))
        assertFalse(cover.contains("surfaceContainer"))
        assertTrue(cover.contains("padding(top = 8.dp)"))
        assertTrue(cover.contains("padding(top = 2.dp)"))
        val versions = source("gradle/libs.versions.toml")
        assertTrue(versions.contains("miuix = \"0.9.5-rc06\""))
        assertFalse(versions.contains("miuix-nav"))
    }

    @Test
    fun sourceListsBleedUnderTheSharedBarAndTheHomeShowsOneWaitIndicator() {
        assertEquals(CmsHomeLoading.BUSY, CmsHomeLoading.caption(0))
        assertEquals(CmsHomeLoading.BUSY, CmsHomeLoading.caption(CmsHomeLoading.SLOW_MS - 1))
        assertEquals(CmsHomeLoading.SLOW, CmsHomeLoading.caption(CmsHomeLoading.SLOW_MS))
        assertEquals("正在加载", CmsHomeLoading.BUSY)
        assertEquals("连接较慢，请稍候", CmsHomeLoading.SLOW)
        assertEquals("资源来自你导入的站点。", CmsHomeLoading.EMPTY)
        assertTrue(CmsHomeLoading.APPEAR_MS in 150L..200L)
        assertTrue(CmsHomeLoading.SLOW_MS in 2_000L..5_000L)
        assertTrue(CmsHomeLoading.INDICATOR_DP in 36..40)
        assertFalse(CmsHomeLoading.showFootnote(busy = true, railsEmpty = true, error = ""))
        assertFalse(CmsHomeLoading.showFootnote(busy = false, railsEmpty = true, error = "失败"))
        assertTrue(CmsHomeLoading.showFootnote(busy = false, railsEmpty = true, error = "  "))
        assertTrue(CmsHomeLoading.showFootnote(busy = false, railsEmpty = true, error = ""))
        assertTrue(CmsHomeLoading.showFootnote(busy = false, railsEmpty = false, error = ""))

        val browse = source("app/src/main/java/com/holyvideo/app/ui/compose/CmsBrowseScreens.kt")
        val screen = slice(browse, "fun CmsSourceScreen(")
        assertTrue(screen.contains("pageGlass = true"))
        assertTrue(screen.contains("glassHeader = true"))
        assertTrue(screen.contains("scrolling = false"))
        assertTrue(screen.contains("contentBleed = true"))
        assertTrue(screen.contains("authorList.canScrollBackward"))
        assertTrue(screen.contains("tagList.canScrollBackward"))
        assertTrue(screen.contains("homeList.canScrollBackward"))
        assertTrue(screen.contains("grid.canScrollBackward"))
        assertTrue(screen.contains("loading = loading && rails.isEmpty()"))
        assertFalse(screen.contains("doors.isEmpty()"))
        assertFalse(screen.contains("horizontalBleed"))
        val homeStart = browse.indexOf("private fun CmsSourceHome(")
        val railStart = browse.indexOf("private fun CmsRailBlock(")
        assertTrue(homeStart >= 0 && railStart > homeStart)
        val home = browse.substring(homeStart, railStart)
        assertEquals(1, Regex("InfiniteProgressIndicator\\(").findAll(home).count())
        assertTrue(home.contains("color = MiuixTheme.colorScheme.primary"))
        assertTrue(home.contains("size = CmsHomeLoading.INDICATOR_DP.dp"))
        assertTrue(home.contains("CmsHomeLoading.showFootnote"))
        assertTrue(home.contains("delay(CmsHomeLoading.APPEAR_MS)"))
        assertTrue(home.contains("delay(CmsHomeLoading.SLOW_MS)"))
        assertTrue(home.contains("tween(CmsHomeLoading.FADE_MS)"))
        assertTrue(home.contains("contentPadding = PaddingValues(top = bar, bottom = 20.dp + navBottom)"))
        assertFalse(home.contains("glassPanel"))
        assertFalse(home.contains("catalogPageGlass"))
        assertFalse(home.contains("isRuntimeShaderSupported"))
        assertFalse(home.contains("RuntimeShader"))
        assertTrue(slice(browse, "private fun CmsPosterGrid(").contains("contentPadding = cmsUnderBarPadding()"))
        assertTrue(home.contains("CmsSearchSuggestPanel"))
        assertTrue(home.contains("searchFocused"))
        assertTrue(home.contains("showHot = hotTitles.isNotEmpty()"))
        assertTrue(browse.contains("CmsSearchMerge.append"))
        assertTrue(browse.contains("CmsSearchMerge.gridKey"))
        assertTrue(browse.contains("private fun CmsSearchHotCard("))
        assertFalse(browse.contains("textStyles.subtitle1"))
        assertTrue(slice(browse, "private fun ColumnScope.CmsAuthorBoard(").contains("state = listState"))
        assertTrue(slice(browse, "private fun ColumnScope.CmsAuthorBoard(").contains("contentPadding = cmsUnderBarPadding()"))
        assertTrue(slice(browse, "private fun ColumnScope.CmsTagBoard(").contains("state = listState"))
        assertTrue(slice(browse, "private fun ColumnScope.CmsTagBoard(").contains("contentPadding = cmsUnderBarPadding()"))
        val detail = slice(browse, "fun CmsDetailScreen(")
        assertTrue(detail.contains("contentBleed = true"))
        assertTrue(detail.contains("CmsHeroCover"))
        assertTrue(detail.contains("contentScrolled = detailList.canScrollBackward"))
        assertFalse(detail.contains("CmsHomeLoading"))
        assertFalse(detail.contains("LocalHolyBarHeight"))
        assertFalse(detail.contains("cmsUnderBarPadding"))
        val layout = source("app/src/main/java/com/holyvideo/app/ui/compose/HolyLayout.kt")
        assertTrue(layout.contains("LocalHolyBarHeight provides if (glassHeader) barHeight else 0.dp"))
        assertTrue(layout.contains("internal fun CatalogGlassHeader(") || source("app/src/main/java/com/holyvideo/app/ui/compose/CatalogGlass.kt").contains("fun CatalogGlassHeader("))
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

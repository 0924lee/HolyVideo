package com.holyvideo.app.cms

import com.holyvideo.app.plugin.PluginPages
import com.holyvideo.app.plugin.PluginRoutes
import com.holyvideo.app.shell.ShellNavigation
import com.holyvideo.app.shell.ShellPage
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CmsSeasonSwitchTest {
    @Test
    fun detailAndCardsParseSeriesSeasonAndSeasons() {
        val detail = PluginPages.detail(
            """
            {"id":"s2","title":"示例 第2季","series_id":"series-9","season":2,
             "description":"第二季简介",
             "seasons":[
               {"id":"s1","title":"示例 第1季","series_id":"series-9","season":1,"cover":"/s1.jpg"},
               {"id":"s2","title":"示例 第2季","series_id":"series-9","season":2,"cover":"/s2.jpg"}
             ],
             "related":[
               {"id":"s3","title":"示例 第3季","series_id":"series-9","season":3,"cover":"/s3.jpg"},
               {"id":"x","title":"别的","series_id":"other","season":1}
             ]}
            """.trimIndent(),
            "s2",
        )
        assertEquals("series-9", detail.seriesId)
        assertEquals(2, detail.season)
        assertEquals("series-9", detail.item.seriesId)
        assertEquals(2, detail.item.season)
        assertEquals(listOf("s1", "s2"), detail.seasons.map { it.vodId })
        assertEquals(listOf(1, 2), detail.seasons.map { it.season })
        assertEquals(listOf("series-9", "series-9"), detail.seasons.map { it.seriesId })
        val covered = PluginPages.withCovers(detail, "https://cdn.example")
        assertEquals("https://cdn.example/s1.jpg", covered.seasons[0].pic)

        val card = PluginPages.page(
            """{"items":[{"id":"c1","title":"卡片","series_id":"series-9","season":1,"cover":"/c1.jpg"}]}""",
            1,
        ).items.single()
        assertEquals("series-9", card.seriesId)
        assertEquals(1, card.season)
        val plain = PluginPages.detail("""{"id":"v1","title":"普通视频"}""", "v1")
        assertEquals("", plain.seriesId)
        assertEquals(0, plain.season)
        assertTrue(plain.seasons.isEmpty())
        assertEquals("", plain.item.seriesId)
        assertEquals(0, plain.item.season)
    }

    @Test
    fun explicitSeasonsAndSameSeriesCandidatesStayInOrder() {
        val detail = PluginPages.detail(
            """
            {"id":"s2","title":"示例 第2季","series_id":"series-9","season":2,
             "seasons":[
               {"id":"s1","title":"示例 第1季","series_id":"series-9","season":1},
               {"id":"s2","title":"示例 第2季","series_id":"series-9","season":2}
             ],
             "related":[
               {"id":"s3","title":"示例 第3季","series_id":"series-9","season":3},
               {"id":"other","title":"别的","series_id":"other","season":1},
               {"id":"post","title":"帖子","kind":"post","series_id":"series-9","season":4}
             ]}
            """.trimIndent(),
            "s2",
        )
        val extra = listOf(
            PluginPages.page("""{"items":[{"id":"s4","title":"示例 第4季","series_id":"series-9","season":4}]}""", 1).items.single(),
            PluginPages.page("""{"items":[{"id":"zzz","title":"别的","series_id":"other-2","season":5}]}""", 1).items.single(),
        )
        val options = CmsSeasons.options(detail, extra)
        assertEquals(listOf("s1", "s2", "s3", "s4"), options.map { it.vodId })
        assertEquals(listOf("第1季", "第2季", "第3季", "第4季"), options.map(CmsSeasons::label))
        assertEquals(1, CmsSeasons.selectedIndex(options, "s2"))
        assertEquals("示例", CmsSeasons.query("示例 第2季"))
        assertEquals("示例", CmsSeasons.query("示例 Season 3"))
        assertEquals("Sample", CmsSeasons.query("Sample S2"))
        assertEquals("FPS2", CmsSeasons.query("FPS2"))
        assertEquals("普通标题", CmsSeasons.query("普通标题"))
        assertEquals("第2季", CmsSeasons.query("第2季"))
    }

    @Test
    fun sourceWithoutSeasonFieldsKeepsDetailAndEpisodeUiUnchanged() {
        val plain = PluginPages.detail("""{"id":"v1","title":"普通视频"}""", "v1")
        assertTrue(CmsSeasons.options(plain).isEmpty())
        assertTrue(CmsSeasons.options(plain, listOf(plain.item.copy(vodId = "v2", name = "另一部"))).isEmpty())
        val oneSeason = PluginPages.detail(
            """{"id":"s1","title":"示例 第1季","series_id":"series-9","season":1,"seasons":[{"id":"s1","title":"示例 第1季"}]}""",
            "s1",
        )
        assertTrue(CmsSeasons.options(oneSeason).isEmpty())
        val nameOnly = PluginPages.detail("""{"id":"a","title":"同系列","season":2}""", "a")
        assertTrue(CmsSeasons.options(nameOnly).isEmpty())

        val browse = source("app/src/main/java/com/holyvideo/app/ui/compose/CmsBrowseScreens.kt")
        val detail = browse.substringAfter("fun CmsDetailScreen(").substringBefore("private enum class CmsDetailTab")
        assertTrue(detail.contains("if (seasonChoices.size > 1)"))
        assertTrue(detail.contains("CmsSeasons.options(shown, seasonExtra)"))
        assertTrue(detail.contains("onSwitchSeason(target.vodId, target.name, target.pic, \"\")"))
        assertTrue(detail.contains("if (series.isEmpty() || current.seasons.size >= 2) return@LaunchedEffect"))
        val open = browse.substringAfter("fun CmsDetailScreen(").substringBefore("private fun CmsHeroCover")
        assertTrue(open.contains("onOpenDetail("))
        val deck = source("app/src/main/java/com/holyvideo/app/ui/compose/CmsDeck.kt")
        assertTrue(deck.contains("ShellNavigation.switchCmsDetail"))
    }

    @Test
    fun switchingSeasonReplacesDetailAndKeepsPerSeasonProgress() {
        val source = ShellNavigation.openCms("cat")
        val list = ShellNavigation.openCmsList(source, "tag", "tags/动作", "动作")
        val first = ShellNavigation.openCmsDetail(list, "s1", "示例 第1季", "https://cdn.example/s1.jpg")
        val switched = ShellNavigation.switchCmsDetail(first, "s2", "示例 第2季", "https://cdn.example/s2.jpg")
        assertEquals(ShellPage.CmsDetail, switched.page)
        assertEquals("s2", switched.cmsVodId)
        assertEquals("示例 第2季", switched.cmsTitle)
        assertEquals("https://cdn.example/s2.jpg", switched.cmsPic)
        assertEquals("tag", switched.cmsListKind)
        assertEquals(first.cmsBack, switched.cmsBack)
        assertTrue(switched.cmsBack.isEmpty())
        // Repeated season switches still keep only the parent list on the back stack.
        val third = ShellNavigation.switchCmsDetail(switched, "s3", "示例 第3季", "https://cdn.example/s3.jpg")
        assertTrue(third.cmsBack.isEmpty())
        val pushed = ShellNavigation.openCmsDetail(first, "s2", "示例 第2季", "https://cdn.example/s2.jpg")
        assertEquals("s1", pushed.cmsBack.single().vodId)
        val fromSource = ShellNavigation.switchCmsDetail(source, "s2", "示例 第2季", "https://cdn.example/s2.jpg")
        assertEquals(ShellPage.CmsDetail, fromSource.page)
        assertEquals("s2", fromSource.cmsVodId)

        val key1 = CmsWatch.key("cat", "s1")
        val key2 = CmsWatch.key("cat", "s2")
        assertTrue(key1 != key2)
        val progress1 = CmsProgress.key("cat", "s1", "播放", 0)
        val progress2 = CmsProgress.key("cat", "s2", "播放", 0)
        assertTrue(progress1 != progress2)
        val saved = CmsWatch.remember(emptyMap(), key1, CmsWatchMark(0, 1, 12_000L, "播放"))
        val both = CmsWatch.remember(saved, key2, CmsWatchMark(0, 0, 3_000L, "播放"))
        assertEquals(12_000L, CmsWatch.decode(both[key1]!!)!!.positionMs)
        assertEquals(3_000L, CmsWatch.decode(both[key2]!!)!!.positionMs)
        val chosen2 = CmsWatch.choose(
            saved = CmsWatch.decode(both[key2]!!),
            resume = mapOf(progress1 to 12_000L),
            catalogId = "cat",
            vodId = "s2",
            lineNames = listOf("播放"),
            episodeCounts = listOf(12),
        )
        assertEquals("继续播放", chosen2.label)
        assertEquals(0, chosen2.episodeIndex)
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
}

package com.holyvideo.app.leepark

import com.hentaipark.hentai_park.normalizeTitle
import com.hentaipark.hentai_park.normalizeWorkCode
import com.hentaipark.hentai_park.parseDurationSeconds
import com.hentaipark.hentai_park.rowAuthorLine
import com.hentaipark.hentai_park.rowDurationLabel
import com.hentaipark.hentai_park.rowTagLabels
import com.hentaipark.hentai_park.rowWorkCodeLabel
import com.hentaipark.hentai_park.summarizeSearchRows
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * 2026-12-24 站内搜索（方案 5 · 智能聚类去重）回归测试：
 * 覆盖编号规范化、标题+时长聚类、标签二次过滤与页面结构契约。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class Round20261224SiteSearchTest {
    private fun row(
        id: String = "id",
        title: String = "",
        workCode: String? = null,
        duration: String? = null,
        quality: String? = null,
        editions: List<String> = emptyList(),
        tags: List<String> = emptyList(),
        cover: String = "",
        author: String = "",
    ) = JSONObject().apply {
        put("id", id)
        put("title", title)
        workCode?.let { put("workCode", it) }
        duration?.let { put("duration", it) }
        quality?.let { put("quality", it) }
        if (editions.isNotEmpty()) put("editions", JSONArray(editions))
        if (tags.isNotEmpty()) put("tags", JSONArray(tags))
        put("cover", cover)
        if (author.isNotBlank()) put("author", author)
    }

    @Test
    fun workCodeNormalizationIgnoresCaseAndSeparators() {
        assertEquals("PTS558", normalizeWorkCode("pts-558"))
        assertEquals("PTS558", normalizeWorkCode("PTS 558"))
        assertEquals("FC2PPV123456", normalizeWorkCode("fc2-ppv-123456"))
        assertEquals("ABC123", normalizeWorkCode("ABC_123"))
        assertNull(normalizeWorkCode("中文标题"))
        assertEquals("PTS-558", rowWorkCodeLabel(row(id = "pts-558", title = "PTS-558 标题")))
        assertEquals("PTS-558", rowWorkCodeLabel(row(title = "PTS-558 标题")))
    }

    @Test
    fun clusteringUsesNormalizedCodeAndTitleDurationTolerance() {
        val byCode = listOf(
            row(id = "1", title = "PTS-558 普通版", workCode = "PTS-558", duration = "1:00:00", quality = "1080P", editions = listOf("中文字幕")),
            row(id = "2", title = "PTS-558 流出", workCode = "pts558", duration = "1:00:05", quality = "4K", editions = listOf("无码流出", "中文字幕")),
            row(id = "3", title = "PTS-559 另一部", workCode = "PTS-559", duration = "1:00:00"),
        )
        val codeSummary = summarizeSearchRows(byCode, emptySet())
        assertEquals(2, codeSummary.groups.size)
        assertEquals(2, codeSummary.groups.first().versionCount)
        assertEquals(1, codeSummary.duplicateCount)
        assertEquals(3, codeSummary.totalRows)

        val sameTitleWithinTen = listOf(
            row(id = "a", title = "Some Work! (Part 1)", duration = "100"),
            row(id = "b", title = "some work part 1", duration = "110"),
        )
        assertEquals(1, summarizeSearchRows(sameTitleWithinTen, emptySet()).groups.size)
        assertEquals(1, summarizeSearchRows(sameTitleWithinTen, emptySet()).duplicateCount)

        val sameTitleOutsideTen = listOf(
            row(id = "a", title = "Some Work! (Part 1)", duration = "100"),
            row(id = "b", title = "some work part 1", duration = "111"),
        )
        assertEquals(2, summarizeSearchRows(sameTitleOutsideTen, emptySet()).groups.size)

        val noDuration = listOf(
            row(id = "a", title = "Same Title"),
            row(id = "b", title = "same   title"),
        )
        assertEquals(1, summarizeSearchRows(noDuration, emptySet()).groups.size)
        assertEquals("someworkpart1", normalizeTitle("Some Work! (Part 1)"))
        assertEquals(3723, parseDurationSeconds("1:02:03"))
        assertEquals(124, parseDurationSeconds("2:04"))
        assertEquals("1:02:03", rowDurationLabel(row(duration = "1:02:03")))
    }

    @Test
    fun facetTagsAndSecondaryFilterFilterAndRecountGroups() {
        val rows = listOf(
            row(id = "1", title = "PTS-558 A", workCode = "PTS-558", quality = "4K", editions = listOf("中文字幕", "无水印版")),
            row(id = "2", title = "PTS-558 B", workCode = "PTS-558", quality = "1080P", editions = listOf("中文字幕")),
            row(id = "3", title = "PTS-559 C", workCode = "PTS-559", quality = "4K", editions = listOf("中文字幕", "无水印版")),
        )
        val all = summarizeSearchRows(rows, emptySet())
        assertEquals(2, all.groups.size)
        assertTrue(all.facets.any { it.label == "中文字幕" && it.count == 2 })
        assertTrue(all.facets.any { it.label == "4K" && it.count == 2 })
        assertTrue(all.facets.any { it.label == "无水印版" && it.count == 2 })

        val filtered = summarizeSearchRows(rows, setOf("中文字幕", "无水印版"))
        assertEquals(2, filtered.groups.size)
        assertEquals(2, filtered.totalRows)
        assertEquals(0, filtered.duplicateCount)
        // 该组仍保留两个版本条目，但只有带中文字幕的版本命中。
        val filteredSecond = summarizeSearchRows(rows, setOf("1080P"))
        assertEquals(1, filteredSecond.groups.size)
        assertEquals(1, filteredSecond.totalRows)

        assertTrue(rowTagLabels(rows[0]).containsAll(listOf("4K", "中文字幕", "无水印版")))
        assertEquals("Author", rowAuthorLine(row(author = "Author")))
    }

    @Test
    fun oldSourcesWithoutOptionalFieldsStillWork() {
        val minimal = listOf(JSONObject().put("id", "legacy-1").put("title", "Legacy"), JSONObject().put("id", "legacy-2"))
        val summary = summarizeSearchRows(minimal, emptySet())
        assertEquals(2, summary.groups.size)
        assertEquals(2, summary.totalRows)
        assertEquals("", rowDurationLabel(JSONObject()))
        assertEquals("", rowAuthorLine(JSONObject()))
        assertFalse(summary.groups.any { it.primary.has("workCode") })
    }

    @Test
    fun ordinarySiteBrowsingKeepsOriginalEntriesOutsideSearchShell() {
        val discovery = source("app/src/main/java/com/hentaipark/hentai_park/Discovery.kt")
        val actions = source("app/src/main/java/com/hentaipark/hentai_park/SiteBrowserHeader.kt")
        assertTrue(discovery.contains("val searchShell = postTarget == null && searchLink == null && chart == null && linkHeader == null && !metadata && searching"))
        assertTrue(discovery.contains("if (!searchShell && (sitePage || feedPage || postTarget != null))"))
        assertTrue(discovery.contains("SiteBrowseActions(prefs, busy, feedPage, article, listMode, showBlocked, supportsPreviews, hidePreviews,"))
        for (callback in listOf("settings =", "refresh =", "toggleLayout =", "choosePage =", "toggleBlocked =", "togglePreviews =")) {
            assertTrue("SiteBrowseActions missing $callback", discovery.contains(callback))
        }
        assertTrue(discovery.contains("SiteNavigation(tabs, feed.takeUnless { searching }, ranking"))
        for (label in listOf("站点设置", "刷新", "切换为卡片", "切换为单行列表", "跳转指定页", "回到顶部", "隐藏已屏蔽内容", "显示已屏蔽内容", "隐藏仅供预览的作品", "显示仅供预览的作品")) {
            assertTrue("ordinary browse action missing $label", actions.contains(label))
        }
        assertFalse("ordinary browse must not be wrapped by search shell", Regex("val searchShell = [^\n]*&& !metadata\n").containsMatchIn(discovery))
    }

    @Test
    fun searchResultCardLongPressOpensExistingWorkActionsMenu() {
        val search = source("app/src/main/java/com/hentaipark/hentai_park/SiteSearchPage.kt")
        val discovery = source("app/src/main/java/com/hentaipark/hentai_park/Discovery.kt")
        assertTrue(search.contains("onLongClick: () -> Unit"))
        assertTrue(search.contains("combinedClickable(onClick = onClick, onLongClick = onLongClick)"))
        assertTrue(discovery.contains("onLongClick = { workMenu = group.primary }"))
        assertTrue(discovery.contains("workMenu?.let { selected ->"))
        assertTrue(discovery.contains("BrowseWorkActions("))
    }

    @Test
    fun siteSearchUiMatchesDesignAndPersistentSheets() {
        val search = source("app/src/main/java/com/hentaipark/hentai_park/SiteSearchPage.kt")
        val discovery = source("app/src/main/java/com/hentaipark/hentai_park/Discovery.kt")
        val filters = source("app/src/main/java/com/hentaipark/hentai_park/DiscoveryFilters.kt")
        val grouping = source("app/src/main/java/com/hentaipark/hentai_park/SearchGrouping.kt")

        // 透明输入框 + glassPanel 搜索胶囊，不使用 GlassSearchOverlay
        assertTrue(search.contains("BasicTextField("))
        assertTrue(search.contains("parkGlassBand(13.dp"))
        assertTrue(search.contains("RoundedCornerShape(13.dp)"))
        assertTrue(search.contains("ImeAction.Search"))
        assertTrue(search.contains("R.drawable.close_action"))
        assertTrue(search.contains("R.drawable.search_action"))
        assertFalse(search.contains("GlassSearchOverlay"))
        assertFalse(discovery.contains("GlassSearchOverlay"))
        assertFalse("search capsule must not duplicate translation button", search.contains("KeywordTranslationButton"))

        // 精简顶栏：返回 + 站点名 + 登录胶囊 + 唯一文/A + 高级筛选圆点
        assertTrue(search.contains("GlassTopAppBar("))
        assertTrue(discovery.contains("translate_action"))
        assertTrue(search.contains("dot: Boolean = false"))
        assertTrue(discovery.contains("dot = activeFilterIndicators > 0"))
        assertTrue(discovery.contains("SiteAccountAction(source, site, prefs, compact = true)"))
        assertTrue(discovery.contains("canSearchSite && !searchShell"))
        assertTrue(discovery.contains("SearchGlassIcon("))

        // 单行排序可横滑，右侧过滤固定且不被遮挡
        val rowStart = search.indexOf("fun SiteSearchSortBar(")
        val rowEnd = search.indexOf("fun SmartFacetGlassCard(", rowStart)
        val sortBar = search.substring(rowStart, rowEnd.coerceAtLeast(search.length))
        assertTrue(sortBar.contains("horizontalScroll(rememberScrollState())"))
        assertTrue(sortBar.contains("clipToBounds()"))
        assertTrue(sortBar.contains("prefs.tr(\"过滤\")"))
        assertTrue(sortBar.contains("weight(1f)"))
        assertTrue(sortBar.indexOf("weight(1f).clipToBounds()") < sortBar.indexOf("prefs.tr(\"过滤\")"))

        // 智能聚类摘要卡与高频标签
        assertTrue(search.contains("SmartFacetGlassCard"))
        assertTrue(search.contains("智能聚类 · 命中 {groups} 组（已折叠 {dup} 条重复项）"))
        assertTrue(search.contains("清除标签"))
        assertTrue(search.contains("facet.label"))
        assertTrue(search.contains("\"# "))

        // 聚类规则与标签过滤
        assertTrue(grouping.contains("normalizeWorkCode"))
        assertTrue(grouping.contains("rowWorkCode"))
        assertTrue(grouping.contains("kotlin.math.abs(a - b) <= 10"))
        assertTrue(grouping.contains("normalizeTitle"))
        assertTrue(grouping.contains("applyTagFilter"))
        assertTrue(grouping.contains("rowHasTag"))

        // 结果卡：124dp 16:9 封面、时长、收藏、编号/画质/多版本、2 行标题、单行作者
        assertTrue(search.contains(".width(124.dp)"))
        assertTrue(search.contains(".aspectRatio(16f / 9f)"))
        assertTrue(search.contains(".clip(RoundedCornerShape(10.dp))"))
        assertTrue(search.contains("CoverTagPill("))
        assertTrue(search.contains("WorkFavoriteAction("))
        assertTrue(search.contains("rowWorkCodeLabel"))
        assertTrue(search.contains("rowQualityLabel"))
        assertTrue(search.contains("group.versionCount > 1"))
        assertTrue(search.contains("maxLines = 2"))
        assertTrue(search.contains("rowAuthorLine"))
        assertTrue(search.contains("overflow = TextOverflow.Ellipsis"))

        // 双语详情抽屉 + 多版本单选 + 播放/详情
        assertTrue(search.contains("SearchResultDetailSheet"))
        assertTrue(search.contains("RadioButton("))
        assertTrue(search.contains("prefs.tr(\"译文\")"))
        assertTrue(search.contains("prefs.tr(\"原文\")"))
        assertTrue(search.contains("prefs.tr(\"播放\")"))
        assertTrue(search.contains("prefs.tr(\"查看详情\")"))
        assertTrue(search.contains("PersistentGlassBottomSheet("))
        assertTrue(search.contains("show = show"))
        assertTrue(search.contains("tween(180)"))
        assertTrue(search.contains("Crossfade("))
        assertTrue(search.contains("SearchTranslationCache"))
        assertTrue(search.contains("LocalRemoteTranslator"))

        // 搜索页集成：聚类摘要/卡片、animateItem 弹簧、文/A 切换与常驻弹层
        assertTrue(discovery.contains("summarizeSearchRows(view, selectedFacets.toSet())"))
        assertTrue(discovery.contains("SmartFacetGlassCard("))
        assertTrue(discovery.contains("SearchResultCard("))
        assertTrue(discovery.contains("animateItem(placementSpec = searchPlacement)"))
        assertTrue(discovery.contains("dampingRatio = 0.8f, stiffness = 380f"))
        assertTrue(discovery.contains("dampingRatio = 0.8f"))
        assertTrue(discovery.contains("activeFilterIndicators"))
        assertTrue(discovery.contains("translateTitles = !translateTitles"))
        assertTrue(discovery.contains("show = filtering, persistent = true"))
        assertTrue(discovery.contains("detailSheetShow = true"))
        assertTrue(discovery.contains("SiteSearchCapsule("))
        assertTrue(discovery.contains("SiteSearchSortBar("))
        assertTrue(discovery.contains("SearchResultDetailSheet("))
        assertTrue(discovery.contains("show = detailSheetShow"))
        assertFalse(discovery.contains("if (detailSheetShow) SearchResultDetailSheet"))
        // 复用现有搜索接口与翻译缓存/登录态
        assertTrue(discovery.contains("BrowseMethod.SEARCH"))
        assertTrue(discovery.contains("siteReader.read(context)"))
        assertTrue(discovery.contains("service.siteAccount"))
        assertTrue(filters.contains("PersistentGlassBottomSheet("))
        assertTrue(filters.contains("show = show"))
        assertTrue(filters.contains("extra?.invoke(this)"))
        assertTrue(discovery.contains("DiscoveryFilters(source,feed,query,options,common,filterText,copy,prefs,{filtering=false},presetKey,searching,"))
    }

    private fun source(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(6) {
            val current = dir ?: error("root not found")
            val file = File(current, relative)
            if (file.isFile) return file.readText()
            dir = current.parentFile
        }
        error("$relative not found")
    }
}

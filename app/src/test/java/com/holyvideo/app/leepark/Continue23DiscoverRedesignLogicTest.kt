package com.holyvideo.app.leepark

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class Continue23DiscoverRedesignLogicTest {
    @Test
    fun topBarUsesHostGlassComponentsAndThreeActions() {
        val discover = source("app/src/main/java/com/hentaipark/hentai_park/DiscoverPage.kt")
        assertTrue(discover.contains("GlassTopAppBar("))
        assertTrue(discover.contains("largeTitle = title"))
        assertTrue(discover.contains("prefs.tr(\"发现\")"))
        assertTrue(discover.contains("bottomContent = {"))
        assertTrue(discover.contains("GlassScrollableTabRow("))
        assertTrue(discover.contains("surfaceAlpha = 1f"))
        assertTrue(discover.contains("contentPadding = PaddingValues(horizontal = 12.dp)"))
        assertTrue(discover.contains("listState.canScrollBackward || scrollBehavior.state.overscrollOffset < -1f"))
        assertTrue(discover.contains("bandOverhang = 10.dp"))
        assertTrue(discover.contains("expandable = true"))
        assertTrue(discover.contains("defaultWindowInsetsPadding = false"))
        assertTrue(discover.contains("progressiveBlur = backdrop != null"))
        val iconButtons = Regex("GlassIconButton\\(").findAll(discover).count()
        assertTrue("top bar must expose exactly three icon buttons, found $iconButtons", iconButtons == 3)
        assertTrue(discover.contains("R.drawable.tune"))
        assertTrue(discover.contains("R.drawable.search_action"))
        assertTrue(discover.contains("R.drawable.more_action"))
        assertTrue(discover.contains("discover-filter-button"))
        assertTrue(discover.contains("discover-search-button"))
        assertTrue(discover.contains("discover-menu-button"))
        assertTrue(discover.contains("scopeActive"))
        assertTrue(discover.contains("discover-scope-dot"))
        assertTrue(discover.contains("colors.primary"))
        // 更多菜单使用官方 BoxScope.GlassIconDropdownMenu，不再手写 GlassTransformPopup。
        assertTrue(discover.contains("GlassIconDropdownMenu("))
        assertTrue(discover.contains("show = menuOpen"))
        assertTrue(discover.contains("collapseOnSelection = true"))
        assertFalse(discover.contains("GlassTransformPopup("))
        for (label in listOf("订阅更新", "图片反搜", "恢复已隐藏站点", "显示设置")) {
            assertTrue("more menu missing $label", discover.contains(label))
        }
        // bottomContent 不再保留右侧“全部站点 ›”链接，域标签左右对称。
        assertFalse(discover.contains("allSitesLabel"))
        assertFalse(discover.contains("discover-all-sites"))
        assertFalse(discover.contains("\" ›\""))

        val domain = source("app/src/main/java/com/hentaipark/hentai_park/DomainNavigation.kt")
        assertFalse(domain.contains("fun HomeBar("))
        assertFalse(domain.contains("fun DomainLinks("))
        assertFalse(domain.contains("ModalBottomSheet("))
        assertTrue(domain.contains("ActiveScopeBar"))
        assertTrue(domain.contains("HomeScopeSheet"))
        assertTrue(domain.contains("PersistentGlassBottomSheet("))
        assertTrue(domain.contains("progressiveBlur = true"))
        assertTrue(domain.contains("colors.primaryContainer"))
        assertTrue(domain.contains("R.drawable.close_action"))
        assertTrue(domain.contains(".padding(innerPadding)"))

        val offline = source("app/src/main/java/com/hentaipark/hentai_park/OfflineLibrary.kt")
        assertTrue(offline.contains("DiscoverPage("))
        assertTrue(offline.contains("if (tab == 0) {"))
        assertFalse(offline.contains("DiscoveryToolbar"))
        assertFalse(offline.contains("DiscoveryCategories"))
        assertFalse(offline.contains("phoneHome"))
        assertFalse(offline.contains("homeScopeSheet"))
        assertFalse(offline.contains("homeLists"))
        val nav = source("app/src/main/java/com/hentaipark/hentai_park/RootNavigation.kt")
        assertTrue(nav.contains("if (selected == 0 || selected == 3) Modifier else Modifier.statusBarsPadding()"))
    }

    @Test
    fun quickToolsAndContinueSectionsMatchCardMetrics() {
        val discover = source("app/src/main/java/com/hentaipark/hentai_park/DiscoverPage.kt")
        assertTrue(discover.contains("DiscoverQuickToolsContent("))
        assertTrue(discover.contains("CatalogGlassPanel(modifier = modifier, cornerRadius = CardDefaults.CornerRadius)"))
        for (label in listOf("排行榜", "图片反搜", "订阅", "全部站点")) {
            assertTrue("quick tools missing $label", discover.contains("\"$label\""))
        }
        assertTrue(discover.contains(".padding(horizontal = 12.dp)"))
        assertTrue(discover.contains(".padding(bottom = 12.dp)"))
        assertTrue(discover.contains("Modifier.weight(1f)"))
        assertTrue(discover.contains(".heightIn(min = 56.dp)"))
        assertTrue(discover.contains("discover-quick-tool-\$index"))

        val history = source("app/src/main/java/com/hentaipark/hentai_park/RecentHistoryCards.kt")
        assertTrue(history.contains("SmallTitle(text = prefs.tr(\"继续看\"), modifier = Modifier.weight(1f))"))
        assertTrue(history.contains("CatalogGlassPanel("))
        assertTrue(history.contains(".padding(horizontal = 12.dp)"))
        assertTrue(history.contains(".padding(bottom = 12.dp)"))
        assertTrue(history.contains("cornerRadius = CardDefaults.CornerRadius"))
        assertTrue(history.contains("cardWidth >= 760.dp -> 4"))
        assertTrue(history.contains("cardWidth >= 520.dp -> 3"))
        assertTrue(history.contains("cardWidth >= 260.dp -> 2"))
        assertTrue(history.contains("visibleRows.chunked(columns)"))
        assertTrue(history.contains("var expanded by rememberSaveable { mutableStateOf(false) }"))
        assertTrue(history.contains("val collapsible = rows.size > columns"))
        assertTrue(history.contains("val visibleRows = if (expanded) rows else rows.take(columns)"))
        assertTrue(history.contains("prefs.tr(if (expanded) \"收起\" else \"展开\")"))
        assertTrue(history.contains(".width(54.dp)"))
        assertTrue(history.contains(".aspectRatio(4f / 3f)"))
        assertTrue(history.contains(".clip(RoundedCornerShape(8.dp))"))
        assertTrue(history.contains("LibraryCover("))
        assertTrue(history.contains("maxLines = 2"))
        assertTrue(history.contains("maxLines = 1"))
        assertTrue(history.contains("colors.surfaceContainerHigh"))
        assertTrue(history.contains(".height(3.dp)"))
        assertTrue(history.contains(".fillMaxWidth(fraction)"))
        assertTrue(history.contains("colors.primary"))
        assertFalse(history.contains("LazyRow("))
        assertTrue(history.contains("recentHistoryTitleStyle(width)"))
        val shelves = source("app/src/main/java/com/hentaipark/hentai_park/HomeShelves.kt")
        assertTrue(shelves.contains("MiuixTheme.textStyles.body2"))
        assertTrue(shelves.contains("MiuixTheme.textStyles.footnote1"))
    }

    @Test
    fun domainShelvesUseGroupedCardsStrictClippingAndReversibleHide() {
        val shelves = source("app/src/main/java/com/hentaipark/hentai_park/HomeShelves.kt")
        // 外部域名标题 + 右侧筛选入口；SmallTitle 默认 28/8 位于卡片外。
        assertTrue(shelves.contains("DiscoverDomainTitle("))
        assertTrue(shelves.contains("SmallTitle(text = title, modifier = Modifier.weight(1f))"))
        assertTrue(shelves.contains("filterLabel"))
        assertTrue(shelves.contains("R.drawable.tune"))
        // 分组卡片 12dp 外边距 / 底部 12dp / 16dp 圆角。
        assertTrue(shelves.contains("modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 12.dp)"))
        assertTrue(shelves.contains("cornerRadius = CardDefaults.CornerRadius"))
        // 合并顶栏：站点徽标/名称/换站/展开收起/进入域/隐藏站点眼标。
        assertTrue(shelves.contains("SiteMark(id, site, prefs, 24.dp)"))
        assertTrue(shelves.contains("\"换站\""))
        assertTrue(shelves.contains("if (expanded) \"收起\" else \"展开\""))
        assertTrue(shelves.contains("\"进入域\""))
        assertTrue(shelves.contains("R.drawable.visibility"))
        assertTrue(shelves.contains("onHideSite"))
        // 多域比例：吃瓜/短视频/录播/音声 2 列 16:9；三次元/二次元/本子等竖版 3 列 7:10。
        assertTrue(shelves.contains("DiscoverShelfSpec(columns = 2, aspect = 16f / 9f)"))
        assertTrue(shelves.contains("DiscoverShelfSpec(columns = 3, aspect = 0.7f)"))
        assertTrue(shelves.contains("\"feed\", \"shortvideo\", \"recording\", \"asmr\""))
        assertTrue(shelves.contains("else -> DiscoverShelfSpec(columns = 3, aspect = 0.7f)"))
        // 严格裁切：固定权重、比例锁死、10dp 封面圆角、裁切内角标与收藏心形。
        assertTrue(shelves.contains(".aspectRatio(spec.aspect.coerceIn(0.45f, 2.4f))"))
        assertTrue(shelves.contains(".clip(RoundedCornerShape(10.dp))"))
        assertTrue(shelves.contains("DiscoverWorkTile("))
        assertTrue(shelves.contains("modifier = Modifier.weight(1f)"))
        assertTrue(shelves.contains("val visibleRows = rows.take(spec.columns)"))
        assertTrue(shelves.contains("visibleRows.forEach"))
        assertTrue(shelves.contains("repeat(spec.columns - visibleRows.size) { Spacer(Modifier.weight(1f)) }"))
        assertFalse("site shelf must not paginate/load all rows", shelves.contains("snapshotFlow"))
        assertFalse("site shelf must not show load-more", shelves.contains("加载更多"))
        assertTrue(shelves.contains("Alignment.BottomStart"))
        assertTrue(shelves.contains("Alignment.TopEnd"))
        assertTrue(shelves.contains("R.drawable.discover_heart"))
        assertTrue(shelves.contains("R.drawable.discover_heart_filled"))
        assertTrue(shelves.contains("Color.Black.copy(alpha = 0.46f)"))
        assertTrue(shelves.contains("Color.Black.copy(alpha = 0.42f)"))
        assertTrue(shelves.contains("maxLines = 2"))
        assertTrue(shelves.contains("maxLines = 1"))
        assertTrue(shelves.contains("workCardMetadata(row, kind, category, prefs)"))
        assertTrue(shelves.contains("ContentScale") || source("app/src/main/java/com/hentaipark/hentai_park/CoverPicture.kt").contains("ContentScale.Crop"))
        // 隐藏站点走 Snackbar + 撤销；菜单支持恢复已隐藏站点。
        val discover = source("app/src/main/java/com/hentaipark/hentai_park/DiscoverPage.kt")
        assertTrue(discover.contains("SnackbarHost("))
        assertTrue(discover.contains("showSnackbar("))
        assertTrue(discover.contains("actionLabel = prefs.tr(\"撤销\")"))
        assertTrue(discover.contains("SnackbarResult.ActionPerformed"))
        assertTrue(discover.contains("prefs.toggleHomeSection(id, false)"))
        assertTrue(discover.contains("restoreHiddenSites()"))
        assertTrue(discover.contains("prefs.hiddenHomeSources"))
    }

    @Test
    fun backdropScrollChainSheetsAndSnackbarFollowContract() {
        val discover = source("app/src/main/java/com/hentaipark/hentai_park/DiscoverPage.kt")
        assertTrue(discover.contains("val pageBackdrop = LocalParkBackgroundBackdrop.current ?: LocalCatalogPageBackdrop.current"))
        assertTrue(discover.contains("rememberCatalogBackdrop()"))
        assertTrue(discover.contains("rememberCombinedBackdrop(pageBackdrop, discoverContentBackdrop)"))
        assertTrue(discover.contains("Modifier.layerBackdrop(discoverContentBackdrop)"))
        // PullToRefresh 不挂 topAppBarScrollBehavior；列表只挂一次滚动链。
        assertTrue(discover.contains("PullToRefreshBox("))
        assertFalse(discover.contains("topAppBarScrollBehavior"))
        assertEquals(1, Regex("nestedScroll\\(scrollBehavior\\.nestedScrollConnection\\)").findAll(discover).count())
        val haptic = discover.indexOf(".scrollEndHaptic()")
        val overscroll = discover.indexOf(".overScrollVertical(onOffsetChanged =")
        val nested = discover.indexOf(".nestedScroll(scrollBehavior.nestedScrollConnection)")
        assertTrue("scroll chain order: $haptic $overscroll $nested", haptic in 0 until overscroll && overscroll < nested)
        assertTrue(discover.contains("scrollBehavior.state.overscrollOffset = offset"))
        assertTrue(discover.contains("overscrollEffect = null"))
        assertTrue(discover.contains("bottom = rootBottomInset + 16.dp"))
        // 两个 Sheet 都常驻组合并通过 show: Boolean 控制；progressiveBlur = true，内容消费 innerPadding。
        assertTrue(discover.contains("HomeScopeSheet("))
        assertTrue(discover.contains("DiscoverSitePickerSheet("))
        assertTrue(discover.contains("show = scopeSheetOpen"))
        assertTrue(discover.contains("show = pickerOpen"))
        assertFalse(discover.contains("if (scopeSheetOpen)"))
        assertFalse(discover.contains("if (pickerOpen)"))
        assertTrue(discover.contains("onDismissRequest = { scopeSheetOpen = false }"))
        assertTrue(discover.contains("onDismissRequest = { if (pickingId == null) pickerOpen = false }"))
        assertTrue(discover.contains("PersistentGlassBottomSheet("))
        assertTrue(discover.contains("progressiveBlur = true"))
        assertTrue(discover.contains(".padding(innerPadding)"))
        val domain = source("app/src/main/java/com/hentaipark/hentai_park/DomainNavigation.kt")
        assertTrue(domain.contains("PersistentGlassBottomSheet("))
        assertTrue(domain.contains("progressiveBlur = true"))
        assertTrue(domain.contains(".padding(innerPadding)"))

        val overlays = source("app/src/main/java/com/holyvideo/app/leepark/miuix3/Overlays.kt")
        assertTrue(overlays.contains("internal fun PersistentGlassBottomSheet("))
        assertTrue(overlays.contains("show: Boolean"))
        assertTrue(overlays.contains("progressiveBlur: Boolean = true"))
        assertTrue(overlays.contains("show = show"))
        assertTrue(overlays.contains("GlassBottomSheet("))
        assertTrue(overlays.contains("paddedContent(innerPadding)"))
        assertTrue(overlays.contains("entry.sheetShow = true"))
        assertTrue(overlays.contains("if (host.entries.none { it === entry }) host.add(entry)"))
        assertTrue(overlays.contains("entry.host.remove(entry)"))
        assertTrue(overlays.contains("if (!show) return"))
        assertFalse(overlays.contains("if (show) GlassBottomSheet"))
    }

    @Test
    fun redesignedDiscoverUsesMiuixTokensOnly() {
        val files = listOf(
            "DiscoverPage.kt", "DomainNavigation.kt", "HomeShelves.kt", "RecentHistoryCards.kt",
        )
        for (name in files) {
            val text = source("app/src/main/java/com/hentaipark/hentai_park/$name")
            assertFalse("$name must not import Material3", text.contains("androidx.compose.material3"))
            assertFalse("$name must not import Material2", text.contains("androidx.compose.material."))
            assertFalse("$name must not read MaterialTheme colors", text.contains("MaterialTheme.colorScheme"))
            assertFalse("$name must not read MaterialTheme typography", text.contains("MaterialTheme.typography"))
            assertTrue("$name must read MiuixTheme tokens", text.contains("MiuixTheme."))
        }
        val discover = source("app/src/main/java/com/hentaipark/hentai_park/DiscoverPage.kt")
        assertTrue(discover.contains("MiuixTheme.textStyles.footnote1"))
        assertTrue(discover.contains("MiuixTheme.colorScheme"))
        val catalogGlass = source("app/src/main/java/com/holyvideo/app/ui/compose/CatalogGlass.kt")
        assertTrue(catalogGlass.contains("cornerRadius: androidx.compose.ui.unit.Dp = GlassCardDefaults.CornerRadius"))
        assertTrue(catalogGlass.contains("clip(RoundedCornerShape(cornerRadius))"))
        val grouped = source("app/src/main/java/com/holyvideo/app/ui/compose/GroupedSurface.kt")
        assertTrue(grouped.contains("MIN_DISTANCE = 0.06f"))
        assertTrue(grouped.contains("fun page(scheme: Colors)"))
        assertTrue(grouped.contains("fun card(scheme: Colors)"))
        assertTrue(source("app/src/main/java/com/holyvideo/app/ui/compose/HolyLayout.kt").contains("GroupedSurface.card(colors)"))
        for (name in files) {
            val text = source("app/src/main/java/com/hentaipark/hentai_park/$name")
            assertFalse("$name must not show HentaiPark", text.contains("HentaiPark"))
        }
        val gradle = source("gradle/libs.versions.toml")
        assertTrue(gradle.contains("miuix = \"0.9.5-rc06\""))
        assertTrue(gradle.contains("top.yukonga.miuix.kmp:miuix-ui-android"))
        assertTrue(gradle.contains("top.yukonga.miuix.kmp:miuix-glass-android"))
        assertTrue(gradle.contains("top.yukonga.miuix.kmp:miuix-blur-android"))
    }

    private fun repoRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(6) {
            val current = dir ?: return@repeat
            if (File(current, "settings.gradle.kts").isFile && File(current, "app").isDirectory) return current
            dir = current.parentFile
        }
        error("repo root not found from ${System.getProperty("user.dir")}")
    }

    private fun source(relative: String): String =
        File(repoRoot(), relative).takeIf(File::isFile)?.readText() ?: error("$relative not found")
}

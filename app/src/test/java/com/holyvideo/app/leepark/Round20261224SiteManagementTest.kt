package com.holyvideo.app.leepark

import com.hentaipark.hentai_park.ProbeLatencyTier
import com.hentaipark.hentai_park.SiteDisplayOrder
import com.hentaipark.hentai_park.dragMoveRequest
import com.hentaipark.hentai_park.enabledSiteCount
import com.hentaipark.hentai_park.moveItem
import com.hentaipark.hentai_park.probeLatencyLabel
import com.hentaipark.hentai_park.probeLatencyTier
import com.hentaipark.hentai_park.siteBadgeInitials
import com.hentaipark.hentai_park.siteBadgePaletteIndex
import com.hentaipark.hentai_park.siteDomainTabs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.json.JSONObject
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * 2026-12-24 站点管理（方案 4 · 双列 Bento 矩阵）回归测试：
 * 覆盖测速延迟分级、拖拽重排换算、响应式网格/玻璃顶栏/常驻弹层/动效与设置入口。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class Round20261224SiteManagementTest {
    @Test
    fun latencyTiersAndLabelsFollowDesignThresholds() {
        assertEquals(ProbeLatencyTier.Unknown, probeLatencyTier(null))
        assertEquals(ProbeLatencyTier.Unknown, probeLatencyTier(SiteDisplayOrder.Result(1, 20)))
        assertEquals(ProbeLatencyTier.Slow, probeLatencyTier(SiteDisplayOrder.Result(2, 9000)))
        assertEquals(ProbeLatencyTier.Fast, probeLatencyTier(SiteDisplayOrder.Result(0, 99)))
        assertEquals(ProbeLatencyTier.Medium, probeLatencyTier(SiteDisplayOrder.Result(0, 100)))
        assertEquals(ProbeLatencyTier.Medium, probeLatencyTier(SiteDisplayOrder.Result(0, 200)))
        assertEquals(ProbeLatencyTier.Slow, probeLatencyTier(SiteDisplayOrder.Result(0, 201)))

        assertEquals("未测速", probeLatencyLabel(null))
        assertEquals("未测速", probeLatencyLabel(SiteDisplayOrder.Result(1, 0)))
        assertEquals("超时", probeLatencyLabel(SiteDisplayOrder.Result(2)))
        assertEquals("99ms", probeLatencyLabel(SiteDisplayOrder.Result(0, 99)))
        assertEquals("200ms", probeLatencyLabel(SiteDisplayOrder.Result(0, 200)))
        assertEquals("201ms", probeLatencyLabel(SiteDisplayOrder.Result(0, 201)))
    }

    @Test
    fun gridDragReorderMovesItemAndBuildsNativeMoveRequest() {
        assertEquals(listOf("b", "a", "c"), moveItem(listOf("a", "b", "c"), 0, 1))
        assertEquals(listOf("b", "c", "a"), moveItem(listOf("a", "b", "c"), 0, 2))
        assertEquals(listOf("a", "b", "c"), moveItem(listOf("a", "b", "c"), 1, 1))

        val keys = listOf("a", "b", "c", "d")
        val down = dragMoveRequest(keys, "a", 2)
        assertNotNull(down)
        assertEquals("c", down!!.destination)
        assertTrue("moving down should place after destination", down.after)

        val up = dragMoveRequest(keys, "d", 1)
        assertNotNull(up)
        assertEquals("b", up!!.destination)
        assertFalse("moving up should place before destination", up.after)

        assertNull(dragMoveRequest(keys, "b", 1))
        assertNull(dragMoveRequest(keys, "missing", 2))
    }

    @Test
    fun badgeAndDomainHelpersAreDeterministicAndCompact() {
        assertEquals("CA", siteBadgeInitials("Chub AI", "chub"))
        assertEquals("中文", siteBadgeInitials("中文多语", "x"))
        assertEquals("黑", siteBadgeInitials("黑", "x"))
        assertTrue(siteBadgePaletteIndex("chub", 8) in 0..7)
        assertEquals(siteBadgePaletteIndex("chub", 8), siteBadgePaletteIndex("chub", 8))
        assertEquals(listOf("listing", "tavern", "asmr", "extra"), siteDomainTabs(listOf("listing", "tavern", "asmr"), listOf("extra", "tavern", "")))
    }

    @Test
    fun enabledCountUsesEverySiteNotOnlyCurrentFilteredList() {
        val sites = listOf(
            JSONObject().put("key", "a").put("enabled", true),
            JSONObject().put("key", "b").put("enabled", false),
            JSONObject().put("key", "c"),
        )
        assertEquals(2, enabledSiteCount(sites))
        val site = source("app/src/main/java/com/hentaipark/hentai_park/SiteOrderPage.kt")
        assertTrue(site.contains("val enabledCount = enabledSiteCount(sites)"))
        assertTrue(site.contains("total = sites.size"))
        assertFalse(site.contains("displaySites.count { it.optBoolean(\"enabled\", true) }"))
    }

    @Test
    fun siteManagementMatchesBentoDesignAndKeepsExistingEntries() {
        val site = source("app/src/main/java/com/hentaipark/hentai_park/SiteOrderPage.kt")
        val install = source("app/src/main/java/com/hentaipark/hentai_park/SiteInstallDialogs.kt")
        val prefs = source("app/src/main/java/com/hentaipark/hentai_park/MainActivity.kt")
        val displayOrder = source("app/src/main/java/com/hentaipark/hentai_park/SiteDisplayOrder.kt")

        // 全页玻璃与 Bento 网格规格
        assertTrue(site.contains("CatalogGlassPanel"))
        assertTrue(site.contains("parkGlassBand"))
        assertTrue(site.contains("GridCells.Fixed(2)"))
        assertTrue(site.contains("GridCells.Adaptive(minSize = 168.dp)"))
        assertTrue(site.contains("start = 12.dp"))
        assertTrue(site.contains("spacedBy(10.dp)"))
        assertTrue(site.contains("RoundedCornerShape(16.dp)"))
        assertTrue(site.contains("size(34.dp)"))
        assertTrue(site.contains("RoundedCornerShape(10.dp)"))
        assertTrue(site.contains("maxLines = 1"))
        assertTrue(site.contains("siteBadgeColors"))
        assertTrue(site.contains("已启用 {enabled} / {total} 站"))
        assertFalse("main page must not fall back to a pure white list surface", site.contains("color=MaterialTheme.colorScheme.surface"))

        // 折叠玻璃顶栏 + 真实内容域筛选
        assertTrue(site.contains("GlassTopAppBar("))
        assertTrue(site.contains("GlassScrollableTabRow("))
        assertTrue(site.contains("bottomContent = {"))
        assertTrue(site.contains("prefs.tr(\"站点管理\")"))
        assertTrue(site.contains("批量操作"))
        assertTrue(site.contains("prefs.tr(\"添加站点\")"))
        assertTrue(site.contains("discoveryDomains(prefs.domainOrder, \"all\", \"all\")"))
        assertTrue(site.contains("siteDomainTabs"))

        // 状态条与站点设置 Sheet
        assertTrue(site.contains("一键测速"))
        assertTrue(site.contains("检查更新"))
        assertTrue(site.contains("站点设置"))
        assertTrue(site.contains("启动时检查插件更新"))
        assertEquals(1, Regex("启动时检查插件更新").findAll(site).count())
        assertTrue(site.contains("prefs.updateSourceChecks(enabled)"))
        assertTrue(site.contains("立即检查更新"))
        assertTrue(site.contains("测速并发数"))
        assertTrue(site.contains("镜像配置"))
        assertTrue("mirror setting must not pretend to work", site.contains("暂不支持自定义插件镜像"))
        assertFalse(site.contains("updatePluginMirror"))
        assertFalse("pluginMirror preference must be removed until supported", prefs.contains("pluginMirror"))
        assertTrue(site.contains("updateProbeConcurrency"))
        assertTrue(prefs.contains("siteProbeConcurrency"))
        assertTrue(site.contains("order.measure(context, prefs.probeConcurrency)"))
        assertTrue(displayOrder.contains("suspend fun measure(context: Context, concurrency: Int = 12)"))
        assertTrue(displayOrder.contains("suspend fun measureSite("))
        assertTrue(site.contains("prefs.tr(\"当前按测速延迟临时排列 · 恢复原序\")"))
        assertTrue(site.contains("order.clear()"))

        // 卡片交互：详情抽屉、单站测速、专属设置、置顶、卸载、拖拽重排
        assertTrue(site.contains("SiteDetailBottomSheet"))
        assertTrue(site.contains("单站测速"))
        assertTrue(site.contains("prefs.tr(\"站点专属设置\")"))
        assertTrue(site.contains("prefs.tr(\"置顶排序\")"))
        assertTrue(site.contains("prefs.tr(\"卸载\")"))
        assertTrue(site.contains("detectDragGesturesAfterLongPress"))
        assertTrue(site.contains("dragMoveRequest"))
        assertTrue(site.contains("movePlugin"))
        assertTrue(site.contains("CustomAccessibilityAction"))

        // 批量模式与动效
        assertTrue(site.contains("批量启用"))
        assertTrue(site.contains("批量停用"))
        assertTrue(site.contains("全选"))
        assertTrue(site.contains("完成"))
        assertTrue(site.contains("show = managing"))
        assertTrue(site.contains("visible = show"))
        assertFalse("batch dock must remain composed so exit animation plays",
            Regex("if \\(managing\\) \\{\\s*SiteBatchDock\\(").containsMatchIn(site))
        assertTrue(site.contains("AnimatedContent"))
        assertTrue(site.contains("slideInVertically"))
        assertTrue(site.contains("RadarSpeedSweepOverlay"))
        assertTrue(site.contains("animateItem(placementSpec = placement)"))
        assertTrue(site.contains("dampingRatio = 0.8f, stiffness = 380f"))
        assertTrue(site.contains("dampingRatio = 0.72f, stiffness = 420f"))
        assertTrue(site.contains("tween(700"))
        assertTrue(site.contains("SnackbarHost"))
        assertTrue(site.contains("rememberAnimatorScale()"))
        assertTrue(site.contains("pulseToken"))
        assertTrue(site.contains("delay(pulseIndex.coerceAtLeast(0) * 35L)"))

        // 三个常驻弹层 + 安装流程不再用 if (show) / early return 移除组合
        assertTrue(site.contains("PersistentGlassBottomSheet("))
        assertTrue(site.contains("show = detailShow"))
        assertTrue(site.contains("show = settingsOpen"))
        assertTrue(site.contains("SiteBatchMoreSheet"))
        assertTrue(install.contains("PersistentGlassBottomSheet("))
        assertTrue(install.contains("show = visible"))
        assertTrue(install.contains("progressiveBlur = true"))
        assertFalse("install flow must stay composed while hidden", install.contains("if (!visible) return"))
        assertTrue(install.contains("PluginReview("))
        assertTrue(install.contains("planRepositoryPlugin") || install.contains("pluginRepository"))
        assertTrue(install.contains("previewRepositoryPlugin"))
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

package com.holyvideo.app.leepark

import android.app.Dialog
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.dp
import com.hentaipark.hentai_park.DiscoverDomainTitle
import com.hentaipark.hentai_park.DiscoverQuickToolsContent
import com.hentaipark.hentai_park.DiscoverTopBarContent
import com.holyvideo.app.R
import com.holyvideo.app.leepark.miuix3.HostMaterialTheme
import com.holyvideo.app.leepark.miuix3.PersistentGlassBottomSheet
import com.holyvideo.app.leepark.miuix3.Text
import com.holyvideo.app.ui.HostActivity
import com.holyvideo.app.ui.compose.CatalogWashTone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowChoreographer
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.glass.rememberGlassPopupAnchor
import java.util.concurrent.TimeUnit

/**
 * 宿主环境下验证发现页重构后的顶栏（GlassTopAppBar 三键 + 可滚动域标签）、4 格快捷工具条、
 * 外部 SmallTitle 标题与常驻 GlassBottomSheet 的几何/语义。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class, qualifiers = "w360dp-h800dp-xxhdpi")
class Continue23DiscoverRedesignHostTest {
    @Before
    fun resetChoreographer() {
        ShadowChoreographer.setPaused(false)
    }

    private fun activity(): HostActivity =
        Robolectric.buildActivity(HostActivity::class.java).setup().get()

    private fun layout(view: View, width: Int = 1080, height: Int = 2400) {
        val ws = View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY)
        val hs = View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY)
        repeat(3) {
            view.measure(ws, hs)
            view.layout(0, 0, width, height)
            shadowOf(Looper.getMainLooper()).idleFor(16, TimeUnit.MILLISECONDS)
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun pump(page: ComposeView) {
        layout(page)
        layout(page)
    }

    private fun nodes(view: View): List<SemanticsNode> {
        val root = view.rootOwner()?.semanticsOwner?.unmergedRootSemanticsNode ?: return emptyList()
        val out = ArrayList<SemanticsNode>()
        fun walk(node: SemanticsNode) {
            out.add(node)
            node.children.forEach(::walk)
        }
        walk(root)
        return out
    }

    private fun textOf(node: SemanticsNode): String? =
        node.config.getOrNull(SemanticsProperties.Text)?.joinToString { it.text }

    private fun texts(view: View): List<String> = nodes(view).mapNotNull(::textOf)

    private fun View.rootOwner(): RootForTest? = when (this) {
        is RootForTest -> this
        is ViewGroup -> (0 until childCount).firstNotNullOfOrNull { getChildAt(it).rootOwner() }
        else -> null
    }

    private fun tag(view: View, value: String): SemanticsNode? =
        nodes(view).firstOrNull { it.config.getOrNull(SemanticsProperties.TestTag) == value }

    private fun clickText(view: View, label: String) {
        val node = nodes(view).firstOrNull { textOf(it) == label } ?: error("missing $label in ${texts(view)}")
        var cursor: SemanticsNode? = node
        while (cursor != null) {
            val action = cursor.config.getOrNull(SemanticsActions.OnClick)
            if (action != null) {
                action.action?.invoke()
                shadowOf(Looper.getMainLooper()).idle()
                return
            }
            cursor = cursor.parent
        }
        error("no click action for $label")
    }

    @Test
    fun topBarShowsDiscoveryTitleThreeGlassActionsAndScrollableTabs() {
        val activity = activity()
        val page = ComposeView(activity)
        activity.setContentView(page)
        page.setContent {
            HostMaterialTheme {
                Box(Modifier.fillMaxSize()) {
                    val scroll = MiuixScrollBehavior()
                    val anchor = rememberGlassPopupAnchor()
                    DiscoverTopBarContent(
                        title = "发现",
                        tabs = listOf("全部", "吃瓜", "三次元美图", "二次元美图"),
                        selectedIndex = 1,
                        onSelect = {},
                        allSitesLabel = "全部站点",
                        onAllSites = {},
                        contentScrolled = false,
                        tabSurfaceAlpha = 0f,
                        scrollBehavior = scroll,
                        backdrop = null,
                        scopeActive = true,
                        onOpenScope = {},
                        onSearch = {},
                        menuAnchor = anchor,
                        onMenuClick = {},
                        modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth(),
                    )
                }
            }
        }
        pump(page)
        val labels = texts(page)
        assertTrue("top bar title missing: $labels", "发现" in labels)
        assertTrue("domain tabs missing: $labels", "全部" in labels && "吃瓜" in labels)
        assertTrue("all sites entry missing: $labels", "全部站点 ›" in labels)
        val filter = tag(page, "discover-filter-button") ?: error("filter button missing")
        val search = tag(page, "discover-search-button") ?: error("search button missing")
        val menu = tag(page, "discover-menu-button") ?: error("menu button missing")
        val filterRect = filter.boundsInRoot
        val searchRect = search.boundsInRoot
        val menuRect = menu.boundsInRoot
        assertTrue("top bar buttons must be 44dp glass pills", filterRect.width >= 110f && searchRect.width >= 110f && menuRect.width >= 110f)
        assertTrue("action order filter < search < menu", filterRect.left < searchRect.left && searchRect.left < menuRect.left)
        assertTrue("active scope dot missing", tag(page, "discover-scope-dot") != null)
        assertTrue("legacy brand leaked", labels.none { it.contains("HentaiPark") })
    }

    @Test
    fun quickToolsAreFourEqualCellsAndClickable() {
        val activity = activity()
        val page = ComposeView(activity)
        activity.setContentView(page)
        val clicks = mutableIntStateOf(-1)
        page.setContent {
            HostMaterialTheme {
                DiscoverQuickToolsContent(
                    labels = listOf("排行榜", "图片反搜", "订阅", "全部站点"),
                    icons = listOf(
                        R.drawable.ranking_action, R.drawable.image_search_action,
                        R.drawable.subscription_alert, R.drawable.nav_discovery,
                    ),
                    onClick = { clicks.intValue = it },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 12.dp),
                )
            }
        }
        pump(page)
        val labels = texts(page)
        for (label in listOf("排行榜", "图片反搜", "订阅", "全部站点")) {
            assertTrue("quick tool $label missing in $labels", label in labels)
        }
        val rects = (0..3).map { index ->
            (tag(page, "discover-quick-tool-$index") ?: error("quick tool $index missing")).boundsInRoot
        }
        for (i in 1 until rects.size) {
            assertEquals("quick tools must be equal weight", rects[0].width, rects[i].width, 1.5f)
            assertTrue("quick tools must be horizontal", rects[i - 1].left < rects[i].left)
            assertEquals("quick tools share one row", rects[0].top, rects[i].top, 1.5f)
        }
        // 卡片 12dp 外边距：单元格左右不会超过屏幕 12dp 内边界。
        assertTrue("quick tool left gutter", rects.first().left >= 12.dp.value * 3f - 1f)
        assertTrue("quick tool right gutter", rects.last().right <= 1080f - 12.dp.value * 3f + 1f)
        clickText(page, "订阅")
        assertEquals(2, clicks.intValue)
    }

    @Test
    fun domainTitleUsesSmallTitleMarginAndFilterAction() {
        val activity = activity()
        val page = ComposeView(activity)
        activity.setContentView(page)
        val filterClicks = mutableIntStateOf(0)
        page.setContent {
            HostMaterialTheme {
                Column(Modifier.fillMaxSize()) {
                    DiscoverDomainTitle("吃瓜", "筛选", onFilter = { filterClicks.intValue++ })
                }
            }
        }
        pump(page)
        val nodes = nodes(page)
        val title = nodes.firstOrNull { textOf(it) == "吃瓜" } ?: error("domain title missing")
        val filter = nodes.firstOrNull { textOf(it) == "筛选" } ?: error("filter action missing")
        val titleRect = title.boundsInRoot
        val filterRect = filter.boundsInRoot
        // SmallTitleDefaults.InsideMargin = PaddingValues(28.dp, 8.dp)
        assertEquals("SmallTitle start margin", 28f * 3f, titleRect.left, 2f)
        assertTrue("filter action should be on the right: $filterRect", filterRect.left > 250f * 3f)
        clickText(page, "筛选")
        assertEquals(1, filterClicks.intValue)
    }

    @Test
    fun persistentGlassBottomSheetStaysInMainWindowAndConsumesPadding() {
        val activity = activity()
        val page = ComposeView(activity)
        activity.setContentView(page)
        val show = mutableStateOf(true)
        page.setContent {
            HostMaterialTheme {
                Box(Modifier.fillMaxSize()) {
                    PersistentGlassBottomSheet(
                        show = show.value,
                        onDismissRequest = { show.value = false },
                        title = "筛选",
                        backdrop = null,
                        progressiveBlur = true,
                        containerColor = CatalogWashTone.plate(false),
                    ) { innerPadding ->
                        Column(Modifier.padding(innerPadding)) {
                            Text("sheet-body")
                        }
                    }
                }
            }
        }
        pump(page)
        val labels = texts(page)
        assertTrue("sheet title/body missing: $labels", "筛选" in labels && "sheet-body" in labels)
        assertNull("GlassBottomSheet must render in main window", latestDialog())
    }

    @Test
    fun closedPersistentSheetsDoNotBlockTouches() {
        val activity = activity()
        val page = ComposeView(activity)
        activity.setContentView(page)
        val clicks = mutableIntStateOf(0)
        val show = mutableStateOf(false)
        page.setContent {
            HostMaterialTheme {
                Box(Modifier.fillMaxSize()) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .clickable { clicks.intValue++ }
                            .testTag("touch-target"),
                    )
                    PersistentGlassBottomSheet(
                        show = false,
                        onDismissRequest = {},
                        title = "隐藏一",
                        backdrop = null,
                        content = { innerPadding ->
                            Column(Modifier.padding(innerPadding)) { Text("hidden-sheet-one") }
                        },
                    )
                    PersistentGlassBottomSheet(
                        show = show.value,
                        onDismissRequest = { show.value = false },
                        title = "隐藏二",
                        backdrop = null,
                        content = { innerPadding ->
                            Column(Modifier.padding(innerPadding)) { Text("hidden-sheet-two") }
                        },
                    )
                }
            }
        }
        pump(page)
        val labels = texts(page)
        assertTrue("closed sheets must not compose overlays: $labels", "hidden-sheet-one" !in labels && "hidden-sheet-two" !in labels)
        val center = tag(page, "touch-target")?.boundsInRoot?.center ?: error("touch target missing")
        val now = SystemClock.uptimeMillis()
        page.dispatchTouchEvent(MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, center.x, center.y, 0))
        shadowOf(Looper.getMainLooper()).idleFor(16, TimeUnit.MILLISECONDS)
        page.dispatchTouchEvent(MotionEvent.obtain(now, now + 16, MotionEvent.ACTION_UP, center.x, center.y, 0))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("touches must reach page under closed sheets", 1, clicks.intValue)
    }

    private fun latestDialog(): Dialog? = try {
        val list = Class.forName("org.robolectric.shadows.ShadowDialog")
            .getMethod("getShownDialogs").invoke(null) as? List<*>
        list?.filterIsInstance<Dialog>()?.lastOrNull { it.isShowing }
    } catch (_: Throwable) {
        null
    }
}

package com.holyvideo.app.leepark

import android.os.Looper
import android.view.View
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.dp
import com.hentaipark.hentai_park.ParkBarTitle
import com.hentaipark.hentai_park.SettingAction
import com.hentaipark.hentai_park.SettingsSwitch
import com.holyvideo.app.R
import com.holyvideo.app.leepark.miuix3.HostMaterialTheme
import com.holyvideo.app.leepark.miuix3.MaterialTheme
import com.holyvideo.app.leepark.miuix3.Text
import com.holyvideo.app.ui.HostActivity
import com.holyvideo.app.ui.compose.HolyIcons
import com.holyvideo.app.ui.compose.NavRow
import com.holyvideo.app.ui.compose.ToggleRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowChoreographer
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/**
 * 逐行对照宿主 SettingsScreen 的 ToggleRow / NavRow / 标题字阶与 LeePark 共享控件，
 * 确保设置页与公共标题的字号、图标占位、左右内边距和行高与宿主一致。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class, qualifiers = "w360dp-h800dp-xxhdpi")
class Continue22UiAuditHostTest {
    @Before
    fun resetChoreographer() {
        ShadowChoreographer.setPaused(false)
    }

    @Test
    fun leeParkRowsAndTitleMatchHostMetrics() {
        val activity = Robolectric.buildActivity(HostActivity::class.java).setup().get()
        val page = ComposeView(activity)
        activity.setContentView(page)
        page.setContent {
            HostMaterialTheme {
                Column(Modifier.fillMaxSize()) {
                    HostToggle("开关行", "开关说明")
                    SettingsSwitch("开关行", false, true, "开关说明") {}
                    HostNav("导航行", "导航说明")
                    SettingAction("导航行", "导航说明", true, R.drawable.settings_info) {}
                    Text("标题行", style = MaterialTheme.typography.titleLarge)
                    Row { ParkBarTitle("标题行") }
                }
            }
        }
        pump(page)
        val nodes = nodes(page)
        fun rects(label: String): List<Rect> = nodes.filter { textOf(it) == label }.map { it.boundsInRoot }
        val switchTitles = rects("开关行")
        val switchSummaries = rects("开关说明")
        val navTitles = rects("导航行")
        val navSummaries = rects("导航说明")
        val titles = rects("标题行")
        assertEquals("host and LeePark switch rows must both exist", 2, switchTitles.size)
        assertEquals(2, switchSummaries.size)
        assertEquals(2, navTitles.size)
        assertEquals(2, navSummaries.size)
        assertEquals(2, titles.size)

        assertSameRowMetrics("ToggleRow title", switchTitles[0], switchTitles[1])
        assertSameRowMetrics("ToggleRow summary", switchSummaries[0], switchSummaries[1])
        assertEquals(
            "ToggleRow title/summary gap",
            switchSummaries[0].top - switchTitles[0].top,
            switchSummaries[1].top - switchTitles[1].top,
            1.5f,
        )
        assertSameRowMetrics("NavRow title", navTitles[0], navTitles[1])
        assertSameRowMetrics("NavRow summary", navSummaries[0], navSummaries[1])
        assertEquals(
            "NavRow title/summary gap",
            navSummaries[0].top - navTitles[0].top,
            navSummaries[1].top - navTitles[1].top,
            1.5f,
        )
        assertTrue(
            "title style height host=${titles[0].height} lee=${titles[1].height}",
            abs(titles[0].height - titles[1].height) <= 1.5f,
        )
    }

    @Composable
    private fun HostToggle(title: String, summary: String) {
        ToggleRow(title = title, summary = summary, checked = false, icon = null, onCheckedChange = {})
    }

    @Composable
    private fun HostNav(title: String, summary: String) {
        NavRow(title = title, summary = summary, icon = HolyIcons.Info, onClick = {})
    }

    private fun assertSameRowMetrics(label: String, host: Rect, leePark: Rect) {
        assertTrue("$label: left host=${host.left} lee=${leePark.left}", abs(host.left - leePark.left) <= 1.5f)
        assertTrue("$label: width host=${host.width} lee=${leePark.width}", abs(host.width - leePark.width) <= 1.5f)
        assertTrue("$label: height host=${host.height} lee=${leePark.height}", abs(host.height - leePark.height) <= 1.5f)
    }

    private fun pump(page: ComposeView) {
        repeat(3) {
            val ws = View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY)
            val hs = View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY)
            page.measure(ws, hs)
            page.layout(0, 0, 1080, 2400)
            shadowOf(Looper.getMainLooper()).idleFor(16, TimeUnit.MILLISECONDS)
        }
        shadowOf(Looper.getMainLooper()).idle()
        repeat(2) {
            val ws = View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY)
            val hs = View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY)
            page.measure(ws, hs)
            page.layout(0, 0, 1080, 2400)
        }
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

    private fun View.rootOwner(): RootForTest? = when (this) {
        is RootForTest -> this
        is android.view.ViewGroup -> (0 until childCount).firstNotNullOfOrNull { getChildAt(it).rootOwner() }
        else -> null
    }

    private fun textOf(node: SemanticsNode): String? =
        node.config.getOrNull(SemanticsProperties.Text)?.joinToString { it.text }
}

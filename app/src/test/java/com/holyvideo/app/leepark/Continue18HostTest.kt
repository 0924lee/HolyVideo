package com.holyvideo.app.leepark

import android.app.Dialog
import android.os.Looper
import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.semantics.semantics
import com.hentaipark.hentai_park.ParkHeaderGlass
import com.hentaipark.hentai_park.ParkRootSideRail
import com.holyvideo.app.leepark.miuix3.AlertDialog
import com.holyvideo.app.leepark.miuix3.AssistChip
import com.holyvideo.app.leepark.miuix3.Button
import com.holyvideo.app.leepark.miuix3.Checkbox
import com.holyvideo.app.leepark.miuix3.CircularProgressIndicator
import com.holyvideo.app.leepark.miuix3.DatePickerDialog
import com.holyvideo.app.leepark.miuix3.FilterChip
import com.holyvideo.app.leepark.miuix3.HostMaterialTheme
import com.holyvideo.app.leepark.miuix3.LinearProgressIndicator
import com.holyvideo.app.leepark.miuix3.LocalParkDialogHost
import com.holyvideo.app.leepark.miuix3.ModalBottomSheet
import com.holyvideo.app.leepark.miuix3.OutlinedTextField
import com.holyvideo.app.leepark.miuix3.RadioButton
import com.holyvideo.app.leepark.miuix3.Text
import com.holyvideo.app.leepark.miuix3.TextButton
import com.holyvideo.app.ui.HostActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class, qualifiers = "w360dp-h800dp-xxhdpi")
class Continue18HostTest {
    @Before
    fun resetChoreographer() {
        ShadowChoreographer.setPaused(false)
    }

    private fun activity(): HostActivity =
        Robolectric.buildActivity(HostActivity::class.java).setup().get()

    private fun layout(view: View, width: Int = 1080, height: Int = 2400, idleMs: Long = 16) {
        val ws = View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY)
        val hs = View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY)
        repeat(3) {
            view.measure(ws, hs)
            view.layout(0, 0, width, height)
            shadowOf(Looper.getMainLooper()).idleFor(idleMs, TimeUnit.MILLISECONDS)
        }
    }

    private fun pump(page: ComposeView) {
        layout(page)
        shadowOf(Looper.getMainLooper()).idle()
        layout(page)
    }

    private fun nodes(view: View): List<SemanticsNode> {
        val root = view.rootOwner()?.semanticsOwner?.unmergedRootSemanticsNode ?: return emptyList()
        val out = ArrayList<SemanticsNode>()
        fun walk(n: SemanticsNode) {
            out.add(n)
            n.children.forEach { walk(it) }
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

    private fun clickDescription(view: View, description: String) {
        val node = nodes(view).firstOrNull {
            it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(description) == true
        } ?: error("missing description $description")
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
        error("no click action for $description")
    }

    private fun clickLabel(view: View, label: String) {
        val node = nodes(view).firstOrNull { textOf(it) == label } ?: error("missing $label")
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

    private fun latestDialog(): Dialog? = try {
        val list = Class.forName("org.robolectric.shadows.ShadowDialog")
            .getMethod("getShownDialogs").invoke(null) as? List<*>
        list?.filterIsInstance<Dialog>()?.lastOrNull { it.isShowing }
    } catch (_: Throwable) {
        null
    }

    @Test
    fun alertDialogClosesImmediatelyWithHostCard() {
        val activity = activity()
        val page = ComposeView(activity)
        activity.setContentView(page)
        val open = mutableStateOf(true)
        page.setContent {
            HostMaterialTheme {
                if (open.value) {
                    AlertDialog(
                        onDismissRequest = { open.value = false },
                        title = { Text("宿主卡片弹层") },
                        text = { Text("关闭立即释放窗口，无残留遮罩。") },
                        dismissButton = { TextButton(onClick = { open.value = false }) { Text("取消弹层") } },
                        confirmButton = { TextButton(onClick = { open.value = false }) { Text("确定弹层") } },
                    )
                }
            }
        }
        pump(page)
        shadowOf(Looper.getMainLooper()).idleFor(120, TimeUnit.MILLISECONDS)
        val decor = latestDialog()?.window?.decorView
        assertNotNull("alert dialog should be shown", decor)
        val texts = nodes(decor!!).mapNotNull(::textOf)
        assertTrue("missing title in $texts", "宿主卡片弹层" in texts)
        assertTrue("missing dismiss in $texts", "取消弹层" in texts)
        assertTrue("missing confirm in $texts", "确定弹层" in texts)
        clickLabel(decor, "确定弹层")
        shadowOf(Looper.getMainLooper()).idleFor(32, TimeUnit.MILLISECONDS)
        assertFalse(open.value)
        assertNull("dialog should disappear immediately without root host delay", latestDialog())
    }

    @Test
    fun modalBottomSheetUsesHostGlassSheetInMainWindowAndRemovesAfterDismiss() {
        val activity = activity()
        val page = ComposeView(activity)
        activity.setContentView(page)
        val open = mutableStateOf(true)
        page.setContent {
            HostMaterialTheme {
                Box(Modifier.fillMaxSize()) {
                    Text("主页内容")
                    if (open.value) {
                        ModalBottomSheet(onDismissRequest = { open.value = false }) {
                            Column(Modifier.fillMaxWidth()) {
                                Text("宿主底部面板")
                                TextButton(onClick = { open.value = false }) { Text("关闭底部面板") }
                            }
                        }
                    }
                }
            }
        }
        pump(page)
        shadowOf(Looper.getMainLooper()).idleFor(350, TimeUnit.MILLISECONDS)
        pump(page)
        assertNull("GlassBottomSheet should render in the main window, not a Dialog", latestDialog())
        val texts = nodes(page).mapNotNull(::textOf)
        assertTrue("main content missing in $texts", "主页内容" in texts)
        assertTrue("host bottom sheet content missing in $texts", "宿主底部面板" in texts)
        clickLabel(page, "关闭底部面板")
        shadowOf(Looper.getMainLooper()).idleFor(400, TimeUnit.MILLISECONDS)
        pump(page)
        assertFalse(open.value)
        shadowOf(Looper.getMainLooper()).idleFor(1600, TimeUnit.MILLISECONDS)
        pump(page)
        val after = nodes(page).mapNotNull(::textOf)
        assertTrue("sheet entry should be removed after dismiss finished, still had $after", "宿主底部面板" !in after)
        assertNull("no dialog window should linger", latestDialog())
    }

    @Test
    fun datePickerDialogUsesHostCardAndClosesDirectly() {
        val activity = activity()
        val page = ComposeView(activity)
        activity.setContentView(page)
        val open = mutableStateOf(true)
        page.setContent {
            HostMaterialTheme {
                if (open.value) {
                    DatePickerDialog(
                        onDismissRequest = { open.value = false },
                        dismissButton = { TextButton(onClick = { open.value = false }) { Text("取消日期") } },
                        confirmButton = { TextButton(onClick = { open.value = false }) { Text("确定日期") } },
                    ) {
                        Text("选择日期内容")
                    }
                }
            }
        }
        pump(page)
        shadowOf(Looper.getMainLooper()).idleFor(120, TimeUnit.MILLISECONDS)
        val decor = latestDialog()?.window?.decorView
        assertNotNull("date dialog should be shown", decor)
        val texts = nodes(decor!!).mapNotNull(::textOf)
        assertTrue("missing date content in $texts", "选择日期内容" in texts)
        clickLabel(decor, "确定日期")
        shadowOf(Looper.getMainLooper()).idleFor(32, TimeUnit.MILLISECONDS)
        assertFalse(open.value)
        assertNull("date dialog should be removed immediately", latestDialog())
    }

    @Test
    fun hostControlsRenderAndRespond() {
        val activity = activity()
        val page = ComposeView(activity)
        activity.setContentView(page)
        val checked = mutableStateOf(false)
        val selected = mutableStateOf(false)
        val filterSelected = mutableStateOf(false)
        var chipClicks = 0
        var field = ""
        page.setContent {
            HostMaterialTheme {
                Column {
                    Checkbox(
                        checked = checked.value,
                        onCheckedChange = { checked.value = it },
                        modifier = Modifier.semantics { contentDescription = "复选开关" },
                    )
                    RadioButton(
                        selected = selected.value,
                        onClick = { selected.value = !selected.value },
                        modifier = Modifier.semantics { contentDescription = "单选开关" },
                    )
                    CircularProgressIndicator()
                    LinearProgressIndicator(progress = { 0.5f })
                    FilterChip(
                        selected = filterSelected.value,
                        onClick = { filterSelected.value = !filterSelected.value; chipClicks++ },
                        label = { Text("筛选片") },
                    )
                    AssistChip(onClick = { chipClicks++ }, label = { Text("辅助片") })
                    OutlinedTextField(
                        value = field,
                        onValueChange = { field = it },
                        label = { Text("文本框标签") },
                    )
                }
            }
        }
        pump(page)
        val texts = nodes(page).mapNotNull(::textOf)
        assertTrue("filter chip missing in $texts", "筛选片" in texts)
        assertTrue("assist chip missing in $texts", "辅助片" in texts)
        assertTrue("text field label missing in $texts", "文本框标签" in texts)
        assertTrue(
            "host progress semantics missing",
            nodes(page).any { it.config.getOrNull(SemanticsProperties.ProgressBarRangeInfo) != null },
        )
        clickLabel(page, "筛选片")
        assertEquals(1, chipClicks)
        clickLabel(page, "辅助片")
        assertEquals(2, chipClicks)
        clickDescription(page, "复选开关")
        assertTrue("checkbox did not toggle", checked.value)
        clickDescription(page, "单选开关")
        assertTrue("radio did not select", selected.value)
    }

    @Test
    fun rootSideRailShowsFourHostEntriesBadgeAndSelection() {
        val activity = activity()
        val page = ComposeView(activity)
        activity.setContentView(page)
        val selected = mutableIntStateOf(0)
        page.setContent {
            HostMaterialTheme {
                Box(Modifier.fillMaxSize()) {
                    val backdrop = rememberLayerBackdrop()
                    ParkRootSideRail(
                        selected = selected.intValue,
                        tr = { it },
                        select = { selected.intValue = it },
                        badges = listOf(0, 4, 0, 0),
                        backdrop = backdrop,
                        modifier = Modifier.align(Alignment.CenterStart),
                    )
                }
            }
        }
        pump(page)
        val texts = nodes(page).mapNotNull(::textOf)
        for (label in listOf("发现", "收藏", "下载", "我的")) {
            assertTrue("rail missing $label in $texts", label in texts)
        }
        assertTrue("rail badge missing in $texts", "4" in texts)
        clickLabel(page, "下载")
        pump(page)
        assertEquals(2, selected.intValue)
    }

    @Test
    fun headerGlassBandKeepsExistingContent() {
        val activity = activity()
        val page = ComposeView(activity)
        activity.setContentView(page)
        page.setContent {
            HostMaterialTheme {
                Box(Modifier.fillMaxSize()) {
                    ParkHeaderGlass {
                        Column {
                            Text("发现顶栏内容")
                            Text("站点管理")
                        }
                    }
                }
            }
        }
        pump(page)
        val texts = nodes(page).mapNotNull(::textOf)
        assertTrue("header content missing in $texts", "发现顶栏内容" in texts)
        assertTrue("header action missing in $texts", "站点管理" in texts)
    }

    @Test
    fun modalBottomSheetOpensDynamicallyAfterClick() {
        val activity = activity()
        val page = ComposeView(activity)
        activity.setContentView(page)
        val open = mutableStateOf(false)
        page.setContent {
            HostMaterialTheme {
                Column {
                    Text("entries=${LocalParkDialogHost.current?.entries?.size}")
                    Button(onClick = { open.value = true }) { Text("打开调试") }
                    if (open.value) {
                        ModalBottomSheet(onDismissRequest = { open.value = false }) {
                            Text("动态面板内容")
                        }
                    }
                }
            }
        }
        pump(page)
        clickLabel(page, "打开调试")
        assertEquals(true, open.value)
        repeat(3) {
            // GlassBottomSheet 内部用 Subcompose 布局；Robolectric 不自动跑窗口 traversal，需强制测量新增的 overlay。
            page.requestLayout()
            page.forceLayout()
            pump(page)
            shadowOf(Looper.getMainLooper()).idleFor(300, TimeUnit.MILLISECONDS)
        }
        page.requestLayout()
        page.forceLayout()
        pump(page)
        val texts = nodes(page).mapNotNull(::textOf)
        assertTrue("dynamic sheet text missing: $texts", "动态面板内容" in texts)
    }
}

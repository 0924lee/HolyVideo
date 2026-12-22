package com.holyvideo.app.leepark

import android.app.Dialog
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.dp
import com.holyvideo.app.leepark.miuix3.Button
import com.holyvideo.app.leepark.miuix3.DropdownMenu
import com.holyvideo.app.leepark.miuix3.DropdownMenuItem
import com.holyvideo.app.leepark.miuix3.HostMaterialTheme
import com.holyvideo.app.leepark.miuix3.ModalBottomSheet
import com.holyvideo.app.leepark.miuix3.OutlinedButton
import com.holyvideo.app.leepark.miuix3.Slider
import com.holyvideo.app.leepark.miuix3.SliderDefaults
import com.holyvideo.app.leepark.miuix3.Surface
import com.holyvideo.app.leepark.miuix3.Text
import com.holyvideo.app.leepark.miuix3.TextButton
import com.holyvideo.app.ui.HostActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class, qualifiers = "w360dp-h800dp-xxhdpi")
class Continue14HostTest {
    @Before
    fun resetChoreographer() {
        // 宿主其他测试曾将 ShadowChoreographer 全局置为 paused，单独运行与全量同 JVM 运行都需恢复。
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

    private fun allRootViews(host: View): List<View> {
        val roots = ArrayList<View>()
        fun add(v: View?) {
            if (v == null) return
            roots.add(v)
            if (v is ViewGroup) for (i in 0 until v.childCount) add(v.getChildAt(i))
        }
        add(host.rootView)
        runCatching {
            val manager = Class.forName("android.view.WindowManagerGlobal").getMethod("getInstance").invoke(null)
            val field = manager.javaClass.declaredFields.first { it.name == "mViews" }
            field.isAccessible = true
            val raw = field.get(manager)
            val views = when (raw) {
                is List<*> -> raw.filterIsInstance<View>()
                is Array<*> -> raw.filterIsInstance<View>()
                else -> emptyList()
            }
            views.forEach { add(it) }
        }
        runCatching {
            val popup = Class.forName("org.robolectric.shadows.ShadowPopupWindow")
                .getMethod("getLatestPopupWindow").invoke(null) as? android.widget.PopupWindow
            add(popup?.contentView)
        }
        runCatching {
            val list = Class.forName("org.robolectric.shadows.ShadowDialog")
                .getMethod("getShownDialogs").invoke(null) as? List<*>
            list?.filterIsInstance<Dialog>()?.filter { it.isShowing }?.forEach { add(it.window?.decorView) }
        }
        return roots
    }

    private fun View.composeRoot(): SemanticsNode? {
        val owner = when (this) {
            is RootForTest -> this
            is ViewGroup -> (0 until childCount).firstNotNullOfOrNull { getChildAt(it).rootOwner() }
            else -> null
        }
        return owner?.semanticsOwner?.unmergedRootSemanticsNode
    }

    private fun View.rootOwner(): RootForTest? = when (this) {
        is RootForTest -> this
        is ViewGroup -> (0 until childCount).firstNotNullOfOrNull { getChildAt(it).rootOwner() }
        else -> null
    }

    private fun nodes(view: View): List<SemanticsNode> {
        val root = view.composeRoot() ?: return emptyList()
        val out = ArrayList<SemanticsNode>()
        fun walk(n: SemanticsNode) {
            out.add(n)
            n.children.forEach { walk(it) }
        }
        walk(root)
        return out
    }

    private fun textOf(node: SemanticsNode): String? {
        val c = node.config
        return c.getOrNull(SemanticsProperties.Text)?.joinToString { it.text }?.ifBlank { null }
            ?: c.getOrNull(SemanticsProperties.ContentDescription)?.joinToString()
    }

    private fun clickLabeled(view: View, label: String) {
        val root = view.composeRoot() ?: error("no compose root")
        fun find(node: SemanticsNode): SemanticsNode? {
            if (textOf(node) == label) {
                var cursor: SemanticsNode? = node
                while (cursor != null) {
                    if (cursor.config.getOrNull(SemanticsActions.OnClick) != null) return cursor
                    cursor = cursor.parent
                }
            }
            node.children.forEach { child -> find(child)?.let { return it } }
            return null
        }
        val target = find(root) ?: error("missing clickable label $label")
        target.config.getOrNull(SemanticsActions.OnClick)!!.action!!.invoke()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun clickLabeledAnyWindow(host: View, label: String) {
        val root = allRootViews(host).firstNotNullOfOrNull { it.composeRoot() } ?: error("no compose root")
        // 搜索所有窗口中的语义树，而不是只用第一个。
        for (v in allRootViews(host)) {
            val r = v.composeRoot() ?: continue
            var found: SemanticsNode? = null
            fun find(node: SemanticsNode): SemanticsNode? {
                if (textOf(node) == label) {
                    var cursor: SemanticsNode? = node
                    while (cursor != null) {
                        if (cursor.config.getOrNull(SemanticsActions.OnClick) != null) return cursor
                        cursor = cursor.parent
                    }
                }
                node.children.forEach { child -> find(child)?.let { return it } }
                return null
            }
            found = find(r)
            if (found != null) {
                found.config.getOrNull(SemanticsActions.OnClick)!!.action!!.invoke()
                shadowOf(Looper.getMainLooper()).idle()
                return
            }
        }
        error("missing clickable label $label in any window; root=${root.id}")
    }

    private fun sliderNode(view: View): SemanticsNode =
        nodes(view).firstOrNull { it.config.getOrNull(SemanticsProperties.ProgressBarRangeInfo) != null }
            ?: error("missing slider semantics")

    @Test
    fun coloredSliderRendersAndSetProgressUpdatesValue() {
        val activity = activity()
        val page = ComposeView(activity)
        activity.setContentView(page)
        val value = mutableFloatStateOf(0.25f)
        var changes = 0
        page.setContent {
            HostMaterialTheme {
                val colors = SliderDefaults.colors(
                    thumbColor = Color.White,
                    activeTrackColor = Color.White,
                    inactiveTrackColor = Color.White.copy(alpha = 0.2f),
                )
                Slider(
                    value = value.value,
                    onValueChange = { value.value = it; changes++ },
                    valueRange = 0f..10f,
                    colors = colors,
                )
            }
        }
        pump(page)
        val node = sliderNode(page)
        assertEquals(0.25f, node.config.getOrNull(SemanticsProperties.ProgressBarRangeInfo)!!.current, 0.01f)
        val action = node.config.getOrNull(SemanticsActions.SetProgress)?.action ?: error("missing SetProgress")
        assertTrue(action(5f))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(5f, value.value, 0.01f)
        assertEquals(1, changes)
    }

    @Test
    fun customThumbTrackSliderRendersAndResponds() {
        val activity = activity()
        val page = ComposeView(activity)
        activity.setContentView(page)
        val value = mutableFloatStateOf(0f)
        var thumbDraws = 0
        var trackDraws = 0
        page.setContent {
            HostMaterialTheme {
                Slider(
                    value = value.value,
                    onValueChange = { value.value = it },
                    valueRange = 0f..1f,
                    modifier = Modifier.fillMaxWidth(),
                    thumb = {
                        thumbDraws++
                        Box(Modifier.size(12.dp))
                    },
                    track = {
                        trackDraws++
                        Canvas(Modifier.fillMaxWidth().height(4.dp)) {
                            drawLine(Color.White, Offset(0f, 0f), Offset(size.width, 0f))
                        }
                    },
                )
            }
        }
        pump(page)
        assertTrue("thumb should compose", thumbDraws > 0)
        assertTrue("track should compose", trackDraws > 0)
        val node = sliderNode(page)
        val action = node.config.getOrNull(SemanticsActions.SetProgress)?.action ?: error("missing SetProgress")
        assertTrue(action(0.75f))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(0.75f, value.value, 0.01f)
    }

    @Test
    fun outlinedButtonWithBorderAndContentPaddingRunsClick() {
        val activity = activity()
        val page = ComposeView(activity)
        activity.setContentView(page)
        var clicked = 0
        page.setContent {
            HostMaterialTheme {
                OutlinedButton(
                    onClick = { clicked++ },
                    border = BorderStroke(0.dp, Color.Transparent),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) { Text("重置滤镜") }
            }
        }
        pump(page)
        clickLabeled(page, "重置滤镜")
        assertEquals(1, clicked)
    }

    @Test
    fun dropdownMenuWithContainerColorOpensAndClicks() {
        val activity = activity()
        val page = ComposeView(activity)
        activity.setContentView(page)
        val expanded = mutableStateOf(false)
        var clicked = 0
        page.setContent {
            HostMaterialTheme {
                Column {
                    Button(onClick = { expanded.value = true }) { Text("打开阅读菜单") }
                    DropdownMenu(
                        expanded = expanded.value,
                        onDismissRequest = { expanded.value = false },
                        containerColor = Color(0xFF223344),
                    ) {
                        DropdownMenuItem(text = { Text("菜单项A") }, onClick = { clicked++; expanded.value = false })
                    }
                }
            }
        }
        pump(page)
        clickLabeled(page, "打开阅读菜单")
        pump(page)
        clickLabeledAnyWindow(page, "菜单项A")
        assertEquals(1, clicked)
        assertFalse(expanded.value)
    }

    @Test
    fun surfaceOnClickAndModalSheetShapeWork() {
        val activity = activity()
        val page = ComposeView(activity)
        activity.setContentView(page)
        var surfaceClick = 0
        val open = mutableStateOf(true)
        page.setContent {
            HostMaterialTheme {
                Column {
                    Surface(onClick = { surfaceClick++ }) { Text("阅读模式") }
                    if (open.value) {
                        ModalBottomSheet(
                            onDismissRequest = { open.value = false },
                            shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp),
                        ) {
                            Column {
                                Text("弹层内容")
                                TextButton(onClick = { open.value = false }) { Text("关闭弹层") }
                            }
                        }
                    }
                }
            }
        }
        pump(page)
        clickLabeledAnyWindow(page, "关闭弹层")
        shadowOf(Looper.getMainLooper()).idleFor(350, TimeUnit.MILLISECONDS)
        assertFalse(open.value)
        clickLabeled(page, "阅读模式")
        assertEquals(1, surfaceClick)
    }

    @Test
    fun customSliderPointerDragUpdatesValueAndFinishes() {
        val activity = activity()
        val page = ComposeView(activity)
        activity.setContentView(page)
        val value = mutableFloatStateOf(0f)
        var finished = 0
        page.setContent {
            HostMaterialTheme {
                Slider(
                    value = value.value,
                    onValueChange = { value.value = it },
                    onValueChangeFinished = { finished++ },
                    valueRange = 0f..1f,
                    modifier = Modifier.fillMaxWidth(),
                    thumb = { Box(Modifier.size(12.dp)) },
                    track = { Canvas(Modifier.fillMaxWidth().height(4.dp)) {} },
                )
            }
        }
        pump(page)
        val now = SystemClock.uptimeMillis()
        page.dispatchTouchEvent(MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, 108f, 72f, 0))
        shadowOf(Looper.getMainLooper()).idleFor(16, TimeUnit.MILLISECONDS)
        page.dispatchTouchEvent(MotionEvent.obtain(now, now + 16, MotionEvent.ACTION_MOVE, 810f, 72f, 0))
        shadowOf(Looper.getMainLooper()).idleFor(16, TimeUnit.MILLISECONDS)
        page.dispatchTouchEvent(MotionEvent.obtain(now, now + 32, MotionEvent.ACTION_UP, 810f, 72f, 0))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(0.75f, value.value, 0.08f)
        assertEquals(1, finished)
    }
}

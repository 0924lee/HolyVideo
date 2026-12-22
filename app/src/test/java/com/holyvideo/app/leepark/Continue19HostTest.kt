package com.holyvideo.app.leepark

import android.os.Looper
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.dp
import com.hentaipark.hentai_park.LocalParkStatusBarInsetPx
import com.hentaipark.hentai_park.ParkHeaderGlass
import com.hentaipark.hentai_park.ParkRootBar
import com.hentaipark.hentai_park.RootNavigation
import com.holyvideo.app.leepark.miuix3.HostMaterialTheme
import com.holyvideo.app.leepark.miuix3.Text
import com.holyvideo.app.ui.HostActivity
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
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class, qualifiers = "w360dp-h800dp-xxhdpi")
class Continue19HostTest {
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

    private fun frame(page: ComposeView) {
        page.requestLayout()
        page.forceLayout()
        pump(page)
        shadowOf(Looper.getMainLooper()).idleFor(48, TimeUnit.MILLISECONDS)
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

    private fun texts(view: View): List<String> = nodes(view).mapNotNull(::textOf)

    private fun clickLabel(view: View, label: String) {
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

    private fun assertStableHeader(label: String, header: Rect, body: Rect) {
        assertEquals("$label: header height should equal content height", 312f, header.height, 1.5f)
        assertEquals("$label: body should start at header bottom", header.bottom, body.top, 1.5f)
        assertTrue("$label: body should keep page height, got $body", body.height > 1500f && body.bottom > 2300f)
    }

    @Test
    fun headerGlassBandStaysFixedHeightWithStatusBarInsetAndKeepsContentVisible() {
        val activity = activity()
        val page = ComposeView(activity)
        activity.setContentView(page)
        var header: Rect? = null
        var body: Rect? = null
        page.setContent {
            HostMaterialTheme {
                // 模拟真实设备状态栏 24dp=72px；旧实现每轮布局都会把 72px 累加进顶栏高度。
                CompositionLocalProvider(LocalParkStatusBarInsetPx provides 72) {
                    Column(Modifier.fillMaxSize()) {
                        ParkHeaderGlass(
                            Modifier.onGloballyPositioned { header = it.boundsInRoot() },
                        ) {
                            Box(Modifier.fillMaxWidth().height(104.dp)) { Text("发现顶栏内容") }
                        }
                        Box(
                            Modifier.fillMaxWidth().weight(1f).onGloballyPositioned { body = it.boundsInRoot() },
                        ) { Text("发现主体内容") }
                    }
                }
            }
        }
        pump(page)
        val texts = texts(page)
        assertTrue("header content missing in $texts", "发现顶栏内容" in texts)
        assertTrue("body content missing in $texts", "发现主体内容" in texts)
        val firstHeader = header ?: error("missing header bounds")
        val firstBody = body ?: error("missing body bounds")
        assertStableHeader("initial", firstHeader, firstBody)

        // 模拟多帧布局/重组：顶栏和主体位置必须保持不变，不能被状态栏高度反馈增长推走。
        repeat(12) { index ->
            frame(page)
            val h = header ?: error("missing header bounds")
            val b = body ?: error("missing body bounds")
            assertStableHeader("frame $index", h, b)
            assertTrue("header moved vertically at frame $index: $h vs $firstHeader", abs(h.top - firstHeader.top) <= 1f)
        }
        assertTrue("body content disappeared after frames: ${texts(page)}", "发现主体内容" in texts(page))
    }

    @Test
    fun rootNavigationKeepsContentVisibleAtRestAndAfterTabSwitchWithStatusInset() {
        val activity = activity()
        val page = ComposeView(activity)
        activity.setContentView(page)
        val selected = mutableIntStateOf(0)
        var header: Rect? = null
        var body: Rect? = null
        page.setContent {
            HostMaterialTheme {
                CompositionLocalProvider(LocalParkStatusBarInsetPx provides 72) {
                    RootNavigation(
                        selected = selected.intValue,
                        tr = { it },
                        select = { selected.intValue = it },
                        badges = listOf(0, 2, 0, 0),
                    ) {
                        Column(Modifier.fillMaxSize()) {
                            ParkHeaderGlass(
                                Modifier.onGloballyPositioned { header = it.boundsInRoot() },
                            ) {
                                Box(Modifier.fillMaxWidth().height(104.dp)) { Text("根页玻璃顶栏") }
                            }
                            Box(
                                Modifier.fillMaxWidth().weight(1f).onGloballyPositioned { body = it.boundsInRoot() },
                            ) { Text("页内容-${selected.intValue}") }
                        }
                    }
                }
            }
        }
        pump(page)
        assertTrue("initial content missing: ${texts(page)}", "页内容-0" in texts(page))
        assertStableHeader("initial", header!!, body!!)
        repeat(8) { index ->
            frame(page)
            assertTrue("content hidden at frame $index: ${texts(page)}", "页内容-0" in texts(page))
            assertStableHeader("frame $index", header!!, body!!)
        }

        for ((label, index, expected) in listOf(
            Triple("收藏", 1, "页内容-1"),
            Triple("下载", 2, "页内容-2"),
            Triple("发现", 0, "页内容-0"),
        )) {
            clickLabel(page, label)
            repeat(3) { frame(page) }
            assertEquals("tab $label should update selection", index, selected.intValue)
            val shown = texts(page)
            assertTrue("after switching to $label content missing: $shown", expected in shown)
            assertStableHeader("after $label", header!!, body!!)
        }
    }

    @Test
    fun rootBarDoesNotEmitDragFractionAtRestOrOnTabClick() {
        val activity = activity()
        File(activity.filesDir, "leepark_theme").writeText(
            """{"theme":"light","monet":false,"blur":false,"glass":true,"floatingBar":true,"customBackground":false,"backgroundOpacity":100,"accent":-14811137}""",
        )
        val page = ComposeView(activity)
        activity.setContentView(page)
        val selected = mutableIntStateOf(0)
        var dragCallbacks = 0
        page.setContent {
            HostMaterialTheme {
                Box(Modifier.fillMaxSize()) {
                    val backdrop = rememberLayerBackdrop()
                    Box(Modifier.fillMaxSize().layerBackdrop(backdrop).background(Color(0xFFE8EEF5)))
                    ParkRootBar(
                        selected = selected.intValue,
                        tr = { it },
                        select = { selected.intValue = it },
                        badges = listOf(0, 0, 0, 0),
                        backdrop = backdrop,
                        modifier = Modifier.align(Alignment.BottomCenter),
                        onDragFraction = { _, _ -> dragCallbacks++ },
                    )
                }
            }
        }
        pump(page)
        repeat(6) {
            frame(page)
        }
        assertEquals("resting bar must not emit drag fraction", 0, dragCallbacks)
        clickLabel(page, "下载")
        repeat(4) { frame(page) }
        assertEquals("tab click should not emit drag fraction", 2, selected.intValue)
        assertEquals("tab click must not emit drag fraction", 0, dragCallbacks)
    }
}

package com.holyvideo.app.leepark

import android.os.Looper
import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollDispatcher
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.hentaipark.hentai_park.LocalRootContentBottomInset
import com.hentaipark.hentai_park.RootGlassHeader
import com.hentaipark.hentai_park.RootNavigation
import com.hentaipark.hentai_park.recentHistoryTitleStyle
import com.hentaipark.hentai_park.workTileTitleStyle
import com.holyvideo.app.leepark.miuix3.HostMaterialTheme
import com.holyvideo.app.leepark.miuix3.MaterialTheme
import com.holyvideo.app.leepark.miuix3.PullToRefreshBox
import com.holyvideo.app.leepark.miuix3.Text
import com.holyvideo.app.ui.HostActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowChoreographer
import java.io.File
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class, qualifiers = "w360dp-h800dp-xxhdpi")
class Continue17HostTest {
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

    @Test
    fun parkThemeRecordsComposedBackgroundForBarAndRootHeader() {
        val activity = activity()
        File(activity.filesDir, "leepark_theme").writeText(
            """{"theme":"light","monet":false,"blur":false,"glass":true,"floatingBar":true,"customBackground":false,"backgroundOpacity":100,"accent":-14811137}""",
        )
        val page = ComposeView(activity)
        activity.setContentView(page)
        val headerHeight = mutableStateOf(0.dp)
        page.setContent {
            HostMaterialTheme {
                val background = LocalParkBackgroundBackdrop.current
                RootNavigation(
                    selected = 3,
                    tr = { it },
                    select = {},
                ) {
                    Box(Modifier.fillMaxSize()) {
                        Text("background=${background != null}")
                        Text("inset=${LocalRootContentBottomInset.current.value}")
                        RootGlassHeader(
                            title = "我的",
                            actionLabel = "HentaiPark",
                            scrolled = false,
                            backdrop = background,
                            modifier = Modifier.align(Alignment.TopCenter),
                            onHeight = { headerHeight.value = it },
                        )
                    }
                }
            }
        }
        pump(page)
        val texts = nodes(page).mapNotNull(::textOf)
        assertTrue("expected recorded background backdrop in $texts", "background=true" in texts)
        assertTrue("expected root title in $texts", "我的" in texts)
        assertTrue("expected root action in $texts", "HentaiPark" in texts)
        assertTrue("expected header height, got ${headerHeight.value}", headerHeight.value > 0.dp)
    }

    @Test
    fun recentHistoryTitleStyleMatchesNormalShelfCardTypography() {
        val activity = activity()
        val page = ComposeView(activity)
        activity.setContentView(page)
        page.setContent {
            HostMaterialTheme {
                val recent = recentHistoryTitleStyle(160.dp)
                val shelf = workTileTitleStyle(160.dp)
                val expected = MaterialTheme.typography.bodyMedium.copy(
                    fontFamily = FontFamily.Serif,
                    fontWeight = FontWeight.Medium,
                )
                val sizesMatch = recent.fontSize == shelf.fontSize &&
                    recent.lineHeight == shelf.lineHeight &&
                    recent.fontWeight == shelf.fontWeight
                val expectedMatch = recent.fontSize == expected.fontSize &&
                    recent.lineHeight == expected.lineHeight &&
                    recent.fontWeight == expected.fontWeight
                Column {
                    Text("sizes=$sizesMatch expected=$expectedMatch")
                    Text("font=${recent.fontSize.value}/${recent.lineHeight.value}")
                }
            }
        }
        pump(page)
        val texts = nodes(page).mapNotNull(::textOf)
        assertTrue("expected history title style to match shelf cards: $texts", "sizes=true expected=true" in texts)
    }

    @Test
    fun pullToRefreshIgnoresFlingSideEffectAndTriggersOnlyOnUserPull() {
        val activity = activity()
        val page = ComposeView(activity)
        activity.setContentView(page)
        val refreshes = mutableIntStateOf(0)
        val phase = mutableIntStateOf(0)
        page.setContent {
            HostMaterialTheme {
                val dispatcher = remember { NestedScrollDispatcher() }
                val noop = remember {
                    object : NestedScrollConnection {}
                }
                PullToRefreshBox(
                    isRefreshing = false,
                    onRefresh = { refreshes.intValue++ },
                    modifier = Modifier.fillMaxSize(),
                ) {
                    Box(Modifier.fillMaxSize().nestedScroll(noop, dispatcher))
                }
                LaunchedEffect(phase.intValue) {
                    when (phase.intValue) {
                        0 -> {
                            // 从下方惯性滑回顶部：剩余位移是 SideEffect，绝不能累计成下拉刷新。
                            dispatcher.dispatchPostScroll(
                                Offset.Zero,
                                Offset(0f, 600f),
                                NestedScrollSource.SideEffect,
                            )
                            dispatcher.dispatchPreFling(Velocity.Zero)
                            phase.intValue = 1
                        }
                        2 -> {
                            // 用户手指在顶部继续下拉：UserInput 累计并触发刷新。
                            dispatcher.dispatchPostScroll(
                                Offset.Zero,
                                Offset(0f, 600f),
                                NestedScrollSource.UserInput,
                            )
                            dispatcher.dispatchPreFling(Velocity.Zero)
                            phase.intValue = 3
                        }
                    }
                }
            }
        }
        pump(page)
        shadowOf(Looper.getMainLooper()).idleFor(100, TimeUnit.MILLISECONDS)
        pump(page)
        assertEquals("fling/SideEffect must not trigger refresh", 0, refreshes.intValue)
        val indicatorTag = "parkPullRefreshIndicator"
        assertTrue(
            "fling/SideEffect should not show pull indicator",
            nodes(page).none { it.config.getOrNull(SemanticsProperties.TestTag) == indicatorTag },
        )

        phase.intValue = 2
        pump(page)
        shadowOf(Looper.getMainLooper()).idleFor(100, TimeUnit.MILLISECONDS)
        pump(page)
        assertEquals("user drag at top should trigger refresh once", 1, refreshes.intValue)
    }
}

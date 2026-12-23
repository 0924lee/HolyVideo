package com.holyvideo.app.leepark

import android.app.Dialog
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollDispatcher
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Velocity
import com.holyvideo.app.shell.Appearance
import com.holyvideo.app.ui.HostActivity
import com.holyvideo.app.ui.compose.HolyTheme
import com.holyvideo.app.ui.compose.HostLocalization
import com.holyvideo.app.ui.compose.SettingsScreen
import com.holyvideo.app.catalog.PlayerSettings
import com.holyvideo.app.leepark.miuix3.HostMaterialTheme
import com.holyvideo.app.leepark.miuix3.PullToRefreshBox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class, qualifiers = "w360dp-h800dp-xxhdpi")
class Continue21HostTest {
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
        Snapshot.sendApplyNotifications()
        layout(page)
        shadowOf(Looper.getMainLooper()).idle()
        Snapshot.sendApplyNotifications()
        layout(page)
    }

    private fun advance(page: ComposeView, ms: Long) {
        val steps = (ms / 50L).coerceAtLeast(1L).toInt()
        repeat(steps) {
            page.requestLayout()
            page.forceLayout()
            pump(page)
            shadowOf(Looper.getMainLooper()).idleFor(50, TimeUnit.MILLISECONDS)
        }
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
        is ViewGroup -> (0 until childCount).firstNotNullOfOrNull { getChildAt(it).rootOwner() }
        else -> null
    }

    private fun textOf(node: SemanticsNode): String? =
        node.config.getOrNull(SemanticsProperties.Text)?.joinToString { it.text }

    private fun texts(view: View): List<String> = nodes(view).mapNotNull(::textOf)

    private fun clickLabel(view: View, label: String) {
        val node = nodes(view).firstOrNull { textOf(it) == label }
            ?: error("missing $label in ${texts(view)}")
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

    private fun refreshState(block: () -> Unit) {
        block()
        Snapshot.sendApplyNotifications()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun indicatorShown(page: ComposeView): Boolean =
        nodes(page).any { it.config.getOrNull(SemanticsProperties.TestTag) == "parkPullRefreshIndicator" }

    @Test
    fun hostSettingsLanguageRowFollowsThemeAndSwitchesHostWithLeePark() {
        val activity = activity()
        val snapshot = ParkLanguage.file(activity)
        val legacy = File(activity.filesDir, "park/settings.json")
        snapshot.delete()
        legacy.delete()
        val language = mutableStateOf("zh-Hans")
        ParkLanguage.write(activity, "zh-Hans")
        val page = ComposeView(activity)
        activity.setContentView(page)
        page.setContent {
            HostLocalization(language.value) {
                HolyTheme(Appearance()) {
                    SettingsScreen(
                        settings = PlayerSettings(),
                        muted = false,
                        onSettings = {},
                        onMuted = {},
                        onClearCache = {},
                        onExportDebug = {},
                        onOpenTheme = {},
                        language = language.value,
                        onLanguage = { tag ->
                            language.value = tag
                            ParkLanguage.write(activity, tag)
                        },
                    )
                }
            }
        }
        try {
            pump(page)
            val initialNodes = nodes(page)
            val themeNode = initialNodes.firstOrNull { textOf(it) == "主题设置" }
            val languageNode = initialNodes.firstOrNull { textOf(it) == "界面语言" }
            assertNotNull("theme settings row missing: ${texts(page)}", themeNode)
            assertNotNull("app language row missing: ${texts(page)}", languageNode)
            assertTrue(
                "app language row must follow theme settings row",
                languageNode!!.boundsInRoot.top > themeNode!!.boundsInRoot.top,
            )
            assertTrue(texts(page).contains("外观"))

            clickLabel(page, "界面语言")
            shadowOf(Looper.getMainLooper()).idle()
            val dialog = latestDialog() ?: error("language picker dialog did not open")
            val decor = dialog.window?.decorView ?: error("dialog has no decor")
            layout(decor, 1080, 2400)
            shadowOf(Looper.getMainLooper()).idle()
            layout(decor, 1080, 2400)
            val choices = nodes(decor).mapNotNull(::textOf)
            assertTrue("language choices missing: $choices", "English" in choices)
            clickLabel(decor, "English")
            shadowOf(Looper.getMainLooper()).idle()

            assertEquals("en", language.value)
            assertEquals("en", ParkLanguage.selected(activity))
            pump(page)
            val translated = texts(page)
            assertTrue("host settings did not switch to English: $translated", "Settings" in translated)
            assertTrue("theme row not translated: $translated", "Theme settings" in translated)
            assertTrue("language row not translated: $translated", "App language" in translated)
            assertFalse("Chinese title remained: $translated", "主题设置" in translated)
        } finally {
            runCatching { snapshot.delete() }
            runCatching { legacy.delete() }
        }
    }

    @Test
    fun pullToRefreshMovesContentAndAutoRetractsWithoutRefreshState() {
        val activity = activity()
        val page = ComposeView(activity)
        activity.setContentView(page)
        val phase = mutableIntStateOf(0)
        val refreshes = mutableIntStateOf(0)
        var coordinates: LayoutCoordinates? = null
        page.setContent {
            HostMaterialTheme {
                val dispatcher = remember { NestedScrollDispatcher() }
                val noop = remember { object : NestedScrollConnection {} }
                PullToRefreshBox(
                    isRefreshing = false,
                    onRefresh = { refreshes.intValue++ },
                    modifier = Modifier.fillMaxSize(),
                ) {
                    Box(
                        Modifier.fillMaxSize()
                            .nestedScroll(noop, dispatcher)
                            .onGloballyPositioned { coordinates = it },
                    )
                }
                LaunchedEffect(phase.intValue) {
                    when (phase.intValue) {
                        1 -> dispatcher.dispatchPostScroll(
                            Offset.Zero, Offset(0f, 180f), NestedScrollSource.UserInput,
                        )
                        2 -> {
                            dispatcher.dispatchPostScroll(
                                Offset.Zero, Offset(0f, 600f), NestedScrollSource.UserInput,
                            )
                            dispatcher.dispatchPreFling(Velocity.Zero)
                        }
                    }
                }
            }
        }
        pump(page)
        val baseline = coordinates?.positionInRoot()?.y ?: error("content not laid out")
        assertFalse("indicator should be hidden initially", indicatorShown(page))

        phase.intValue = 1
        pump(page)
        advance(page, 80)
        val dragged = coordinates?.positionInRoot()?.y ?: error("content coordinates lost")
        assertTrue("content must move down with finger: baseline=$baseline dragged=$dragged", dragged > baseline + 20f)
        assertTrue("pull indicator should appear while dragging", indicatorShown(page))

        phase.intValue = 2
        pump(page)
        advance(page, 120)
        assertEquals("dragging past threshold should trigger refresh once", 1, refreshes.intValue)

        // onRefresh did not set isRefreshing=true: the box must retract by itself and remove the circle.
        advance(page, 1000)
        val restored = coordinates?.positionInRoot()?.y ?: error("content coordinates lost")
        assertTrue("content did not spring back: baseline=$baseline restored=$restored", abs(restored - baseline) < 4f)
        assertFalse("indicator stayed stuck after refresh with no refreshing state; restored=$restored", indicatorShown(page))
    }

    @Test
    fun pullToRefreshShowsSpinnerAndKeepsContentPulledWhileRefreshing() {
        val activity = activity()
        val page = ComposeView(activity)
        activity.setContentView(page)
        var coordinates: LayoutCoordinates? = null
        page.setContent {
            HostMaterialTheme {
                PullToRefreshBox(
                    isRefreshing = true,
                    onRefresh = {},
                    modifier = Modifier.fillMaxSize(),
                ) {
                    Box(
                        Modifier.fillMaxSize()
                            .onGloballyPositioned { coordinates = it },
                    )
                }
            }
        }
        pump(page)
        advance(page, 500)
        assertTrue("refreshing state must show indicator", indicatorShown(page))
        val settled = coordinates?.positionInRoot()?.y ?: error("content coordinates lost")
        assertTrue("content should stay pulled below top while refreshing: y=$settled", settled > 40f)
    }

    @Test
    fun pullToRefreshIndicatorDisposesWhenSwitchingAwayFromPage() {
        val activity = activity()
        val page = ComposeView(activity)
        activity.setContentView(page)
        page.setContent {
            HostMaterialTheme {
                PullToRefreshBox(
                    isRefreshing = true,
                    onRefresh = {},
                    modifier = Modifier.fillMaxSize(),
                ) {
                    Box(Modifier.fillMaxSize())
                }
            }
        }
        pump(page)
        advance(page, 100)
        assertTrue("refreshing page should show indicator", indicatorShown(page))

        val next = ComposeView(activity)
        activity.setContentView(next)
        next.setContent {
            HostMaterialTheme {
                Box(Modifier.fillMaxSize())
            }
        }
        pump(next)
        assertFalse("indicator must not remain after switching page", indicatorShown(page))
        assertFalse("new page must not inherit indicator", indicatorShown(next))
    }
}

package com.holyvideo.app.update

import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.node.RootForTest
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.holyvideo.app.shell.Appearance
import com.holyvideo.app.shell.ThemeChoice
import com.holyvideo.app.ui.compose.UpdateSheetHost
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Both dismiss paths must drop the full-screen host. The glass sheet's dialog
 * slot otherwise keeps an invisible pointer catcher after the card has left.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class, qualifiers = "w360dp-h800dp-xxhdpi")
class UpdateSheetTouchTest {
    @Test
    fun tapOutsideReleasesTheHost() {
        val harness = showSheet()
        tap(harness.root, harness.root.width / 2f, 48f)
        pump(2500)
        assertReleased(harness)
        showAgainAndDismissWithLater(harness)
    }

    @Test
    fun swipeDownReleasesTheHost() {
        val harness = showSheet()
        val row = nodeBounds(harness.host, "目标版本")
        assertTrue("sheet row missing: ${harness.host.semanticsText()}", row != null)
        val placed = row!!
        swipe(harness.root, placed.center.x, placed.center.y, placed.center.y + 1100f)
        pump(2500)
        assertTrue(
            "swipe from ${placed.center.x},${placed.center.y} did not dismiss [${harness.host.semanticsText()}]",
            !harness.host.semanticsText().contains("稍后"),
        )
        assertReleased(harness)
    }

    @Test
    fun laterButtonReleasesTheHost() {
        val harness = showSheet()
        assertTrue(clickSemantics(harness.host, "稍后"))
        pump(2500)
        assertReleased(harness)
    }

    private fun showAgainAndDismissWithLater(harness: Harness) {
        harness.state.value = harness.state.value.copy(showSheet = true)
        pump(800)
        assertTrue(harness.host.semanticsText().contains("稍后"))
        assertEquals(View.VISIBLE, harness.host.visibility)
        assertTrue(clickSemantics(harness.host, "稍后"))
        pump(2500)
        assertReleased(harness)
    }

    private fun assertReleased(harness: Harness) {
        val text = harness.host.semanticsText()
        val before = harness.hits.get()
        tap(harness.root, harness.root.width / 2f, harness.root.height / 2f)
        assertEquals("host still up, sheet=[$text]", View.GONE, harness.host.visibility)
        assertEquals("touch did not reach the page under the sheet [$text]", before + 1, harness.hits.get())
        assertTrue("sheet content still composed [$text]", !text.contains("稍后"))
    }

    private fun showSheet(): Harness {
        val activity = Robolectric.buildActivity(UpdateHostActivity::class.java).setup().get()
        val hits = AtomicInteger()
        val state = MutableStateFlow(shownState())
        val root = FrameLayout(activity)
        val under = View(activity).apply {
            setOnClickListener { hits.incrementAndGet() }
            isClickable = true
        }
        val host = ComposeView(activity).apply {
            visibility = View.GONE
            isClickable = false
            isFocusable = false
        }
        root.addView(under, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.addView(host, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        activity.setContentView(root)
        host.setViewTreeLifecycleOwner(activity)
        host.setViewTreeSavedStateRegistryOwner(activity)
        host.setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
        activity.lifecycleScope.launch {
            state.collect { current ->
                if (current.showSheet) host.visibility = View.VISIBLE
            }
        }
        host.setContent {
            val current by state.collectAsState()
            UpdateSheetHost(
                state = current,
                appearance = Appearance(choice = ThemeChoice.Dark),
                onLater = { state.value = state.value.copy(showSheet = false) },
                onAction = {},
                onHostOpen = { open ->
                    host.visibility = if (open) View.VISIBLE else View.GONE
                },
            )
        }
        val width = View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY)
        val height = View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY)
        root.measure(width, height)
        root.layout(0, 0, 1080, 2400)
        pump(800)
        assertTrue("sheet did not open: ${host.semanticsText()}", host.semanticsText().contains("稍后"))
        assertEquals(View.VISIBLE, host.visibility)
        return Harness(root, host, hits, state)
    }

    private fun shownState() = UpdateUiState(
        check = UpdateCheck.Available,
        summary = "有新版本",
        showSheet = true,
        offer = UpdateManifest(
            schemaVersion = 1,
            versionName = "1.7.103",
            versionCode = 127,
            publishedAt = "2026-11-29T02:10:12Z",
            changelog = "修复更新弹层关闭后无法触控",
            apk = UpdateApk(
                name = "HolyVideo-1.7.103.apk",
                downloadUrl = "https://github.com/0924lee/HolyVideo-release/releases/download/v1.7.103/HolyVideo-1.7.103.apk",
                sizeBytes = 1000,
                sha256 = "ab".repeat(32),
            ),
        ),
    )

    private fun pump(ms: Long) {
        var left = ms
        while (left > 0) {
            shadowOf(Looper.getMainLooper()).idleFor(16, TimeUnit.MILLISECONDS)
            left -= 16
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun tap(view: View, x: Float, y: Float) {
        val now = android.os.SystemClock.uptimeMillis()
        view.dispatchTouchEvent(MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0))
        view.dispatchTouchEvent(MotionEvent.obtain(now, now + 40, MotionEvent.ACTION_UP, x, y, 0))
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun swipe(view: View, x: Float, fromY: Float, toY: Float) {
        val start = android.os.SystemClock.uptimeMillis()
        view.dispatchTouchEvent(MotionEvent.obtain(start, start, MotionEvent.ACTION_DOWN, x, fromY, 0))
        val steps = 18
        for (step in 1..steps) {
            val y = fromY + (toY - fromY) * step / steps
            val whenMs = start + step * 16L
            view.dispatchTouchEvent(MotionEvent.obtain(start, whenMs, MotionEvent.ACTION_MOVE, x, y, 0))
            shadowOf(Looper.getMainLooper()).idleFor(16, TimeUnit.MILLISECONDS)
        }
        view.dispatchTouchEvent(MotionEvent.obtain(start, start + steps * 16L, MotionEvent.ACTION_UP, x, toY, 0))
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun clickSemantics(view: View, label: String): Boolean {
        val root = view.findRoot() ?: return false
        var clicked = false
        fun walk(node: SemanticsNode) {
            val text = node.config.getOrNull(SemanticsProperties.Text)?.joinToString { it.text }.orEmpty()
            if (!clicked && text == label) {
                clicked = node.config.getOrNull(SemanticsActions.OnClick)?.action?.invoke() == true
            }
            if (!clicked) node.children.forEach { walk(it) }
        }
        walk(root.semanticsOwner.rootSemanticsNode)
        shadowOf(Looper.getMainLooper()).idle()
        return clicked
    }

    private fun nodeBounds(view: View, label: String): Rect? {
        val root = view.findRoot() ?: return null
        var found: Rect? = null
        fun walk(node: SemanticsNode) {
            val text = node.config.getOrNull(SemanticsProperties.Text)?.joinToString { it.text }.orEmpty()
            val desc = node.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString().orEmpty()
            if (found == null && (text == label || desc == label)) found = node.boundsInRoot
            if (found == null) node.children.forEach { walk(it) }
        }
        walk(root.semanticsOwner.rootSemanticsNode)
        return found
    }
}

private class Harness(
    val root: FrameLayout,
    val host: ComposeView,
    val hits: AtomicInteger,
    val state: MutableStateFlow<UpdateUiState>,
)

private fun View.semanticsText(): String {
    val root = findRoot() ?: return ""
    val found = ArrayList<String>()
    fun walk(node: SemanticsNode) {
        node.config.getOrNull(SemanticsProperties.Text)?.forEach { found += it.text }
        node.config.getOrNull(SemanticsProperties.ContentDescription)?.forEach { found += it }
        node.children.forEach { walk(it) }
    }
    walk(root.semanticsOwner.rootSemanticsNode)
    return found.joinToString("\n")
}

private fun View.findRoot(): RootForTest? = when (this) {
    is RootForTest -> this
    is ViewGroup -> (0 until childCount).firstNotNullOfOrNull { getChildAt(it).findRoot() }
    else -> null
}

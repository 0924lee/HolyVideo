package com.holyvideo.app.ui

import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import com.holyvideo.app.shell.Appearance
import com.holyvideo.app.shell.FloatingBarSpec
import com.holyvideo.app.shell.MainTab
import com.holyvideo.app.shell.ShellNavigation
import com.holyvideo.app.shell.ShellPlace
import com.holyvideo.app.shell.ThemeChoice
import com.holyvideo.app.ui.compose.CatalogBarLink
import com.holyvideo.app.ui.compose.CatalogTabPager
import com.holyvideo.app.ui.compose.HolyTheme
import com.holyvideo.app.ui.compose.liquid.HolyLiquidCapsule
import com.holyvideo.app.ui.compose.liquid.barFace
import com.holyvideo.app.ui.compose.liquid.pillDrawGutterDp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowChoreographer
import java.util.concurrent.TimeUnit
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class, qualifiers = "port-xxhdpi")
class CatalogFollowHostTest {
    @After
    fun pauseFrames() {
        ShadowChoreographer.setPaused(true)
    }

    @Test
    fun reverseDuringTheSlideStaysOnTheLatestTab() {
        val harness = Harness(ShellPlace(MainTab.Settings))
        harness.pumpUntil { abs(harness.pageX[1]) < 24f }
        assertEquals(MainTab.Settings, harness.route.place.tab)

        harness.pressBar(MainTab.Resources)
        harness.frames(3)
        harness.pressBar(MainTab.Settings)
        harness.pumpUntil { harness.route.place.tab == MainTab.Settings && abs(harness.pageX[1]) < 24f }
        val settled = harness.route.place.tab
        harness.frames(24)
        assertEquals(MainTab.Settings, settled)
        assertEquals(MainTab.Settings, harness.route.place.tab)
        assertTrue("settings page x ${harness.pageX[1]}", abs(harness.pageX[1]) < 24f)
        assertTrue("resources page still covering ${harness.pageX[0]}", abs(harness.pageX[0]) > 200f)
        harness.close()
    }

    @Test
    fun pressHoldMicroMoveAndCancelKeepThePagerWithTheBar() {
        val harness = Harness(ShellPlace(MainTab.Resources))
        harness.pumpUntil { abs(harness.pageX[0]) < 24f }

        harness.pressBar(MainTab.Settings, holdMs = 500L)
        harness.pumpUntil { harness.route.place.tab == MainTab.Settings && abs(harness.pageX[1]) < 24f }
        harness.frames(12)
        assertEquals(MainTab.Settings, harness.route.place.tab)

        harness.pressBar(MainTab.Resources, moveX = 6f)
        harness.pumpUntil { harness.route.place.tab == MainTab.Resources && abs(harness.pageX[0]) < 24f }
        harness.frames(12)
        assertEquals(MainTab.Resources, harness.route.place.tab)

        harness.pressBar(MainTab.Settings, cancel = true)
        harness.pumpUntil { harness.route.place.tab == MainTab.Resources && abs(harness.pageX[0]) < 24f }
        harness.frames(16)
        assertEquals(MainTab.Resources, harness.route.place.tab)
        assertTrue(abs(harness.pageX[0]) < 24f)
        harness.close()
    }

    @Test
    fun aPagerSwipePublishesThePageItSettlesOn() {
        val harness = Harness(ShellPlace(MainTab.Resources))
        harness.pumpUntil { abs(harness.pageX[0]) < 24f }
        harness.dragPage(900f, 280f, 180f, 70L)
        harness.pumpUntil { harness.route.place.tab == MainTab.Settings && abs(harness.pageX[1]) < 24f }
        harness.frames(12)
        assertEquals(MainTab.Settings, harness.route.place.tab)
        assertTrue(abs(harness.pageX[1]) < 24f)
        harness.close()
    }

    @Test
    fun aPageDragMovesTheMiniPillBeforeThePageSettles() {
        pageDragMovesThePill(mini = true)
    }

    @Test
    fun aPageDragMovesTheWidePillBeforeThePageSettles() {
        pageDragMovesThePill(mini = false)
    }

    @Test
    fun pressingTheBarMovesThePillWithoutThePageLink() {
        val harness = Harness(ShellPlace(MainTab.Resources))
        harness.pumpUntil { abs(harness.pageX[0]) < 24f }
        harness.frames(4)
        harness.pressDown(MainTab.Settings)
        harness.frames(3)
        assertEquals(MainTab.Settings, harness.route.place.tab)
        assertFalse(harness.link.tracking)
        assertTrue("pill ${harness.pill}", harness.pill > 1.2f)
        harness.releasePress()
        harness.pumpUntil { abs(harness.pageX[1]) < 24f }
        harness.frames(8)
        assertTrue("settled pill ${harness.pill}", abs(harness.pill - 2f) < 0.08f)
        assertFalse(harness.link.tracking)
        harness.close()
    }

    private fun pageDragMovesThePill(mini: Boolean) {
        val harness = Harness(ShellPlace(MainTab.Resources), mini = mini)
        harness.pumpUntil { abs(harness.pageX[0]) < 24f }
        harness.frames(4)
        val start = harness.pill
        assertTrue("start pill $start", abs(start - 1f) < 0.2f)
        harness.dragPage(900f, 280f, 360f, 120L, release = false)
        assertEquals(MainTab.Resources, harness.route.place.tab)
        assertTrue(harness.link.tracking)
        assertTrue("pill ${harness.pill}", harness.pill > 1.15f)
        assertTrue("pill ${harness.pill}", harness.pill < 2f)
        harness.releaseDrag(360f, 280f)
        harness.pumpUntil { harness.route.place.tab == MainTab.Settings && abs(harness.pageX[1]) < 24f }
        harness.frames(10)
        val settled = harness.pill
        assertTrue("settled pill $settled", abs(settled - 2f) < 0.08f)
        assertFalse(harness.link.tracking)
        harness.frames(12)
        assertTrue("pill kept moving ${harness.pill}", abs(harness.pill - settled) < 0.04f)
        harness.close()
    }

    private class Harness(start: ShellPlace, mini: Boolean = true) {
        val route = CatalogRoute(start)
        val link = CatalogBarLink()
        val pageX = floatArrayOf(10_000f, 10_000f)
        var pill = 0f
        val frame: FrameLayout
        private var pressDownAt = 0L
        private var pressX = 0f
        private var pressY = 0f
        private val density: Float
        private val gutterDp = pillDrawGutterDp()

        init {
            ShadowChoreographer.reset()
            ShadowChoreographer.setPaused(false)
            val activity = Robolectric.buildActivity(HostActivity::class.java).setup().get()
            Settings.Global.putFloat(activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
            density = activity.resources.displayMetrics.density
            frame = FrameLayout(activity)
            val page = ComposeView(activity)
            val bar = ComposeView(activity)
            activity.setContentView(frame)
            frame.addView(page, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            val barHeight = ((gutterDp + FloatingBarSpec.CAPSULE_DP) * density).toInt()
            frame.addView(bar, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, barHeight, Gravity.BOTTOM))
            bar.setBackgroundColor(0)
            bar.isClickable = false
            page.setContent {
                HolyTheme(Appearance(choice = ThemeChoice.Light, floatingBar = true)) {
                    val place = route.place
                    CatalogTabPager(place = place, onTab = ::select, catalogBar = link) { index ->
                        Box(
                            Modifier.fillMaxSize().onGloballyPositioned { coords ->
                                pageX[index] = coords.positionInRoot().x
                            },
                        )
                    }
                }
            }
            bar.setContent {
                HolyTheme(Appearance(choice = ThemeChoice.Light, floatingBar = true, liquidGlass = true)) {
                    val place = route.place
                    if (ShellNavigation.showBar(place, landscape = false, chromeVisible = true, keyboardOpen = false)) {
                        Column(Modifier.fillMaxSize()) {
                            Spacer(Modifier.height(gutterDp.dp))
                            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                HolyLiquidCapsule(
                                    selected = place.tab,
                                    backdrop = null,
                                    motion = true,
                                    onSelect = ::select,
                                    onPill = { pill = it },
                                    modifier = Modifier.width(capsuleDp().dp),
                                    face = barFace(mini),
                                    link = link,
                                )
                            }
                        }
                    }
                }
            }
            layout()
        }

        fun select(tab: MainTab) {
            val next = ShellNavigation.switchTab(route.place, tab) ?: return
            route.place = next
        }

        fun pressBar(tab: MainTab, moveX: Float = 0f, holdMs: Long = 40L, cancel: Boolean = false) {
            press(cellX(tab), cellY(), moveX, holdMs, cancel)
        }

        fun dragPage(x0: Float, y: Float, x1: Float, durationMs: Long, release: Boolean = true) {
            val start = SystemClock.uptimeMillis()
            pressDownAt = start
            pressX = x1
            pressY = y
            frame.dispatchTouchEvent(event(start, start, MotionEvent.ACTION_DOWN, x0, y))
            val steps = 8
            for (step in 1..steps) {
                val t = step / steps.toFloat()
                val x = x0 + (x1 - x0) * t
                pressX = x
                frame.dispatchTouchEvent(
                    event(start, start + durationMs * step / steps, MotionEvent.ACTION_MOVE, x, y),
                )
                frames(1)
            }
            if (!release) return
            frame.dispatchTouchEvent(event(start, start + durationMs, MotionEvent.ACTION_UP, x1, y))
            frames(1)
        }

        fun releaseDrag(x: Float, y: Float) {
            frame.dispatchTouchEvent(event(pressDownAt, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, x, y))
            frames(1)
        }

        fun pressDown(tab: MainTab) {
            pressDownAt = SystemClock.uptimeMillis()
            pressX = cellX(tab)
            pressY = cellY()
            frame.dispatchTouchEvent(event(pressDownAt, pressDownAt, MotionEvent.ACTION_DOWN, pressX, pressY))
            frames(1)
        }

        fun releasePress() {
            frame.dispatchTouchEvent(
                event(pressDownAt, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, pressX, pressY),
            )
            frames(1)
        }

        fun pumpUntil(done: () -> Boolean) {
            repeat(140) {
                frames(1)
                if (it > 4 && done()) return
            }
            assertTrue("pager x=${pageX.toList()} tab=${route.place.tab}", done())
        }

        fun frames(count: Int) {
            repeat(count) {
                layout()
                shadowOf(Looper.getMainLooper()).idleFor(16, TimeUnit.MILLISECONDS)
            }
        }

        fun close() {
            (frame.context as? android.app.Activity)?.finish()
            shadowOf(Looper.getMainLooper()).idleFor(32, TimeUnit.MILLISECONDS)
        }

        private fun layout() {
            frame.measure(
                View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY),
            )
            frame.layout(0, 0, 1080, 1920)
        }

        private fun press(x: Float, y: Float, moveX: Float, holdMs: Long, cancel: Boolean) {
            val start = SystemClock.uptimeMillis()
            frame.dispatchTouchEvent(event(start, start, MotionEvent.ACTION_DOWN, x, y))
            frames(1)
            if (moveX != 0f) {
                frame.dispatchTouchEvent(event(start, start + 16, MotionEvent.ACTION_MOVE, x + moveX, y))
                frames(1)
            }
            if (holdMs > 40L) shadowOf(Looper.getMainLooper()).idleFor(holdMs, TimeUnit.MILLISECONDS)
            val action = if (cancel) MotionEvent.ACTION_CANCEL else MotionEvent.ACTION_UP
            frame.dispatchTouchEvent(event(start, start + holdMs, action, x + moveX, y))
            frames(1)
        }

        private fun cellX(tab: MainTab): Float {
            val metrics = FloatingBarSpec.metrics(3, frame.width / density, 0f)
            val left = (frame.width - metrics.capsuleDp * density) / 2f
            val item = metrics.itemDp * density
            val inner = FloatingBarSpec.INNER_DP * density
            val index = when (tab) {
                MainTab.Play -> 0
                MainTab.Resources -> 1
                MainTab.Settings -> 2
            }
            return left + inner + item * (index + 0.5f)
        }

        private fun cellY(): Float = frame.height - (FloatingBarSpec.CAPSULE_DP * density / 2f)

        private fun capsuleDp(): Float = FloatingBarSpec.metrics(3, 1080f / density, 0f).capsuleDp

        private fun event(down: Long, time: Long, action: Int, x: Float, y: Float): MotionEvent {
            return MotionEvent.obtain(down, time, action, x, y, 0)
        }
    }
}

private class CatalogRoute(start: ShellPlace) {
    var place by mutableStateOf(start)
}

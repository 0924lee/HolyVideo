package com.holyvideo.app.ui

import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.View.MeasureSpec
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import com.holyvideo.app.ui.compose.catalogPageSwipe
import org.junit.After
import org.junit.Assert.assertEquals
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
@Config(sdk = [33], qualifiers = "port-xxhdpi")
class CatalogPageSwipeHostTest {
    @After
    fun pauseFrames() {
        ShadowChoreographer.setPaused(true)
    }

    @Test
    fun shortFastFlickChangesPageAndASlowShortDragReturns() {
        val harness = pager(pageCount = 3)
        flick(harness.host, 760f, 580f, 420f, 48L)
        harness.finish { it == 1 }
        assertEquals(1, harness.page)
        assertTrue("offset ${harness.offset}", abs(harness.offset) < 0.04f)

        drag(harness.host, 700f, 420f, 520f, 900L)
        harness.finish { abs(harness.offset) < 0.04f }
        assertEquals(1, harness.page)

        drag(harness.host, 760f, 420f, 160f, 900L)
        harness.finish { it == 2 }
        assertEquals(2, harness.page)
        assertTrue(abs(harness.offset) < 0.04f)
    }

    @Test
    fun verticalAndDiagonalMotionDoNotChangePage() {
        val harness = pager(pageCount = 2, vertical = true)
        drag(harness.host, 200f, 900f, 200f, 280L, endY = 300f)
        harness.finish { harness.scroll > 0 }
        assertTrue("scroll ${harness.scroll}", harness.scroll > 0)
        assertEquals(0, harness.page)

        drag(harness.host, 700f, 900f, 640f, 280L, endY = 400f)
        harness.finish { abs(harness.offset) < 0.04f }
        assertEquals(0, harness.page)
        assertTrue(abs(harness.offset) < 0.04f)
    }

    @Test
    fun edgesClicksAndClaimedDragsStayOnTheirPage() {
        val first = pager(pageCount = 2)
        flick(first.host, 200f, 520f, 420f, 48L)
        first.finish { abs(first.offset) < 0.04f }
        assertEquals(0, first.page)

        val last = pager(pageCount = 2, initialPage = 1)
        flick(last.host, 760f, 580f, 420f, 48L)
        last.finish { abs(last.offset) < 0.04f }
        assertEquals(1, last.page)

        val clicks = pager(pageCount = 2, clickable = true)
        tap(clicks.host, 180f, 240f)
        clicks.finish { clicks.clicks == 1 }
        assertEquals(1, clicks.clicks)
        assertEquals(0, clicks.page)

        val claimed = pager(pageCount = 2, claimHorizontal = true)
        drag(claimed.host, 760f, 420f, 80f, 180L)
        claimed.finish { abs(claimed.offset) < 0.04f }
        assertEquals(0, claimed.page)
        assertEquals(0f, claimed.offset, 0.04f)
    }

    private class Harness(
        val host: ComposeView,
        private val pageState: () -> Int,
        private val offsetState: () -> Float,
        private val scrollState: () -> Int,
        private val clickState: () -> Int,
    ) {
        val page: Int get() = pageState()
        val offset: Float get() = offsetState()
        val scroll: Int get() = scrollState()
        val clicks: Int get() = clickState()

        fun layout() {
            ShadowChoreographer.setPaused(false)
            val width = MeasureSpec.makeMeasureSpec(1080, MeasureSpec.EXACTLY)
            val height = MeasureSpec.makeMeasureSpec(1920, MeasureSpec.EXACTLY)
            repeat(4) {
                host.measure(width, height)
                host.layout(0, 0, 1080, 1920)
                shadowOf(Looper.getMainLooper()).idleFor(16, TimeUnit.MILLISECONDS)
            }
        }

        fun finish(done: (Int) -> Boolean) {
            ShadowChoreographer.setPaused(false)
            val width = MeasureSpec.makeMeasureSpec(1080, MeasureSpec.EXACTLY)
            val height = MeasureSpec.makeMeasureSpec(1920, MeasureSpec.EXACTLY)
            repeat(90) {
                host.measure(width, height)
                host.layout(0, 0, 1080, 1920)
                shadowOf(Looper.getMainLooper()).idleFor(16, TimeUnit.MILLISECONDS)
                if (it >= 40 && done(page)) return
            }
        }
    }

    private fun pager(
        pageCount: Int,
        initialPage: Int = 0,
        vertical: Boolean = false,
        clickable: Boolean = false,
        claimHorizontal: Boolean = false,
    ): Harness {
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java).setup()
        val host = ComposeView(controller.get())
        var page by mutableIntStateOf(initialPage)
        var offset by mutableFloatStateOf(0f)
        var scroll by mutableIntStateOf(0)
        var clicks by mutableIntStateOf(0)
        controller.get().setContentView(host)
        host.setContent {
            val pager = rememberPagerState(initialPage = initialPage) { pageCount }
            page = pager.settledPage
            offset = pager.currentPageOffsetFraction
            val scrolling = rememberScrollState()
            scroll = scrolling.value
            HorizontalPager(
                state = pager,
                modifier = Modifier.fillMaxSize().catalogPageSwipe(pager, enabled = true),
                userScrollEnabled = false,
            ) {
                var content = Modifier.fillMaxSize()
                if (vertical) content = content.verticalScroll(scrolling)
                if (clickable) content = content.clickable { clicks += 1 }
                if (claimHorizontal) {
                    content = content.pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) break
                                change.consume()
                            }
                        }
                    }
                }
                if (vertical) {
                    Column(content) { Box(Modifier.height(3600.dp)) }
                } else {
                    Box(content)
                }
            }
        }
        val harness = Harness(host, { page }, { offset }, { scroll }, { clicks })
        harness.layout()
        return harness
    }

    private fun flick(host: View, x0: Float, x1: Float, y: Float, durationMs: Long) {
        drag(host, x0, y, x1, durationMs)
    }

    private fun drag(
        host: View,
        x0: Float,
        y0: Float,
        x1: Float,
        durationMs: Long,
        endY: Float = y0,
    ) {
        val down = SystemClock.uptimeMillis()
        host.dispatchTouchEvent(event(down, down, MotionEvent.ACTION_DOWN, x0, y0))
        val steps = 6
        for (step in 1..steps) {
            val t = step / steps.toFloat()
            val time = down + durationMs * step / steps
            host.dispatchTouchEvent(
                event(
                    down,
                    time,
                    MotionEvent.ACTION_MOVE,
                    x0 + (x1 - x0) * t,
                    y0 + (endY - y0) * t,
                ),
            )
        }
        host.dispatchTouchEvent(event(down, down + durationMs, MotionEvent.ACTION_UP, x1, endY))
    }

    private fun tap(host: View, x: Float, y: Float) {
        val down = SystemClock.uptimeMillis()
        host.dispatchTouchEvent(event(down, down, MotionEvent.ACTION_DOWN, x, y))
        host.dispatchTouchEvent(event(down, down + 40L, MotionEvent.ACTION_UP, x, y))
    }

    private fun event(downTime: Long, eventTime: Long, action: Int, x: Float, y: Float): MotionEvent =
        MotionEvent.obtain(downTime, eventTime, action, x, y, 0)
}

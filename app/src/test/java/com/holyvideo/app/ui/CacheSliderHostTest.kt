package com.holyvideo.app.ui

import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.View.MeasureSpec
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import com.holyvideo.app.catalog.PlayerSettings
import com.holyvideo.app.shell.Appearance
import com.holyvideo.app.ui.compose.CacheLimit
import com.holyvideo.app.ui.compose.CacheSliderMetrics
import com.holyvideo.app.ui.compose.HolyTheme
import com.holyvideo.app.ui.compose.catalogPageSwipe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import top.yukonga.miuix.kmp.basic.SliderDefaults

/**
 * Dispatches real touch events through a settings slider that sits in the same
 * vertical scroll and catalog pager as the settings page. Not a phone.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class, qualifiers = "port-xxhdpi")
class CacheSliderHostTest {
    @Test
    fun visualTrackIsNineTenthsAndTouchHeightStays() {
        assertEquals(SliderDefaults.MinHeight, CacheSliderMetrics.touchHeight)
        assertEquals(SliderDefaults.MinHeight * CacheSliderMetrics.VISUAL_SCALE, CacheSliderMetrics.visualHeight)
        assertEquals(28f, CacheSliderMetrics.touchHeight.value)
        assertEquals(25.2f, CacheSliderMetrics.visualHeight.value, 0.01f)
        assertEquals(128, CacheSliderMetrics.fractionToMb(0f))
        assertEquals(10 * 1024, CacheSliderMetrics.fractionToMb(1f))
        assertEquals(PlayerSettings.DEFAULT_CACHE_MB, PlayerSettings.cacheMbForStep(1))
    }

    @Test
    fun dragAndTapChangeTheValueAndPagerDoesNotTakeTheDrag() {
        val activity = activity()
        val view = ComposeView(activity)
        activity.setContentView(view)
        val mb = intArrayOf(PlayerSettings.DEFAULT_CACHE_MB)
        val page = intArrayOf(1)
        val offset = floatArrayOf(0f)
        val scroll = intArrayOf(0)
        val slider = floatArrayOf(0f, 0f, 0f, 0f)
        val blank = floatArrayOf(0f, 0f, 0f, 0f)
        view.setContent {
            HolyTheme(Appearance()) {
                val pager = rememberPagerState(initialPage = 1, pageCount = { 2 })
                val scroller = rememberScrollState()
                page[0] = pager.currentPage
                offset[0] = pager.currentPageOffsetFraction
                scroll[0] = scroller.value
                HorizontalPager(
                    state = pager,
                    modifier = Modifier.fillMaxSize().catalogPageSwipe(pager, enabled = true),
                    userScrollEnabled = false,
                ) { index ->
                    if (index == 0) {
                        Box(Modifier.fillMaxSize())
                    } else {
                        Column(Modifier.fillMaxSize().verticalScroll(scroller)) {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .height(72.dp)
                                    .onGloballyPositioned { coords ->
                                        val at = coords.positionInRoot()
                                        blank[0] = at.x
                                        blank[1] = at.y
                                        blank[2] = coords.size.width.toFloat()
                                        blank[3] = coords.size.height.toFloat()
                                    },
                            )
                            CacheLimit(
                                mb = mb[0],
                                onChange = { mb[0] = it },
                                onFinished = {},
                                modifier = Modifier.onGloballyPositioned { coords ->
                                    val at = coords.positionInRoot()
                                    slider[0] = at.x
                                    slider[1] = at.y
                                    slider[2] = coords.size.width.toFloat()
                                    slider[3] = coords.size.height.toFloat()
                                },
                            )
                        }
                    }
                }
            }
        }
        settle(view)
        val touchPx = activity.resources.displayMetrics.density * CacheSliderMetrics.touchHeight.value
        assertTrue("slider height ${slider[3]} touch $touchPx", slider[3] + 1f >= touchPx)
        val start = mb[0]
        val density = activity.resources.displayMetrics.density
        val gap = density * CacheSliderMetrics.trackTopGap.value
        val y = slider[1] + gap + (slider[3] - gap) / 2f
        val thumb = density * CacheSliderMetrics.visualHeight.value / 2f
        val tapX = slider[0] + thumb + (slider[2] - 2f * thumb) * 0.45f
        tap(view, tapX, y)
        settle(view)
        assertTrue("tap stayed at ${mb[0]} from $start x=$tapX", mb[0] > start && mb[0] < PlayerSettings.CACHE_MAX_MB)
        assertEquals(0, mb[0] % PlayerSettings.CACHE_STEP_MB)
        assertEquals(1, page[0])

        val tapped = mb[0]
        drag(view, tapX, y, slider[0] + slider[2] * 0.7f, y)
        settle(view)
        assertTrue("drag left the value at ${mb[0]} after tap $tapped", mb[0] > tapped)
        assertTrue("value ${mb[0]} above the grid", mb[0] <= PlayerSettings.CACHE_MAX_MB)
        assertEquals(0, mb[0] % PlayerSettings.CACHE_STEP_MB)
        assertEquals("pager stole the slider drag, page=${page[0]} offset=${offset[0]}", 1, page[0])
        assertTrue("pager offset ${offset[0]}", kotlin.math.abs(offset[0]) < 0.05f)
        assertEquals(0, scroll[0])

        drag(view, blank[0] + 40f, blank[1] + blank[3] / 2f, blank[0] + blank[2] * 0.85f, blank[1] + blank[3] / 2f)
        settle(view)
        assertTrue("blank horizontal drag should leave the settings page, page=${page[0]} offset=${offset[0]}", page[0] == 0)

        val kept = mb[0]
        view.setContent { }
        settle(view)
        var stored = kept
        view.setContent {
            HolyTheme(Appearance()) {
                CacheLimit(mb = stored, onChange = { stored = it }, onFinished = {})
            }
        }
        settle(view)
        assertEquals(kept, stored)
    }

    private fun settle(view: View) {
        val width = MeasureSpec.makeMeasureSpec(1080, MeasureSpec.EXACTLY)
        val height = MeasureSpec.makeMeasureSpec(1920, MeasureSpec.EXACTLY)
        repeat(4) {
            shadowOf(Looper.getMainLooper()).idle()
            view.measure(width, height)
            view.layout(0, 0, 1080, 1920)
        }
    }

    private fun drag(view: View, x0: Float, y0: Float, x1: Float, y1: Float) {
        val down = SystemClock.uptimeMillis()
        view.dispatchTouchEvent(event(down, down, MotionEvent.ACTION_DOWN, x0, y0))
        val steps = 8
        for (step in 1..steps) {
            val t = step / steps.toFloat()
            val whenMs = down + step * 16L
            view.dispatchTouchEvent(event(down, whenMs, MotionEvent.ACTION_MOVE, x0 + (x1 - x0) * t, y0 + (y1 - y0) * t))
        }
        view.dispatchTouchEvent(event(down, down + 160L, MotionEvent.ACTION_UP, x1, y1))
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun tap(view: View, x: Float, y: Float) {
        val down = SystemClock.uptimeMillis()
        view.dispatchTouchEvent(event(down, down, MotionEvent.ACTION_DOWN, x, y))
        view.dispatchTouchEvent(event(down, down + 40L, MotionEvent.ACTION_UP, x, y))
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun event(down: Long, now: Long, action: Int, x: Float, y: Float): MotionEvent {
        return MotionEvent.obtain(down, now, action, x, y, 0)
    }

    private fun activity(): AppCompatActivity {
        return Robolectric.buildActivity(HostActivity::class.java).setup().get()
    }
}

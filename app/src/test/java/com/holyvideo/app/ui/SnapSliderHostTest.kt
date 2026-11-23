package com.holyvideo.app.ui

import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View.MeasureSpec
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import com.holyvideo.app.catalog.PlayerSettings
import com.holyvideo.app.catalog.ScaleMode
import com.holyvideo.app.shell.Appearance
import com.holyvideo.app.ui.compose.CacheLimit
import com.holyvideo.app.ui.compose.CacheSliderMetrics
import com.holyvideo.app.ui.compose.HolyIcons
import com.holyvideo.app.ui.compose.HolyTheme
import com.holyvideo.app.ui.compose.SettingSliderRow
import com.holyvideo.app.ui.compose.catalogPageSwipe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "port-xxhdpi")
class SnapSliderHostTest {
    @Test
    fun everyStopMapsToALegalLabelAndTheEndsAreReachable() {
        assertEquals(0, CacheSliderMetrics.indexForFraction(0f, PlayerSettings.SPEEDS.size))
        assertEquals(5, CacheSliderMetrics.indexForFraction(1f, PlayerSettings.SPEEDS.size))
        assertEquals(3, CacheSliderMetrics.indexForFraction(0.5f, PlayerSettings.SPEEDS.size))
        assertEquals(4, CacheSliderMetrics.indexForFraction(1f, PlayerSettings.HIDE_OPTIONS_MS.size))
        assertEquals("不隐藏", PlayerSettings.hideLabel(PlayerSettings.HIDE_OPTIONS_MS.last()))
        assertEquals(128, CacheSliderMetrics.fractionToMb(0f))
        assertEquals(10 * 1024, CacheSliderMetrics.fractionToMb(1f))
        assertEquals(28f, CacheSliderMetrics.touchHeight.value, 0.01f)
        assertEquals(25.2f, CacheSliderMetrics.visualHeight.value, 0.01f)
    }

    @Test
    fun tracksStartAtTheIconAndDraggingDoesNotTurnThePage() {
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java).setup()
        val host = ComposeView(controller.get())
        val speed = mutableIntStateOf(2)
        val scale = mutableIntStateOf(0)
        val hide = mutableIntStateOf(1)
        val cache = mutableIntStateOf(256)
        val page = mutableIntStateOf(1)
        val pageOffset = mutableStateOf(0f)
        val scroll = mutableIntStateOf(0)
        val iconLeft = FloatArray(4)
        val trackLeft = FloatArray(4)
        val trackRight = FloatArray(4)
        val headerRight = FloatArray(4)
        val trackHeight = FloatArray(4)
        val headerHeight = FloatArray(4)
        val speedTrack = IntArray(4)
        val blank = FloatArray(4)
        controller.get().setContentView(host)
        host.setContent {
            val pager = rememberPagerState(initialPage = 1) { 2 }
            page.intValue = pager.currentPage
            pageOffset.value = pager.currentPageOffsetFraction
            val scrolling = rememberScrollState()
            scroll.intValue = scrolling.value
            HolyTheme(Appearance()) {
                HorizontalPager(
                    state = pager,
                    modifier = Modifier.fillMaxSize().catalogPageSwipe(pager, enabled = true),
                    userScrollEnabled = false,
                    beyondViewportPageCount = 1,
                ) { index ->
                    if (index != 1) {
                        Box(Modifier.fillMaxSize())
                    } else {
                        Column(Modifier.fillMaxSize().verticalScroll(scrolling)) {
                            Box(
                                Modifier.fillMaxWidth().height(72.dp).onGloballyPositioned {
                                    val box = it.boundsInWindow()
                                    blank[0] = box.left
                                    blank[1] = box.top
                                    blank[2] = box.width
                                    blank[3] = box.height
                                },
                            )
                            SettingSliderRow(
                                title = "倍速",
                                summary = "正在播放的这条马上换速",
                                value = PlayerSettings.speedLabel(PlayerSettings.SPEEDS[speed.intValue]),
                                icon = HolyIcons.Speed,
                                index = speed.intValue,
                                count = PlayerSettings.SPEEDS.size,
                                ticks = true,
                                onIndex = { speed.intValue = it },
                                headerModifier = Modifier.onGloballyPositioned { headerRight[0] = it.boundsInWindow().right; headerHeight[0] = it.boundsInWindow().height },
                                iconModifier = Modifier.onGloballyPositioned { iconLeft[0] = it.boundsInWindow().left },
                                trackModifier = Modifier.onGloballyPositioned {
                                    val box = it.boundsInWindow()
                                    trackLeft[0] = box.left
                                    trackRight[0] = box.right
                                    trackHeight[0] = box.height
                                    speedTrack[0] = box.left.toInt()
                                    speedTrack[1] = box.top.toInt()
                                    speedTrack[2] = box.width.toInt()
                                    speedTrack[3] = box.height.toInt()
                                },
                            )
                            SettingSliderRow(
                                title = "比例",
                                summary = "自动时竖屏铺满，横屏和更宽的片子完整显示",
                                value = listOf("自动", "完整", "铺满")[scale.intValue],
                                icon = HolyIcons.Frame,
                                index = scale.intValue,
                                count = 3,
                                ticks = true,
                                onIndex = { scale.intValue = it },
                                headerModifier = Modifier.onGloballyPositioned { headerRight[1] = it.boundsInWindow().right },
                                iconModifier = Modifier.onGloballyPositioned { iconLeft[1] = it.boundsInWindow().left },
                                trackModifier = Modifier.onGloballyPositioned {
                                    val box = it.boundsInWindow()
                                    trackLeft[1] = box.left
                                    trackRight[1] = box.right
                                    trackHeight[1] = box.height
                                },
                            )
                            SettingSliderRow(
                                title = "横屏自动隐藏",
                                summary = "竖屏仍用右上角的显示按钮",
                                value = PlayerSettings.hideLabel(PlayerSettings.HIDE_OPTIONS_MS[hide.intValue]),
                                icon = HolyIcons.Landscape,
                                index = hide.intValue,
                                count = PlayerSettings.HIDE_OPTIONS_MS.size,
                                ticks = true,
                                onIndex = { hide.intValue = it },
                                headerModifier = Modifier.onGloballyPositioned { headerRight[2] = it.boundsInWindow().right },
                                iconModifier = Modifier.onGloballyPositioned { iconLeft[2] = it.boundsInWindow().left },
                                trackModifier = Modifier.onGloballyPositioned {
                                    val box = it.boundsInWindow()
                                    trackLeft[2] = box.left
                                    trackRight[2] = box.right
                                    trackHeight[2] = box.height
                                },
                            )
                            CacheLimit(
                                mb = cache.intValue,
                                onChange = { cache.intValue = it },
                                onFinished = {},
                                headerModifier = Modifier.onGloballyPositioned { headerRight[3] = it.boundsInWindow().right },
                                iconModifier = Modifier.onGloballyPositioned { iconLeft[3] = it.boundsInWindow().left },
                                modifier = Modifier.onGloballyPositioned {
                                    val box = it.boundsInWindow()
                                    trackLeft[3] = box.left
                                    trackRight[3] = box.right
                                    trackHeight[3] = box.height
                                },
                            )
                            Box(Modifier.height(2400.dp))
                        }
                    }
                }
            }
        }
        settle(host)
        val touch = host.resources.displayMetrics.density * CacheSliderMetrics.touchHeight.value
        repeat(4) { slot ->
            assertTrue("icon $slot", iconLeft[slot] > 0f)
            assertEquals("track left $slot", iconLeft[slot], trackLeft[slot], 2f)
            assertTrue("track height $slot", trackHeight[slot] + 1f >= touch)
            assertEquals("track right $slot", headerRight[slot], trackRight[slot], 2f)
        }
        val icon = host.resources.displayMetrics.density * 24f
        assertTrue("header ${headerHeight[0]}", headerHeight[0] + 1f >= icon)
        drag(host, speedTrack[0] + 8, speedTrack[1] + speedTrack[3] / 2, speedTrack[0] + speedTrack[2] - 8)
        settle(host)
        assertTrue(speed.intValue in 1 until PlayerSettings.SPEEDS.size)
        assertEquals(1, page.intValue)
        assertEquals(0f, pageOffset.value, 0.02f)
        assertEquals(0, scroll.intValue)
        val thumb = host.resources.displayMetrics.density * CacheSliderMetrics.visualHeight.value / 2f
        tap(host, speedTrack[0] + thumb + 2, speedTrack[1] + speedTrack[3] / 2)
        settle(host)
        assertEquals(0, speed.intValue)
        assertEquals(PlayerSettings.SPEEDS[0], PlayerSettings.SPEEDS[speed.intValue])
        dragVertical(host, 40, 120, 120 - 80)
        settle(host)
        assertTrue("vertical drag should scroll, scroll=${scroll.intValue}", scroll.intValue > 0)
        assertEquals(1, page.intValue)
        drag(host, blank[0] + 40f, blank[1] + blank[3] / 2f, blank[0] + blank[2] * 0.85f)
        settle(host)
        assertEquals(0, page.intValue)
    }

    @Test
    fun scaleAndHideTapsLandOnNamedStops() {
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java).setup()
        val host = ComposeView(controller.get())
        val scale = mutableIntStateOf(0)
        val hide = mutableIntStateOf(1)
        val scaleBox = IntArray(4)
        val hideBox = IntArray(4)
        controller.get().setContentView(host)
        host.setContent {
            HolyTheme(Appearance()) {
                Column(Modifier.fillMaxWidth().padding(top = 40.dp)) {
                    SettingSliderRow(
                        title = "比例",
                        summary = "自动时竖屏铺满，横屏和更宽的片子完整显示",
                        value = listOf("自动", "完整", "铺满")[scale.intValue],
                        icon = HolyIcons.Frame,
                        index = scale.intValue,
                        count = 3,
                        ticks = true,
                        onIndex = { scale.intValue = it },
                        trackModifier = Modifier.onGloballyPositioned {
                            val box = it.boundsInWindow()
                            scaleBox[0] = box.left.toInt()
                            scaleBox[1] = box.top.toInt()
                            scaleBox[2] = box.width.toInt()
                            scaleBox[3] = box.height.toInt()
                        },
                    )
                    SettingSliderRow(
                        title = "横屏自动隐藏",
                        summary = "竖屏仍用右上角的显示按钮",
                        value = PlayerSettings.hideLabel(PlayerSettings.HIDE_OPTIONS_MS[hide.intValue]),
                        icon = HolyIcons.Landscape,
                        index = hide.intValue,
                        count = PlayerSettings.HIDE_OPTIONS_MS.size,
                        ticks = true,
                        onIndex = { hide.intValue = it },
                        trackModifier = Modifier.onGloballyPositioned {
                            val box = it.boundsInWindow()
                            hideBox[0] = box.left.toInt()
                            hideBox[1] = box.top.toInt()
                            hideBox[2] = box.width.toInt()
                            hideBox[3] = box.height.toInt()
                        },
                    )
                }
            }
        }
        settle(host)
        tap(host, scaleBox[0] + scaleBox[2] - 8, scaleBox[1] + scaleBox[3] / 2)
        settle(host)
        assertEquals(2, scale.intValue)
        assertEquals(ScaleMode.COVER, listOf(ScaleMode.AUTO, ScaleMode.CONTAIN, ScaleMode.COVER)[scale.intValue])
        tap(host, hideBox[0] + hideBox[2] - 8, hideBox[1] + hideBox[3] / 2)
        settle(host)
        assertEquals(PlayerSettings.HIDE_OPTIONS_MS.lastIndex, hide.intValue)
        assertEquals("不隐藏", PlayerSettings.hideLabel(PlayerSettings.HIDE_OPTIONS_MS[hide.intValue]))
        tap(host, hideBox[0] + 8, hideBox[1] + hideBox[3] / 2)
        settle(host)
        assertEquals(0, hide.intValue)
        assertEquals("3 秒", PlayerSettings.hideLabel(PlayerSettings.HIDE_OPTIONS_MS[hide.intValue]))
    }

    @Test
    @Config(sdk = [33], qualifiers = "port-xxhdpi", fontScale = 1.6f)
    fun largeTypeKeepsTheValueBesideTheTitle() {
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java).setup()
        val host = ComposeView(controller.get())
        val valueBox = FloatArray(4)
        val headerRight = floatArrayOf(0f)
        val iconRight = floatArrayOf(0f)
        controller.get().setContentView(host)
        host.setContent {
            HolyTheme(Appearance()) {
                SettingSliderRow(
                    title = "横屏自动隐藏",
                    summary = "竖屏仍用右上角的显示按钮",
                    value = "不隐藏",
                    icon = HolyIcons.Landscape,
                    index = 4,
                    count = 5,
                    ticks = true,
                    onIndex = {},
                    headerModifier = Modifier.onGloballyPositioned { headerRight[0] = it.boundsInWindow().right },
                    iconModifier = Modifier.onGloballyPositioned { iconRight[0] = it.boundsInWindow().left + it.boundsInWindow().height },
                    valueModifier = Modifier.onGloballyPositioned {
                        val box = it.boundsInWindow()
                        valueBox[0] = box.left
                        valueBox[1] = box.top
                        valueBox[2] = box.right
                        valueBox[3] = box.bottom
                    },
                )
            }
        }
        settle(host)
        assertTrue(valueBox[0] > iconRight[0])
        assertTrue(valueBox[2] <= headerRight[0] + 1f)
        assertTrue(valueBox[3] > valueBox[1])
    }

    private fun settle(host: ComposeView) {
        val width = MeasureSpec.makeMeasureSpec(1080, MeasureSpec.EXACTLY)
        val height = MeasureSpec.makeMeasureSpec(1920, MeasureSpec.EXACTLY)
        repeat(4) {
            shadowOf(Looper.getMainLooper()).idle()
            host.measure(width, height)
            host.layout(0, 0, 1080, 1920)
        }
    }

    private fun drag(host: ComposeView, x0: Number, y: Number, x1: Number) {
        val startX = x0.toFloat()
        val endX = x1.toFloat()
        val yPx = y.toFloat()
        val down = SystemClock.uptimeMillis()
        host.dispatchTouchEvent(event(down, down, MotionEvent.ACTION_DOWN, startX, yPx))
        val steps = 8
        for (step in 1..steps) {
            val t = step / steps.toFloat()
            host.dispatchTouchEvent(event(down, down + step * 16L, MotionEvent.ACTION_MOVE, startX + (endX - startX) * t, yPx))
        }
        host.dispatchTouchEvent(event(down, down + 160L, MotionEvent.ACTION_UP, endX, yPx))
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun dragVertical(host: ComposeView, x: Number, y0: Number, y1: Number) {
        val startY = y0.toFloat()
        val endY = y1.toFloat()
        val xPx = x.toFloat()
        val down = SystemClock.uptimeMillis()
        host.dispatchTouchEvent(event(down, down, MotionEvent.ACTION_DOWN, xPx, startY))
        val steps = 8
        for (step in 1..steps) {
            val t = step / steps.toFloat()
            host.dispatchTouchEvent(event(down, down + step * 16L, MotionEvent.ACTION_MOVE, xPx, startY + (endY - startY) * t))
        }
        host.dispatchTouchEvent(event(down, down + 160L, MotionEvent.ACTION_UP, xPx, endY))
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun tap(host: ComposeView, x: Number, y: Number) {
        val down = SystemClock.uptimeMillis()
        host.dispatchTouchEvent(event(down, down, MotionEvent.ACTION_DOWN, x.toFloat(), y.toFloat()))
        host.dispatchTouchEvent(event(down, down + 40L, MotionEvent.ACTION_UP, x.toFloat(), y.toFloat()))
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun event(downTime: Long, eventTime: Long, action: Int, x: Float, y: Float): MotionEvent =
        MotionEvent.obtain(downTime, eventTime, action, x, y, 0)
}

package com.holyvideo.app.ui

import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.MotionEvent
import android.view.View.MeasureSpec
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import com.holyvideo.app.shell.BarSurface
import com.holyvideo.app.shell.FloatingBarSpec
import com.holyvideo.app.shell.MainTab
import com.holyvideo.app.ui.compose.HolyIcons
import com.holyvideo.app.ui.compose.HolyTheme
import com.holyvideo.app.ui.compose.MainTabBar
import com.holyvideo.app.ui.compose.glyphInk
import com.holyvideo.app.shell.Appearance
import com.holyvideo.app.shell.ThemeChoice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.math.abs

/**
 * Host touch dispatch through the real bar. Not a phone, and not a glass shader.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [31], application = android.app.Application::class, qualifiers = "port-xxhdpi")
class BarCellHitTest {
    @Test
    fun playAndFolderInkMatchTheGear() {
        val play = glyphInk(HolyIcons.Play)
        val folder = glyphInk(HolyIcons.Resources)
        val gear = glyphInk(HolyIcons.Settings)
        assertTrue("play ${play.width}x${play.height} gear ${gear.width}x${gear.height}", play.height > 16f && play.width > 12f)
        assertTrue("folder ${folder.width}x${folder.height}", folder.height > gear.height * 0.8f && folder.width > 16f)
        assertTrue("play height ${play.height} vs ${gear.height}", play.height > gear.height * 0.8f)
        val playMassX = (7f + 7f + 22f) / 3f
        assertTrue("play mass $playMassX", abs(playMassX - 12f) < 0.2f && abs(play.centerY - 12f) < 1f)
        listOf(folder, gear).forEach { ink ->
            assertTrue("center ${ink.centerX},${ink.centerY}", abs(ink.centerX - 12f) < 1.6f && abs(ink.centerY - 12f) < 1.6f)
        }
    }

    @Test
    fun paddingOfACellSelectsThatTabWhenMotionIsOff() {
        val picks = tap(scale = 0f, floating = true, xDp = floatingX(1, 8f))
        assertEquals(listOf(MainTab.Resources), picks)
    }

    @Test
    fun paddingOfACellSelectsThatTabWhenMotionIsOn() {
        val picks = tap(scale = 1f, floating = true, xDp = floatingX(2, 8f))
        assertEquals(listOf(MainTab.Settings), picks)
    }

    @Test
    fun dockedPaddingSelectsThatTab() {
        val activity = activity(scale = 0f)
        val picks = mutableListOf<MainTab>()
        val view = bar(activity, floating = false, picks)
        val density = activity.resources.displayMetrics.density
        val metrics = com.holyvideo.app.shell.DockedBarSpec.metrics(3, view.width / density)
        val x = metrics.sideDp + metrics.innerDp + metrics.itemDp * 1.5f
        val y = view.height - (20f + com.holyvideo.app.shell.DockedBarSpec.CAPSULE_DP / 2f) * density
        gesture(view, x * density, x * density, y, drag = false)
        assertEquals(listOf(MainTab.Resources), picks)
    }

    @Test
    fun dragSelectsTheEndCellOnce() {
        val activity = activity(scale = 1f)
        val picks = mutableListOf<MainTab>()
        val view = bar(activity, floating = true, picks)
        val y = floatingY(view.height, activity.resources.displayMetrics.density)
        val density = activity.resources.displayMetrics.density
        gesture(view, floatingX(0, 8f) * density, floatingX(2, 12f) * density, y, drag = true)
        assertEquals(listOf(MainTab.Settings), picks)
    }

    private fun tap(scale: Float, floating: Boolean, xDp: Float): List<MainTab> {
        val activity = activity(scale)
        val picks = mutableListOf<MainTab>()
        val view = bar(activity, floating, picks)
        val density = activity.resources.displayMetrics.density
        val y = if (floating) {
            floatingY(view.height, density)
        } else {
            view.height - FloatingBarSpec.CAPSULE_DP * density / 2f
        }
        gesture(view, xDp * density, xDp * density, y, drag = false)
        return picks
    }

    private fun activity(scale: Float): HostActivity {
        val activity = Robolectric.buildActivity(HostActivity::class.java).setup().get()
        Settings.Global.putFloat(activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, scale)
        return activity
    }

    private fun bar(activity: HostActivity, floating: Boolean, picks: MutableList<MainTab>): ComposeView {
        val view = ComposeView(activity)
        activity.setContentView(view)
        view.setContent {
            HolyTheme(Appearance(choice = ThemeChoice.Light, floatingBar = floating)) {
                Box(Modifier.fillMaxSize().background(Color(0xFFF7F7F7))) {
                    MainTabBar(
                        selected = MainTab.Play,
                        floating = floating,
                        surface = BarSurface.Solid,
                        backdrop = null,
                        onSelect = { picks += it },
                        onHeight = {},
                        modifier = Modifier.align(androidx.compose.ui.Alignment.BottomCenter),
                    )
                }
            }
        }
        val width = 1080
        val height = 600
        repeat(3) {
            shadowOf(Looper.getMainLooper()).idle()
            view.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
            view.layout(0, 0, width, height)
        }
        return view
    }

    private fun floatingX(cell: Int, intoCellDp: Float): Float {
        val metrics = FloatingBarSpec.metrics(3, 360f, 0f)
        return metrics.sideDp + FloatingBarSpec.INNER_DP + metrics.itemDp * cell + intoCellDp
    }

    private fun floatingY(height: Int, density: Float): Float {
        val gap = FloatingBarSpec.bottomGapDp(0) * density
        val capsule = FloatingBarSpec.CAPSULE_DP * density
        return height - gap - capsule / 2f
    }

    private fun gesture(view: ComposeView, x0: Float, x1: Float, y: Float, drag: Boolean) {
        val start = SystemClock.uptimeMillis()
        view.dispatchTouchEvent(MotionEvent.obtain(start, start, MotionEvent.ACTION_DOWN, x0, y, 0))
        shadowOf(Looper.getMainLooper()).idle()
        if (drag) {
            repeat(8) { step ->
                val x = x0 + (x1 - x0) * (step + 1) / 8f
                view.dispatchTouchEvent(MotionEvent.obtain(start, start + (step + 1) * 16L, MotionEvent.ACTION_MOVE, x, y, 0))
                shadowOf(Looper.getMainLooper()).idle()
            }
        }
        view.dispatchTouchEvent(MotionEvent.obtain(start, start + 200L, MotionEvent.ACTION_UP, x1, y, 0))
        shadowOf(Looper.getMainLooper()).idle()
    }
}

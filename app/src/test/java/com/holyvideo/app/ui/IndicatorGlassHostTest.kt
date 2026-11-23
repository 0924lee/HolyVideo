package com.holyvideo.app.ui

import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View.MeasureSpec
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.Density
import com.holyvideo.app.shell.Appearance
import com.holyvideo.app.shell.FloatingBarSpec
import com.holyvideo.app.shell.MainTab
import com.holyvideo.app.shell.ThemeChoice
import com.holyvideo.app.ui.compose.HolyTheme
import com.holyvideo.app.ui.compose.liquid.HolyLiquidCapsule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import top.yukonga.miuix.kmp.blur.Backdrop
import kotlin.math.abs

/**
 * Real pointer events on the glass capsule, plus the index that capsule
 * reports for the pill. Robolectric's frame clock is not a phone compositor,
 * and this does not sample a glass shader. The continuous samples live in
 * [com.holyvideo.app.shell.IndicatorGlideTest].
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class, qualifiers = "port-xxhdpi")
class IndicatorGlassHostTest {
    @Test
    fun tapDragAndRapidTapsLandOnTheCell() {
        val harness = harness()
        val density = harness.view.resources.displayMetrics.density
        tap(harness, cell = 2, density = density)
        assertEquals(listOf(MainTab.Settings), harness.picks.toList())
        idle()
        assertNear(2f, harness.pill)

        tap(harness, cell = 1, density = density)
        idle()
        assertEquals(MainTab.Resources, harness.picks.last())
        assertNear(1f, harness.pill)

        val before = harness.picks.size
        gesture(harness, from = 1, to = 0, density = density, drag = true)
        assertEquals(listOf(MainTab.Play), harness.picks.drop(before))
        idle()
        assertNear(0f, harness.pill)

        val rapid = harness.picks.size
        tap(harness, cell = 2, density = density)
        tap(harness, cell = 1, density = density)
        tap(harness, cell = 2, density = density)
        assertEquals(
            listOf(MainTab.Settings, MainTab.Resources, MainTab.Settings),
            harness.picks.drop(rapid),
        )
        idle()
        assertNear(2f, harness.pill)
    }

    @Test
    fun recomposingWithANoisyFractionDoesNotMoveThePill() {
        val harness = harness()
        val density = harness.view.resources.displayMetrics.density
        tap(harness, cell = 2, density = density)
        idle()
        assertNear(2f, harness.pill)
        val settled = harness.pill
        listOf(2.14f, 1.82f, 2.06f, 1.93f, 2.01f).forEach { noise ->
            harness.noise = noise
            idle()
            assertEquals(settled, harness.pill, 0.02f)
        }
    }

    private fun harness(): Harness {
        val activity = Robolectric.buildActivity(HostActivity::class.java).setup().get()
        val harness = Harness()
        val view = ComposeView(activity)
        activity.setContentView(view)
        view.setContent {
            HolyTheme(Appearance(choice = ThemeChoice.Light, floatingBar = true)) {
                if (harness.noise > 100f) {
                    androidx.compose.foundation.text.BasicText(harness.noise.toString())
                }
                HolyLiquidCapsule(
                    selected = harness.selected,
                    backdrop = QuietBackdrop,
                    motion = true,
                    onSelect = { tab ->
                        harness.picks += tab
                        harness.selected = tab
                    },
                    onPill = { harness.pill = it },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        val density = activity.resources.displayMetrics.density
        val metrics = FloatingBarSpec.metrics(3, 360f, 0f)
        val width = (metrics.capsuleDp * density).toInt()
        val height = (FloatingBarSpec.CAPSULE_DP * density).toInt()
        repeat(4) {
            shadowOf(Looper.getMainLooper()).idle()
            view.measure(
                MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY),
            )
            view.layout(0, 0, width, height)
        }
        harness.view = view
        harness.width = width
        harness.height = height
        return harness
    }

    private fun tap(harness: Harness, cell: Int, density: Float) {
        gesture(harness, from = cell, to = cell, density = density, drag = false)
    }

    private fun gesture(harness: Harness, from: Int, to: Int, density: Float, drag: Boolean) {
        val metrics = FloatingBarSpec.metrics(3, 360f, 0f)
        val item = metrics.itemDp * density
        val inner = FloatingBarSpec.INNER_DP * density
        val x0 = inner + item * from + item * 0.2f
        val x1 = inner + item * to + item * 0.2f
        val y = harness.height / 2f
        val start = SystemClock.uptimeMillis()
        val view = harness.view
        view.dispatchTouchEvent(MotionEvent.obtain(start, start, MotionEvent.ACTION_DOWN, x0, y, 0))
        idle()
        if (drag) {
            repeat(8) { step ->
                val x = x0 + (x1 - x0) * (step + 1) / 8f
                view.dispatchTouchEvent(
                    MotionEvent.obtain(start, start + (step + 1) * 16L, MotionEvent.ACTION_MOVE, x, y, 0),
                )
                idle()
            }
        }
        view.dispatchTouchEvent(MotionEvent.obtain(start, start + 200L, MotionEvent.ACTION_UP, x1, y, 0))
        idle()
    }

    private fun idle() {
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun assertNear(cell: Float, pill: Float) {
        assertTrue("pill $pill wanted $cell", abs(pill - cell) < 0.05f)
    }

    private class Harness {
        val picks = mutableListOf<MainTab>()
        var selected by mutableStateOf(MainTab.Play)
        var noise by mutableFloatStateOf(0f)
        var pill: Float = -1f
        lateinit var view: ComposeView
        var width: Int = 0
        var height: Int = 0
    }
}

private object QuietBackdrop : Backdrop {
    override val isCoordinatesDependent: Boolean = false

    override fun DrawScope.drawBackdrop(
        density: Density,
        coordinates: LayoutCoordinates?,
        layerBlock: (GraphicsLayerScope.() -> Unit)?,
        downscaleFactor: Int,
    ) = Unit
}

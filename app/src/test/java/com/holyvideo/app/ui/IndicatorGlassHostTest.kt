package com.holyvideo.app.ui

import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View.MeasureSpec
import android.view.ViewConfiguration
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
import com.holyvideo.app.shell.BarHit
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

    @Test
    fun pressAtEitherEdgeFollowsTheDrawnPillInsteadOfJumpingRight() {
        val harness = harness()
        val density = harness.view.resources.displayMetrics.density
        listOf(0, 1, 2).forEach { cell ->
            if (harness.selected != tabAt(cell)) {
                tap(harness, cell = cell, density = density)
                idle()
            }
            assertNear(cell.toFloat(), harness.pill)
            listOf(0.02f, 0.5f, 0.98f).forEach { along ->
                listOf(-1f, 1f).forEach { direction ->
                    val start = harness.selected
                    val before = harness.picks.size
                    val samples = dragSamples(harness, cell, along, direction, density)
                    val landed = tabsIndex(harness.selected)
                    assertNear(landed.toFloat(), harness.pill)
                    if (harness.selected != start) {
                        assertEquals(harness.selected, harness.picks.last())
                        assertTrue(harness.picks.size > before)
                    } else {
                        assertTrue(harness.picks.size == before)
                    }
                    assertTrue(
                        "cell $cell along $along dir $direction jumped ${samples.toList()}",
                        samples.zipWithNext().all { (a, b) -> abs(b - a) < 0.28f },
                    )
                    val firstMove = samples.getOrNull(1) ?: samples.first()
                    val step = firstMove - samples.first()
                    if (direction < 0f) {
                        assertTrue("left drag stepped right: $samples", step < 0.12f)
                    } else {
                        assertTrue("right drag stepped left: $samples", step > -0.12f)
                    }
                    idle()
                    assertNear(tabsIndex(harness.selected).toFloat(), harness.pill)
                }
            }
        }
    }

    @Test
    fun reversingAndCancellingDoNotJumpOrSelectTwice() {
        val harness = harness()
        val density = harness.view.resources.displayMetrics.density
        tap(harness, cell = 1, density = density)
        idle()
        val samples = mutableListOf<Float>()
        val x0 = xInCell(1, 0.5f, density)
        val y = harness.height / 2f
        val start = SystemClock.uptimeMillis()
        val view = harness.view
        fun move(dx: Float, at: Long) {
            view.dispatchTouchEvent(MotionEvent.obtain(start, at, MotionEvent.ACTION_MOVE, x0 + dx, y, 0))
            idle()
            samples += harness.pill
        }
        view.dispatchTouchEvent(MotionEvent.obtain(start, start, MotionEvent.ACTION_DOWN, x0, y, 0))
        idle()
        samples += harness.pill
        move(36f, start + 16)
        move(-48f, start + 32)
        move(24f, start + 48)
        val item = xInCell(1, 1f, density) - xInCell(1, 0f, density)
        move(item * 0.9f, start + 64)
        val before = harness.picks.size
        val left = harness.selected
        view.dispatchTouchEvent(MotionEvent.obtain(start, start + 96, MotionEvent.ACTION_CANCEL, x0 + item, y, 0))
        idle()
        assertEquals(MainTab.Resources, harness.selected)
        assertEquals(MainTab.Resources, harness.picks.last())
        if (left != MainTab.Resources) {
            assertEquals("picks ${harness.picks} samples $samples", before + 1, harness.picks.size)
        } else {
            assertEquals("picks ${harness.picks} samples $samples", before, harness.picks.size)
        }
        assertTrue("samples $samples", samples.take(4).zipWithNext().all { (a, b) -> abs(b - a) < 0.45f })
        idle()
        assertNear(1f, harness.pill)
    }

    @Test
    fun releaseLandsOnTheFollowedPillForEveryGrabPoint() {
        val harness = harness()
        val density = harness.view.resources.displayMetrics.density
        val cases = listOf(
            Grab(0, 0.02f, 0.35f),
            Grab(0, 0.50f, 0.35f),
            Grab(0, 0.98f, 0.35f),
            Grab(0, 0.98f, 0.65f),
            Grab(0, 0.02f, 0.65f),
            Grab(0, 0.50f, 0.49f),
            Grab(0, 0.50f, 0.50f),
            Grab(0, 0.50f, 1.20f),
            Grab(0, 0.50f, 1.60f),
            Grab(1, 0.02f, -0.65f),
            Grab(1, 0.98f, -0.65f),
            Grab(1, 0.50f, -0.50f),
            Grab(1, 0.50f, -0.51f),
            Grab(1, 0.98f, 0.35f),
            Grab(2, 0.98f, -1.60f),
            Grab(2, 0.02f, -0.35f),
        )
        cases.forEach { grab -> releaseMatchesPill(harness, grab, density, fast = false) }
        releaseMatchesPill(harness, Grab(1, 0.50f, 0.40f), density, fast = true)
        releaseMatchesPill(harness, Grab(0, 0.50f, 1.70f), density, fast = true)
        reverseBackUnderTheBoundary(harness, density)
    }

    @Test
    fun reversingMidDragContinuesFromTheFractionalPill() {
        val harness = harness()
        val density = harness.view.resources.displayMetrics.density
        tap(harness, cell = 1, density = density)
        idle()
        assertNear(1f, harness.pill)
        val item = xInCell(1, 1f, density) - xInCell(1, 0f, density)
        val x0 = xInCell(1, 0.5f, density)
        val y = harness.height / 2f
        val start = SystemClock.uptimeMillis()
        val view = harness.view
        view.dispatchTouchEvent(MotionEvent.obtain(start, start, MotionEvent.ACTION_DOWN, x0, y, 0))
        idle()
        assertEquals(1f, harness.pill, 0.05f)
        view.dispatchTouchEvent(MotionEvent.obtain(start, start + 16L, MotionEvent.ACTION_MOVE, x0 + item * 0.4f, y, 0))
        idle()
        val midway = harness.pill
        assertEquals(1.4f, midway, 0.12f)
        view.dispatchTouchEvent(MotionEvent.obtain(start, start + 32L, MotionEvent.ACTION_MOVE, x0 + item * 0.15f, y, 0))
        idle()
        val followed = harness.pill
        assertEquals(1.15f, followed, 0.12f)
        assertTrue("reversed drag jumped: $midway -> $followed", followed < midway)
        view.dispatchTouchEvent(MotionEvent.obtain(start, start + 48L, MotionEvent.ACTION_UP, x0 + item * 0.15f, y, 0))
        idle()
        val landed = BarHit.settleIndex(followed, 3)
        assertEquals(tabAt(landed), harness.selected)
        assertEquals(tabAt(landed), harness.picks.last())
        assertNear(landed.toFloat(), harness.pill)
    }

    private fun releaseMatchesPill(harness: Harness, grab: Grab, density: Float, fast: Boolean) {
        if (harness.selected != tabAt(grab.cell)) {
            tap(harness, cell = grab.cell, density = density)
            idle()
        }
        assertNear(grab.cell.toFloat(), harness.pill)
        val item = xInCell(1, 1f, density) - xInCell(1, 0f, density)
        val x0 = xInCell(grab.cell, grab.along, density)
        val y = harness.height / 2f
        val start = SystemClock.uptimeMillis()
        val view = harness.view
        view.dispatchTouchEvent(MotionEvent.obtain(start, start, MotionEvent.ACTION_DOWN, x0, y, 0))
        idle()
        val steps = if (fast) 2 else 4
        val gap = if (fast) 8L else 16L
        repeat(steps) { step ->
            val x = (x0 + item * grab.delta * (step + 1) / steps.toFloat()).coerceIn(1f, harness.width - 2f)
            view.dispatchTouchEvent(
                MotionEvent.obtain(start, start + gap * (step + 1), MotionEvent.ACTION_MOVE, x, y, 0),
            )
            idle()
        }
        val followed = harness.pill
        val intended = (grab.cell + grab.delta).coerceIn(0f, 2f)
        assertEquals("pill left the finger delta $grab", intended, followed, 0.15f)
        val upX = (x0 + item * grab.delta).coerceIn(1f, harness.width - 2f)
        view.dispatchTouchEvent(MotionEvent.obtain(start, start + 200L, MotionEvent.ACTION_UP, upX, y, 0))
        idle()
        val landed = BarHit.settleIndex(followed, 3)
        assertEquals("picks ${harness.picks} $grab followed $followed", tabAt(landed), harness.selected)
        if (harness.picks.isNotEmpty()) assertEquals(tabAt(landed), harness.picks.last())
        assertNear(landed.toFloat(), harness.pill)
    }

    private fun reverseBackUnderTheBoundary(harness: Harness, density: Float) {
        if (harness.selected != MainTab.Resources) {
            tap(harness, cell = 1, density = density)
            idle()
        }
        val item = xInCell(1, 1f, density) - xInCell(1, 0f, density)
        val x0 = xInCell(1, 0.5f, density)
        val y = harness.height / 2f
        val start = SystemClock.uptimeMillis()
        val view = harness.view
        view.dispatchTouchEvent(MotionEvent.obtain(start, start, MotionEvent.ACTION_DOWN, x0, y, 0))
        idle()
        view.dispatchTouchEvent(MotionEvent.obtain(start, start + 16L, MotionEvent.ACTION_MOVE, x0 + item * 0.7f, y, 0))
        idle()
        view.dispatchTouchEvent(MotionEvent.obtain(start, start + 32L, MotionEvent.ACTION_MOVE, x0 + item * 0.2f, y, 0))
        idle()
        val followed = harness.pill
        assertEquals(1.2f, followed, 0.08f)
        assertEquals(MainTab.Resources, harness.selected)
        view.dispatchTouchEvent(MotionEvent.obtain(start, start + 64L, MotionEvent.ACTION_UP, x0 + item * 0.2f, y, 0))
        idle()
        assertEquals(MainTab.Resources, harness.selected)
        assertEquals(MainTab.Resources, harness.picks.last())
        assertNear(1f, harness.pill)
    }

    private data class Grab(val cell: Int, val along: Float, val delta: Float)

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
        val x0 = xInCell(from, 0.2f, density)
        val x1 = xInCell(to, 0.2f, density)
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

    private fun dragSamples(
        harness: Harness,
        cell: Int,
        along: Float,
        direction: Float,
        density: Float,
    ): List<Float> {
        val slop = ViewConfiguration.get(harness.view.context).scaledTouchSlop
        val x0 = xInCell(cell, along, density)
        val y = harness.height / 2f
        val start = SystemClock.uptimeMillis()
        val view = harness.view
        val samples = mutableListOf<Float>()
        view.dispatchTouchEvent(MotionEvent.obtain(start, start, MotionEvent.ACTION_DOWN, x0, y, 0))
        idle()
        samples += harness.pill
        val steps = listOf(slop + 8f, slop + 36f, slop + 72f)
        steps.forEachIndexed { index, distance ->
            val x = x0 + direction * distance
            view.dispatchTouchEvent(
                MotionEvent.obtain(start, start + (index + 1) * 16L, MotionEvent.ACTION_MOVE, x, y, 0),
            )
            idle()
            samples += harness.pill
        }
        val upX = x0 + direction * steps.last()
        view.dispatchTouchEvent(MotionEvent.obtain(start, start + 200L, MotionEvent.ACTION_UP, upX, y, 0))
        idle()
        return samples
    }

    private fun xInCell(cell: Int, along: Float, density: Float): Float {
        val metrics = FloatingBarSpec.metrics(3, 360f, 0f)
        val item = metrics.itemDp * density
        val inner = FloatingBarSpec.INNER_DP * density
        return inner + item * cell + item * along
    }

    private fun tabAt(cell: Int): MainTab = when (cell) {
        0 -> MainTab.Play
        1 -> MainTab.Resources
        else -> MainTab.Settings
    }

    private fun tabsIndex(tab: MainTab): Int = when (tab) {
        MainTab.Play -> 0
        MainTab.Resources -> 1
        MainTab.Settings -> 2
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
        downscaleFactor: Float,
    ) = Unit
}

package com.holyvideo.app.shell

import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Looper
import android.view.View
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Drives the same [ShellSlideDriver] the activity uses, on a real view tree,
 * and advances choreographer frames. This is not a phone and not a glass render.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class, qualifiers = "port-xxhdpi")
class ShellSlideHostTest {
    @Test
    fun enterPaintsAPartialPageAndALaterInsetDoesNotSnap() {
        val harness = harness()
        harness.shell.visibility = View.INVISIBLE
        harness.shell.translationX = 400f
        harness.driver.sync(onCatalog = true, slide = true)
        val running = harness.driver.clockGeneration
        assertTrue(harness.driver.clockRunning)
        assertEquals(View.VISIBLE, harness.shell.visibility)
        assertEquals(400f, harness.shell.translationX)

        // The production clock is a vsync callback. Tests step the clamped play time
        // instead of waiting for Robolectric to deliver frames.
        val pullsAtStart = harness.driver.framePulls
        harness.driver.seekPlayTime(48)
        val mid = harness.shell.translationX
        println("SLIDE framePulls start=$pullsAtStart at48=${harness.driver.framePulls}")
        assertTrue("slide frames ${harness.driver.framePulls} after $pullsAtStart", harness.driver.framePulls > pullsAtStart)
        assertTrue("frame translation=$mid", mid > 8f && mid < 392f)
        val easeLeft = 400f * (1f - pageEase(48f / ShellMotion.ENTER_MS))
        assertTrue("spring $mid should still be behind the old ease $easeLeft", mid > easeLeft + 40f)
        val painted = paint(harness.root)
        val firstRed = (0 until 400).firstOrNull { painted.getPixel(it, 400) == Color.RED } ?: -1
        assertEquals(Color.RED, painted.getPixel(396, 400))
        assertTrue("page painted from $firstRed while translation is $mid", firstRed > 8 && kotlin.math.abs(firstRed - mid.toInt()) <= 2)

        val before = harness.shell.translationX
        harness.driver.sync(onCatalog = true, slide = false)
        assertEquals(running, harness.driver.clockGeneration)
        assertTrue(harness.driver.clockRunning)
        harness.driver.seekPlayTime(96)
        val after = harness.shell.translationX
        assertTrue("inset snapped $before -> $after", after > 1f && after < before)

        harness.driver.endClock()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(0f, harness.shell.translationX, 0f)
        assertEquals(View.VISIBLE, harness.shell.visibility)
        assertTrue(!harness.driver.sliding)
        val settled = paint(harness.root)
        assertEquals(Color.RED, settled.getPixel(0, 400))
        assertEquals(Color.RED, settled.getPixel(399, 400))
    }

    @Test
    fun exitParksOnlyAfterTheSlideAndARapidTapRetargets() {
        val harness = harness()
        harness.shell.visibility = View.VISIBLE
        harness.shell.translationX = 0f
        harness.exiting = true
        harness.driver.sync(onCatalog = false, slide = true)
        val leavingAnim = harness.driver.clockGeneration
        harness.driver.seekPlayTime(40)
        val leaving = harness.shell.translationX
        assertEquals(View.VISIBLE, harness.shell.visibility)
        assertTrue("exit froze at $leaving", leaving > 8f && leaving < 392f)

        harness.driver.sync(onCatalog = false, slide = false)
        val held = harness.shell.translationX
        assertTrue("non-slide snap $leaving -> $held", absClose(held, leaving))
        assertEquals(leavingAnim, harness.driver.clockGeneration)
        assertTrue(harness.driver.clockRunning)

        harness.exiting = false
        harness.driver.sync(onCatalog = true, slide = true)
        val turnedAnim = harness.driver.clockGeneration
        assertTrue(turnedAnim != leavingAnim)
        val atRetarget = harness.shell.translationX
        assertTrue("retarget jumped $leaving -> $atRetarget", absClose(atRetarget, leaving))
        var play = 0L
        var turned = harness.shell.translationX
        while (turned >= leaving && play < 1600L) {
            play += 80L
            harness.driver.seekPlayTime(play)
            turned = harness.shell.translationX
        }
        assertTrue("retarget should come back toward zero, was $leaving now $turned at $play", turned < leaving)
        val travel = 400f
        val leavingMix = BarTone.mix(leaving, travel)
        val turnedMix = BarTone.mix(turned, travel)
        assertTrue("mix continues $leavingMix -> $turnedMix", turnedMix > leavingMix)
        assertTrue(leavingMix in 0.02f..0.98f && turnedMix in 0.02f..0.98f)
        assertEquals(View.VISIBLE, harness.shell.visibility)

        harness.exiting = true
        harness.driver.sync(onCatalog = false, slide = true)
        harness.driver.endClock()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(View.INVISIBLE, harness.shell.visibility)
        assertTrue(harness.shell.translationX > 390f)
        assertTrue(!harness.driver.sliding)
    }

    @Test
    fun warmUpDoesNotParkASlideThatJustStarted() {
        val harness = harness()
        harness.shell.visibility = View.INVISIBLE
        harness.shell.translationX = 400f
        harness.driver.sync(onCatalog = true, slide = true)
        assertTrue(harness.driver.sliding)
        assertTrue(!harness.driver.warmParkAllowed())
        harness.driver.endClock()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(0f, harness.shell.translationX, 0f)
        assertTrue(!harness.driver.warmParkAllowed())
        harness.shell.translationX = 400f
        assertTrue(harness.driver.warmParkAllowed())
    }

    @Test
    fun aCancelledSlideDoesNotSnapAndTheWinnerEndsAtZero() {
        val harness = harness()
        harness.shell.visibility = View.INVISIBLE
        harness.shell.translationX = 400f
        harness.driver.sync(onCatalog = true, slide = true)
        val first = harness.driver.clockGeneration
        harness.driver.seekPlayTime(80)
        val mid = harness.shell.translationX
        assertTrue("mid $mid", mid > 8f && mid < 392f)
        harness.driver.sync(onCatalog = true, slide = true)
        val second = harness.driver.clockGeneration
        assertTrue(second != first)
        assertEquals(mid, harness.shell.translationX, 1.5f)
        harness.driver.seekPlayTime(30)
        val turned = harness.shell.translationX
        assertTrue("retarget $mid -> $turned", turned < mid)
        harness.driver.endClock()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(0f, harness.shell.translationX, 0f)
        assertTrue(!harness.driver.sliding)
        val covered = paint(harness.root)
        assertEquals("left edge still shows the page underlay", Color.RED, covered.getPixel(0, 400))
        assertEquals(Color.RED, covered.getPixel(399, 400))
    }

    @Test
    fun sampleEpochMovesOnlyWhileTheShellMoves() {
        val activity = activity()
        val root = FrameLayout(activity)
        val shell = View(activity)
        root.addView(shell, FrameLayout.LayoutParams(400, 800))
        activity.setContentView(root)
        layout(root, shell)
        shell.visibility = View.INVISIBLE
        shell.translationX = 400f
        val slot = com.holyvideo.app.ui.compose.CatalogBackdropSlot()
        var mix = BarTone.mix(shell.translationX, 400f)
        lateinit var driver: ShellSlideDriver
        driver = ShellSlideDriver(
            shell = shell,
            root = root,
            durationScale = { 1f },
            stillExiting = { false },
            widthPx = { 400 },
            onFrame = {
                val next = BarTone.mix(shell.translationX, 400f)
                val changed = next != mix
                mix = next
                slot.advanceSample(BarTone.shouldRedraw(driver.sliding, changed))
            },
        )
        slot.advanceSample(BarTone.shouldRedraw(sliding = false, mixChanged = false))
        assertEquals(0, slot.sampleEpoch)
        driver.sync(onCatalog = true, slide = true)
        assertTrue(driver.clockRunning)
        val afterStart = slot.sampleEpoch
        assertTrue("start frame $afterStart", afterStart > 0)
        driver.seekPlayTime(48)
        val mid = slot.sampleEpoch
        assertTrue("slide frames $afterStart -> $mid", mid > afterStart)
        driver.endClock()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(0f, shell.translationX, 0f)
        val settled = slot.sampleEpoch
        assertTrue(settled >= mid)
        slot.advanceSample(BarTone.shouldRedraw(sliding = false, mixChanged = false))
        assertEquals(settled, slot.sampleEpoch)
    }

    @Test
    fun reducedMotionSnapsWithoutARunningSlide() {
        val activity = activity()
        val root = FrameLayout(activity)
        val shell = View(activity)
        root.addView(shell, FrameLayout.LayoutParams(400, 800))
        activity.setContentView(root)
        layout(root, shell)
        shell.visibility = View.INVISIBLE
        shell.translationX = 400f
        val driver = ShellSlideDriver(
            shell = shell,
            root = root,
            durationScale = { 0f },
            stillExiting = { false },
            widthPx = { 400 },
        )
        driver.sync(onCatalog = true, slide = true)
        assertTrue(!driver.sliding)
        assertEquals(0f, shell.translationX)
        assertEquals(View.VISIBLE, shell.visibility)
    }

    private fun absClose(a: Float, b: Float): Boolean = kotlin.math.abs(a - b) < 1.5f

    /**
     * Robolectric's [ViewGroup.draw] records this attached child without applying
     * [View.getTranslationX], so the bitmap is built the way a parent composites a
     * transformed child: the child's own draw, then placed at its translation.
     */
    private fun paint(root: FrameLayout): Bitmap {
        val shell = root.getChildAt(0)
        val page = Bitmap.createBitmap(400, 800, Bitmap.Config.ARGB_8888)
        shell.draw(Canvas(page))
        val bitmap = Bitmap.createBitmap(400, 800, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.BLACK)
        canvas.clipRect(0f, 0f, 400f, 800f)
        canvas.drawBitmap(page, shell.translationX, shell.translationY, null)
        return bitmap
    }

    private fun harness(): Harness {
        val activity = activity()
        val root = FrameLayout(activity)
        root.setBackgroundColor(Color.BLACK)
        root.clipChildren = false
        root.clipToPadding = false
        val shell = View(activity)
        shell.setBackgroundColor(Color.RED)
        root.addView(shell, FrameLayout.LayoutParams(400, 800))
        activity.setContentView(root)
        layout(root, shell)
        val flag = booleanArrayOf(false)
        val driver = ShellSlideDriver(
            shell = shell,
            root = root,
            durationScale = { 1f },
            stillExiting = { flag[0] },
            widthPx = { 400 },
        )
        return Harness(root, shell, driver, flag)
    }

    private fun layout(root: FrameLayout, shell: View) {
        val width = View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY)
        val height = View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY)
        root.measure(width, height)
        root.layout(0, 0, 400, 800)
        shell.measure(width, height)
        shell.layout(0, 0, 400, 800)
    }

    private fun activity(): AppCompatActivity {
        ValueAnimator::class.java.getDeclaredMethod("setDurationScale", Float::class.javaPrimitiveType)
            .invoke(null, 1f)
        ValueAnimator.setFrameDelay(10)
        return Robolectric.buildActivity(AppCompatActivity::class.java).setup().get()
    }

    private class Harness(
        val root: FrameLayout,
        val shell: View,
        val driver: ShellSlideDriver,
        private val flag: BooleanArray,
    ) {
        var exiting: Boolean
            get() = flag[0]
            set(value) {
                flag[0] = value
            }
    }
}

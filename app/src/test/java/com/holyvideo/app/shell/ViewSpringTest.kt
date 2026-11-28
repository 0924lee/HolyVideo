package com.holyvideo.app.shell

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs

/**
 * The production frame clock drops a stalled gap. [ViewSpring.advanceUnclamped]
 * fast-forwards for tests and is not called from the frame callback.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class)
class ViewSpringTest {
    @Test
    fun aStalledVsyncStepsAtMostThreeFramesAndDropsTheRest() {
        val manual = ManualFrameClock()
        val spring = MotionPace.pageSpring(threshold = 0.5f, velocityThreshold = 24f)
        val clock = ViewSpring(spring, {}, {}, frames = manual)
        clock.start(400f, 0f, 0f)
        manual.fire(1_000_000_000L)
        assertEquals(400f, spring.value, 0.01f)
        val value = spring.value
        val velocity = spring.velocity
        manual.fire(1_000_000_000L + 120_000_000L)

        val limited = MotionPace.pageSpring(threshold = 0.5f, velocityThreshold = 24f)
        limited.value = value
        limited.velocity = velocity
        limited.target = 0f
        limited.step(ViewSpring.MAX_FRAME_MS / 1000f)

        val jumped = MotionPace.pageSpring(threshold = 0.5f, velocityThreshold = 24f)
        jumped.value = value
        jumped.velocity = velocity
        jumped.target = 0f
        jumped.step(0.120f)

        assertEquals(limited.value, spring.value, 0.05f)
        assertTrue(abs(spring.value - value) < abs(jumped.value - value))
        assertTrue(ViewSpring.MAX_FRAME_MS in 16L..32L)
        assertTrue(manual.armed)
        clock.abandon()
        assertFalse(manual.armed)
        val parked = spring.value
        manual.fire(1_000_000_000L + 200_000_000L)
        assertEquals(parked, spring.value, 0.01f)
    }

    @Test
    fun durationScaleZeroSnapsAndScaleTwoStretches() {
        val snapped = MotionPace.pageSpring(threshold = 0.5f, velocityThreshold = 24f)
        val zero = ManualFrameClock()
        val jump = ViewSpring(snapped, {}, {}, durationScale = { 0f }, frames = zero)
        jump.start(400f, 0f, 0f)
        assertEquals(0f, snapped.value, 0.01f)
        assertFalse(jump.running)
        assertFalse(zero.armed)

        val stretched = MotionPace.pageSpring(threshold = 0.5f, velocityThreshold = 24f)
        val slowClock = ManualFrameClock()
        val slow = ViewSpring(stretched, {}, {}, durationScale = { 2f }, frames = slowClock)
        slow.start(400f, 0f, 0f)
        slowClock.fire(0L)
        slowClock.fire(16_000_000L)
        val expected = MotionPace.pageSpring(threshold = 0.5f, velocityThreshold = 24f)
        expected.value = 400f
        expected.target = 0f
        expected.step(0.008f)
        assertEquals(expected.value, stretched.value, 0.05f)
    }

    @Test
    fun testsCanFastForwardPastTheProductionClamp() {
        val spring = MotionPace.pageSpring(threshold = 0.5f, velocityThreshold = 24f)
        val clock = ViewSpring(spring, {}, {}, frames = ManualFrameClock())
        clock.start(400f, 0f, 0f)
        clock.seekPlayTime(400L)
        assertTrue(!spring.resting())
        var steps = 0
        while (!spring.resting() && steps < 40) {
            clock.advanceUnclamped(48L)
            steps += 1
        }
        assertTrue("spring did not settle in $steps unclamped steps, value=${spring.value}", spring.resting())
        assertFalse(clock.running)
    }
}

internal class ManualFrameClock : FrameClock {
    private var callback: ((Long) -> Unit)? = null
    val armed: Boolean get() = callback != null

    override fun post(onFrame: (frameTimeNanos: Long) -> Unit) {
        callback = onFrame
    }

    override fun remove() {
        callback = null
    }

    fun fire(frameTimeNanos: Long) {
        val pending = callback
        callback = null
        pending?.invoke(frameTimeNanos)
    }
}

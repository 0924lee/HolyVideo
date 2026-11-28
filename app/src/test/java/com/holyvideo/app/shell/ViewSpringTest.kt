package com.holyvideo.app.shell

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs

/**
 * The production clock drops a stalled gap. [ViewSpring.advanceUnclamped] is
 * the test fast-forward and is not used by the animator listener.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class)
class ViewSpringTest {
    @Test
    fun aStalledFrameStepsAtMostThreeFrames() {
        val spring = MotionPace.pageSpring(threshold = 0.5f, velocityThreshold = 24f)
        val clock = ViewSpring(spring, {}, {})
        clock.start(400f, 0f, 0f)
        val running = clock.animator!!
        val value = spring.value
        val velocity = spring.velocity
        running.currentPlayTime = running.currentPlayTime + 120L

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
    }

    @Test
    fun testsCanFastForwardPastTheProductionClamp() {
        val spring = MotionPace.pageSpring(threshold = 0.5f, velocityThreshold = 24f)
        val clock = ViewSpring(spring, {}, {})
        clock.start(400f, 0f, 0f)
        clock.animator!!.currentPlayTime = 400L
        assertTrue(!spring.resting())
        var steps = 0
        while (!spring.resting() && steps < 40) {
            clock.advanceUnclamped(48L)
            steps += 1
        }
        assertTrue("spring did not settle in $steps unclamped steps, value=${spring.value}", spring.resting())
    }
}

package com.holyvideo.app.shell

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator

/**
 * Steps [spring] from a [ValueAnimator] clock.
 *
 * [BUDGET_MS] is only an upper bound. The animator ends when the spring
 * settles, which is well before that. Play time already follows the system
 * animator duration scale, so a scale of 0 ends immediately and a scale
 * above 1 stretches the same spring. Window animation scale is not involved.
 *
 * A stalled main thread must not feed the whole gap into one [SpringRun.step].
 * Production samples keep at most [MAX_FRAME_MS] (about two frames at 60Hz,
 * or three frames at 120Hz) and drop the rest, so the shell slows down
 * instead of jumping. Tests that need to skip ahead call [advanceUnclamped],
 * which is not used on the production path.
 */
internal class ViewSpring(
    private val spring: SpringRun,
    private val onSample: () -> Unit,
    private val onSettled: () -> Unit,
) {
    var animator: ValueAnimator? = null
        private set

    val value: Float get() = spring.value
    val velocity: Float get() = spring.velocity

    fun abandon() {
        animator = null
    }

    /**
     * Steps [dtMs] in full. Host tests use this to fast-forward a clock.
     * The animator listener never calls it.
     */
    internal fun advanceUnclamped(dtMs: Long) {
        if (dtMs <= 0L) return
        val settled = spring.step(dtMs / 1000f)
        onSample()
        val running = animator
        if (settled && running != null) stop(running)
    }

    fun start(value: Float, velocity: Float, target: Float) {
        spring.value = value
        spring.velocity = velocity
        spring.target = target
        val running = ValueAnimator.ofFloat(0f, 1f)
        running.duration = BUDGET_MS
        var last = 0L
        running.addUpdateListener {
            if (animator !== running) return@addUpdateListener
            val play = running.currentPlayTime
            val raw = (play - last).coerceAtLeast(0L)
            last = play
            if (raw <= 0L) return@addUpdateListener
            val stepped = raw.coerceAtMost(MAX_FRAME_MS)
            val settled = spring.step(stepped / 1000f)
            onSample()
            if (settled) stop(running)
        }
        running.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                if (animator !== running) return
                if (!spring.resting()) {
                    spring.value = spring.target
                    spring.velocity = 0f
                    onSample()
                }
                stop(running)
            }
        })
        animator = running
        running.start()
    }

    private fun stop(running: ValueAnimator) {
        if (animator !== running) return
        animator = null
        onSettled()
        running.cancel()
    }

    companion object {
        const val BUDGET_MS = 1600L

        /** Upper bound for one production sample. Leftover play time is dropped. */
        const val MAX_FRAME_MS = 32L
    }
}

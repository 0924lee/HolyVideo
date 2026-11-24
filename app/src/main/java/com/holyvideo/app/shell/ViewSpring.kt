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
            val dt = (play - last).coerceAtLeast(0L)
            last = play
            if (dt <= 0L) return@addUpdateListener
            val settled = spring.step(dt / 1000f)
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
    }
}

package com.holyvideo.app.shell

import android.animation.ValueAnimator
import android.view.View

/**
 * Moves the catalog shell across the player with the catalog pager's spring,
 * slowed by [MotionPace.SCALE].
 *
 * The old clock was a 320/260ms path whose controls sit at y = 1, so most of
 * the width was gone in the first few frames. The shell is also parked
 * invisible until the slide starts. Together that reads as a cut, while
 * resources and settings keep moving on the pager spring. This driver writes
 * the off-screen translation before the first spring step.
 *
 * [ShellMotion.slide]'s duration is not the clock. A [ValueAnimator] only
 * supplies play time, and it ends when the spring settles. That play time
 * follows the system animator duration scale. A later inset or keyboard pass
 * calls [sync] with `slide = false` and must not cancel the spring.
 *
 * Each frame writes [View.setTranslationX] and invalidates the root, so a
 * match-parent child that starts fully outside the parent still produces a
 * damage rect. The root must not clip children. The same frame calls [onFrame]
 * so the bar, which is a different view, samples the shell where it is now.
 */
class ShellSlideDriver(
    private val shell: View,
    private val root: View,
    private val durationScale: () -> Float,
    private val stillExiting: () -> Boolean,
    private val widthPx: () -> Int,
    private val onFrame: () -> Unit = {},
) {
    var sliding: Boolean = false
        private set

    /** Times [onFrame] ran. The bar samples a sibling layer, so each slide frame has to pull it again. */
    var framePulls: Int = 0
        private set

    private val spring = MotionPace.catalogSpring(threshold = 0.5f, velocityThreshold = 24f)
    private val clock = ViewSpring(spring, ::sample, ::settled)
    private var exitRun = false

    /** The in-flight clock, so a host test can step frames when the looper clock skips. */
    internal val runningAnimator: ValueAnimator?
        get() = clock.animator

    fun sync(onCatalog: Boolean, slide: Boolean) {
        if (!slide && sliding) return
        val carried = if (sliding) spring.velocity else 0f
        val previous = clock.animator
        clock.abandon()
        previous?.cancel()
        val width = widthPx().coerceAtLeast(1)
        val scale = durationScale()
        val animate = slide && ShellMotion.animates(scale)
        val plan = ShellMotion.slide(
            onCatalog = onCatalog,
            slide = animate,
            durationScale = 1f,
            widthPx = width,
            translationX = shell.translationX,
            visible = shell.visibility == View.VISIBLE,
        )
        apply(plan)
        val target = plan.animateToX
        if (target == null) {
            sliding = false
            spring.velocity = 0f
            return
        }
        sliding = true
        exitRun = !onCatalog
        pullFrame()
        clock.start(shell.translationX, carried, target)
    }

    fun apply(plan: ShellSlidePlan) {
        shell.translationX = plan.translationX
        shell.visibility = if (plan.presence == ShellPresence.Cover) View.VISIBLE else View.INVISIBLE
        pullFrame()
    }

    private fun sample() {
        shell.translationX = spring.value
        root.invalidate()
        pullFrame()
    }

    private fun settled() {
        sliding = false
        spring.velocity = 0f
        if (exitRun && stillExiting()) {
            apply(ShellMotion.park(widthPx().coerceAtLeast(1)))
        } else if (!exitRun) {
            shell.translationX = 0f
            pullFrame()
        }
    }

    private var pulling = false

    private fun pullFrame() {
        if (pulling) return
        pulling = true
        framePulls += 1
        try {
            onFrame()
        } finally {
            pulling = false
        }
    }

    /** The off-screen warm-up must not park the shell once a slide has started. */
    fun warmParkAllowed(): Boolean {
        if (sliding) return false
        val travel = ShellMotion.travelPx(widthPx())
        return shell.translationX >= travel - 1f
    }
}

package com.holyvideo.app.shell

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.view.View
import android.view.animation.PathInterpolator

/**
 * Moves the catalog shell across the player with a [ValueAnimator].
 *
 * A later inset, bar-height, or keyboard pass calls [sync] with `slide = false`.
 * That used to cancel the running [View.animate] and write the resting
 * translation in the same frame, so playback to resources or settings popped
 * while the catalog pager's own spring still looked animated. While [sliding]
 * is true those passes leave the translation alone.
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

    private var animator: ValueAnimator? = null

    /** The in-flight animator, so a host test can step frames when the looper clock skips. */
    internal val runningAnimator: ValueAnimator?
        get() = animator

    fun sync(onCatalog: Boolean, slide: Boolean) {
        if (!slide && sliding) return
        val previous = animator
        animator = null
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
            return
        }
        sliding = true
        val exiting = !onCatalog
        val running = ValueAnimator.ofFloat(shell.translationX, target)
        running.duration = plan.durationMs
        running.interpolator = PathInterpolator(0.22f, 1f, 0.36f, 1f)
        running.addUpdateListener {
            shell.translationX = it.animatedValue as Float
            root.invalidate()
            pullFrame()
        }
        running.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                if (animator !== animation) return
                animator = null
                sliding = false
                if (exiting && stillExiting()) {
                    apply(ShellMotion.park(widthPx().coerceAtLeast(1)))
                } else if (!exiting) {
                    // The last interpolated frame can stop a fraction short, and a
                    // cancelled animator must not write over the one that replaced it.
                    shell.translationX = 0f
                }
                pullFrame()
            }
        })
        animator = running
        running.start()
    }

    fun apply(plan: ShellSlidePlan) {
        shell.translationX = plan.translationX
        shell.visibility = if (plan.presence == ShellPresence.Cover) View.VISIBLE else View.INVISIBLE
        pullFrame()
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

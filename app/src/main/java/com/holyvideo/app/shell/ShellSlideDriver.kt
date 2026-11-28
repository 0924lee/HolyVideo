package com.holyvideo.app.shell

import android.view.View

/**
 * Moves the catalog shell across the player with the page spring,
 * 1.5 times the previous 1.10 catalog clock.
 *
 * The old clock was a 320/260ms path whose controls sit at y = 1, so most of
 * the width was gone in the first few frames. The shell is also parked
 * invisible until the slide starts. Together that reads as a cut, while
 * resources and settings keep moving on the pager spring. This driver writes
 * the off-screen translation before the first spring step.
 *
 * [ShellMotion.slide]'s duration is not the clock. A vsync callback supplies
 * the frame time, and it stops when the spring settles. [durationScale] stretches
 * that gap: 0 snaps, and a scale above 1 slows the same spring. A later inset
 * or keyboard pass calls [sync] with `slide = false` and must not cancel the spring.
 *
 * Each frame writes [View.setTranslationX] and invalidates the root, so a
 * match-parent child that starts fully outside the parent still produces a
 * damage rect. The root must not clip children. The same frame calls [onFrame]
 * so the bar, which is a different view, samples the shell where it is now.
 */
internal class ShellSlideDriver(
    private val shell: View,
    private val root: View,
    private val durationScale: () -> Float,
    private val stillExiting: () -> Boolean,
    private val widthPx: () -> Int,
    private val onFrame: () -> Unit = {},
    private val frameLog: ShellFrameLog? = null,
) {
    var sliding: Boolean = false
        private set

    /** Times [onFrame] ran. The bar samples a sibling layer, so each slide frame has to pull it again. */
    var framePulls: Int = 0
        private set

    private val spring = MotionPace.pageSpring(threshold = 0.5f, velocityThreshold = 24f)
    private val clock = ViewSpring(
        spring,
        ::sample,
        ::settled,
        durationScale,
        probe = frameLog?.let { log -> { sample -> log.onFrame(sample) } },
    )
    private var exitRun = false
    private var clockToken = 0

    internal val clockRunning: Boolean get() = clock.running

    /** Changes each time a slide clock starts, so a host test can see a retarget. */
    internal val clockGeneration: Int get() = clockToken

    internal fun seekPlayTime(playMs: Long) = clock.seekPlayTime(playMs)

    internal fun endClock() = clock.end()

    fun sync(onCatalog: Boolean, slide: Boolean) {
        if (!slide && sliding) return
        val carried = if (sliding) spring.velocity else 0f
        clock.abandon()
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
        clockToken += 1
        pullFrame()
        clock.start(shell.translationX, carried, target)
        frameLog?.onSlide()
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

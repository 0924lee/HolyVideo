package com.holyvideo.app.shell

/**
 * Where the selection pill is drawn.
 *
 * The catalog pager moves with an underdamped spring. Copying that offset
 * shook the pill, because the page passes its target and a second navigation
 * restarts the offset. This glide still does not read the pager. It uses the
 * same paced spring as the page, and a new target continues from the position
 * already on screen. Speed is dropped on a new target so the pill cannot
 * coast past the cell the way the page spring does. Crossing the cell snaps
 * to it and stays there.
 *
 * Dragging places the pill on the finger. The next glide finishes on the
 * cell chosen at release. [durationScale] is the system animator scale:
 * above 1 slows the same spring, and 0 snaps.
 */
internal class IndicatorGlide(initial: Float) {
    private val spring = MotionPace.catalogSpring(threshold = 0.001f, velocityThreshold = 0.05f)
    var position: Float = initial
        private set
    private var to: Float = initial
    private var lastNs: Long = 0L
    var settled: Boolean = true
        private set

    val target: Float get() = to

    init {
        spring.value = initial
        spring.target = initial
    }

    fun snap(value: Float) {
        rest(value)
    }

    /** Put the pill on the finger. Does not start a glide. */
    fun place(value: Float) {
        rest(value)
    }

    /**
     * Continue toward [value] from the current position.
     * Calling this again with the same target does not move the pill backward.
     */
    fun retarget(value: Float, nowNs: Long) {
        if (settled && position == value) {
            to = value
            return
        }
        val same = !settled && to == value
        to = value
        spring.target = value
        if (!same) spring.velocity = 0f
        lastNs = nowNs
        if (kotlin.math.abs(position - value) <= 0.001f) rest(value)
        else settled = false
    }

    fun frame(nowNs: Long, durationScale: Float = 1f): Float {
        if (settled) return position
        if (durationScale <= 0f) {
            rest(to)
            return position
        }
        val dt = (nowNs - lastNs).coerceAtLeast(0L) / 1_000_000_000f / durationScale
        lastNs = nowNs
        if (dt <= 0f) return position
        val before = position
        spring.step(dt)
        val next = spring.value
        val crossed = (to - before) * (to - next) < 0f
        if (crossed || spring.resting()) rest(to) else position = next
        return position
    }

    private fun rest(value: Float) {
        position = value
        to = value
        spring.value = value
        spring.velocity = 0f
        spring.target = value
        settled = true
    }
}

/**
 * Cubic bezier (0.22, 1, 0.36, 1), solved for y at time [fraction].
 * Output stays in 0..1, so a glide cannot pass its target.
 */
internal fun pageEase(fraction: Float): Float {
    val x = fraction.coerceIn(0f, 1f)
    if (x == 0f || x == 1f) return x
    var u = x
    repeat(8) {
        val slope = bezierSlope(u, X1, X2)
        if (slope == 0f) return@repeat
        u = (u - (bezier(u, X1, X2) - x) / slope).coerceIn(0f, 1f)
    }
    return bezier(u, Y1, Y2).coerceIn(0f, 1f)
}

private const val X1 = 0.22f
private const val Y1 = 1f
private const val X2 = 0.36f
private const val Y2 = 1f

private fun bezier(t: Float, c1: Float, c2: Float): Float {
    val u = 1f - t
    return 3f * u * u * t * c1 + 3f * u * t * t * c2 + t * t * t
}

private fun bezierSlope(t: Float, c1: Float, c2: Float): Float {
    val u = 1f - t
    return 3f * u * u * c1 + 6f * u * t * (c2 - c1) + 3f * t * t * (1f - c2)
}

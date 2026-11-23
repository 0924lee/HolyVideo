package com.holyvideo.app.shell

/**
 * Where the selection pill is drawn.
 *
 * The catalog pager already moves with its own spring. That spring is
 * underdamped, so the page offset passes the target and comes back, and a
 * second navigation can restart it. The glass pill used to copy that offset
 * every frame, then pin itself to an integer and let go again once the
 * offset came within a small distance. Those two motions are what shook the
 * pill left and right. This glide does not read the pager offset. It moves
 * from the position it is already drawing toward the selected index, and a
 * new target continues from that position instead of jumping back to an
 * older start.
 *
 * The curve is the same one the catalog page slide uses: it arrives and
 * stays there. Dragging places the pill on the finger; the next glide
 * finishes on the cell chosen at release.
 */
internal class IndicatorGlide(initial: Float) {
    var position: Float = initial
        private set
    private var from: Float = initial
    private var to: Float = initial
    private var startNs: Long = 0L
    var settled: Boolean = true
        private set

    val target: Float get() = to

    fun snap(value: Float) {
        position = value
        from = value
        to = value
        settled = true
    }

    /** Put the pill on the finger. Does not start a glide. */
    fun place(value: Float) {
        position = value
        from = value
        to = value
        settled = true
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
        from = position
        to = value
        startNs = nowNs
        settled = from == to
        if (settled) position = to
    }

    fun frame(nowNs: Long, durationNs: Long = DURATION_NS): Float {
        if (settled) return position
        val elapsed = (nowNs - startNs).coerceAtLeast(0L)
        val t = (elapsed.toFloat() / durationNs.toFloat()).coerceIn(0f, 1f)
        val eased = pageEase(t).coerceIn(0f, 1f)
        position = from + (to - from) * eased
        if (t >= 1f) {
            position = to
            settled = true
        }
        return position
    }

    companion object {
        val DURATION_NS: Long = ShellMotion.ENTER_MS * 1_000_000L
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

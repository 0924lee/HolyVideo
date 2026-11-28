package com.holyvideo.app.shell

/**
 * Steps [spring] from a vsync [FrameClock].
 *
 * [BUDGET_MS] is only an upper bound. The clock stops when the spring settles,
 * which is well before that. [durationScale] is the system animator duration
 * scale: 0 snaps to the target, and a scale above 1 divides each vsync gap so
 * the same spring takes longer. Choreographer does not apply that scale.
 *
 * A stalled main thread must not feed the whole gap into one [SpringRun.step].
 * Production samples keep at most [MAX_FRAME_MS] and drop the rest. Tests that
 * need to skip ahead call [advanceUnclamped]. [seekPlayTime] is the clamped
 * test seam and is not used by the frame callback.
 */
internal class ViewSpring(
    private val spring: SpringRun,
    private val onSample: () -> Unit,
    private val onSettled: () -> Unit,
    private val durationScale: () -> Float = { 1f },
    private val frames: FrameClock = ChoreographerFrameClock(),
    private val probe: ((ShellFrameSample) -> Unit)? = null,
) {
    var running: Boolean = false
        private set

    val value: Float get() = spring.value
    val velocity: Float get() = spring.velocity

    private var epoch = 0
    private var lastFrameNanos = NO_FRAME
    private var lastActualNanos = 0L
    private var elapsedScaled = 0L
    private var lastPlayMs = 0L

    fun abandon() {
        invalidate()
    }

    /**
     * Steps [dtMs] in full. Host tests use this to fast-forward.
     * The frame callback never calls it.
     */
    internal fun advanceUnclamped(dtMs: Long) {
        if (dtMs <= 0L || !running) return
        val settled = spring.step(dtMs / 1000f)
        onSample()
        if (settled) finishSettled()
    }

    /** Absolute play time, clamped like a production sample. Tests only. */
    internal fun seekPlayTime(playMs: Long) {
        if (!running) return
        val raw = (playMs - lastPlayMs).coerceAtLeast(0L)
        lastPlayMs = playMs
        if (raw <= 0L) return
        val stepped = raw.coerceAtMost(MAX_FRAME_MS)
        val settled = spring.step(stepped / 1000f)
        onSample()
        if (settled) finishSettled()
    }

    fun start(value: Float, velocity: Float, target: Float) {
        invalidate()
        spring.value = value
        spring.velocity = velocity
        spring.target = target
        running = true
        if (durationScale() <= 0f) {
            end()
            return
        }
        schedule()
    }

    /** Snaps to the target and stops. Replaces [android.animation.ValueAnimator.end]. */
    fun end() {
        if (!running) return
        if (!spring.resting()) {
            spring.value = spring.target
            spring.velocity = 0f
            onSample()
        }
        finishSettled()
    }

    private fun schedule() {
        if (!running) return
        val token = epoch
        frames.post { frameTimeNanos ->
            if (token != epoch || !running) return@post
            handle(frameTimeNanos)
            if (token == epoch && running) schedule()
        }
    }

    private fun handle(frameTimeNanos: Long) {
        val scale = durationScale()
        if (scale <= 0f) {
            end()
            return
        }
        val now = System.nanoTime()
        val idealMs = if (lastFrameNanos == NO_FRAME) 0f else (frameTimeNanos - lastFrameNanos) / 1_000_000f
        val actualMs = if (lastActualNanos == 0L) 0f else (now - lastActualNanos) / 1_000_000f
        val lateMs = ((now - frameTimeNanos) / 1_000_000f).coerceAtLeast(0f)
        val wallMs = if (lastFrameNanos == NO_FRAME) 0L else ((frameTimeNanos - lastFrameNanos) / 1_000_000L).coerceAtLeast(0L)
        lastFrameNanos = frameTimeNanos
        lastActualNanos = now
        val scaled = if (wallMs == 0L) 0L else (wallMs / scale.toDouble()).toLong().coerceAtLeast(0L)
        elapsedScaled += scaled
        if (elapsedScaled >= BUDGET_MS && scaled > 0L) {
            report(idealMs, actualMs, lateMs, stepped = 0L, dropped = scaled)
            end()
            return
        }
        val stepped = scaled.coerceAtMost(MAX_FRAME_MS)
        val dropped = (scaled - stepped).coerceAtLeast(0L)
        if (stepped > 0L) {
            val settled = spring.step(stepped / 1000f)
            onSample()
            report(idealMs, actualMs, lateMs, stepped, dropped)
            if (settled) finishSettled()
            return
        }
        report(idealMs, actualMs, lateMs, stepped = 0L, dropped = 0L)
    }

    private fun report(idealMs: Float, actualMs: Float, lateMs: Float, stepped: Long, dropped: Long) {
        val sink = probe ?: return
        sink(
            ShellFrameSample(
                uptimeMs = android.os.SystemClock.uptimeMillis(),
                idealMs = idealMs,
                actualMs = actualMs,
                lateMs = lateMs,
                stepMs = stepped,
                droppedMs = dropped,
                x = spring.value,
            ),
        )
    }

    private fun finishSettled() {
        if (!running) return
        invalidate()
        onSettled()
    }

    private fun invalidate() {
        epoch += 1
        running = false
        frames.remove()
        lastFrameNanos = NO_FRAME
        lastActualNanos = 0L
        elapsedScaled = 0L
        lastPlayMs = 0L
    }

    companion object {
        const val BUDGET_MS = 1600L

        /** Upper bound for one production sample. Leftover play time is dropped. */
        const val MAX_FRAME_MS = 32L
        private const val NO_FRAME = -1L
    }
}

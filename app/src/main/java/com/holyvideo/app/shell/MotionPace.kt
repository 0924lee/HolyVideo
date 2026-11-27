package com.holyvideo.app.shell

import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.round
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pace shared by the catalog pager, the play shell, the selection pill,
 * and the playlist and quality sheets.
 *
 * Miuix 0.9.4 builds [top.yukonga.miuix.kmp.utils.PagerNavigationSpringSpec]
 * as stiffness 322.2 and damping ratio 32.31 / (2 * sqrt(322.2)). A 10%
 * longer timeline keeps that damping ratio and divides stiffness by 1.21.
 * Tweens multiply duration by 1.10. Page changes then take that result times
 * [PAGE_FACTOR]. The pill, dialogs, and dropdowns stay on the 1.10 clock.
 * The system animator scale is a separate clock and is not changed here.
 * The liquid pill's press spring is not either.
 */
internal object MotionPace {
    const val SCALE = 1.10f

    /** Page enter, exit, and pager settle, relative to the 1.10 clock. */
    const val PAGE_FACTOR = 1.5f

    /** Unscaled pager stiffness from Miuix 0.9.4. */
    const val CATALOG_STIFFNESS = 322.2f
    const val CATALOG_DAMPING_NUMERATOR = 32.31f
    const val CATALOG_VISIBILITY_PX = 0.5f

    val CATALOG_DAMPING_RATIO: Float =
        CATALOG_DAMPING_NUMERATOR / (2f * sqrt(CATALOG_STIFFNESS))

    fun pacedStiffness(base: Float = CATALOG_STIFFNESS): Float = base / (SCALE * SCALE)

    fun tweenMs(baseMs: Int): Int = round(baseMs * SCALE).toInt()

    /** Stiffness for a page slide. Duration scales as 1 / sqrt(stiffness). */
    fun pageStiffness(base: Float = CATALOG_STIFFNESS): Float =
        pacedStiffness(base) / (PAGE_FACTOR * PAGE_FACTOR)

    fun pageTweenMs(baseMs: Int): Int = round(tweenMs(baseMs) * PAGE_FACTOR).toInt()

    fun catalogSpring(threshold: Float, velocityThreshold: Float): SpringRun = SpringRun(
        stiffness = pacedStiffness(),
        dampingRatio = CATALOG_DAMPING_RATIO,
        threshold = threshold,
        velocityThreshold = velocityThreshold,
    )

    fun pageSpring(threshold: Float, velocityThreshold: Float): SpringRun = SpringRun(
        stiffness = pageStiffness(),
        dampingRatio = CATALOG_DAMPING_RATIO,
        threshold = threshold,
        velocityThreshold = velocityThreshold,
    )
}

/**
 * Analytic spring step. Time does not depend on amplitude, so the same
 * stiffness lines up a pixel slide and a pill moving by one cell.
 */
internal class SpringRun(
    val stiffness: Float,
    val dampingRatio: Float,
    val threshold: Float,
    val velocityThreshold: Float,
) {
    var value: Float = 0f
    var velocity: Float = 0f
    var target: Float = 0f

    fun step(dtSec: Float): Boolean {
        if (dtSec <= 0f) return resting()
        val omega = sqrt(stiffness)
        val x0 = value - target
        val v0 = velocity
        val zeta = dampingRatio
        if (zeta >= 0.999f) {
            val decay = exp(-omega * dtSec)
            val a = x0
            val b = v0 + omega * x0
            val next = (a + b * dtSec) * decay
            value = target + next
            velocity = (b - omega * (a + b * dtSec)) * decay
        } else {
            val wd = omega * sqrt((1f - zeta * zeta).coerceAtLeast(0f))
            val decay = exp(-zeta * omega * dtSec)
            val cos = cos(wd * dtSec)
            val sin = sin(wd * dtSec)
            val a = x0
            val b = (v0 + zeta * omega * x0) / wd
            val next = decay * (a * cos + b * sin)
            value = target + next
            velocity = decay * (
                (-zeta * omega * a + b * wd) * cos +
                    (-zeta * omega * b - a * wd) * sin
                )
        }
        if (resting()) {
            value = target
            velocity = 0f
            return true
        }
        return false
    }

    fun resting(): Boolean =
        kotlin.math.abs(value - target) <= threshold &&
            kotlin.math.abs(velocity) <= velocityThreshold
}

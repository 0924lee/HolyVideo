package com.holyvideo.app.ui.compose

import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalContext
import com.holyvideo.app.shell.IndicatorGlide

/**
 * Compose holder for [IndicatorGlide]. [place] updates the drawn position
 * immediately, so a drag release does not draw one frame back at the old cell
 * before the glide starts.
 */
internal class IndicatorClock(initial: Float) {
    val glide: IndicatorGlide = IndicatorGlide(initial)
    var position by mutableFloatStateOf(initial)
        private set

    fun place(value: Float) {
        glide.place(value)
        position = glide.position
    }

    fun publish() {
        position = glide.position
    }

    fun publishFrame(nowNs: Long, durationScale: Float = 1f) {
        position = glide.frame(nowNs, durationScale)
    }
}

@Composable
internal fun rememberIndicatorClock(initial: Float): IndicatorClock =
    remember { IndicatorClock(initial) }

/**
 * One glide toward [target]. [paused] is a finger drag: the clock stays where
 * [IndicatorClock.place] put it, and the pill follows the finger instead.
 * The frame time is the only clock, so the first sample does not jump.
 */
@Composable
internal fun driveIndicator(
    clock: IndicatorClock,
    target: Float,
    motion: Boolean,
    kick: Int,
    paused: Boolean,
): Float {
    val durationScale = rememberAnimatorScale()
    LaunchedEffect(target, kick, motion, paused, durationScale) {
        if (paused) return@LaunchedEffect
        if (!motion || durationScale <= 0f) {
            clock.glide.snap(target)
            clock.publish()
            return@LaunchedEffect
        }
        var primed = false
        while (!clock.glide.settled || !primed) {
            withFrameNanos { now ->
                if (!primed) {
                    clock.glide.retarget(target, now)
                    primed = true
                }
                clock.publishFrame(now, durationScale)
            }
            if (primed && clock.glide.settled) break
        }
    }
    return clock.position
}

@Composable
internal fun rememberAnimatorScale(): Float {
    val resolver = LocalContext.current.contentResolver
    return remember {
        runCatching { Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE) }.getOrDefault(1f)
    }
}

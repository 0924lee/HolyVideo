package com.holyvideo.app.ui.compose

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalView
import android.os.SystemClock

internal const val ABOUT_WASH_PERIOD_NANOS = 8_000_000_000L

/** How many frames the wash has drawn since process start. Leaving the page stops it. */
internal var aboutWashFrames: Int = 0

/** The phase drawn on the latest frame. Host tests sample this instead of a GPU readback. */
internal var aboutWashPhase: Float = 0f

/** Delay ticks since process start. Leaving the page stops new ticks. */
internal var aboutWashTicks: Int = 0

internal fun aboutPhase(nanos: Long, origin: Long, periodNanos: Long = ABOUT_WASH_PERIOD_NANOS): Float {
    val elapsed = (nanos - origin).coerceAtLeast(0L)
    return (elapsed % periodNanos) / periodNanos.toFloat()
}

internal fun aboutWashColor(phase: Float, dark: Boolean): Color {
    val turns = ((phase % 1f) + 1f) % 1f
    val stops = if (dark) ABOUT_WASH_DARK else ABOUT_WASH_LIGHT
    val scaled = turns * stops.size
    val index = scaled.toInt().coerceIn(0, stops.lastIndex)
    val next = stops[(index + 1) % stops.size]
    return mixWash(stops[index], next, scaled - index)
}

private val ABOUT_WASH_LIGHT = listOf(
    Color(0xFFF6E7FF),
    Color(0xFFD9E7FF),
    Color(0xFFFFE3EF),
)

private val ABOUT_WASH_DARK = listOf(
    Color(0xFF241636),
    Color(0xFF13283C),
    Color(0xFF3A1A30),
)

private fun mixWash(from: Color, to: Color, amount: Float): Color {
    val t = amount.coerceIn(0f, 1f)
    return Color(
        red = from.red + (to.red - from.red) * t,
        green = from.green + (to.green - from.green) * t,
        blue = from.blue + (to.blue - from.blue) * t,
        alpha = 1f,
    )
}

internal fun DrawScope.drawAboutWash(phase: Float, dark: Boolean) {
    val base = aboutWashColor(phase, dark)
    val drift = aboutWashColor(phase + 0.33f, dark)
    val second = aboutWashColor(phase + 0.66f, dark)
    drawRect(base)
    val width = size.width
    val height = size.height
    val turn = ((phase % 1f) + 1f) % 1f
    drawCircle(
        color = drift.copy(alpha = 0.72f),
        radius = width * 0.72f,
        center = Offset(width * (0.15f + 0.7f * turn), height * (0.22f + 0.08f * (1f - turn))),
    )
    drawCircle(
        color = second.copy(alpha = 0.55f),
        radius = width * 0.62f,
        center = Offset(width * (0.85f - 0.55f * turn), height * (0.72f - 0.12f * turn)),
    )
}

@Composable
internal fun AboutWash(dark: Boolean, playing: Boolean = true, modifier: Modifier = Modifier) {
    val origin = remember { SystemClock.uptimeMillis() }
    val view = LocalView.current
    var phase by remember { mutableFloatStateOf(0f) }
    DisposableEffect(view, playing) {
        if (!playing) {
            phase = 0f
            aboutWashPhase = 0f
            return@DisposableEffect onDispose { }
        }
        val tick = object : Runnable {
            override fun run() {
                if (!view.isAttachedToWindow) return
                val elapsed = (SystemClock.uptimeMillis() - origin).coerceAtLeast(0L)
                phase = (elapsed % 8_000L) / 8_000f
                aboutWashPhase = phase
                aboutWashTicks += 1
                view.invalidate()
                view.postDelayed(this, 32L)
            }
        }
        view.postDelayed(tick, 32L)
        onDispose { view.removeCallbacks(tick) }
    }
    Canvas(modifier.fillMaxSize()) {
        aboutWashFrames += 1
        aboutWashPhase = phase
        drawAboutWash(phase, dark)
    }
}

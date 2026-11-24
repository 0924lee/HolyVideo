package com.holyvideo.app.ui.compose

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

/**
 * The colors for one frame. A new value is passed through composition so a
 * later frame is not skipped just because the bar instance is the same.
 */
@Immutable
data class BarPaint(
    val catalog: Float,
    val glass: Boolean,
    val blur: Boolean,
    val veil: Boolean,
    val dark: Boolean,
    val surface: Color,
    val onSurface: Color,
    val primary: Color,
    val pill: Color,
    val hairline: Color,
    val glassTint: Color,
    val divider: Color,
)

/**
 * The same colors, written in place for draw lambdas.
 * Those lambdas keep this instance so the blur shader is not rebuilt each frame.
 */
class BarChrome {
    var catalog: Float = 1f
    var glass: Boolean = false
    var blur: Boolean = false
    var veil: Boolean = false
    var dark: Boolean = true
    var surface: Color = Color.Black
    var onSurface: Color = Color.White
    var primary: Color = Color.White
    var pill: Color = Color.DarkGray
    var hairline: Color = Color.White
    var glassTint: Color = Color.Black
    var divider: Color = Color.White

    fun apply(paint: BarPaint) {
        catalog = paint.catalog
        glass = paint.glass
        blur = paint.blur
        veil = paint.veil
        dark = paint.dark
        surface = paint.surface
        onSurface = paint.onSurface
        primary = paint.primary
        pill = paint.pill
        hairline = paint.hairline
        glassTint = paint.glassTint
        divider = paint.divider
    }
}

package com.holyvideo.app.ui.compose

import androidx.compose.ui.graphics.Color
import top.yukonga.miuix.kmp.theme.Colors
import kotlin.math.abs

/**
 * Page and card layers. Miuix light and dark schemes use the same color for
 * [Colors.background] and [Colors.surfaceContainer], so painting the page with
 * `background` hides the default card. The page is the step behind the card.
 */
internal object GroupedSurface {
    fun page(scheme: Colors): Color = separated(scheme.surface, scheme.surfaceContainer)

    fun card(scheme: Colors): Color = scheme.surfaceContainer

    fun separated(page: Color, card: Color): Color {
        return if (distance(page, card) >= MIN_DISTANCE) page else stepAway(card)
    }

    private fun distance(a: Color, b: Color): Float {
        return abs(a.red - b.red) + abs(a.green - b.green) + abs(a.blue - b.blue)
    }

    private fun stepAway(card: Color): Color {
        val light = card.red + card.green + card.blue > 1.5f
        val delta = if (light) -0.06f else 0.09f
        return Color(
            red = (card.red + delta).coerceIn(0f, 1f),
            green = (card.green + delta).coerceIn(0f, 1f),
            blue = (card.blue + delta).coerceIn(0f, 1f),
            alpha = card.alpha,
        )
    }

    private const val MIN_DISTANCE = 0.06f
}

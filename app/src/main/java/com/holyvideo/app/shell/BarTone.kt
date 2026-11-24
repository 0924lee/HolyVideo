package com.holyvideo.app.shell

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp

/**
 * How far the catalog shell has covered the resident bar.
 * 0 is the play page. 1 is resources or settings.
 * The value is the shell's translation, so a reverse or a cancelled slide
 * continues from the color already on screen.
 */
object BarTone {
    fun mix(translationX: Float, travelPx: Float): Float {
        val travel = if (travelPx < 1f) 1f else travelPx
        return (1f - translationX / travel).coerceIn(0f, 1f)
    }

    fun blend(play: Color, catalog: Color, mix: Float): Color = lerp(play, catalog, mix.coerceIn(0f, 1f))

    /** Another bar draw while the shell is moving, or once when the mix changes. Idle frames do not. */
    fun shouldRedraw(sliding: Boolean, mixChanged: Boolean): Boolean = sliding || mixChanged

    /**
     * `play-glass-look` is the dark translucent veil. It does not sample the video
     * and it is not a rim. `miuix-glass` and `miuix-blur` sample the catalog layer.
     */
    fun material(glass: Boolean, blur: Boolean, mix: Float): String {
        val play = mix <= 0f
        val catalog = mix >= 1f
        return when {
            glass && play -> "play-glass-look"
            glass && catalog -> "miuix-glass"
            glass -> "play-glass-look+miuix-glass"
            blur && play -> "play-glass-look"
            blur && catalog -> "miuix-blur"
            blur -> "play-glass-look+miuix-blur"
            else -> "solid"
        }
    }
}

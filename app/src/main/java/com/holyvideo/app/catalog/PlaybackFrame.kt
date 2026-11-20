package com.holyvideo.app.catalog

/**
 * How a clip should sit in the player.
 * Cover fills the screen and may crop. Contain keeps the whole frame and letterboxes in black.
 */
enum class FrameFit {
    COVER,
    CONTAIN,
}

/**
 * Auto keeps the historical rule. Contain and cover are explicit overrides.
 */
enum class ScaleMode {
    AUTO,
    CONTAIN,
    COVER,
    ;

    fun encode(): String = name.lowercase()

    companion object {
        fun decode(raw: String?): ScaleMode {
            return entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: AUTO
        }
    }
}

object PlaybackFrame {
    fun resolveSize(clipWidth: Int, clipHeight: Int, variantWidth: Int, variantHeight: Int): Pair<Int, Int> {
        if (variantWidth > 0 && variantHeight > 0) return variantWidth to variantHeight
        if (clipWidth > 0 && clipHeight > 0) return clipWidth to clipHeight
        return 0 to 0
    }

    fun displaySize(width: Int, height: Int, rotationDegrees: Int): Pair<Int, Int> {
        if (width <= 0 || height <= 0) return 0 to 0
        val turns = ((rotationDegrees % 360) + 360) % 360
        return if (turns == 90 || turns == 270) height to width else width to height
    }

    fun isWidescreen(width: Int, height: Int): Boolean = width > 0 && height > 0 && width > height

    /**
     * Portrait UI fills vertical and square clips. Widescreen clips stay fully visible.
     * Landscape UI always contains the frame so neither 16:9 nor a vertical clip is cropped.
     * Missing dimensions use cover in portrait until the player reports a real size.
     */
    fun fit(
        displayWidth: Int,
        displayHeight: Int,
        screenLandscape: Boolean,
        scale: ScaleMode = ScaleMode.AUTO,
    ): FrameFit {
        when (scale) {
            ScaleMode.CONTAIN -> return FrameFit.CONTAIN
            ScaleMode.COVER -> return FrameFit.COVER
            ScaleMode.AUTO -> Unit
        }
        if (screenLandscape) return FrameFit.CONTAIN
        if (displayWidth <= 0 || displayHeight <= 0) return FrameFit.COVER
        return if (isWidescreen(displayWidth, displayHeight)) FrameFit.CONTAIN else FrameFit.COVER
    }
}

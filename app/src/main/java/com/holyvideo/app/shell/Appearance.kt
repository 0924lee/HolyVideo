package com.holyvideo.app.shell

enum class ThemeChoice { System, Light, Dark }

data class Appearance(
    val choice: ThemeChoice = ThemeChoice.System,
    val monet: Boolean = false,
    val blur: Boolean = false,
    val floatingBar: Boolean = true,
    val liquidGlass: Boolean = false,
    val customBackground: Boolean = false,
    val backgroundOpacity: Int = 100,
) {
    fun normalized(): Appearance = decode(
        choice.stored,
        monet,
        blur,
        floatingBar,
        liquidGlass,
        customBackground,
        backgroundOpacity,
    )

    /**
     * Dark scheme for play-page surfaces other than the resident tab bar.
     * The bar uses [forPlayBar]. The quality sheet uses [forQualitySheet].
     */
    fun forPlaybackChrome(): Appearance = copy(choice = ThemeChoice.Dark)

    /**
     * Resident tab bar while the player is what shows behind it.
     * Fixed dark Miuix colors, without a Monet tint, so the icons stay the light on-surface pair.
     */
    fun forPlayBar(): Appearance = copy(choice = ThemeChoice.Dark, monet = false)

    /**
     * Quality sheet on the play page. Always the fixed dark scheme.
     * Catalog pages, settings, and Monet stay on [choice].
     */
    fun forQualitySheet(): Appearance = copy(choice = ThemeChoice.Dark, monet = false)

    companion object {
        const val ACCENT: Long = 0xFF3482FF
        const val MONET_SDK = 31
        // miuix-blur 0.9.5-rc01 ships runtime shaders and declares Android minSdk 33.
        const val BLUR_SDK = 33
        const val GLASS_SDK = 33

        fun decode(
            choice: String?,
            monet: Boolean?,
            blur: Boolean?,
            floating: Boolean?,
            glass: Boolean?,
            background: Boolean? = null,
            opacity: Int? = null,
        ): Appearance = Appearance(
            choice = ThemeChoice.entries.firstOrNull { it.stored == choice } ?: ThemeChoice.System,
            monet = monet ?: false,
            blur = blur ?: false,
            floatingBar = floating ?: true,
            liquidGlass = glass ?: false,
            customBackground = background ?: false,
            backgroundOpacity = (opacity ?: 100).coerceIn(0, 100),
        )

        /**
         * Same rule as [com.holyvideo.app.catalog.PlayerSettings.mergeEdit].
         * API fallbacks live in [AppearancePolicy] and are not stored here.
         */
        fun mergeEdit(base: Appearance, edited: Appearance, loaded: Appearance): Appearance {
            fun <T> pick(from: T, changed: T, stored: T): T = if (changed != from) changed else stored
            return loaded.copy(
                choice = pick(base.choice, edited.choice, loaded.choice),
                monet = pick(base.monet, edited.monet, loaded.monet),
                blur = pick(base.blur, edited.blur, loaded.blur),
                floatingBar = pick(base.floatingBar, edited.floatingBar, loaded.floatingBar),
                liquidGlass = pick(base.liquidGlass, edited.liquidGlass, loaded.liquidGlass),
                customBackground = pick(base.customBackground, edited.customBackground, loaded.customBackground),
                backgroundOpacity = pick(base.backgroundOpacity, edited.backgroundOpacity, loaded.backgroundOpacity),
            ).normalized()
        }
    }
}

val ThemeChoice.stored: String
    get() = when (this) {
        ThemeChoice.System -> "system"
        ThemeChoice.Light -> "light"
        ThemeChoice.Dark -> "dark"
    }

enum class SchemeKind { System, Light, Dark, MonetSystem, MonetLight, MonetDark }

enum class BarSurface { Solid, Blur, Glass }

data class EffectiveAppearance(
    val scheme: SchemeKind,
    val monet: Boolean,
    val blur: Boolean,
    val floatingBar: Boolean,
    val glass: Boolean,
    val monetNote: String?,
    val blurNote: String?,
    val glassNote: String?,
)

object AppearancePolicy {
    fun effective(raw: Appearance, sdk: Int): EffectiveAppearance {
        val monet = raw.monet && !raw.customBackground && sdk >= Appearance.MONET_SDK
        val blur = raw.blur && sdk >= Appearance.BLUR_SDK
        val floating = raw.floatingBar
        val glass = raw.liquidGlass && sdk >= Appearance.GLASS_SDK
        return EffectiveAppearance(
            scheme = scheme(raw.choice, monet),
            monet = monet,
            blur = blur,
            floatingBar = floating,
            glass = glass,
            monetNote = when {
                sdk < Appearance.MONET_SDK -> "需要 Android 12"
                raw.customBackground -> "自定义背景时不用系统色"
                else -> null
            },
            blurNote = if (sdk >= Appearance.BLUR_SDK) null else "需要 Android 13",
            glassNote = if (sdk >= Appearance.GLASS_SDK) null else "需要 Android 13",
        )
    }

    fun scheme(choice: ThemeChoice, monet: Boolean): SchemeKind = when (choice) {
        ThemeChoice.System -> if (monet) SchemeKind.MonetSystem else SchemeKind.System
        ThemeChoice.Light -> if (monet) SchemeKind.MonetLight else SchemeKind.Light
        ThemeChoice.Dark -> if (monet) SchemeKind.MonetDark else SchemeKind.Dark
    }

    fun barSurface(place: ShellPlace, raw: Appearance, sdk: Int): BarSurface {
        val effect = effective(raw, sdk)
        return when (place.tab) {
            MainTab.Play, MainTab.Resources, MainTab.Settings -> when {
                effect.glass -> BarSurface.Glass
                effect.blur -> BarSurface.Blur
                else -> BarSurface.Solid
            }
        }
    }

    fun recordsBackdrop(surface: BarSurface): Boolean = surface == BarSurface.Blur || surface == BarSurface.Glass

    /**
     * Play page, when blur or liquid glass is actually available.
     * The bar is a translucent veil over the TextureView. It does not sample
     * the video into a backdrop, and it is not the catalog refraction path.
     */
    fun showsVideoThrough(raw: Appearance, sdk: Int): Boolean {
        val effect = effective(raw, sdk)
        return effect.blur || effect.glass
    }

    /**
     * What the bar actually draws. Below Android 13 this is a solid fill:
     * the app does not run its own shader in place of miuix-blur.
     */
    fun barChain(surface: BarSurface, sdk: Int, hasBackdrop: Boolean): String = when (surface) {
        BarSurface.Solid -> "solid"
        BarSurface.Glass -> when {
            sdk < Appearance.GLASS_SDK -> "fallback-api"
            !hasBackdrop -> "fallback-solid"
            else -> "miuix-glass"
        }
        BarSurface.Blur -> when {
            sdk < Appearance.BLUR_SDK -> "fallback-api"
            !hasBackdrop -> "fallback-solid"
            else -> "miuix-blur"
        }
    }
}

enum class ShellPresence { Cover, Parked }

data class ShellSlidePlan(
    val translationX: Float,
    val presence: ShellPresence,
    val animateToX: Float?,
    val durationMs: Long,
)

object ShellMotion {
    const val ENTER_MS = 320L
    const val EXIT_MS = 260L

    fun animates(durationScale: Float): Boolean = durationScale > 0f

    fun travelPx(widthPx: Int): Float = widthPx.coerceAtLeast(1).toFloat()

    /**
     * Full-width slide of the catalog shell across the player.
     * A parked shell sits off-screen so the next enter starts from the far side
     * instead of popping on. [visible] is the shell's current drawn state.
     *
     * [ShellSlidePlan.durationMs] is the old tween budget. [ShellSlideDriver]
     * does not read it. The motion is [MotionPace]'s catalog spring.
     */
    fun slide(
        onCatalog: Boolean,
        slide: Boolean,
        durationScale: Float,
        widthPx: Int,
        translationX: Float,
        visible: Boolean,
    ): ShellSlidePlan {
        val travel = travelPx(widthPx)
        if (!slide || !animates(durationScale)) {
            return ShellSlidePlan(
                translationX = if (onCatalog) 0f else travel,
                presence = if (onCatalog) ShellPresence.Cover else ShellPresence.Parked,
                animateToX = null,
                durationMs = 0L,
            )
        }
        val scale = durationScale.coerceAtLeast(0f)
        if (onCatalog) {
            val start = if (visible) translationX else travel
            return ShellSlidePlan(
                translationX = start,
                presence = ShellPresence.Cover,
                animateToX = 0f,
                durationMs = (ENTER_MS * scale).toLong().coerceAtLeast(1L),
            )
        }
        if (!visible) {
            return ShellSlidePlan(travel, ShellPresence.Parked, null, 0L)
        }
        return ShellSlidePlan(
            translationX = translationX,
            presence = ShellPresence.Cover,
            animateToX = travel,
            durationMs = (EXIT_MS * scale).toLong().coerceAtLeast(1L),
        )
    }

    fun park(widthPx: Int): ShellSlidePlan = ShellSlidePlan(
        translationX = travelPx(widthPx),
        presence = ShellPresence.Parked,
        animateToX = null,
        durationMs = 0L,
    )
}

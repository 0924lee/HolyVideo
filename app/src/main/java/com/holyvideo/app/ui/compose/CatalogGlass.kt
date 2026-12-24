package com.holyvideo.app.ui.compose

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.glass.GlassCard
import top.yukonga.miuix.kmp.glass.GlassCardDefaults
import top.yukonga.miuix.kmp.glass.GlassTopAppBar
import top.yukonga.miuix.kmp.glass.glassPanel
import top.yukonga.miuix.kmp.glass.glassPress
import top.yukonga.miuix.kmp.material.GlassDefaults
import top.yukonga.miuix.kmp.material.GlassShape
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * Backdrop recorded from the fixed catalog wash only.
 * Page glass and cards read this. The self-built bar reads the shell layer instead.
 */
internal val LocalCatalogPageBackdrop = staticCompositionLocalOf<Backdrop?> { null }
internal val LocalCatalogLightweightPanels = staticCompositionLocalOf { false }

/**
 * Backdrop recorded from one page's scrolling content, including the page plate.
 * [GlassTopAppBar] samples this. It is not the shell layer the bar samples.
 */
internal val LocalCatalogContentBackdrop = staticCompositionLocalOf<Backdrop?> { null }

/**
 * Custom background draws no full-page glass and no solid plate.
 * Each catalog page paints [LocalCatalogWash] itself, so a child covers the
 * parent page that stays composed underneath. About does not read this.
 */
internal val LocalCatalogBarePage = staticCompositionLocalOf { false }

/**
 * The picture and opacity already drawn by the shell wash.
 * Catalog pages paint the same pair. They do not read the file again.
 * Play and about do not read this.
 */
internal data class CatalogWashPaint(
    val image: ImageBitmap? = null,
    val photo: Float = 1f,
)

internal val LocalCatalogWash = staticCompositionLocalOf { CatalogWashPaint() }

@Composable
internal fun catalogPageSamplesGlass(): Boolean {
    return LocalCatalogPageBackdrop.current != null && isRuntimeShaderSupported()
}

/**
 * Built-in light and dark wash. It is not a wallpaper, and it is not tied to
 * the bar's Monet, blur, mini, or liquid-glass switches.
 * Top and bottom match, so a missed edge is not a different colour from the
 * other side. The middle stop is what the glass refracts.
 *
 * A custom picture is drawn on top of that gradient. [photo] is 0 to hide the
 * picture and 1 to cover the gradient. The gradient stays opaque either way,
 * so the top bar, cards, and bar still sample a filled layer. The picture is
 * center-cropped. This does not rewrite the stored file. The play page and
 * the about page do not use this wash.
 */
@Composable
internal fun CatalogWash(image: ImageBitmap? = null, photo: Float = 1f) {
    if (image == null) {
        CatalogGradient()
        return
    }
    val cover = photo.coerceIn(0f, 1f)
    Box(Modifier.fillMaxSize()) {
        CatalogGradient()
        if (cover > 0f) {
            Image(
                bitmap = image,
                contentDescription = null,
                modifier = Modifier.fillMaxSize().graphicsLayer { alpha = cover },
                contentScale = ContentScale.Crop,
            )
        }
    }
}

@Composable
private fun CatalogGradient() {
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(CatalogWashTone.gradient(catalogWashDark()))))
}

/**
 * Settings and the other catalog pages paint this wash, then glass on top.
 * Miuix's own dark background is a flat neutral gray, so a sheet that fills
 * with [top.yukonga.miuix.kmp.theme.Colors.background] never matches the page.
 */
internal object CatalogWashTone {
    val darkEdge = Color(0xFF152033)
    val darkMiddle = Color(0xFF2A2438)
    val lightEdge = Color(0xFFC5D9EE)
    val lightMiddle = Color(0xFFF7F4EE)

    fun gradient(dark: Boolean): List<Color> = if (dark) {
        listOf(darkEdge, darkMiddle, darkEdge)
    } else {
        listOf(lightEdge, lightMiddle, lightEdge)
    }

    /** Opaque sheet plate in the same family as the wash ends. */
    fun plate(dark: Boolean): Color = if (dark) darkEdge else lightEdge

    /**
     * Group on [plate]. Dark lifts the wash toward the veiled cards on settings.
     * Light uses the warm middle stop, which sits on the cool edge.
     */
    fun card(dark: Boolean): Color = if (dark) {
        Color(
            red = (darkEdge.red + 0.10f).coerceIn(0f, 1f),
            green = (darkEdge.green + 0.10f).coerceIn(0f, 1f),
            blue = (darkEdge.blue + 0.12f).coerceIn(0f, 1f),
        )
    } else {
        lightMiddle
    }
}

@Composable
internal fun catalogWashDark(): Boolean = MiuixTheme.colorScheme.background.luminance() < 0.5f

/**
 * The page glass on 1.7.73 left a raw wash strip along the top and the start
 * edge, about 16dp on a 1440-wide screen. Draw the effect past that edge so
 * the strip falls outside the page.
 */
private fun Modifier.overscanGlass(edge: androidx.compose.ui.unit.Dp): Modifier = layout { measurable, constraints ->
    val extra = edge.roundToPx()
    val width = constraints.maxWidth
    val height = constraints.maxHeight
    if (width == Constraints.Infinity || height == Constraints.Infinity) {
        val placeable = measurable.measure(constraints)
        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    } else {
        val placeable = measurable.measure(
            Constraints.fixed(width + extra * 2, height + extra * 2),
        )
        layout(width, height) { placeable.place(-extra, -extra) }
    }
}

/**
 * Miuix 0.9.5-rc01 trims a panel's blur padding on any side that reaches the
 * backdrop's left or top edge, but the glass shader still places the panel at
 * the full padding inside that recording. The rim and refraction band then
 * land one padding to the right of (or below) the real edge, inside the clip.
 * With no reported bounds the padding stays even and the two agree. Blur
 * samples past the recorded wash read as transparent, which the shader already
 * discounts.
 */
@Stable
private class UnboundedBackdrop(private val source: Backdrop) : Backdrop {
    override val isCoordinatesDependent: Boolean get() = source.isCoordinatesDependent
    override val offsetResidualX: Float get() = source.offsetResidualX
    override val offsetResidualY: Float get() = source.offsetResidualY

    override fun DrawScope.drawBackdrop(
        density: Density,
        coordinates: LayoutCoordinates?,
        layerBlock: (GraphicsLayerScope.() -> Unit)?,
        downscaleFactor: Float,
    ) {
        with(source) { drawBackdrop(density, coordinates, layerBlock, downscaleFactor) }
    }
}

@Composable
private fun rememberUnboundedBackdrop(backdrop: Backdrop): Backdrop = remember(backdrop) { UnboundedBackdrop(backdrop) }

/**
 * Full-page glass over the wash. No shadow: the page is not a floating card.
 * [GlassDefaults.style] follows the theme. The default style is the light one,
 * which turned a dark page into a pale blue panel.
 */
@Composable
internal fun Modifier.catalogPageGlass(backdrop: Backdrop): Modifier {
    val dark = MiuixTheme.colorScheme.background.luminance() < 0.5f
    return this.overscanGlass(24.dp).glassPanel(
        backdrop = rememberUnboundedBackdrop(backdrop),
        shape = GlassShape(0.dp),
        style = GlassDefaults.style(dark),
        shadow = null,
        shading = true,
    )
}

/**
 * Translucent group used on the glass pages. No whole-card click and no sink:
 * the rows inside own toggles, sliders, and dropdowns.
 * Without a page backdrop this stays the existing solid [GroupCard].
 */
@Composable
internal fun CatalogGlassCard(
    modifier: Modifier = Modifier.fillMaxWidth(),
    content: @Composable ColumnScope.() -> Unit,
) {
    if (!catalogPageSamplesGlass()) {
        GroupCard(modifier, content)
        return
    }
    GlassCard(modifier = modifier, content = content)
}

/**
 * The resource card and source shortcuts share the 1.7.75 card treatment:
 * draw the square, shadowless glass past the edge so the shader margin is
 * outside the single rounded clip used for both glass and children.
 */
@Composable
internal fun CatalogGlassPanel(
    modifier: Modifier = Modifier.fillMaxWidth(),
    cornerRadius: androidx.compose.ui.unit.Dp = GlassCardDefaults.CornerRadius,
    press: InteractionSource? = null,
    lightweight: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val backdrop = LocalCatalogPageBackdrop.current
    if ((lightweight || LocalCatalogLightweightPanels.current) && !LocalCatalogBarePage.current) {
        val dark = catalogWashDark()
        val shape = RoundedCornerShape(cornerRadius)
        val surfaceFill = if (dark) {
            CatalogWashTone.card(true).copy(alpha = 0.78f)
        } else {
            Color.White.copy(alpha = 0.76f)
        }
        val rim = if (dark) Color.White.copy(alpha = 0.08f) else Color.White.copy(alpha = 0.65f)
        Box(
            modifier
                .then(if (press != null) Modifier.glassPress(press) else Modifier)
                .clip(shape)
                .background(surfaceFill)
                .border(0.6.dp, rim, shape),
        ) {
            Column(Modifier.fillMaxWidth(), content = content)
        }
        return
    }
    if (backdrop == null || !isRuntimeShaderSupported()) {
        GroupCard(modifier, content)
        return
    }
    val dark = catalogWashDark()
    val sample = rememberUnboundedBackdrop(backdrop)
    Box(
        modifier
            .then(if (press != null) Modifier.glassPress(press) else Modifier)
            .clip(RoundedCornerShape(cornerRadius)),
    ) {
        Box(
            Modifier.matchParentSize().overscanGlass(16.dp).glassPanel(
                backdrop = sample,
                shape = GlassShape(0.dp),
                style = GlassDefaults.style(dark),
                shadow = null,
                shading = true,
            ),
        )
        Column(Modifier.fillMaxWidth(), content = content)
    }
}

/**
 * Official glass header for the resource, settings, theme, and import pages.
 * Compact title. Horizontal cutout and navigation insets stay off: ColorOS
 * reports a right inset that left a full-height wash strip. The top system
 * inset is still applied by the bar. [backdrop] is the scrolling page, so
 * content can show through the progressive blur. It is not the bar's layer.
 */
@Composable
internal fun CatalogGlassHeader(
    title: String,
    scrolled: Boolean,
    backdrop: Backdrop?,
    navigationIcon: (@Composable () -> Unit)?,
    actions: @Composable RowScope.() -> Unit,
    modifier: Modifier = Modifier,
) {
    val dark = MiuixTheme.colorScheme.background.luminance() < 0.5f
    val sample = backdrop ?: LocalCatalogPageBackdrop.current
    GlassTopAppBar(
        title = title,
        isContentScrolled = scrolled,
        expandable = false,
        progressiveBlur = sample != null && isRuntimeShaderSupported(),
        backdrop = sample,
        // Keep rc01 progressive band overhang; rc06 default is 10.dp.
        bandOverhang = 32.dp,
        style = GlassDefaults.style(dark),
        defaultWindowInsetsPadding = false,
        modifier = modifier,
        navigationIcon = { navigationIcon?.invoke() },
        actions = actions,
    )
}

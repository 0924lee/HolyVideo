package com.holyvideo.app.ui.compose

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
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
 * Official glass reads this. The self-built bar reads the shell layer instead.
 */
internal val LocalCatalogPageBackdrop = staticCompositionLocalOf<Backdrop?> { null }

@Composable
internal fun catalogPageSamplesGlass(): Boolean {
    return LocalCatalogPageBackdrop.current != null && isRuntimeShaderSupported()
}

/**
 * Built-in light and dark wash. It is not a wallpaper, and it is not tied to
 * the bar's Monet, blur, floating, or liquid-glass switches.
 * Top and bottom match, so a missed edge is not a different colour from the
 * other side. The middle stop is what the glass refracts.
 */
@Composable
internal fun CatalogWash() {
    val dark = MiuixTheme.colorScheme.background.luminance() < 0.5f
    val colors = if (dark) {
        listOf(Color(0xFF152033), Color(0xFF2A2438), Color(0xFF152033))
    } else {
        listOf(Color(0xFFC5D9EE), Color(0xFFF7F4EE), Color(0xFFC5D9EE))
    }
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(colors)))
}

/**
 * The page glass on 1.7.73 left a raw wash strip along the top and the start
 * edge, about 16dp on a 1440-wide screen. Draw the effect past that edge so
 * the strip falls outside the page.
 */
private fun Modifier.coverPageEdge(): Modifier = layout { measurable, constraints ->
    val extra = 24.dp.roundToPx()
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
 * Full-page glass over the wash. No shadow: the page is not a floating card.
 * [GlassDefaults.style] follows the theme. The default style is the light one,
 * which turned a dark page into a pale blue panel.
 */
@Composable
internal fun Modifier.catalogPageGlass(backdrop: Backdrop): Modifier {
    val dark = MiuixTheme.colorScheme.background.luminance() < 0.5f
    return this.coverPageEdge().glassPanel(
        backdrop = backdrop,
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
internal fun CatalogGlassCard(content: @Composable ColumnScope.() -> Unit) {
    if (!catalogPageSamplesGlass()) {
        GroupCard(content)
        return
    }
    GlassCard(modifier = Modifier.fillMaxWidth(), content = content)
}

/**
 * Resource card body. Samples the page wash.
 * [press] drives the official glass press on the play targets only.
 *
 * The glass is drawn a little larger than the card and clipped to one rounded
 * rectangle. On 1.7.74 the effect sat inside the layout, so the start corner
 * stayed empty and jagged and the end edge showed a vertical band.
 */
@Composable
internal fun CatalogGlassPanel(
    press: InteractionSource?,
    content: @Composable ColumnScope.() -> Unit,
) {
    val backdrop = LocalCatalogPageBackdrop.current
    if (backdrop == null || !isRuntimeShaderSupported()) {
        GroupCard(content)
        return
    }
    val dark = MiuixTheme.colorScheme.background.luminance() < 0.5f
    val corner = GlassCardDefaults.CornerRadius
    Box(
        Modifier
            .fillMaxWidth()
            .then(if (press != null) Modifier.glassPress(press) else Modifier)
            .clip(RoundedCornerShape(corner)),
    ) {
        Box(
            Modifier
                .matchParentSize()
                .coverCardEdge()
                .glassPanel(
                    backdrop = backdrop,
                    shape = GlassShape(0.dp),
                    style = GlassDefaults.style(dark),
                    shadow = null,
                    shading = true,
                ),
        )
        Column(Modifier.fillMaxWidth(), content = content)
    }
}

/** Pulls the card glass past the clipped edge so the shader margin is not visible. */
private fun Modifier.coverCardEdge(): Modifier = layout { measurable, constraints ->
    val extra = 16.dp.roundToPx()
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
 * Official glass header for the resource, settings, and import pages.
 * It samples the wash backdrop, not the bar's layer.
 */
@Composable
internal fun CatalogGlassHeader(
    title: String,
    scrolled: Boolean,
    insets: Boolean,
    navigationIcon: (@Composable () -> Unit)?,
    actions: @Composable RowScope.() -> Unit,
    modifier: Modifier = Modifier,
) {
    val dark = MiuixTheme.colorScheme.background.luminance() < 0.5f
    GlassTopAppBar(
        title = title,
        isContentScrolled = scrolled,
        expandable = false,
        backdrop = LocalCatalogPageBackdrop.current,
        style = GlassDefaults.style(dark),
        defaultWindowInsetsPadding = insets,
        modifier = modifier,
        navigationIcon = { navigationIcon?.invoke() },
        actions = actions,
    )
}

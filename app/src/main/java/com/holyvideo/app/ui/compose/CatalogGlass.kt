package com.holyvideo.app.ui.compose

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.glass.GlassCard
import top.yukonga.miuix.kmp.glass.GlassCardDefaults
import top.yukonga.miuix.kmp.glass.glassPanel
import top.yukonga.miuix.kmp.glass.glassPress
import top.yukonga.miuix.kmp.material.GlassShape
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * Backdrop recorded from the fixed catalog wash only.
 * Official glass reads this. The self-built bar never does.
 */
internal val LocalCatalogPageBackdrop = staticCompositionLocalOf<Backdrop?> { null }

@Composable
internal fun catalogPageSamplesGlass(): Boolean {
    return LocalCatalogPageBackdrop.current != null && isRuntimeShaderSupported()
}

/**
 * Built-in light and dark wash. It is not a wallpaper, and it is not tied to
 * the bar's Monet, blur, floating, or liquid-glass switches.
 */
@Composable
internal fun CatalogWash() {
    val dark = MiuixTheme.colorScheme.background.luminance() < 0.5f
    val colors = if (dark) {
        listOf(Color(0xFF1B2838), Color(0xFF12141C), Color(0xFF2C2230))
    } else {
        listOf(Color(0xFFE4F0FA), Color(0xFFF6F3EE), Color(0xFFD5E4F4))
    }
    Box(Modifier.fillMaxSize().background(Brush.linearGradient(colors)))
}

/** Full-page glass over the wash. No shadow: the page is not a floating card. */
internal fun Modifier.catalogPageGlass(backdrop: Backdrop): Modifier = glassPanel(
    backdrop = backdrop,
    shape = GlassShape(0.dp),
    shadow = null,
    shading = true,
)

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
 * Resource card body. Samples the page wash, not the bar's placeholder.
 * [press] drives the official glass press on the play targets only.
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
    Column(
        Modifier
            .fillMaxWidth()
            .then(if (press != null) Modifier.glassPress(press) else Modifier)
            .glassPanel(
                backdrop = backdrop,
                shape = GlassShape(GlassCardDefaults.CornerRadius),
                shading = true,
            ),
        content = content,
    )
}

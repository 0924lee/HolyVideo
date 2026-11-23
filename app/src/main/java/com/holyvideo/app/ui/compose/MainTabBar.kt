package com.holyvideo.app.ui.compose

import android.graphics.RuntimeShader
import android.os.Build
import android.provider.Settings
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.holyvideo.app.shell.BarSurface
import com.holyvideo.app.shell.FloatingBarSpec
import com.holyvideo.app.shell.MainTab
import com.holyvideo.app.shell.ShellMotion
import com.holyvideo.app.shell.ShellNavigation
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.NavigationBar
import top.yukonga.miuix.kmp.basic.NavigationBarDefaults
import top.yukonga.miuix.kmp.basic.NavigationBarItem
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun MainTabBar(
    selected: MainTab,
    floating: Boolean,
    surface: BarSurface,
    backdrop: GraphicsLayer?,
    pageOrigin: Offset,
    onSelect: (MainTab) -> Unit,
    onHeight: (Int) -> Unit,
    indicator: Float = ShellNavigation.tabs.indexOf(selected).coerceAtLeast(0).toFloat(),
    modifier: Modifier = Modifier,
) {
    val motion = ShellMotion.animates(animatorScale())
    val overVideo = surface == BarSurface.VideoScrim
    if (floating) {
        FloatingTabs(
            selected = selected,
            indicator = indicator,
            surface = surface,
            backdrop = backdrop,
            pageOrigin = pageOrigin,
            motion = motion,
            overVideo = overVideo,
            onSelect = onSelect,
            onHeight = onHeight,
            modifier = modifier,
        )
    } else {
        DockedTabs(
            selected = selected,
            overVideo = overVideo,
            surface = surface,
            backdrop = backdrop,
            pageOrigin = pageOrigin,
            onSelect = onSelect,
            onHeight = onHeight,
            modifier = modifier,
        )
    }
}

@Composable
private fun FloatingTabs(
    selected: MainTab,
    indicator: Float,
    surface: BarSurface,
    backdrop: GraphicsLayer?,
    pageOrigin: Offset,
    motion: Boolean,
    overVideo: Boolean,
    onSelect: (MainTab) -> Unit,
    onHeight: (Int) -> Unit,
    modifier: Modifier,
) {
    val colors = MiuixTheme.colorScheme
    val highlight by animateFloatAsState(
        targetValue = indicator.coerceIn(0f, (ShellNavigation.tabs.size - 1).toFloat()),
        animationSpec = if (motion) spring(dampingRatio = 0.82f, stiffness = 380f) else snap(),
        label = "tab-highlight",
    )
    val shape = CircleShape
    val card = GroupedSurface.card(colors)
    val frosted = surface == BarSurface.Blur || surface == BarSurface.Glass
    val fill = when {
        overVideo -> Color.Black.copy(alpha = 0.62f)
        frosted -> card.copy(alpha = 0.40f)
        else -> card
    }
    val nav = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val gap = FloatingBarSpec.bottomGapDp(if (nav > 0.dp) 1 else 0).dp
    val pill = if (overVideo) {
        Color.White.copy(alpha = 0.18f)
    } else if (card.red + card.green + card.blue > 1.5f) {
        colors.surfaceContainerHigh
    } else {
        colors.surfaceContainerHighest
    }
    Column(
        modifier
            .fillMaxWidth()
            .onSizeChanged { onHeight(it.height) }
            .padding(start = FloatingBarSpec.SIDE_DP.dp, end = FloatingBarSpec.SIDE_DP.dp, bottom = nav + gap),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(FloatingBarSpec.CAPSULE_DP.dp)
                .shadow(elevation = 10.dp, shape = shape, clip = false)
                .clip(shape)
                .backdrop(surface, backdrop, pageOrigin)
                .background(fill)
                .border(
                    1.dp,
                    Color.White.copy(alpha = if (surface == BarSurface.Glass) 0.35f else 0.10f),
                    shape,
                ),
        ) {
            Box(Modifier.fillMaxWidth().fillMaxHeight()) {
                BoxWithConstraints(Modifier.matchParentSize()) {
                    val item = maxWidth / ShellNavigation.tabs.size
                    Box(
                        Modifier
                            .offset(x = item * highlight)
                            .width(item)
                            .fillMaxHeight()
                            .padding(4.dp)
                            .background(pill, CircleShape),
                    )
                }
                Row(Modifier.fillMaxWidth().fillMaxHeight().selectableGroup()) {
                    ShellNavigation.tabs.forEach { tab ->
                        TabChip(
                            tab = tab,
                            selected = tab == selected,
                            overVideo = overVideo,
                            motion = motion,
                            onClick = { onSelect(tab) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TabChip(
    tab: MainTab,
    selected: Boolean,
    overVideo: Boolean,
    motion: Boolean,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    val colors = MiuixTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.92f else 1f,
        animationSpec = if (motion) spring(dampingRatio = 0.7f, stiffness = 600f) else snap(),
        label = "tab-press",
    )
    val idle = if (overVideo) Color.White else colors.onSurface
    val labelColor = if (selected) idle else idle.copy(alpha = if (overVideo) 0.82f else 0.62f)
    Column(
        modifier
            .heightIn(min = 48.dp)
            .selectable(
                selected = selected,
                onClick = onClick,
                role = Role.Tab,
                interactionSource = interaction,
                indication = null,
            )
            .padding(vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                tabIcon(tab),
                contentDescription = ShellNavigation.label(tab),
                modifier = Modifier.size(24.dp).graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                },
                tint = labelColor,
            )
        }
        Text(
            ShellNavigation.label(tab),
            color = labelColor,
            style = MiuixTheme.textStyles.footnote2,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun DockedTabs(
    selected: MainTab,
    overVideo: Boolean,
    surface: BarSurface,
    backdrop: GraphicsLayer?,
    pageOrigin: Offset,
    onSelect: (MainTab) -> Unit,
    onHeight: (Int) -> Unit,
    modifier: Modifier,
) {
    val colors = MiuixTheme.colorScheme
    val bar = when {
        overVideo -> Color.Black.copy(alpha = 0.86f)
        surface == BarSurface.Blur -> colors.surface.copy(alpha = 0.55f)
        else -> colors.surface
    }
    val selectedColor = if (overVideo) Color.White else colors.primary
    val idle = if (overVideo) Color.White.copy(alpha = 0.72f) else colors.onSurface
    NavigationBar(
        modifier = modifier
            .onSizeChanged { onHeight(it.height) }
            .backdrop(surface, backdrop, pageOrigin),
        color = bar,
        showDivider = !overVideo,
        content = {
            ShellNavigation.tabs.forEach { tab ->
                NavigationBarItem(
                    selected = tab == selected,
                    onClick = { onSelect(tab) },
                    icon = tabIcon(tab),
                    label = ShellNavigation.label(tab),
                    colors = NavigationBarDefaults.navigationBarItemColors(
                        selectedContentColor = selectedColor,
                        unselectedContentColor = idle,
                    ),
                )
            }
        },
    )
}

private fun tabIcon(tab: MainTab): ImageVector = when (tab) {
    MainTab.Play -> HolyIcons.Play
    MainTab.Resources -> HolyIcons.Resources
    MainTab.Settings -> HolyIcons.Settings
}

@Composable
private fun animatorScale(): Float {
    val resolver = LocalContext.current.contentResolver
    return remember {
        runCatching { Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE) }.getOrDefault(1f)
    }
}

@Composable
private fun Modifier.backdrop(surface: BarSurface, layer: GraphicsLayer?, pageOrigin: Offset): Modifier {
    if (layer == null || (surface != BarSurface.Blur && surface != BarSurface.Glass)) return this
    var barOrigin by remember { mutableStateOf(Offset.Zero) }
    return this
        .onPlaced { barOrigin = it.positionInRoot() }
        .drawBehind {
            val effect = if (surface == BarSurface.Glass && Build.VERSION.SDK_INT >= 33) {
                glassOrBlur(size.width, size.height)
            } else {
                BlurEffect(36f, 36f, TileMode.Clamp)
            }
            val shiftX = barOrigin.x - pageOrigin.x
            val shiftY = barOrigin.y - pageOrigin.y
            clipRect {
                translate(left = -shiftX, top = -shiftY) {
                    layer.renderEffect = effect
                    drawLayer(layer)
                    layer.renderEffect = null
                }
            }
        }
}

private fun glassOrBlur(width: Float, height: Float): androidx.compose.ui.graphics.RenderEffect {
    if (Build.VERSION.SDK_INT < 33 || width <= 1f || height <= 1f) {
        return BlurEffect(22f, 22f, TileMode.Clamp)
    }
    return try {
        val blur = android.graphics.RenderEffect.createBlurEffect(18f, 18f, android.graphics.Shader.TileMode.CLAMP)
        val shader = RuntimeShader(GLASS_SHADER)
        shader.setFloatUniform("size", width, height)
        val refract = android.graphics.RenderEffect.createRuntimeShaderEffect(shader, "content")
        android.graphics.RenderEffect.createChainEffect(refract, blur).asComposeRenderEffect()
    } catch (_: Throwable) {
        BlurEffect(22f, 22f, TileMode.Clamp)
    }
}

// Original lens. It refracts the backdrop already recorded behind the bar.
private const val GLASS_SHADER = """
uniform shader content;
uniform float2 size;
half4 main(float2 coord) {
    float2 p = (coord / size) * 2.0 - 1.0;
    float r2 = min(dot(p, p), 1.0);
    float2 offset = p * (1.0 - r2) * 12.0;
    return content.eval(coord + offset);
}
"""

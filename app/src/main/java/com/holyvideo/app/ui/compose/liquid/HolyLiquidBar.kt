// Copyright 2026, compose-miuix-ui contributors
// SPDX-License-Identifier: Apache-2.0

package com.holyvideo.app.ui.compose.liquid

// Adapted from compose-miuix-ui example LiquidGlassNavigationBar.kt at tag v0.9.4.
// That example is adapted from Kyant0/AndroidLiquidGlass — https://github.com/Kyant0/AndroidLiquidGlass (Apache 2.0).
// HolyVideo layout only. Not taken from a GPL-3.0 manager tree.

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import com.holyvideo.app.shell.BarHit
import com.holyvideo.app.shell.FloatingBarSpec
import com.holyvideo.app.shell.MainTab
import com.holyvideo.app.shell.ShellNavigation
import com.holyvideo.app.ui.compose.ScreenLog
import com.holyvideo.app.ui.compose.tabIcon
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.BackdropEffectScope
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.blur
import top.yukonga.miuix.kmp.blur.drawBackdrop
import top.yukonga.miuix.kmp.blur.highlight.BloomStroke
import top.yukonga.miuix.kmp.blur.highlight.Highlight
import top.yukonga.miuix.kmp.blur.highlight.LightPosition
import top.yukonga.miuix.kmp.blur.highlight.LightSource
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.blur.sensor.rememberDeviceTilt
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sin

private val indicatorSpecular: Highlight = Highlight(
    width = 1.dp,
    alpha = 1f,
    style = BloomStroke(
        color = Color.White.copy(alpha = 0.12f),
        innerBlurRadius = 2.0.dp,
        primaryLight = LightSource(
            position = LightPosition(0.5f, -0.3f, -0.05f),
            color = Color.White,
            intensity = 1f,
        ),
        secondaryLight = LightSource(
            position = LightPosition(0.5f, 0.8f, -0.5f),
            color = Color.White,
            intensity = 0.4f,
        ),
        dualPeak = true,
    ),
)

private const val LIGHT_REF_X = 0.5f
private const val LIGHT_REF_Y = 0.7f
private const val GRAVITY_DIR_THRESHOLD_SQ = 0.01f
private const val GRAVITY_ANGLE_STEP_RAD = (3.0 * PI / 180.0).toFloat()

@Composable
private fun rememberQuantizedGravityAngle(): State<Float> {
    val tiltState = rememberDeviceTilt()
    return remember(tiltState) {
        derivedStateOf {
            val tilt = tiltState.value
            val magnitude = tilt.gravityX * tilt.gravityX + tilt.gravityY * tilt.gravityY
            if (magnitude > GRAVITY_DIR_THRESHOLD_SQ) {
                (atan2(tilt.gravityY, tilt.gravityX) / GRAVITY_ANGLE_STEP_RAD).roundToInt() * GRAVITY_ANGLE_STEP_RAD
            } else {
                (-PI / 2).toFloat()
            }
        }
    }
}

@Composable
private fun rememberGravityRotatedHighlight(base: Highlight, extraDegrees: Float): State<Highlight> {
    val gravityAngle = rememberQuantizedGravityAngle()
    return remember(gravityAngle, base, extraDegrees) {
        derivedStateOf {
            val baseStyle = base.style as BloomStroke
            val primary = baseStyle.primaryLight
            val rad = gravityAngle.value + (extraDegrees * PI / 180.0).toFloat()
            base.copy(
                style = baseStyle.copy(
                    primaryLight = primary.copy(
                        position = LightPosition(
                            x = LIGHT_REF_X + cos(rad),
                            y = LIGHT_REF_Y + sin(rad),
                            z = primary.position.z,
                        ),
                    ),
                ),
            )
        }
    }
}

/**
 * Vibrancy, a short blur, then a thin rim lens.
 *
 * The example uses a 24dp lens and 40dp of sampling padding. On this 64dp
 * capsule that band covers the selected pill and refracts the black letterbox
 * (the video frame is not in the view sample) into a dark bite along the top.
 * The rim stays inside an eighth of the short side, and at most 8dp.
 */
internal fun liquidRimPx(minSidePx: Float, requestedPx: Float): Float {
    if (minSidePx <= 0f || requestedPx <= 0f) return 0f
    return min(requestedPx, minSidePx * 0.125f)
}

internal fun BackdropEffectScope.liquidGlass() {
    val rim = liquidRimPx(size.minDimension, 8.dp.toPx())
    padding = maxOf(padding, rim + 2.dp.toPx())
    vibrancy()
    blur(4.dp.toPx(), 4.dp.toPx())
    lens(
        refractionHeight = rim,
        refractionAmount = rim * 0.35f,
    )
}

/** Keep a pressed pill inside the 64dp capsule. 78/56 was taller than the capsule and clipped the top. */
internal fun pillDrawScale(scale: Float): Float {
    val limit = FloatingBarSpec.CAPSULE_DP.toFloat() / FloatingBarSpec.PILL_DP.toFloat() * 0.96f
    return scale.coerceIn(0.94f, limit)
}

/** Library blur and highlight, without the example lens. */
internal fun Modifier.catalogBlur(
    backdrop: Backdrop,
    shape: Shape,
    tint: Color,
    highlight: Highlight,
    radius: Dp,
): Modifier = drawBackdrop(
    backdrop = backdrop,
    shape = { shape },
    effects = { blur(radius.toPx(), radius.toPx()) },
    highlight = { highlight },
    onDrawSurface = { drawRect(tint) },
)

/**
 * Blur fills the capsule and stops there. The card-sized glass stroke follows
 * [androidx.compose.foundation.shape.CircleShape] on a short wide capsule and
 * draws an elliptical ring plus a dirty halo. Width 0 and alpha 0 keep the
 * blurred fill without that ring. The liquid-glass specular is separate.
 */
internal val BlurFillHighlight = Highlight(width = 0.dp, alpha = 0f)

internal val BlurOnlyRadius = 16.dp

/**
 * Floating capsule using the Miuix example's glass stack.
 * Call only on API 33+ with a real [Backdrop]. Play, resources, and settings share it.
 */
@Composable
internal fun HolyLiquidCapsule(
    selected: MainTab,
    indicator: Float,
    backdrop: Backdrop,
    motion: Boolean,
    onSelect: (MainTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MiuixTheme.colorScheme
    val isDark = colors.background.luminance() < 0.5f
    val pillShape = CircleShape
    val accent = colors.primary
    val onSurface = colors.onSurface
    val tint = colors.surfaceContainer.copy(alpha = 0.4f)
    val tabs = ShellNavigation.tabs
    val last = (tabs.size - 1).toFloat()
    val tabsBackdrop = rememberLayerBackdrop()
    val density = LocalDensity.current
    val paddingPx = with(density) { FloatingBarSpec.INNER_DP.dp.toPx() }
    val isLtr = LocalLayoutDirection.current == LayoutDirection.Ltr
    val animationScope = rememberCoroutineScope()
    val onSelectUpdated by rememberUpdatedState(onSelect)
    val selectedUpdated by rememberUpdatedState(selected)
    var tabWidthPx by remember { mutableFloatStateOf(0f) }
    var totalWidthPx by remember { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    var held by remember { mutableStateOf<Float?>(null) }
    val offsetAnimation = remember { Animatable(0f) }
    val rubberBandPx = with(density) { 4.dp.toPx() }
    val panelOffset by remember(rubberBandPx, motion) {
        derivedStateOf {
            if (!motion || totalWidthPx == 0f) {
                0f
            } else {
                val fraction = (offsetAnimation.value / totalWidthPx).coerceIn(-1f, 1f)
                rubberBandPx * fraction.sign * EaseOut.transform(abs(fraction))
            }
        }
    }
    val finger = remember { FloatArray(2) }
    val slopHolder = remember { FloatArray(1) }
    slopHolder[0] = androidx.compose.ui.platform.LocalViewConfiguration.current.touchSlop
    val spot = remember { PressSpot() }
    val dampedDrag = remember(animationScope, tabs.size, isLtr) {
        DampedDragAnimation(
            animationScope = animationScope,
            initialValue = tabs.indexOf(selected).coerceAtLeast(0).toFloat(),
            valueRange = 0f..last,
            visibilityThreshold = 0.001f,
            initialScale = 1f,
            pressedScale = pillDrawScale(78f / 56f),
            canDrag = { position -> position.x in 0f..totalWidthPx },
            onDragStarted = { position ->
                finger[0] = position.x
                finger[1] = position.x
                dragging = true
                held = null
                spot.show()
                val cell = BarHit.cellIndex(position.x, tabWidthPx, totalWidthPx, paddingPx, isLtr, tabs.size)
                updateValue(cell.toFloat())
            },
            onDragStopped = {
                val target = BarHit.indexOnRelease(
                    downX = finger[0],
                    upX = finger[1],
                    slopPx = slopHolder[0],
                    tabWidthPx = tabWidthPx,
                    totalWidthPx = totalWidthPx,
                    paddingPx = paddingPx,
                    isLtr = isLtr,
                    count = tabs.size,
                    released = true,
                ) ?: tabs.indexOf(selectedUpdated).coerceAtLeast(0)
                held = target.toFloat()
                dragging = false
                spot.hide()
                onSelectUpdated(tabs[target])
                updateValue(target.toFloat())
                animationScope.launch { offsetAnimation.animateTo(0f, spring(1f, 300f, 0.5f)) }
            },
            onDragCancelled = {
                dragging = false
                held = null
                spot.hide()
                updateValue(tabs.indexOf(selectedUpdated).coerceAtLeast(0).toFloat())
                animationScope.launch { offsetAnimation.animateTo(0f, spring(1f, 300f, 0.5f)) }
            },
            onDrag = { _, dragAmount ->
                if (tabWidthPx > 0f && dragAmount.x != 0f) {
                    finger[1] += dragAmount.x
                    val fraction = BarHit.pointerIndex(
                        finger[1],
                        tabWidthPx,
                        totalWidthPx,
                        paddingPx,
                        isLtr,
                        tabs.size,
                    )
                    updateValue(fraction)
                    animationScope.launch { offsetAnimation.snapTo(offsetAnimation.value + dragAmount.x) }
                }
            },
        )
    }
    val interactiveHighlight = remember(animationScope, isLtr, dampedDrag) {
        InteractiveHighlight(animationScope) { layerSize, _ ->
            val x = if (isLtr) {
                (dampedDrag.value + 0.5f) * tabWidthPx + panelOffset
            } else {
                layerSize.width - (dampedDrag.value + 0.5f) * tabWidthPx + panelOffset
            }
            Offset(x, layerSize.height / 2f)
        }
    }
    spot.highlight = interactiveHighlight
    val baseHighlight = rememberGravityRotatedHighlight(indicatorSpecular, extraDegrees = -45f)
    val pillHighlight = rememberGravityRotatedHighlight(indicatorSpecular, extraDegrees = 90f)
    val combined = rememberCombinedBackdrop(backdrop, tabsBackdrop)
    val shown = when {
        motion && dragging -> dampedDrag.value
        held != null -> held ?: indicator
        else -> indicator
    }.coerceIn(0f, last)
    LaunchedEffect(indicator, held) {
        val pin = held ?: return@LaunchedEffect
        if (abs(indicator - pin) < 0.08f) held = null
    }
    LaunchedEffect(Unit) { ScreenLog.action("bar-chain", "miuix-glass") }
    val press = if (motion) dampedDrag.pressProgress else 0f
    val iconScale = lerp(1f, 1.2f, press)
    Box(modifier.height(FloatingBarSpec.CAPSULE_DP.dp)) {
        Row(
            modifier = Modifier
                .selectableGroup()
                .onSizeChanged { size ->
                    totalWidthPx = size.width.toFloat()
                    tabWidthPx = ((totalWidthPx - paddingPx * 2f) / tabs.size).coerceAtLeast(0f)
                }
                .graphicsLayer { translationX = panelOffset }
                .drawBackdrop(
                    backdrop = backdrop,
                    shape = { pillShape },
                    effects = { liquidGlass() },
                    highlight = { baseHighlight.value.copy(alpha = 0.75f) },
                    layerBlock = {
                        if (motion) {
                            val width = size.width.coerceAtLeast(1f)
                            val scale = lerp(1f, 1f + 16.dp.toPx() / width, dampedDrag.pressProgress)
                            scaleX = scale
                            scaleY = 1f
                        }
                    },
                    onDrawSurface = { drawRect(tint) },
                )
                .then(
                    if (motion) {
                        interactiveHighlight.modifier.then(dampedDrag.modifier)
                    } else {
                        Modifier
                    },
                )
                .height(FloatingBarSpec.CAPSULE_DP.dp)
                .padding(FloatingBarSpec.INNER_DP.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            tabs.forEachIndexed { index, tab ->
                TabFace(
                    tab = tab,
                    color = onSurface,
                    selected = tab == selected,
                    scale = iconScale,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    onClick = if (motion) {
                        null
                    } else {
                        { onSelect(tab) }
                    },
                    onActivate = {
                        onSelectUpdated(tab)
                        if (motion) dampedDrag.animateToValue(index.toFloat())
                    },
                )
            }
        }
        Row(
            modifier = Modifier
                .clearAndSetSemantics {}
                .alpha(0f)
                .layerBackdrop(tabsBackdrop)
                .graphicsLayer { translationX = panelOffset }
                .drawBackdrop(
                    backdrop = backdrop,
                    shape = { pillShape },
                    effects = { liquidGlass() },
                    onDrawSurface = { drawRect(tint) },
                )
                .then(if (motion) interactiveHighlight.modifier else Modifier)
                .height(FloatingBarSpec.PILL_DP.dp)
                .padding(horizontal = FloatingBarSpec.INNER_DP.dp)
                .align(Alignment.CenterStart),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            tabs.forEach { tab ->
                TabFace(
                    tab = tab,
                    color = accent,
                    selected = false,
                    scale = 1f,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    onClick = null,
                    onActivate = {},
                )
            }
        }
        if (tabWidthPx > 0f) {
            Box(
                modifier = Modifier
                    .padding(horizontal = FloatingBarSpec.INNER_DP.dp)
                    .graphicsLayer {
                        val offset = shown * tabWidthPx
                        translationX = if (isLtr) offset + panelOffset else -offset + panelOffset
                    }
                    .drawBackdrop(
                        backdrop = combined,
                        shape = { pillShape },
                        effects = {
                            lens(
                                refractionHeight = 10.dp.toPx() * press,
                                refractionAmount = 14.dp.toPx() * press,
                                depthEffect = true,
                                chromaticAberration = 0.5f,
                            )
                        },
                        highlight = { pillHighlight.value.copy(alpha = press) },
                        layerBlock = {
                            if (motion) {
                                val velocity = dampedDrag.velocity / 10f
                                val rawX = dampedDrag.scaleX / (1f - (velocity * 0.75f).coerceIn(-0.2f, 0.2f))
                                val rawY = dampedDrag.scaleY * (1f - (velocity * 0.25f).coerceIn(-0.2f, 0.2f))
                                scaleX = pillDrawScale(rawX)
                                scaleY = pillDrawScale(rawY)
                            }
                        },
                        onDrawSurface = {
                            drawRect(
                                color = if (!isDark) Color.Black.copy(alpha = 0.1f) else Color.White.copy(alpha = 0.1f),
                                alpha = 1f - press,
                            )
                            drawRect(Color.Black.copy(alpha = 0.03f * press))
                        },
                    )
                    .innerShadow(shape = pillShape) {
                        InnerShadow(
                            radius = 8.dp * press,
                            color = Color.Black.copy(alpha = 0.15f),
                            alpha = press,
                        )
                    }
                    .height(FloatingBarSpec.PILL_DP.dp)
                    .width(with(density) { tabWidthPx.toDp() })
                    .align(Alignment.CenterStart),
            )
        }
    }
}

private class PressSpot {
    var highlight: InteractiveHighlight? = null
    fun show() { highlight?.showPress() }
    fun hide() { highlight?.releasePress() }
}

@Composable
internal fun TabFace(
    tab: MainTab,
    color: Color,
    selected: Boolean,
    scale: Float,
    modifier: Modifier,
    onClick: (() -> Unit)?,
    onActivate: () -> Unit,
) {
    Column(
        modifier
            .semantics(mergeDescendants = true) {
                this.selected = selected
                role = Role.Tab
                onClick {
                    onActivate()
                    true
                }
            }
            .then(if (onClick != null) Modifier.clickable(role = Role.Tab, onClick = onClick) else Modifier)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            },
        verticalArrangement = Arrangement.spacedBy(FloatingBarSpec.LABEL_GAP_DP.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            tabIcon(tab),
            contentDescription = ShellNavigation.label(tab),
            modifier = Modifier.size(FloatingBarSpec.ICON_DP.dp),
            tint = color,
        )
        Text(
            ShellNavigation.label(tab),
            color = color,
            fontSize = FloatingBarSpec.LABEL_SP.sp,
            lineHeight = FloatingBarSpec.LABEL_LINE_SP.sp,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

internal val DockBlurShape = RectangleShape

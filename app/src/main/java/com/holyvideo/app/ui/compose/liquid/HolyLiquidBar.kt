// Copyright 2026, compose-miuix-ui contributors
// SPDX-License-Identifier: Apache-2.0

package com.holyvideo.app.ui.compose.liquid

// Adapted from compose-miuix-ui example LiquidGlassNavigationBar.kt at tag v0.9.4.
// That example is adapted from Kyant0/AndroidLiquidGlass — https://github.com/Kyant0/AndroidLiquidGlass (Apache 2.0).
// HolyVideo layout only. Not taken from a GPL-3.0 manager tree.

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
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
import com.holyvideo.app.ui.compose.BarChrome
import com.holyvideo.app.ui.compose.BarPaint
import com.holyvideo.app.ui.compose.ScreenLog
import com.holyvideo.app.ui.compose.driveIndicator
import com.holyvideo.app.ui.compose.rememberIndicatorClock
import com.holyvideo.app.ui.compose.tabIcon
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
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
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

/**
 * Press scale from the Apache 2.0 example
 * `compose-miuix-ui` `LiquidGlassNavigationBar` at v0.9.4 (itself adapted from
 * Kyant0/AndroidLiquidGlass). A 56dp pill grows to 78dp, past this 64dp capsule.
 * Blur and solid bars do not use it. The numbers are the example's, not copied
 * from a GPL tree.
 */
internal const val PILL_PRESS_SCALE = 78f / 56f

/** The drag stretch already stops at ±0.2. That is also the largest scale drawn. */
internal fun pillDrawScale(scale: Float): Float {
    val limit = PILL_PRESS_SCALE / (1f - 0.2f)
    return scale.coerceIn(0.94f, limit)
}

/**
 * Extra layout above the capsule so the enlarged pill is inside the view.
 * A view clips its own display list, and cutting the pill there reads as a flat
 * dark edge. This does not change the capsule size or the height reported for
 * insets. The capsule lens stays the short rim; this space is not a bigger lens.
 */
internal fun pillDrawGutterDp(): Float {
    val maxHeight = FloatingBarSpec.PILL_DP * (PILL_PRESS_SCALE / (1f - 0.2f))
    val pastCapsule = (maxHeight - FloatingBarSpec.CAPSULE_DP) / 2f
    return (pastCapsule + 4f).coerceAtLeast(0f)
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
    backdrop: Backdrop?,
    motion: Boolean,
    onSelect: (MainTab) -> Unit,
    onPill: (Float) -> Unit = {},
    modifier: Modifier = Modifier,
    chrome: BarChrome? = null,
    paint: BarPaint? = null,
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
    var pulling by remember { mutableStateOf(false) }
    val initialIndex = tabs.indexOf(selected).coerceAtLeast(0).toFloat()
    val clock = rememberIndicatorClock(initialIndex)
    var aim by remember { mutableFloatStateOf(initialIndex) }
    var kick by remember { mutableIntStateOf(0) }
    var finger by remember { mutableFloatStateOf(initialIndex) }
    val selectedIndex = tabs.indexOf(selected).coerceAtLeast(0).toFloat()
    LaunchedEffect(selectedIndex) {
        if (!dragging) aim = selectedIndex
    }
    val resting = driveIndicator(
        clock = clock,
        target = aim,
        motion = motion,
        kick = kick,
        paused = dragging,
    )
    val pointer = remember { FloatArray(1) }
    val dragOrigin = remember { FloatArray(1) }
    val dragPx = remember { FloatArray(1) }
    val spot = remember { PressSpot() }
    val dampedDrag = remember(animationScope, tabs.size, isLtr) {
        DampedDragAnimation(
            animationScope = animationScope,
            initialValue = initialIndex,
            valueRange = 0f..last,
            visibilityThreshold = 0.001f,
            initialScale = 1f,
            pressedScale = PILL_PRESS_SCALE,
            canDrag = { position -> position.x in 0f..totalWidthPx },
            onDragStarted = { position ->
                pointer[0] = position.x
                clock.place(clock.glide.position)
                dragging = true
                pulling = false
                dragPx[0] = 0f
                spot.show()
                updateValue(clock.glide.position)
            },
            onDragStopped = {
                val from = if (pulling) finger else clock.glide.position
                // A drag lands on the pill that followed the finger. A tap with
                // no movement still uses the whole cell under the press.
                val target = if (pulling) {
                    BarHit.settleIndex(from, tabs.size)
                } else {
                    BarHit.cellIndex(
                        positionX = pointer[0],
                        tabWidthPx = tabWidthPx,
                        totalWidthPx = totalWidthPx,
                        paddingPx = paddingPx,
                        isLtr = isLtr,
                        count = tabs.size,
                    )
                }
                pulling = false
                dragging = false
                clock.place(from)
                aim = target.toFloat()
                kick++
                spot.hide()
                onSelectUpdated(tabs[target])
                updateValue(target.toFloat())
            },
            onDragCancelled = {
                val from = if (pulling) finger else clock.glide.position
                pulling = false
                dragging = false
                clock.place(from)
                kick++
                spot.hide()
                updateValue(tabs.indexOf(selectedUpdated).coerceAtLeast(0).toFloat())
            },
            onDrag = { _, dragAmount ->
                if (tabWidthPx > 0f && dragAmount.x != 0f) {
                    if (!pulling) {
                        dragOrigin[0] = clock.glide.position
                        pulling = true
                    }
                    dragPx[0] += dragAmount.x
                    val fraction = BarHit.dragIndex(
                        origin = dragOrigin[0],
                        dragPx = dragPx[0],
                        tabWidthPx = tabWidthPx,
                        isLtr = isLtr,
                        last = last,
                    )
                    finger = fraction
                    updateValue(fraction)
                }
            },
        )
    }
    val shown = (if (motion && dragging && pulling) finger else resting).coerceIn(0f, last)
    val shownHolder = remember { FloatArray(1) }
    shownHolder[0] = shown
    SideEffect { onPill(shown) }
    val interactiveHighlight = remember(animationScope, isLtr, dampedDrag) {
        InteractiveHighlight(animationScope) { layerSize, _ ->
            val along = (shownHolder[0] + 0.5f) * tabWidthPx
            val x = if (isLtr) along else layerSize.width - along
            Offset(x, layerSize.height / 2f)
        }
    }
    spot.highlight = interactiveHighlight
    val baseHighlight = rememberGravityRotatedHighlight(indicatorSpecular, extraDegrees = -45f)
    val pillHighlight = rememberGravityRotatedHighlight(indicatorSpecular, extraDegrees = 90f)
    val pageBackdrop = backdrop
    val combined = if (pageBackdrop == null) tabsBackdrop else rememberCombinedBackdrop(pageBackdrop, tabsBackdrop)
    val glassEffects: BackdropEffectScope.() -> Unit = remember { { liquidGlass() } }
    val glassSurface: androidx.compose.ui.graphics.drawscope.DrawScope.() -> Unit = remember(chrome) {
        { drawRect(chrome?.glassTint ?: tint) }
    }
    val bodyHighlight: BackdropEffectScope.() -> Highlight? = remember(baseHighlight) {
        { baseHighlight.value.copy(alpha = 0.75f) }
    }
    val bodyScale: androidx.compose.ui.graphics.GraphicsLayerScope.() -> Unit = remember(motion, dampedDrag) {
        {
            if (motion) {
                val width = size.width.coerceAtLeast(1f)
                val scale = lerp(1f, 1f + 16.dp.toPx() / width, dampedDrag.pressProgress)
                scaleX = scale
                scaleY = 1f
            }
        }
    }
    val shapeOf = remember(pillShape) { { pillShape } }
    LaunchedEffect(Unit) { ScreenLog.action("bar-chain", "miuix-glass") }
    val press = if (motion) dampedDrag.pressProgress else 0f
    val iconScale = lerp(1f, 1.2f, press)
    val iconColor = paint?.onSurface ?: onSurface
    val accentColor = paint?.primary ?: accent
    val catalog = paint?.catalog ?: chrome?.catalog ?: 1f
    val sample = pageBackdrop != null && (paint == null || catalog > 0f)
    val veilFade = when {
        paint == null -> 0f
        pageBackdrop == null -> 1f
        else -> (1f - catalog).coerceIn(0f, 1f)
    }
    Box(modifier.height(FloatingBarSpec.CAPSULE_DP.dp)) {
        if (paint != null && veilFade > 0f) {
            Box(
                Modifier
                    .matchParentSize()
                    .playGlassPlate(
                        pillShape,
                        paint.surface.copy(alpha = paint.surface.alpha * veilFade),
                        paint.hairline.copy(alpha = paint.hairline.alpha * veilFade),
                    ),
            )
        }
        if (sample) {
            Box(
                Modifier
                    .matchParentSize()
                    .graphicsLayer { alpha = catalog }
                    .drawBackdrop(
                        backdrop = pageBackdrop,
                        shape = shapeOf,
                        effects = glassEffects,
                        highlight = bodyHighlight,
                        layerBlock = bodyScale,
                        onDrawSurface = glassSurface,
                    ),
            )
        }
        Row(
            modifier = Modifier
                .selectableGroup()
                .onSizeChanged { size ->
                    totalWidthPx = size.width.toFloat()
                    tabWidthPx = ((totalWidthPx - paddingPx * 2f) / tabs.size).coerceAtLeast(0f)
                }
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
            tabs.forEach { tab ->
                TabFace(
                    tab = tab,
                    color = iconColor,
                    selected = tab == selected,
                    scale = iconScale,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    onClick = if (motion) {
                        null
                    } else {
                        { onSelect(tab) }
                    },
                    onActivate = { onSelectUpdated(tab) },
                )
            }
        }
        if (sample) {
        Row(
            modifier = Modifier
                .clearAndSetSemantics {}
                .alpha(0f)
                .layerBackdrop(tabsBackdrop)
                .drawBackdrop(
                    backdrop = pageBackdrop,
                    shape = shapeOf,
                    effects = glassEffects,
                    onDrawSurface = glassSurface,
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
                    color = accentColor,
                    selected = false,
                    scale = 1f,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    onClick = null,
                    onActivate = {},
                )
            }
        }
        }
        if (tabWidthPx > 0f) {
            val pressStep = (press * 20f).toInt()
            val darkBar = paint?.dark ?: isDark
            val pillEffects: BackdropEffectScope.() -> Unit = remember(dampedDrag, pressStep) {
                {
                    val pressNow = dampedDrag.pressProgress
                    lens(
                        refractionHeight = 10.dp.toPx() * pressNow,
                        refractionAmount = 14.dp.toPx() * pressNow,
                        depthEffect = true,
                        chromaticAberration = 0.5f,
                    )
                }
            }
            val pillHighlightOf: BackdropEffectScope.() -> Highlight? = remember(pillHighlight, pressStep) {
                { pillHighlight.value.copy(alpha = press) }
            }
            val pillSurface: androidx.compose.ui.graphics.drawscope.DrawScope.() -> Unit = remember(chrome, darkBar, pressStep) {
                {
                    drawRect(
                        color = if (!darkBar) Color.Black.copy(alpha = 0.1f) else Color.White.copy(alpha = 0.1f),
                        alpha = 1f - press,
                    )
                    drawRect(Color.Black.copy(alpha = 0.03f * press))
                }
            }
            val pillScale: androidx.compose.ui.graphics.GraphicsLayerScope.() -> Unit = remember(motion, dampedDrag, pressStep) {
                {
                    if (motion) {
                        val velocity = dampedDrag.velocity / 10f
                        val rawX = dampedDrag.scaleX / (1f - (velocity * 0.75f).coerceIn(-0.2f, 0.2f))
                        val rawY = dampedDrag.scaleY * (1f - (velocity * 0.25f).coerceIn(-0.2f, 0.2f))
                        scaleX = pillDrawScale(rawX)
                        scaleY = pillDrawScale(rawY)
                    }
                }
            }
            Box(
                modifier = Modifier
                    .padding(horizontal = FloatingBarSpec.INNER_DP.dp)
                    .graphicsLayer {
                        val offset = shown * tabWidthPx
                        translationX = if (isLtr) offset else -offset
                    }
                    .height(FloatingBarSpec.PILL_DP.dp)
                    .width(with(density) { tabWidthPx.toDp() })
                    .align(Alignment.CenterStart),
            ) {
                if (paint != null && veilFade > 0f) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(paint.pill.copy(alpha = paint.pill.alpha * veilFade), CircleShape)
                            .border(
                                1.dp,
                                Color.White.copy(alpha = 0.22f * veilFade),
                                CircleShape,
                            ),
                    )
                }
                if (sample) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .graphicsLayer { alpha = catalog }
                            .drawBackdrop(
                                backdrop = combined,
                                shape = shapeOf,
                                effects = pillEffects,
                                highlight = pillHighlightOf,
                                layerBlock = pillScale,
                                onDrawSurface = pillSurface,
                            )
                            .innerShadow(shape = pillShape) {
                                InnerShadow(
                                    radius = 8.dp * press,
                                    color = Color.Black.copy(alpha = 0.15f),
                                    alpha = press,
                                )
                            },
                    )
                }
            }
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

/**
 * A dark translucent plate with a thin rim and a short top sheen.
 * This is a glass look. It does not sample or refract the video.
 */
internal fun Modifier.playGlassPlate(shape: Shape, fill: Color, rim: Color): Modifier = this
    .clip(shape)
    .background(fill)
    .drawBehind {
        if (rim.alpha <= 0.01f) return@drawBehind
        val stroke = 1.5.dp.toPx()
        val radius = size.minDimension / 2f
        drawRoundRect(
            color = rim,
            topLeft = Offset(stroke / 2f, stroke / 2f),
            size = Size(size.width - stroke, size.height - stroke),
            cornerRadius = CornerRadius(radius, radius),
            style = Stroke(width = stroke),
        )
        val sheen = (0.12f * (rim.alpha / 0.42f)).coerceIn(0f, 0.18f)
        drawRect(
            brush = Brush.verticalGradient(
                0f to Color.White.copy(alpha = sheen),
                0.42f to Color.Transparent,
            ),
        )
    }

internal val DockBlurShape = RectangleShape

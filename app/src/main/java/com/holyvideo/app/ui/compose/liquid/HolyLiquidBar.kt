// Copyright 2026, compose-miuix-ui contributors
// SPDX-License-Identifier: Apache-2.0

package com.holyvideo.app.ui.compose.liquid

// Adapted from compose-miuix-ui example LiquidGlassNavigationBar.kt.
// The capsule layout follows tag v0.9.4. The rim follows tag v0.9.5-rc01 EdgeStroke.
// That example is adapted from Kyant0/AndroidLiquidGlass — https://github.com/Kyant0/AndroidLiquidGlass (Apache 2.0).
// HolyVideo layout only. Not taken from a GPL-3.0 manager tree.

import androidx.compose.foundation.background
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
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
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
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import com.holyvideo.app.shell.BarHit
import com.holyvideo.app.ui.compose.CatalogBarLink
import com.holyvideo.app.shell.DockedBarSpec
import com.holyvideo.app.shell.FloatingBarSpec
import com.holyvideo.app.shell.MainTab
import com.holyvideo.app.shell.PillFollow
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
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.material.EdgeLightSource
import top.yukonga.miuix.kmp.material.EdgePeak
import top.yukonga.miuix.kmp.material.EdgeStroke
import top.yukonga.miuix.kmp.material.drawEdgeStroke
import top.yukonga.miuix.kmp.material.sensor.rememberDeviceTilt
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

private val indicatorSpecular: EdgeStroke = EdgeStroke(
    width = 1.dp,
    bevel = 2.0.dp,
    color = Color.White.copy(alpha = 0.12f),
    primary = EdgeLightSource(
        x = 0.5f,
        y = -0.3f,
        z = -0.05f,
        color = Color.White,
        intensity = 1f,
    ),
    secondary = EdgeLightSource(
        x = 0.5f,
        y = 0.8f,
        z = -0.5f,
        color = Color.White,
        intensity = 0.4f,
    ),
    // Gravity-rotated lights sweep horizontally. Axial follows each light's own XY direction,
    // which is how v0.9.5-rc01 replaces the removed BloomStroke dualPeak.
    peak = EdgePeak.Axial,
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
private fun rememberGravityRotatedStroke(base: EdgeStroke, extraDegrees: Float): State<EdgeStroke> {
    val gravityAngle = rememberQuantizedGravityAngle()
    return remember(gravityAngle, base, extraDegrees) {
        derivedStateOf {
            val rad = gravityAngle.value + (extraDegrees * PI / 180.0).toFloat()
            val opposite = rad + PI.toFloat()
            base.copy(
                primary = base.primary.copy(
                    x = LIGHT_REF_X + cos(rad),
                    y = LIGHT_REF_Y + sin(rad),
                ),
                secondary = base.secondary.copy(
                    x = LIGHT_REF_X + cos(opposite),
                    y = LIGHT_REF_Y + sin(opposite),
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
internal fun pillDrawGutterDp(
    capsuleDp: Float = FloatingBarSpec.CAPSULE_DP.toFloat(),
    pillDp: Float = FloatingBarSpec.PILL_DP.toFloat(),
): Float {
    val maxHeight = pillDp * (PILL_PRESS_SCALE / (1f - 0.2f))
    val pastCapsule = (maxHeight - capsuleDp) / 2f
    return (pastCapsule + 4f).coerceAtLeast(0f)
}

/** Sizes for one self-built capsule. Mini keeps the short bar. Wide matches the old official bar. */
internal data class CapsuleFace(
    val capsule: Dp,
    val inner: Dp,
    val pill: Dp,
    val icon: Dp,
    val overhang: Dp,
    val label: TextUnit,
    val line: TextUnit,
    val gap: Dp,
)

@Composable
internal fun barFace(mini: Boolean): CapsuleFace {
    if (mini) {
        return CapsuleFace(
            capsule = FloatingBarSpec.CAPSULE_DP.dp,
            inner = FloatingBarSpec.INNER_DP.dp,
            pill = FloatingBarSpec.PILL_DP.dp,
            icon = FloatingBarSpec.ICON_DP.dp,
            overhang = 0.dp,
            label = FloatingBarSpec.LABEL_SP.sp,
            line = FloatingBarSpec.LABEL_LINE_SP.sp,
            gap = FloatingBarSpec.LABEL_GAP_DP.dp,
        )
    }
    val density = LocalDensity.current
    val large = density.fontScale >= DockedBarSpec.LARGE_FONT_SCALE
    val labelDp = if (large) DockedBarSpec.LARGE_LABEL_DP else DockedBarSpec.LABEL_DP
    val lineDp = if (large) DockedBarSpec.LARGE_LABEL_LINE_DP else DockedBarSpec.LABEL_LINE_DP
    return CapsuleFace(
        capsule = DockedBarSpec.CAPSULE_DP.dp,
        inner = DockedBarSpec.INNER_DP.dp,
        pill = DockedBarSpec.PILL_DP.dp,
        icon = DockedBarSpec.ICON_DP.dp,
        overhang = DockedBarSpec.OVERHANG_DP.dp,
        label = with(density) { labelDp.dp.toSp() },
        line = with(density) { lineDp.dp.toSp() },
        gap = DockedBarSpec.LABEL_GAP_DP.dp,
    )
}

/** Library blur and a zero-width rim, without the example lens. */
internal fun Modifier.catalogBlur(
    backdrop: Backdrop,
    shape: Shape,
    tint: Color,
    highlight: EdgeStroke,
    radius: Dp,
    observe: () -> Int = { 0 },
): Modifier = drawBackdrop(
    backdrop = backdrop,
    shape = { shape },
    effects = { blur(radius.toPx(), radius.toPx()) },
    onDrawFront = { drawEdgeStroke(shape, highlight) },
    onDrawSurface = {
        observe()
        drawRect(tint)
    },
)

/**
 * Blur fills the capsule and stops there. A positive edge stroke on
 * [androidx.compose.foundation.shape.CircleShape] over a short wide capsule
 * draws an elliptical ring. Width 0 makes [drawEdgeStroke] skip that ring.
 * The liquid-glass specular is separate.
 */
internal val BlurFillHighlight = EdgeStroke(
    width = 0.dp,
    bevel = 0.dp,
    color = Color.Transparent,
    primary = EdgeLightSource(0.5f, 0.7f, 0f, intensity = 0f),
    secondary = EdgeLightSource(0.5f, 0.7f, 0f, intensity = 0f),
)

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
    observeSample: () -> Int = { 0 },
    face: CapsuleFace = barFace(mini = true),
    link: CatalogBarLink? = null,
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
    val paddingPx = with(density) { face.inner.toPx() }
    val overhangPx = with(density) { face.overhang.toPx() }
    val lensScale = face.pill.value / FloatingBarSpec.PILL_DP.toFloat()
    val isLtr = LocalLayoutDirection.current == LayoutDirection.Ltr
    val animationScope = rememberCoroutineScope()
    val onSelectUpdated by rememberUpdatedState(onSelect)
    var tabWidthPx by remember { mutableFloatStateOf(0f) }
    var totalWidthPx by remember { mutableFloatStateOf(0f) }
    val initialIndex = tabs.indexOf(selected).coerceAtLeast(0).toFloat()
    val sent = remember { intArrayOf(initialIndex.toInt()) }
    val clock = rememberIndicatorClock(initialIndex)
    var aim by remember { mutableFloatStateOf(initialIndex) }
    var kick by remember { mutableIntStateOf(0) }
    val selectedIndex = tabs.indexOf(selected).coerceAtLeast(0).toFloat()
    val follow = remember(tabs.size) { PillFollow(tabs.size, initialIndex.toInt()) }
    var paging by remember { mutableStateOf(false) }
    val resting = driveIndicator(
        clock = clock,
        target = aim,
        motion = motion,
        kick = kick,
        paused = paging,
    )
    val linkState = rememberUpdatedState(link)
    val dragPx = remember { FloatArray(1) }
    val dampedDrag = remember(animationScope, tabs.size, isLtr) {
        fun choose(page: Int) {
            if (page == sent[0]) return
            sent[0] = page
            onSelectUpdated(tabs[page])
        }
        DampedDragAnimation(
            animationScope = animationScope,
            initialValue = initialIndex,
            valueRange = 0f..last,
            visibilityThreshold = 0.001f,
            initialScale = 1f,
            pressedScale = PILL_PRESS_SCALE,
            canDrag = { position -> position.x in 0f..totalWidthPx },
            onDragStarted = { position ->
                linkState.value?.abandon()
                paging = false
                val cell = BarHit.cellIndex(
                    positionX = position.x,
                    tabWidthPx = tabWidthPx,
                    totalWidthPx = totalWidthPx,
                    paddingPx = paddingPx,
                    isLtr = isLtr,
                    count = tabs.size,
                )
                val page = follow.press(cell)
                dragPx[0] = 0f
                clock.place(follow.aim)
                aim = follow.aim
                kick++
                updateValue(follow.aim)
                choose(page)
            },
            onDragStopped = {
                val page = follow.release()
                clock.place(follow.aim)
                aim = follow.aim
                kick++
                updateValue(follow.aim)
                choose(page)
            },
            onDragCancelled = {
                val page = follow.cancel()
                clock.place(follow.aim)
                aim = follow.aim
                kick++
                updateValue(follow.aim)
                choose(page)
            },
            onDrag = { _, dragAmount ->
                if (tabWidthPx > 0f && dragAmount.x != 0f) {
                    dragPx[0] += dragAmount.x
                    val fraction = BarHit.dragIndex(
                        origin = follow.pressAim,
                        dragPx = dragPx[0],
                        tabWidthPx = tabWidthPx,
                        isLtr = isLtr,
                        last = last,
                    )
                    val page = follow.drag(fraction)
                    updateValue(fraction)
                    choose(page)
                }
            },
        )
    }
    val pageLink = link
    if (pageLink != null) {
        LaunchedEffect(pageLink) {
            snapshotFlow { pageLink.tracking to pageLink.index }.collect { (active, index) ->
                val followPage = active && !follow.dragging
                if (paging != followPage) paging = followPage
                if (!followPage) return@collect
                clock.place(index)
                dampedDrag.placeValue(index)
            }
        }
    }
    LaunchedEffect(selectedIndex, link?.handedOff) {
        if (follow.dragging) return@LaunchedEffect
        follow.sync(selectedIndex.toInt())
        sent[0] = selectedIndex.toInt()
        val fromPage = link?.takeHandoff() == true
        aim = selectedIndex
        val parked = abs(dampedDrag.value - selectedIndex) <= 0.001f
        if (fromPage || parked) {
            clock.place(selectedIndex)
            dampedDrag.placeValue(selectedIndex)
        } else {
            dampedDrag.updateValue(selectedIndex)
        }
    }
    val shown = (if (motion) dampedDrag.value else resting).coerceIn(0f, last)
    SideEffect { onPill(shown) }
    // The Miuix press spot fills its layout rectangle and adds white on top.
    // Officially that draw sits inside the capsule's offscreen clip. Here the icon
    // row is a sibling of the clip, so the rectangle's corners stick out, and a
    // light page clamps the add to an opaque plate. The press scale and the drag stay.
    val baseStroke = rememberGravityRotatedStroke(indicatorSpecular, extraDegrees = -45f)
    val pillStroke = rememberGravityRotatedStroke(indicatorSpecular, extraDegrees = 90f)
    val pageBackdrop = backdrop
    val combined = if (pageBackdrop == null) tabsBackdrop else rememberCombinedBackdrop(pageBackdrop, tabsBackdrop)
    val glassEffects: BackdropEffectScope.() -> Unit = remember { { liquidGlass() } }
    val glassSurface: androidx.compose.ui.graphics.drawscope.DrawScope.() -> Unit = remember(chrome, observeSample) {
        {
            observeSample()
            drawRect(chrome?.glassTint ?: tint)
        }
    }
    val bodyFront: androidx.compose.ui.graphics.drawscope.DrawScope.() -> Unit = remember(baseStroke, pillShape) {
        {
            drawEdgeStroke(shape = pillShape, stroke = baseStroke.value, alpha = 0.75f)
        }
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
    val unsampled = pageBackdrop == null
    val sample = pageBackdrop != null && (paint == null || catalog > 0f)
    val veilFade = if (paint == null || unsampled) 0f else (1f - catalog).coerceIn(0f, 1f)
    val plateAlpha = when {
        paint == null -> 0f
        unsampled -> 1f
        else -> veilFade
    }
    // Catalog fade is the veil color's own alpha, painted over the glass in the
    // same circle. A parent graphicsLayer alpha would record the pressed scale
    // into the unscaled rectangle and cut the ends into straight corners.
    // Resources and settings keep catalog at 1, so they never took that path.
    Box(modifier.height(face.capsule)) {
        if (sample) {
            Box(
                Modifier
                    .matchParentSize()
                    .drawBackdrop(
                        backdrop = pageBackdrop,
                        shape = shapeOf,
                        effects = glassEffects,
                        onDrawFront = bodyFront,
                        layerBlock = bodyScale,
                        onDrawSurface = glassSurface,
                    ),
            )
        }
        if (paint != null && plateAlpha > 0f) {
            Box(
                Modifier
                    .matchParentSize()
                    .then(if (sample) Modifier.graphicsLayer(bodyScale) else Modifier)
                    .playGlassPlate(
                        pillShape,
                        paint.surface.copy(alpha = paint.surface.alpha * plateAlpha),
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
                .then(if (motion) dampedDrag.modifier else Modifier)
                .height(face.capsule)
                .padding(face.inner),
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
                    icon = face.icon,
                    label = face.label,
                    line = face.line,
                    gap = face.gap,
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
                .height(face.pill)
                .padding(horizontal = face.inner)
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
                    icon = face.icon,
                    label = face.label,
                    line = face.line,
                    gap = face.gap,
                )
            }
        }
        }
        if (tabWidthPx > 0f) {
            val pressStep = (press * 20f).toInt()
            val darkBar = paint?.dark ?: isDark
            val lensHeight = with(density) { 10.dp.toPx() } * lensScale
            val lensAmount = with(density) { 14.dp.toPx() } * lensScale
            val pillEffects: BackdropEffectScope.() -> Unit = remember(dampedDrag, pressStep, lensHeight, lensAmount) {
                {
                    val pressNow = dampedDrag.pressProgress
                    lens(
                        refractionHeight = lensHeight * pressNow,
                        refractionAmount = lensAmount * pressNow,
                        depthEffect = true,
                        chromaticAberration = 0.5f,
                    )
                }
            }
            val pillFront: androidx.compose.ui.graphics.drawscope.DrawScope.() -> Unit = remember(pillStroke, pillShape, pressStep) {
                {
                    drawEdgeStroke(shape = pillShape, stroke = pillStroke.value, alpha = press)
                }
            }
            val pillSurface: androidx.compose.ui.graphics.drawscope.DrawScope.() -> Unit = remember(chrome, darkBar, pressStep, observeSample) {
                {
                    observeSample()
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
                    .padding(horizontal = face.inner)
                    .graphicsLayer {
                        val offset = shown * tabWidthPx
                        val hung = if (isLtr) offset - overhangPx else -(offset - overhangPx)
                        translationX = hung
                    }
                    .height(face.pill)
                    .width(with(density) { (tabWidthPx + overhangPx * 2f).toDp() })
                    .align(Alignment.CenterStart),
            ) {
                if (sample) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .drawBackdrop(
                                backdrop = combined,
                                shape = shapeOf,
                                effects = pillEffects,
                                onDrawFront = pillFront,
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
                if (paint != null && (unsampled || veilFade > 0f)) {
                    val pillAlpha = if (unsampled) 1f else veilFade
                    Box(
                        Modifier
                            .fillMaxSize()
                            .graphicsLayer(pillScale)
                            .background(paint.pill.copy(alpha = paint.pill.alpha * pillAlpha), CircleShape),
                    )
                }
            }
        }
    }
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
    icon: Dp = FloatingBarSpec.ICON_DP.dp,
    label: TextUnit = FloatingBarSpec.LABEL_SP.sp,
    line: TextUnit = FloatingBarSpec.LABEL_LINE_SP.sp,
    gap: Dp = FloatingBarSpec.LABEL_GAP_DP.dp,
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
        verticalArrangement = Arrangement.spacedBy(gap, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            tabIcon(tab),
            contentDescription = ShellNavigation.label(tab),
            modifier = Modifier.size(icon),
            tint = color,
        )
        Text(
            ShellNavigation.label(tab),
            color = color,
            fontSize = label,
            lineHeight = line,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Dark translucent fill so the video shows through the play capsule.
 * No rim and no sheen. This does not sample or refract the video.
 */
internal fun Modifier.playGlassPlate(shape: Shape, fill: Color): Modifier = this
    .clip(shape)
    .background(fill)

internal val DockBlurShape = RectangleShape

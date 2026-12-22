package com.hentaipark.hentai_park

import com.holyvideo.app.R
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import com.holyvideo.app.leepark.LocalParkAppearance
import com.holyvideo.app.leepark.toHostAppearance
import com.holyvideo.app.leepark.miuix3.Badge
import com.holyvideo.app.leepark.miuix3.BadgedBox
import com.holyvideo.app.leepark.miuix3.Icon
import com.holyvideo.app.leepark.miuix3.Text
import com.holyvideo.app.shell.AppearancePolicy
import com.holyvideo.app.shell.BarHit
import com.holyvideo.app.shell.BarSurface
import com.holyvideo.app.shell.DockedBarSpec
import com.holyvideo.app.shell.FloatingBarSpec
import com.holyvideo.app.shell.PillFollow
import com.holyvideo.app.ui.compose.BarChrome
import com.holyvideo.app.ui.compose.BarPaint
import com.holyvideo.app.ui.compose.GroupedSurface
import com.holyvideo.app.ui.compose.driveIndicator
import com.holyvideo.app.ui.compose.liquid.BlurFillHighlight
import com.holyvideo.app.ui.compose.liquid.BlurOnlyRadius
import com.holyvideo.app.ui.compose.liquid.CapsuleFace
import com.holyvideo.app.ui.compose.liquid.DampedDragAnimation
import com.holyvideo.app.ui.compose.liquid.InnerShadow
import com.holyvideo.app.ui.compose.liquid.PILL_PRESS_SCALE
import com.holyvideo.app.ui.compose.liquid.barFace
import com.holyvideo.app.ui.compose.liquid.catalogBlur
import com.holyvideo.app.ui.compose.liquid.innerShadow
import com.holyvideo.app.ui.compose.liquid.lens
import com.holyvideo.app.ui.compose.liquid.liquidGlass
import com.holyvideo.app.ui.compose.liquid.pillDrawGutterDp
import com.holyvideo.app.ui.compose.liquid.pillDrawScale
import com.holyvideo.app.ui.compose.liquid.rememberCombinedBackdrop
import com.holyvideo.app.ui.compose.rememberAnimatorScale
import com.holyvideo.app.ui.compose.rememberIndicatorClock
import com.holyvideo.app.ui.compose.tabPress
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.BackdropEffectScope
import top.yukonga.miuix.kmp.blur.blur
import top.yukonga.miuix.kmp.blur.drawBackdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.glassPanel
import top.yukonga.miuix.kmp.material.GlassDefaults
import top.yukonga.miuix.kmp.material.GlassShape
import top.yukonga.miuix.kmp.material.EdgeLightSource
import top.yukonga.miuix.kmp.material.EdgePeak
import top.yukonga.miuix.kmp.material.EdgeStroke
import top.yukonga.miuix.kmp.material.drawEdgeStroke
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.material.sensor.rememberDeviceTilt
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * LeePark 根导航四入口，直接沿用宿主 `MainTabBar` / `HolyLiquidBar` 的几何、指针、
 * 液态玻璃与滑块动效；只把宿主固定的三入口替换为四个入口。
 */
internal fun hostBottomGap(navigationInsetDp: Int): Int =
    FloatingBarSpec.bottomGapDp(navigationInsetDp)

/** 复制宿主 `officialBarBottomInset`：宽扁底栏（非迷你）的底部外距。 */
@Composable
internal fun officialRootBarBottomInset(): Dp {
    val density = LocalDensity.current
    return with(density) {
        val systemBottom = maxOf(
            WindowInsets.navigationBars.getBottom(this),
            WindowInsets.captionBar.getBottom(this),
        ).toDp()
        when {
            systemBottom <= 16.dp -> 20.dp
            systemBottom >= 28.dp -> systemBottom
            else -> 12.dp + systemBottom
        }
    }
}

/** 与宿主 `MainTabBar` 底部一致：迷你=导航栏+8/28dp，宽扁=官方底边距。 */
@Composable
internal fun rootBarBottomPadding(floating: Boolean): Dp {
    val nav = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    return if (floating) {
        val navInsetPx = with(LocalDensity.current) { nav.roundToPx() }
        nav + hostBottomGap(if (navInsetPx > 0) 1 else 0).dp
    } else officialRootBarBottomInset()
}

@Composable
internal fun rootBarHeight(floating: Boolean): Dp {
    val face = barFace(floating)
    return rootBarBottomPadding(floating) + face.capsule
}

/** 根底栏表面策略：与宿主 `AppearancePolicy.barSurface` 的目录页分支一致。 */
internal fun parkBarSurface(glass: Boolean, blur: Boolean): BarSurface = when {
    glass -> BarSurface.Glass
    blur -> BarSurface.Blur
    else -> BarSurface.Solid
}

internal fun parkBarChain(glass: Boolean, blur: Boolean, hasBackdrop: Boolean, sdk: Int): String =
    AppearancePolicy.barChain(parkBarSurface(glass, blur), sdk, hasBackdrop)

/** 根页切换方向（1 向后、-1 向前、0 不切换），供宿主同节奏的页过渡使用。 */
internal fun parkTabDirection(previous: Int, target: Int): Int = when {
    target > previous -> 1
    target < previous -> -1
    else -> 0
}

@Composable
internal fun ParkRootBar(
    selected: Int,
    tr: (String) -> String,
    select: (Int) -> Unit,
    badges: List<Int>,
    backdrop: Backdrop?,
    modifier: Modifier = Modifier,
    onDragFraction: ((fraction: Float, tabWidthPx: Float) -> Unit)? = null,
) {
    val appearance = LocalParkAppearance.current
    val hostAppearance = remember(appearance) { appearance.toHostAppearance() }
    val effect = remember(hostAppearance) { AppearancePolicy.effective(hostAppearance, Build.VERSION.SDK_INT) }
    val colors = MiuixTheme.colorScheme
    val glassOn = parkBarChain(effect.glass, effect.blur, backdrop != null, Build.VERSION.SDK_INT) == "miuix-glass"
    val blurOn = parkBarSurface(effect.glass, effect.blur) == BarSurface.Blur
    val chain = parkBarChain(effect.glass, effect.blur, backdrop != null, Build.VERSION.SDK_INT)
    val motion = rememberAnimatorScale() > 0f
    val shape: Shape = CircleShape
    val card = GroupedSurface.card(colors)
    val lightCard = card.red + card.green + card.blue > 1.5f
    val pill = if (lightCard) colors.surfaceContainerHigh else colors.surfaceContainerHighest
    val hairline = Color.White.copy(alpha = if (glassOn) 0.16f else 0.10f)
    val glassTint = colors.surfaceContainer.copy(alpha = 0.4f)
    val paint = remember(
        glassOn, blurOn, card, colors.onSurface, colors.primary, pill, hairline, glassTint, colors.dividerLine,
    ) {
        BarPaint(
            catalog = 1f,
            glass = glassOn,
            blur = blurOn,
            veil = false,
            dark = colors.onSurface.luminance() > 0.6f,
            surface = card,
            onSurface = colors.onSurface,
            primary = colors.primary,
            pill = pill,
            hairline = hairline,
            glassTint = glassTint,
            divider = colors.dividerLine,
        )
    }
    val chrome = remember { BarChrome() }
    chrome.apply(paint)
    val face = barFace(appearance.floatingBar)
    val labels = rootLabels.map(tr)
    val labelDp = rootWidestLabelDp(labels)
    val bottomPad = rootBarBottomPadding(appearance.floatingBar)
    val target = selected.coerceIn(0, rootLabels.lastIndex).toFloat()
    val clock = rememberIndicatorClock(target)
    val highlight = driveIndicator(clock, target, motion, kick = 0, paused = false)
    val gutterDp = if (glassOn && backdrop != null) {
        pillDrawGutterDp(face.capsule.value, face.pill.value)
    } else 0f
    Column(
        modifier
            .fillMaxWidth()
            .padding(bottom = bottomPad),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (gutterDp > 0f) {
            Spacer(Modifier.fillMaxWidth().height(gutterDp.dp))
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val metrics = if (appearance.floatingBar) {
                FloatingBarSpec.metrics(rootLabels.size, maxWidth.value, labelDp)
            } else {
                DockedBarSpec.metrics(rootLabels.size, maxWidth.value)
            }
            val capsule = Modifier.align(Alignment.Center).width(metrics.capsuleDp.dp)
            if (glassOn) {
                ParkLiquidCapsule(
                    selected = selected.coerceIn(0, rootLabels.lastIndex),
                    backdrop = backdrop,
                    motion = motion,
                    onSelect = select,
                    modifier = capsule,
                    paint = paint,
                    observeSample = { 0 },
                    face = face,
                    labels = labels,
                    badges = badges,
                    onDragFraction = onDragFraction,
                )
            } else {
                ParkPlainCapsule(
                    selected = selected.coerceIn(0, rootLabels.lastIndex),
                    highlight = highlight,
                    itemDp = metrics.itemDp,
                    chain = chain,
                    backdrop = backdrop,
                    paint = paint,
                    fill = card,
                    hairline = hairline,
                    shape = shape,
                    motion = motion,
                    onSelect = select,
                    modifier = capsule,
                    face = face,
                    labels = labels,
                    badges = badges,
                )
            }
        }
    }
}

@Composable
private fun ParkPlainCapsule(
    selected: Int,
    highlight: Float,
    itemDp: Float,
    chain: String,
    backdrop: Backdrop?,
    paint: BarPaint,
    fill: Color,
    hairline: Color,
    shape: Shape,
    motion: Boolean,
    onSelect: (Int) -> Unit,
    modifier: Modifier,
    face: CapsuleFace,
    labels: List<String>,
    badges: List<Int>,
) {
    val colors = MiuixTheme.colorScheme
    val item = itemDp.dp
    val density = LocalDensity.current
    val isLtr = LocalLayoutDirection.current == LayoutDirection.Ltr
    val slop = LocalViewConfiguration.current.touchSlop
    val paddingPx = with(density) { face.inner.toPx() }
    val overhangPx = with(density) { face.overhang.toPx() }
    var totalWidthPx by remember { mutableFloatStateOf(0f) }
    val count = rootLabels.size
    val veil = colors.surface.copy(alpha = 0.62f)
    val shapeOf = remember(shape) { { shape } }
    val drawnPill = paint.pill
    val glyph = paint.onSurface
    Box(
        modifier
            .height(face.capsule)
            .then(
                when {
                    chain == "miuix-blur" && backdrop != null -> Modifier.catalogBlur(
                        backdrop = backdrop,
                        shape = shape,
                        tint = colors.surfaceContainer.copy(alpha = 0.4f),
                        highlight = BlurFillHighlight,
                        radius = BlurOnlyRadius,
                        observe = { 0 },
                    )
                    else -> Modifier
                        .clip(shape)
                        .background(fill)
                        .border(1.dp, hairline, shape)
                },
            ),
    ) {
        if (chain == "miuix-blur" && backdrop != null) {
            // catalogBlur 已绘制背景和描边，保留宿主结构；这里不需要额外底板。
        }
        Box(
            Modifier
                .align(Alignment.CenterStart)
                .graphicsLayer {
                    translationX = face.inner.toPx() + item.toPx() * highlight - overhangPx
                }
                .width(item + face.overhang * 2)
                .height(face.pill)
                .background(drawnPill, CircleShape),
        )
        Row(
            Modifier
                .fillMaxSize()
                .onSizeChanged { totalWidthPx = it.width.toFloat() }
                .tabPress(
                    enabled = motion,
                    count = count,
                    tabWidthPx = { ((totalWidthPx - paddingPx * 2f) / count).coerceAtLeast(0f) },
                    totalWidthPx = { totalWidthPx },
                    paddingPx = paddingPx,
                    isLtr = isLtr,
                    slopPx = slop,
                    onIndex = { index -> onSelect(index) },
                )
                .padding(face.inner)
                .selectableGroup(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            rootLabels.forEachIndexed { index, _ ->
                ParkTabFace(
                    index = index,
                    label = labels.getOrElse(index) { rootLabels[index] },
                    color = glyph,
                    selected = index == selected,
                    scale = 1f,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    onClick = if (motion) null else ({ onSelect(index) }),
                    onActivate = { onSelect(index) },
                    icon = face.icon,
                    labelSize = face.label,
                    line = face.line,
                    gap = face.gap,
                    badge = badges.getOrNull(index) ?: 0,
                )
            }
        }
    }
}

@Composable
private fun ParkLiquidCapsule(
    selected: Int,
    backdrop: Backdrop?,
    motion: Boolean,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    paint: BarPaint,
    observeSample: () -> Int = { 0 },
    face: CapsuleFace = barFace(mini = true),
    labels: List<String>,
    badges: List<Int>,
    onDragFraction: ((fraction: Float, tabWidthPx: Float) -> Unit)? = null,
) {
    val colors = MiuixTheme.colorScheme
    val pillShape = CircleShape
    val accent = colors.primary
    val onSurface = colors.onSurface
    val tint = colors.surfaceContainer.copy(alpha = 0.4f)
    val tabs = rootLabels
    val last = (tabs.size - 1).toFloat()
    val tabsBackdrop = rememberLayerBackdrop()
    val density = LocalDensity.current
    val paddingPx = with(density) { face.inner.toPx() }
    val overhangPx = with(density) { face.overhang.toPx() }
    val lensScale = face.pill.value / FloatingBarSpec.PILL_DP.toFloat()
    val isLtr = LocalLayoutDirection.current == LayoutDirection.Ltr
    val animationScope = rememberCoroutineScope()
    val onSelectUpdated by rememberUpdatedState(onSelect)
    val onDragFractionState = rememberUpdatedState(onDragFraction)
    var tabWidthPx by remember { mutableFloatStateOf(0f) }
    var totalWidthPx by remember { mutableFloatStateOf(0f) }
    val initialIndex = selected.coerceIn(0, tabs.lastIndex).toFloat()
    val sent = remember { intArrayOf(initialIndex.toInt()) }
    val clock = rememberIndicatorClock(initialIndex)
    var aim by remember { mutableFloatStateOf(initialIndex) }
    var kick by remember { mutableIntStateOf(0) }
    val selectedIndex = selected.coerceIn(0, tabs.lastIndex).toFloat()
    val follow = remember(tabs.size) { PillFollow(tabs.size, initialIndex.toInt()) }
    val resting = driveIndicator(
        clock = clock,
        target = aim,
        motion = motion,
        kick = kick,
        paused = false,
    )
    val dragPx = remember { FloatArray(1) }
    val dampedDrag = remember(animationScope, tabs.size, isLtr) {
        fun choose(page: Int) {
            if (page == sent[0]) return
            sent[0] = page
            onSelectUpdated(page)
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
                if (tabWidthPx > 0f) onDragFractionState.value?.invoke(follow.aim, tabWidthPx)
            },
            onDragStopped = {
                val page = follow.release()
                clock.place(follow.aim)
                aim = follow.aim
                kick++
                updateValue(follow.aim)
                choose(page)
                onDragFractionState.value?.invoke(Float.NaN, tabWidthPx)
            },
            onDragCancelled = {
                val page = follow.cancel()
                clock.place(follow.aim)
                aim = follow.aim
                kick++
                updateValue(follow.aim)
                choose(page)
                onDragFractionState.value?.invoke(Float.NaN, tabWidthPx)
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
                    onDragFractionState.value?.invoke(fraction, tabWidthPx)
                }
            },
        )
    }
    LaunchedEffect(selectedIndex) {
        if (follow.dragging) return@LaunchedEffect
        follow.sync(selectedIndex.toInt())
        sent[0] = selectedIndex.toInt()
        aim = selectedIndex
        val parked = abs(dampedDrag.value - selectedIndex) <= 0.001f
        if (parked) {
            clock.place(selectedIndex)
            dampedDrag.placeValue(selectedIndex)
        } else {
            dampedDrag.updateValue(selectedIndex)
        }
    }
    val shown = (if (motion) dampedDrag.value else resting).coerceIn(0f, last)
    val pageBackdrop = backdrop
    val combined = if (pageBackdrop == null) tabsBackdrop else rememberCombinedBackdrop(pageBackdrop, tabsBackdrop)
    val glassEffects: BackdropEffectScope.() -> Unit = remember { { liquidGlass() } }
    val glassSurface: androidx.compose.ui.graphics.drawscope.DrawScope.() -> Unit = remember(paint, observeSample) {
        {
            observeSample()
            drawRect(paint.glassTint)
        }
    }
    val shapeOf = remember(pillShape) { { pillShape } }
    val bodyBase = remember {
        EdgeStroke(
            width = 1.dp,
            bevel = 2.0.dp,
            color = Color.White.copy(alpha = 0.12f),
            primary = EdgeLightSource(x = 0.5f, y = -0.3f, z = -0.05f, color = Color.White, intensity = 1f),
            secondary = EdgeLightSource(x = 0.5f, y = 0.8f, z = -0.5f, color = Color.White, intensity = 0.4f),
            peak = EdgePeak.Axial,
        )
    }
    val bodyStroke = rememberGravityRotatedStroke(bodyBase, extraDegrees = -45f)
    val pillStroke = rememberGravityRotatedStroke(bodyBase, extraDegrees = 90f)
    val bodyFront: androidx.compose.ui.graphics.drawscope.DrawScope.() -> Unit = remember(bodyStroke, pillShape) {
        {
            drawEdgeStroke(shape = pillShape, stroke = bodyStroke.value, alpha = 0.75f)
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
    val press = if (motion) dampedDrag.pressProgress else 0f
    val iconScale = lerp(1f, 1.2f, press)
    val iconColor = paint.onSurface
    val accentColor = paint.primary
    val sample = pageBackdrop != null
    Box(modifier.height(face.capsule)) {
        if (sample && pageBackdrop != null) {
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
        if (!sample) {
            Box(
                Modifier
                    .matchParentSize()
                    .graphicsLayer(bodyScale)
                    .clip(pillShape)
                    .background(paint.surface)
                    .border(1.dp, paint.hairline, pillShape),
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
            tabs.forEachIndexed { index, _ ->
                ParkTabFace(
                    index = index,
                    label = labels.getOrElse(index) { rootLabels[index] },
                    color = iconColor,
                    selected = index == selected,
                    scale = iconScale,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    onClick = if (motion) null else ({ onSelect(index) }),
                    onActivate = { onSelect(index) },
                    icon = face.icon,
                    labelSize = face.label,
                    line = face.line,
                    gap = face.gap,
                    badge = badges.getOrNull(index) ?: 0,
                )
            }
        }
        if (sample && pageBackdrop != null) {
            // 选中药丸单独采样一次，让图标/标签被折射进液态玻璃。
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
                tabs.forEachIndexed { index, _ ->
                    ParkTabFace(
                        index = index,
                        label = labels.getOrElse(index) { rootLabels[index] },
                        color = accentColor,
                        selected = false,
                        scale = 1f,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        onClick = null,
                        onActivate = {},
                        icon = face.icon,
                        labelSize = face.label,
                        line = face.line,
                        gap = face.gap,
                        badge = 0,
                        showBadge = false,
                    )
                }
            }
        }
        if (tabWidthPx > 0f) {
            val pressStep = (press * 20f).toInt()
            val darkBar = paint.dark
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
            val pillSurface: androidx.compose.ui.graphics.drawscope.DrawScope.() -> Unit = remember(paint, darkBar, pressStep, observeSample) {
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
                if (sample && pageBackdrop != null) {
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
                if (!sample) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .graphicsLayer(pillScale)
                            .background(paint.pill, CircleShape),
                    )
                }
            }
        }
    }
}

/**
 * 宽屏根导航侧栏：保留发现/收藏/下载/我的四入口、图标/角标/选中态与点按切换，
 * 外观改为宿主卡片/玻璃胶囊 + 选中药丸，替代 Material NavigationRail。
 */
@Composable
internal fun ParkRootSideRail(
    selected: Int,
    tr: (String) -> String,
    select: (Int) -> Unit,
    badges: List<Int>,
    backdrop: Backdrop?,
    modifier: Modifier = Modifier,
) {
    val colors = MiuixTheme.colorScheme
    val card = GroupedSurface.card(colors)
    val lightCard = card.red + card.green + card.blue > 1.5f
    val pill = if (lightCard) colors.surfaceContainerHigh else colors.surfaceContainerHighest
    val hairline = Color.White.copy(alpha = 0.12f)
    val shape = RoundedCornerShape(36.dp)
    val glassShape = GlassShape(36.dp)
    val dark = colors.background.luminance() < 0.5f
    Column(
        modifier = modifier
            .width(96.dp)
            .fillMaxHeight()
            .padding(horizontal = 8.dp, vertical = 12.dp)
            .clip(shape)
            .then(
                if (backdrop != null && isRuntimeShaderSupported()) {
                    Modifier.glassPanel(
                        backdrop = backdrop,
                        shape = glassShape,
                        style = GlassDefaults.style(dark),
                        shadow = null,
                        shading = true,
                    )
                } else {
                    Modifier.background(card).border(1.dp, hairline, shape)
                },
            )
            .selectableGroup()
            .padding(vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
    ) {
        rootLabels.forEachIndexed { index, label ->
            val active = index == selected
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(64.dp)
                    .padding(horizontal = 6.dp)
                    .clip(RoundedCornerShape(26.dp))
                    .background(if (active) pill else Color.Transparent),
                contentAlignment = Alignment.Center,
            ) {
                ParkTabFace(
                    index = index,
                    label = tr(label),
                    color = colors.onSurface,
                    selected = active,
                    scale = 1f,
                    modifier = Modifier.fillMaxSize(),
                    onClick = { select(index) },
                    onActivate = { select(index) },
                    icon = 24.dp,
                    labelSize = 11.sp,
                    line = 14.sp,
                    gap = 4.dp,
                    badge = badges.getOrNull(index) ?: 0,
                )
            }
        }
    }
}

@Composable
private fun ParkTabFace(
    index: Int,
    label: String,
    color: Color,
    selected: Boolean,
    scale: Float,
    modifier: Modifier,
    onClick: (() -> Unit)?,
    onActivate: () -> Unit,
    icon: Dp = FloatingBarSpec.ICON_DP.dp,
    labelSize: TextUnit = FloatingBarSpec.LABEL_SP.sp,
    line: TextUnit = FloatingBarSpec.LABEL_LINE_SP.sp,
    gap: Dp = FloatingBarSpec.LABEL_GAP_DP.dp,
    badge: Int = 0,
    showBadge: Boolean = true,
) {
    Column(
        modifier
            .semantics {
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
        val content: @Composable () -> Unit = {
            Icon(
                painterResource(if (selected) activeIcons[index] else rootIcons[index]),
                contentDescription = null,
                modifier = Modifier.size(icon),
                tint = color,
            )
        }
        if (showBadge && badge > 0) {
            BadgedBox(badge = { Badge { Text(badge.toString()) } }) { content() }
        } else {
            content()
        }
        Text(
            label,
            color = color,
            fontSize = labelSize,
            lineHeight = line,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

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

@Composable
private fun rootWidestLabelDp(labels: List<String> = rootLabels): Float {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val widest = labels.maxOf { label ->
        measurer.measure(
            text = label,
            style = TextStyle(
                fontSize = FloatingBarSpec.LABEL_SP.sp,
                lineHeight = FloatingBarSpec.LABEL_LINE_SP.sp,
            ),
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Visible,
        ).size.width
    }
    return with(density) { widest.toDp().value }
}

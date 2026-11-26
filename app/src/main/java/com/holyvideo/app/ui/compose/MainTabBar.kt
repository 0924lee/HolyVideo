package com.holyvideo.app.ui.compose

import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.captionBar
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.holyvideo.app.shell.Appearance
import com.holyvideo.app.shell.AppearancePolicy
import com.holyvideo.app.shell.BarSurface
import com.holyvideo.app.shell.BarTone
import com.holyvideo.app.shell.FloatingBarSpec
import com.holyvideo.app.shell.MainTab
import com.holyvideo.app.shell.ShellMotion
import com.holyvideo.app.shell.ShellNavigation
import com.holyvideo.app.ui.compose.liquid.BlurFillHighlight
import com.holyvideo.app.ui.compose.liquid.BlurOnlyRadius
import com.holyvideo.app.ui.compose.liquid.HolyLiquidCapsule
import com.holyvideo.app.ui.compose.liquid.pillDrawGutterDp
import com.holyvideo.app.ui.compose.liquid.playGlassPlate
import com.holyvideo.app.ui.compose.liquid.TabFace
import com.holyvideo.app.ui.compose.liquid.catalogBlur
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.BackdropEffectScope
import top.yukonga.miuix.kmp.blur.blur
import top.yukonga.miuix.kmp.blur.drawBackdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassNavigationBar
import top.yukonga.miuix.kmp.glass.GlassNavigationItem
import top.yukonga.miuix.kmp.material.GlassDefaults
import top.yukonga.miuix.kmp.material.drawEdgeStroke
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun MainTabBar(
    selected: MainTab,
    floating: Boolean,
    surface: BarSurface,
    backdrop: Backdrop?,
    onSelect: (MainTab) -> Unit,
    onHeight: (Int) -> Unit,
    modifier: Modifier = Modifier,
    videoUnderlay: Boolean = false,
    chrome: BarChrome? = null,
    paint: BarPaint? = null,
    observeSample: () -> Int = { 0 },
) {
    val motion = ShellMotion.animates(animatorScale())
    val tone = paint
    val chain = when {
        tone != null -> {
            val material = BarTone.material(tone.glass, tone.blur, tone.catalog)
            if (tone.veil && tone.catalog <= 0f) "$material play-clear" else material
        }
        videoUnderlay -> "play-clear"
        else -> AppearancePolicy.barChain(surface, Build.VERSION.SDK_INT, backdrop != null)
    }
    LaunchedEffect(chain, floating) {
        ScreenLog.action("bar-chain", "chain=$chain float=$floating sdk=${Build.VERSION.SDK_INT}")
    }
    if (floating) {
        FloatingTabs(
            selected = selected,
            surface = surface,
            chain = chain,
            backdrop = backdrop,
            motion = motion,
            videoUnderlay = videoUnderlay,
            chrome = chrome,
            paint = paint,
            observeSample = observeSample,
            onSelect = onSelect,
            onHeight = onHeight,
            modifier = modifier,
        )
    } else {
        val onPlay = videoUnderlay || (paint?.catalog ?: 1f) < 0.5f
        if (onPlay) {
            HolyTheme(Appearance().forPlayBar()) {
                OfficialTabs(
                    selected = selected,
                    backdrop = null,
                    videoSample = true,
                    dark = true,
                    onSelect = onSelect,
                    onHeight = onHeight,
                    modifier = modifier,
                )
            }
        } else {
            OfficialTabs(
                selected = selected,
                backdrop = backdrop?.takeIf { Build.VERSION.SDK_INT >= Appearance.GLASS_SDK },
                dark = MiuixTheme.colorScheme.background.luminance() < 0.5f,
                onSelect = onSelect,
                onHeight = onHeight,
                modifier = modifier,
            )
        }
    }
}

/**
 * Official Miuix glass bar used only while the floating bar is off.
 * The floating path stays on [FloatingTabs].
 */
@Composable
private fun OfficialTabs(
    selected: MainTab,
    backdrop: Backdrop?,
    dark: Boolean,
    onSelect: (MainTab) -> Unit,
    onHeight: (Int) -> Unit,
    modifier: Modifier,
    videoSample: Boolean = false,
) {
    val tabs = ShellNavigation.tabs
    val index = tabs.indexOf(selected).coerceAtLeast(0)
    val scheme = MiuixTheme.colorScheme
    val selectedColor = scheme.onSurface
    val unselectedColor = selectedColor.copy(alpha = 0.62f)
    val density = LocalDensity.current
    val bottom = with(density) {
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
    // The catalog shell slides with setTranslationX. Sampling that layer leaves
    // the capsule's two sides on different pixels after the shell settles.
    // Official glass samples this view's own layer. Play draws a TextureView
    // copy into it. Other pages draw the pixels currently under the bar, from
    // the shell's window position, into the same layer. The shell backdrop is
    // not passed in. key() drops the previous recording when play is left.
    // The recorded layer is clipped to the capsule so it does not cover the page.
    val local = key(videoSample) { rememberLayerBackdrop() }
    val record = videoSample || backdrop != null
    Box(modifier.onSizeChanged { onHeight(it.height) }) {
        if (record) {
            Box(
                Modifier
                    .matchParentSize()
                    .padding(start = 12.dp, end = 12.dp, bottom = bottom)
                    .clip(CircleShape)
                    .layerBackdrop(local),
            ) {
                if (videoSample) {
                    PlayBarVideoPlate()
                } else {
                    Box(Modifier.fillMaxSize()) {
                        Box(
                            Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .height(900.dp),
                        ) {
                            CatalogWash()
                        }
                        PageBarPlate()
                    }
                }
            }
        }
        GlassNavigationBar(
            items = tabs.map { tab ->
                GlassNavigationItem(
                    icon = tabIcon(tab),
                    label = ShellNavigation.label(tab),
                    contentDescription = ShellNavigation.label(tab),
                )
            },
            selectedIndex = index,
            onSelect = { onSelect(tabs[it]) },
            backdrop = if (record) local else null,
            defaultWindowInsetsPadding = false,
            modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = bottom),
            style = GlassDefaults.style(dark),
            selectedColor = selectedColor,
            unselectedColor = unselectedColor,
        )
    }
}

@Composable
private fun FloatingTabs(
    selected: MainTab,
    surface: BarSurface,
    chain: String,
    backdrop: Backdrop?,
    motion: Boolean,
    videoUnderlay: Boolean,
    chrome: BarChrome?,
    paint: BarPaint?,
    observeSample: () -> Int,
    onSelect: (MainTab) -> Unit,
    onHeight: (Int) -> Unit,
    modifier: Modifier,
) {
    val colors = MiuixTheme.colorScheme
    val target = ShellNavigation.tabs.indexOf(selected).coerceAtLeast(0).toFloat()
    val clock = rememberIndicatorClock(target)
    val highlight = driveIndicator(clock, target, motion, kick = 0, paused = false)
    val shape = CircleShape
    val card = GroupedSurface.card(colors)
    val density = LocalDensity.current
    val nav = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val gap = FloatingBarSpec.bottomGapDp(if (nav > 0.dp) 1 else 0).dp
    val glassOn = paint?.glass == true || (paint == null && !videoUnderlay && chain == "miuix-glass")
    val gutterDp = if (glassOn && backdrop != null && (paint == null || paint.catalog > 0f)) pillDrawGutterDp() else 0f
    val gutterPx = with(density) { gutterDp.dp.toPx() }
    val pill = if (videoUnderlay) {
        colors.surfaceContainerHigh.copy(alpha = 0.78f)
    } else if (card.red + card.green + card.blue > 1.5f) {
        colors.surfaceContainerHigh
    } else {
        colors.surfaceContainerHighest
    }
    val labelDp = widestLabelDp()
    Column(
        modifier
            .fillMaxWidth()
            .onSizeChanged { onHeight((it.height - gutterPx).toInt().coerceAtLeast(0)) }
            .padding(bottom = nav + gap),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (gutterDp > 0f) {
            Spacer(Modifier.fillMaxWidth().height(gutterDp.dp))
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val metrics = FloatingBarSpec.metrics(ShellNavigation.tabs.size, maxWidth.value, labelDp)
            val capsule = Modifier
                .align(Alignment.Center)
                .width(metrics.capsuleDp.dp)
            val captured = backdrop
            if (glassOn) {
                HolyLiquidCapsule(
                    selected = selected,
                    backdrop = captured,
                    motion = motion,
                    onSelect = onSelect,
                    modifier = capsule,
                    chrome = chrome,
                    paint = paint,
                    observeSample = observeSample,
                )
            } else {
                PlainCapsule(
                    selected = selected,
                    highlight = highlight,
                    itemDp = metrics.itemDp,
                    surface = surface,
                    chain = chain,
                    backdrop = captured,
                    pill = pill,
                    fill = card,
                    shape = shape,
                    motion = motion,
                    videoUnderlay = videoUnderlay,
                    chrome = chrome,
                    paint = paint,
                    observeSample = observeSample,
                    onSelect = onSelect,
                    modifier = capsule,
                )
            }
        }
    }
}

@Composable
private fun PlainCapsule(
    selected: MainTab,
    highlight: Float,
    itemDp: Float,
    surface: BarSurface,
    chain: String,
    backdrop: Backdrop?,
    pill: Color,
    fill: Color,
    shape: androidx.compose.ui.graphics.Shape,
    motion: Boolean,
    videoUnderlay: Boolean,
    chrome: BarChrome?,
    paint: BarPaint?,
    observeSample: () -> Int,
    onSelect: (MainTab) -> Unit,
    modifier: Modifier,
) {
    val colors = MiuixTheme.colorScheme
    val item = itemDp.dp
    val density = LocalDensity.current
    val isLtr = LocalLayoutDirection.current == LayoutDirection.Ltr
    val slop = LocalViewConfiguration.current.touchSlop
    val paddingPx = with(density) { FloatingBarSpec.INNER_DP.dp.toPx() }
    var totalWidthPx by remember { mutableFloatStateOf(0f) }
    val tabs = ShellNavigation.tabs
    val veil = colors.surface.copy(alpha = 0.62f)
    val blurPx = with(density) { BlurOnlyRadius.toPx() }
    val blurEffects: BackdropEffectScope.() -> Unit = remember(blurPx) { { blur(blurPx, blurPx) } }
    val blurSurface: androidx.compose.ui.graphics.drawscope.DrawScope.() -> Unit = remember(chrome, observeSample) {
        {
            observeSample()
            drawRect(chrome?.glassTint ?: Color.Transparent)
        }
    }
    val shapeOf = remember(shape) { { shape } }
    val drawnPill = paint?.pill ?: pill
    val glyph = paint?.onSurface ?: colors.onSurface
    val plateFade = when {
        paint == null -> 0f
        (paint.blur || paint.glass) && backdrop != null -> (1f - paint.catalog).coerceIn(0f, 1f)
        else -> 1f
    }
    Box(
        modifier
            .height(FloatingBarSpec.CAPSULE_DP.dp)
            .then(
                when {
                    paint != null -> Modifier
                    videoUnderlay -> Modifier
                        .playGlassPlate(shape, veil)
                    chain == "miuix-blur" && backdrop != null -> Modifier.catalogBlur(
                        backdrop = backdrop,
                        shape = shape,
                        tint = colors.surfaceContainer.copy(alpha = 0.4f),
                        highlight = BlurFillHighlight,
                        radius = BlurOnlyRadius,
                    )
                    else -> Modifier
                        .clip(shape)
                        .background(fill)
                        .border(1.dp, Color.White.copy(alpha = if (surface == BarSurface.Glass) 0.16f else 0.10f), shape)
                },
            ),
    ) {
        if (paint != null && paint.blur && backdrop != null && paint.catalog > 0f) {
            Box(
                Modifier
                    .matchParentSize()
                    .drawBackdrop(
                        backdrop = backdrop,
                        shape = shapeOf,
                        effects = blurEffects,
                        onDrawFront = { drawEdgeStroke(shape, BlurFillHighlight) },
                        onDrawSurface = blurSurface,
                    ),
            )
        }
        if (paint != null && plateFade > 0f) {
            Box(
                Modifier
                    .matchParentSize()
                    .playGlassPlate(
                        shape,
                        paint.surface.copy(alpha = paint.surface.alpha * plateFade),
                    ),
            )
        }
        Box(
            Modifier
                .align(Alignment.CenterStart)
                .graphicsLayer {
                    translationX = FloatingBarSpec.INNER_DP.dp.toPx() + item.toPx() * highlight
                }
                .width(item)
                .height(FloatingBarSpec.PILL_DP.dp)
                .background(drawnPill, CircleShape),
        )
        Row(
            Modifier
                .fillMaxSize()
                .onSizeChanged { totalWidthPx = it.width.toFloat() }
                .tabPress(
                    enabled = motion,
                    count = tabs.size,
                    tabWidthPx = { ((totalWidthPx - paddingPx * 2f) / tabs.size).coerceAtLeast(0f) },
                    totalWidthPx = { totalWidthPx },
                    paddingPx = paddingPx,
                    isLtr = isLtr,
                    slopPx = slop,
                    onIndex = { index -> onSelect(tabs[index]) },
                )
                .padding(FloatingBarSpec.INNER_DP.dp)
                .selectableGroup(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            tabs.forEach { tab ->
                TabFace(
                    tab = tab,
                    color = glyph,
                    selected = tab == selected,
                    scale = 1f,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    onClick = if (motion) null else ({ onSelect(tab) }),
                    onActivate = { onSelect(tab) },
                )
            }
        }
    }
}

@Composable
private fun widestLabelDp(): Float {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val widest = ShellNavigation.tabs.maxOf { tab ->
        measurer.measure(
            text = ShellNavigation.label(tab),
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

internal fun tabIcon(tab: MainTab): ImageVector = when (tab) {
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

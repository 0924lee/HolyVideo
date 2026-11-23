package com.holyvideo.app.ui.compose

import android.os.Build
import android.provider.Settings
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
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
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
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
import com.holyvideo.app.shell.AppearancePolicy
import com.holyvideo.app.shell.BarSurface
import com.holyvideo.app.shell.FloatingBarSpec
import com.holyvideo.app.shell.MainTab
import com.holyvideo.app.shell.ShellMotion
import com.holyvideo.app.shell.ShellNavigation
import com.holyvideo.app.ui.compose.liquid.BlurFillHighlight
import com.holyvideo.app.ui.compose.liquid.BlurOnlyRadius
import com.holyvideo.app.ui.compose.liquid.DockBlurShape
import com.holyvideo.app.ui.compose.liquid.HolyLiquidCapsule
import com.holyvideo.app.ui.compose.liquid.TabFace
import com.holyvideo.app.ui.compose.liquid.catalogBlur
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun MainTabBar(
    selected: MainTab,
    floating: Boolean,
    surface: BarSurface,
    backdrop: Backdrop?,
    onSelect: (MainTab) -> Unit,
    onHeight: (Int) -> Unit,
    indicator: Float = ShellNavigation.tabs.indexOf(selected).coerceAtLeast(0).toFloat(),
    modifier: Modifier = Modifier,
    playerSample: PlayerSample? = null,
) {
    val motion = ShellMotion.animates(animatorScale())
    val chain = AppearancePolicy.barChain(surface, Build.VERSION.SDK_INT, backdrop != null)
    LaunchedEffect(chain, floating) {
        ScreenLog.action("bar-chain", "chain=$chain float=$floating sdk=${Build.VERSION.SDK_INT}")
    }
    if (floating) {
        FloatingTabs(
            selected = selected,
            indicator = indicator,
            surface = surface,
            chain = chain,
            backdrop = backdrop,
            motion = motion,
            playerSample = playerSample,
            onSelect = onSelect,
            onHeight = onHeight,
            modifier = modifier,
        )
    } else {
        DockedTabs(
            selected = selected,
            chain = chain,
            backdrop = backdrop,
            motion = motion,
            playerSample = playerSample,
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
    chain: String,
    backdrop: Backdrop?,
    motion: Boolean,
    playerSample: PlayerSample?,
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
    val nav = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val gap = FloatingBarSpec.bottomGapDp(if (nav > 0.dp) 1 else 0).dp
    val pill = if (card.red + card.green + card.blue > 1.5f) {
        colors.surfaceContainerHigh
    } else {
        colors.surfaceContainerHighest
    }
    val density = LocalDensity.current
    val labelDp = widestLabelDp()
    var region by remember { mutableStateOf<PlayerRegion?>(null) }
    SampleBehind(playerSample, chain, region)
    Column(
        modifier
            .fillMaxWidth()
            .onSizeChanged { onHeight(it.height) }
            .padding(bottom = nav + gap),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val metrics = FloatingBarSpec.metrics(ShellNavigation.tabs.size, maxWidth.value, labelDp)
            val capsule = Modifier
                .align(Alignment.Center)
                .width(metrics.capsuleDp.dp)
                .onGloballyPositioned { coords ->
                    if (!coords.isAttached) return@onGloballyPositioned
                    val pad = with(density) { 48.dp.toPx() }
                    val pos = coords.positionInWindow()
                    region = PlayerRegion(
                        left = pos.x - pad,
                        top = pos.y - pad,
                        width = coords.size.width + pad * 2f,
                        height = coords.size.height + pad * 2f,
                    )
                }
            val captured = backdrop
            if (chain == "miuix-glass" && captured != null) {
                HolyLiquidCapsule(
                    selected = selected,
                    indicator = indicator,
                    backdrop = captured,
                    motion = motion,
                    onSelect = onSelect,
                    modifier = capsule,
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
    Box(
        modifier
            .height(FloatingBarSpec.CAPSULE_DP.dp)
            .then(
                if (chain == "miuix-blur" && backdrop != null) {
                    Modifier.catalogBlur(
                        backdrop = backdrop,
                        shape = shape,
                        tint = colors.surfaceContainer.copy(alpha = 0.4f),
                        highlight = BlurFillHighlight,
                        radius = BlurOnlyRadius,
                    )
                } else {
                    Modifier
                        .clip(shape)
                        .background(fill)
                        .border(1.dp, Color.White.copy(alpha = if (surface == BarSurface.Glass) 0.16f else 0.10f), shape)
                },
            ),
    ) {
        Box(
            Modifier
                .align(Alignment.CenterStart)
                .graphicsLayer {
                    translationX = FloatingBarSpec.INNER_DP.dp.toPx() + item.toPx() * highlight
                }
                .width(item)
                .height(FloatingBarSpec.PILL_DP.dp)
                .background(pill, CircleShape),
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
                    color = colors.onSurface,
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
private fun SampleBehind(sample: PlayerSample?, chain: String, region: PlayerRegion?) {
    val latest = rememberUpdatedState(region)
    LaunchedEffect(sample, chain) {
        val source = sample ?: return@LaunchedEffect
        if (chain != "miuix-glass" && chain != "miuix-blur") return@LaunchedEffect
        while (true) {
            latest.value?.let(source::request)
            delay(500)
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

@Composable
private fun DockedTabs(
    selected: MainTab,
    chain: String,
    backdrop: Backdrop?,
    motion: Boolean,
    playerSample: PlayerSample?,
    onSelect: (MainTab) -> Unit,
    onHeight: (Int) -> Unit,
    modifier: Modifier,
) {
    val density = LocalDensity.current
    val isLtr = LocalLayoutDirection.current == LayoutDirection.Ltr
    val slop = LocalViewConfiguration.current.touchSlop
    val nav = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    var region by remember { mutableStateOf<PlayerRegion?>(null) }
    var totalWidthPx by remember { mutableFloatStateOf(0f) }
    SampleBehind(playerSample, chain, region)
    val colors = MiuixTheme.colorScheme
    val captured = if (chain == "miuix-blur") backdrop else null
    val bar = if (captured != null) Color.Transparent else colors.surface
    val tabs = ShellNavigation.tabs
    Column(
        modifier
            .fillMaxWidth()
            .onSizeChanged { onHeight(it.height) }
            .onGloballyPositioned { coords ->
                if (!coords.isAttached) return@onGloballyPositioned
                val pad = with(density) { 48.dp.toPx() }
                val pos = coords.positionInWindow()
                region = PlayerRegion(
                    left = pos.x - pad,
                    top = pos.y - pad,
                    width = coords.size.width + pad * 2f,
                    height = coords.size.height + pad * 2f,
                )
            }
            .then(
                if (captured != null) {
                    Modifier.catalogBlur(
                        backdrop = captured,
                        shape = DockBlurShape,
                        tint = colors.surface.copy(alpha = 0.55f),
                        highlight = BlurFillHighlight,
                        radius = BlurOnlyRadius,
                    )
                } else {
                    Modifier.background(bar)
                },
            )
            .padding(bottom = nav),
    ) {
        if (captured == null) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(colors.dividerLine))
        }
        Row(
            Modifier
                .fillMaxWidth()
                .height(FloatingBarSpec.CAPSULE_DP.dp)
                .onSizeChanged { totalWidthPx = it.width.toFloat() }
                .tabPress(
                    enabled = motion,
                    count = tabs.size,
                    tabWidthPx = { (totalWidthPx / tabs.size).coerceAtLeast(0f) },
                    totalWidthPx = { totalWidthPx },
                    paddingPx = 0f,
                    isLtr = isLtr,
                    slopPx = slop,
                    onIndex = { index -> onSelect(tabs[index]) },
                )
                .selectableGroup(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            tabs.forEach { tab ->
                TabFace(
                    tab = tab,
                    color = if (tab == selected) colors.primary else colors.onSurface,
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

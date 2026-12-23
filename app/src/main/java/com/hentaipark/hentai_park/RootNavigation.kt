package com.hentaipark.hentai_park

import com.holyvideo.app.R
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.holyvideo.app.leepark.LocalParkAppearance
import com.holyvideo.app.leepark.LocalParkBackgroundBackdrop
import com.holyvideo.app.leepark.miuix3.*
import com.holyvideo.app.ui.compose.LocalCatalogPageBackdrop
import com.holyvideo.app.ui.compose.pacedCatalogSpring
import com.holyvideo.app.ui.compose.rememberAnimatorScale
import com.holyvideo.app.ui.compose.rememberCatalogBackdrop
import com.holyvideo.app.ui.compose.liquid.rememberCombinedBackdrop
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal val rootLabels = listOf("发现", "收藏", "下载", "我的")
internal val rootIcons = listOf(R.drawable.nav_discovery, R.drawable.nav_favorites, R.drawable.nav_downloads, R.drawable.nav_account)
internal val activeIcons = listOf(R.drawable.discover_selected, R.drawable.favorites_selected, R.drawable.download_selected, R.drawable.account_selected)

/**
 * 根页面滚动内容底部留白：底栏会盖在内容上方（内容可从玻璃下穿过），
 * 列表尾部按这个值预留，使最后一项能滚出底栏和系统导航区。
 */
internal val LocalRootContentBottomInset = staticCompositionLocalOf { 0.dp }

@Composable
internal fun RootNavigation(selected: Int, tr: (String) -> String, select: (Int) -> Unit,
                             badges: List<Int> = emptyList(), content: @Composable () -> Unit) {
    val window = LocalConfiguration.current
    val rail = window.screenWidthDp >= 840 && minOf(window.screenWidthDp, window.screenHeightDp) >= 600
    val icon: @Composable (Int) -> Unit = { i -> Icon(painterResource(if(i==selected) activeIcons[i] else rootIcons[i]), contentDescription = null) }
    if (rail) {
        val railBackdrop = LocalParkBackgroundBackdrop.current ?: LocalCatalogPageBackdrop.current
        val railMotion = rememberAnimatorScale() > 0f
        val railDensity = LocalDensity.current
        val railShift = remember { Animatable(0f) }
        val railAlpha = remember { Animatable(1f) }
        var prevRailTab by remember { mutableIntStateOf(selected) }
        LaunchedEffect(selected) {
            val prev = prevRailTab
            prevRailTab = selected
            if (prev == selected) return@LaunchedEffect
            if (!railMotion) {
                railShift.snapTo(0f)
                railAlpha.snapTo(1f)
                return@LaunchedEffect
            }
            val dir = parkTabDirection(prev, selected)
            val travel = with(railDensity) { 20.dp.toPx() }
            railShift.snapTo(dir * travel)
            railAlpha.snapTo(0.72f)
            coroutineScope {
                launch { railShift.animateTo(0f, pacedCatalogSpring()) }
                launch { railAlpha.animateTo(1f, pacedCatalogSpring()) }
            }
        }
        Row(Modifier.fillMaxSize().statusBarsPadding()) {
            ParkRootSideRail(
                selected = selected,
                tr = tr,
                select = select,
                badges = badges,
                backdrop = railBackdrop,
            )
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .navigationBarsPadding()
                    .graphicsLayer {
                        clip = true
                        translationY = railShift.value
                        alpha = railAlpha.value
                    },
            ) {
                CompositionLocalProvider(LocalRootContentBottomInset provides 0.dp) { content() }
            }
        }
        return
    }

    val appearance = LocalParkAppearance.current
    val shellBackdrop = rememberCatalogBackdrop()
    val pageBackdrop = LocalParkBackgroundBackdrop.current ?: LocalCatalogPageBackdrop.current
    val needsSample = shellBackdrop != null && (appearance.glass || appearance.blur)
    val barBackdrop: top.yukonga.miuix.kmp.blur.Backdrop? = if (needsSample && shellBackdrop != null) {
        if (pageBackdrop != null) rememberCombinedBackdrop(pageBackdrop, shellBackdrop) else shellBackdrop
    } else null
    val barInset = rootBarHeight(appearance.floatingBar) + 12.dp
    val motion = rememberAnimatorScale() > 0f
    val density = LocalDensity.current
    val isLtr = LocalLayoutDirection.current == LayoutDirection.Ltr
    val pageShift = remember { Animatable(0f) }
    val pageAlpha = remember { Animatable(1f) }
    val dragFraction = remember { mutableFloatStateOf(Float.NaN) }
    val dragTabWidth = remember { mutableFloatStateOf(0f) }
    var previousSelected by remember { mutableIntStateOf(selected) }
    LaunchedEffect(selected) {
        val previous = previousSelected
        previousSelected = selected
        if (previous == selected) return@LaunchedEffect
        if (!dragFraction.floatValue.isNaN()) {
            pageShift.snapTo(0f)
            pageAlpha.snapTo(1f)
            return@LaunchedEffect
        }
        if (!motion) {
            pageShift.snapTo(0f)
            pageAlpha.snapTo(1f)
            return@LaunchedEffect
        }
        val direction = parkTabDirection(previous, selected)
        val signed = if (isLtr) direction else -direction
        val travel = with(density) { 28.dp.toPx() }
        pageShift.snapTo(signed * travel)
        pageAlpha.snapTo(0.68f)
        coroutineScope {
            launch { pageShift.animateTo(0f, pacedCatalogSpring()) }
            launch { pageAlpha.animateTo(1f, pacedCatalogSpring()) }
        }
    }
    Box(Modifier.fillMaxSize()) {
        // 页面背景由 ParkTheme 在整个窗口铺一层 wash（含自定义背景/玻璃）；这里只录制内容本身，
        // 底栏用 CombinedBackdrop(页面 wash，滚动内容) 采样，避免在状态栏下方重画一层渐变造成断线。
        CompositionLocalProvider(LocalRootContentBottomInset provides barInset) {
            Box(
                Modifier
                    .fillMaxSize()
                    .then(if (needsSample && shellBackdrop != null) Modifier.layerBackdrop(shellBackdrop) else Modifier),
            ) {
                Box(
                    Modifier
                        .fillMaxSize()
                        // 图层放在 statusBarsPadding 外层：整屏尺寸不裁掉顶栏向状态栏延伸的玻璃背景；
                        // “我的”页由宿主 GlassTopAppBar 自己处理状态栏内边距并延伸到 y=0，
                        // 其他根页内容整体避开状态栏，但根页顶栏玻璃带可向上覆盖状态栏区域。
                        .graphicsLayer {
                            clip = true
                            val fraction = dragFraction.floatValue
                            translationX = if (!fraction.isNaN()) {
                                parkDragTranslation(selected, fraction, dragTabWidth.floatValue)
                            } else {
                                pageShift.value
                            }
                            alpha = if (!fraction.isNaN()) {
                                parkDragAlpha(selected, fraction) * pageAlpha.value
                            } else {
                                pageAlpha.value
                            }
                        }
                        .then(if (selected == 0 || selected == 3) Modifier else Modifier.statusBarsPadding()),
                ) { content() }
            }
        }
        ParkRootBar(
            selected = selected,
            tr = tr,
            select = select,
            badges = badges,
            backdrop = barBackdrop,
            modifier = Modifier.align(Alignment.BottomCenter),
            onDragFraction = { fraction, widthPx ->
                dragFraction.floatValue = fraction
                if (!fraction.isNaN()) dragTabWidth.floatValue = widthPx
            },
        )
    }
}

/** 底栏拖动时根页面按手指位移连续跟手：每跨一个 tab 位移一格的宽度，保持 1:1 位移。 */
internal fun parkDragTranslation(selected: Int, fraction: Float, tabWidthPx: Float): Float =
    (selected - fraction) * tabWidthPx

/** 底栏拖动时根页面随距离渐隐，松手切页恢复由常规切页弹簧衔接。 */
internal fun parkDragAlpha(selected: Int, fraction: Float): Float =
    1f - 0.35f * kotlin.math.min(1f, kotlin.math.abs(selected - fraction))

@Composable
private fun RootLabel(label: String) {
    BasicText(label,style=LocalTextStyle.current.copy(color=LocalContentColor.current),
        maxLines=1,softWrap=false,autoSize=TextAutoSize.StepBased(minFontSize=8.sp,maxFontSize=12.sp,stepSize=.5.sp))
}

/** “我的”根页宿主官方玻璃顶栏：标题 + HentaiPark，供滚动内容从下方穿过并渐进模糊。 */
@Composable
internal fun RootGlassHeader(
    title: String,
    actionLabel: String?,
    scrolled: Boolean,
    backdrop: top.yukonga.miuix.kmp.blur.Backdrop?,
    modifier: Modifier = Modifier,
    onHeight: (Dp) -> Unit = {},
) {
    val density = LocalDensity.current
    com.holyvideo.app.ui.compose.CatalogGlassHeader(
        title = title,
        scrolled = scrolled,
        backdrop = backdrop,
        navigationIcon = null,
        actions = {
            if (actionLabel != null) {
                Text(
                    text = actionLabel,
                    modifier = Modifier.padding(end = 12.dp),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        modifier = modifier.onSizeChanged { onHeight(with(density) { it.height.toDp() }) },
    )
}

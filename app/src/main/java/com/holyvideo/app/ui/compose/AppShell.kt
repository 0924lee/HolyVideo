package com.holyvideo.app.ui.compose

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.blur.layerBackdrop
import com.holyvideo.app.catalog.PlayerSettings
import com.holyvideo.app.shell.Appearance
import com.holyvideo.app.shell.AppearancePolicy
import com.holyvideo.app.shell.MainTab
import com.holyvideo.app.shell.ShellNavigation
import com.holyvideo.app.shell.ShellPage
import com.holyvideo.app.shell.ShellPlace
import com.holyvideo.app.ui.LibraryViewModel
import com.holyvideo.app.ui.TelegramCollectViewModel
import com.holyvideo.app.ui.XCollectViewModel
import android.provider.Settings
import top.yukonga.miuix.kmp.utils.PagerNavigationSpringSpec
import top.yukonga.miuix.kmp.utils.springAnimateToPage

@Composable
fun AppShell(
    playbackChrome: Boolean = false,
    place: ShellPlace,
    appearance: Appearance,
    player: PlayerSettings,
    muted: Boolean,
    library: LibraryViewModel,
    landscape: Boolean,
    chromeVisible: Boolean,
    extraBottomPx: Int,
    onTab: (MainTab) -> Unit,
    onOpenTheme: () -> Unit,
    onBackTheme: () -> Unit,
    onAppearance: (Appearance) -> Unit,
    onSettings: (PlayerSettings) -> Unit,
    onMuted: (Boolean) -> Unit,
    onClearCache: () -> Unit,
    onExportDebug: () -> Unit,
    xCollect: XCollectViewModel,
    telegramCollect: TelegramCollectViewModel,
    onOpenImport: () -> Unit,
    onBackImport: () -> Unit,
    onPickFile: () -> Unit,
    onExportGenerated: (String, String) -> Unit,
    onExportAll: () -> Unit,
    onBarHeight: (Int) -> Unit,
    onKeyboard: (Boolean) -> Unit,
    playerSample: PlayerSample? = null,
) {
    val hostAppearance = if (playbackChrome) appearance.forPlaybackChrome() else appearance
    HolyTheme(hostAppearance) {
        val density = LocalDensity.current
        val ime = WindowInsets.ime.getBottom(density)
        val reportsHost = playbackChrome == (place.tab == MainTab.Play)
        LaunchedEffect(ime, reportsHost) {
            if (reportsHost) onKeyboard(ime > 0)
        }
        val showBar = ShellNavigation.showBar(place, landscape, chromeVisible, ime > 0)
        val sdk = android.os.Build.VERSION.SDK_INT
        val surface = AppearancePolicy.barSurface(place, appearance, sdk)
        val catalogBackdrop = if (playbackChrome) null else rememberCatalogBackdrop()
        val playerBackdrop = if (playbackChrome) rememberPlayerBackdrop(playerSample) else null
        val backdrop = playerBackdrop ?: catalogBackdrop
        val sample = backdrop != null && AppearancePolicy.recordsBackdrop(surface)
        val extraBottom = with(density) { extraBottomPx.toDp() }
        val chain = AppearancePolicy.barChain(surface, sdk, sample)
        LaunchedEffect(chain, appearance.floatingBar, appearance.liquidGlass, appearance.blur) {
            ScreenLog.action(
                "bar",
                "float=${appearance.floatingBar} surface=$surface chain=$chain sdk=$sdk glass=${appearance.liquidGlass} blur=${appearance.blur}",
            )
        }
        if (reportsHost) SyncSystemBars(forceDark = place.tab == MainTab.Play)
        val colors = top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme
        Box(if (playbackChrome) Modifier else Modifier.fillMaxSize()) {
            if (!playbackChrome) Box(
                Modifier
                    .fillMaxSize()
                    .then(if (catalogBackdrop != null && AppearancePolicy.recordsBackdrop(surface)) Modifier.layerBackdrop(catalogBackdrop) else Modifier)
                    .background(GroupedSurface.page(colors)),
            ) {
                CatalogPager(
                    place = place,
                    player = player,
                    muted = muted,
                    library = library,
                    appearance = appearance,
                    extraBottom = if (showBar) extraBottom else 0.dp,
                    onTab = onTab,
                    onOpenTheme = onOpenTheme,
                    onBackTheme = onBackTheme,
                    onAppearance = onAppearance,
                    onSettings = onSettings,
                    onMuted = onMuted,
                    onClearCache = onClearCache,
                    onExportDebug = onExportDebug,
                    xCollect = xCollect,
                    telegramCollect = telegramCollect,
                    onOpenImport = onOpenImport,
                    onBackImport = onBackImport,
                    onPickFile = onPickFile,
                    onExportGenerated = onExportGenerated,
                    onExportAll = onExportAll,
                )
            }
            val reportsHeight = playbackChrome == (place.tab == MainTab.Play)
            if (showBar && (playbackChrome || place.tab != MainTab.Play)) {
                MainTabBar(
                    selected = place.tab,
                    floating = appearance.floatingBar,
                    surface = surface,
                    backdrop = if (sample) backdrop else null,
                    onSelect = onTab,
                    onHeight = { height -> if (reportsHeight) onBarHeight(height) },
                    playerSample = if (playbackChrome && sample) playerSample else null,
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            } else if (reportsHeight) {
                LaunchedEffect(showBar) { onBarHeight(0) }
            }
        }
    }
}

@Composable
private fun CatalogPager(
    place: ShellPlace,
    player: PlayerSettings,
    muted: Boolean,
    library: LibraryViewModel,
    appearance: Appearance,
    extraBottom: androidx.compose.ui.unit.Dp,
    onTab: (MainTab) -> Unit,
    onOpenTheme: () -> Unit,
    onBackTheme: () -> Unit,
    onAppearance: (Appearance) -> Unit,
    onSettings: (PlayerSettings) -> Unit,
    onMuted: (Boolean) -> Unit,
    onClearCache: () -> Unit,
    onExportDebug: () -> Unit,
    xCollect: XCollectViewModel,
    telegramCollect: TelegramCollectViewModel,
    onOpenImport: () -> Unit,
    onBackImport: () -> Unit,
    onPickFile: () -> Unit,
    onExportGenerated: (String, String) -> Unit,
    onExportAll: () -> Unit,
) {
    val pager = rememberPagerState(
        initialPage = if (place.tab == MainTab.Settings) 1 else 0,
        pageCount = { 2 },
    )
    val motion = rememberAnimatorScale() > 0f
    var catalogTab by remember { mutableStateOf(place.tab) }
    LaunchedEffect(place.tab) {
        val previous = catalogTab
        catalogTab = place.tab
        if (place.tab == MainTab.Play) return@LaunchedEffect
        val target = if (place.tab == MainTab.Settings) 1 else 0
        if (pager.currentPage == target || pager.isScrollInProgress) return@LaunchedEffect
        val fromCatalog = previous == MainTab.Resources || previous == MainTab.Settings
        if (fromCatalog && motion) {
            ScreenLog.action("tab", "spring")
            pager.springAnimateToPage(target)
        } else {
            pager.scrollToPage(target)
        }
    }
    LaunchedEffect(pager.settledPage) {
        if (place.tab == MainTab.Play || place.page != ShellPage.Root) return@LaunchedEffect
        val tab = if (pager.settledPage == 0) MainTab.Resources else MainTab.Settings
        if (tab != place.tab) onTab(tab)
    }
    val scroll = place.page == ShellPage.Root && place.tab != MainTab.Play
    HorizontalPager(
        modifier = Modifier
            .fillMaxSize()
            .catalogPageSwipe(
                pager = pager,
                enabled = scroll,
                rightToLeft = LocalLayoutDirection.current == LayoutDirection.Rtl,
            ),
        state = pager,
        beyondViewportPageCount = 1,
        userScrollEnabled = false,
        flingBehavior = PagerDefaults.flingBehavior(
            state = pager,
            snapAnimationSpec = PagerNavigationSpringSpec,
        ),
    ) { page ->
        if (page == 0) {
            LibraryScreen(
                model = library,
                onImport = onOpenImport,
                onExportAll = onExportAll,
                extraBottom = extraBottom,
            )
        } else {
            SettingsScreen(
                settings = player,
                muted = muted,
                onSettings = onSettings,
                onMuted = onMuted,
                onClearCache = onClearCache,
                onExportDebug = onExportDebug,
                onOpenTheme = onOpenTheme,
                extraBottom = extraBottom,
            )
        }
    }
    val themeOpen = place.tab == MainTab.Settings && place.page == ShellPage.Theme
    val ease = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
    AnimatedVisibility(
        visible = themeOpen,
        modifier = Modifier.fillMaxSize(),
        enter = if (motion) {
            slideInHorizontally(animationSpec = tween(durationMillis = 320, easing = ease)) { it }
        } else {
            EnterTransition.None
        },
        exit = if (motion) {
            slideOutHorizontally(animationSpec = tween(durationMillis = 260, easing = ease)) { it }
        } else {
            ExitTransition.None
        },
    ) {
        ThemeScreen(
            appearance = appearance,
            onAppearance = onAppearance,
            onBack = onBackTheme,
            extraBottom = extraBottom,
        )
    }
    val importOpen = place.tab == MainTab.Resources && place.page == ShellPage.Import
    AnimatedVisibility(
        visible = importOpen,
        modifier = Modifier.fillMaxSize(),
        enter = if (motion) {
            slideInHorizontally(animationSpec = tween(durationMillis = 320, easing = ease)) { it }
        } else {
            EnterTransition.None
        },
        exit = if (motion) {
            slideOutHorizontally(animationSpec = tween(durationMillis = 260, easing = ease)) { it }
        } else {
            ExitTransition.None
        },
    ) {
        ImportScreen(
            library = library,
            x = xCollect,
            telegram = telegramCollect,
            onBack = onBackImport,
            onPickFile = onPickFile,
            onExport = onExportGenerated,
            onPlay = { id -> library.play(id) },
        )
    }
}

@Composable
private fun rememberAnimatorScale(): Float {
    val resolver = LocalContext.current.contentResolver
    return remember {
        runCatching { Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE) }.getOrDefault(1f)
    }
}


package com.holyvideo.app.ui.compose

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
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
import com.holyvideo.app.shell.MotionPace

@Composable
fun AppShell(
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
    onOpenAbout: () -> Unit,
    onBackAbout: () -> Unit,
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
    slot: CatalogBackdropSlot,
    onKeyboard: (Boolean) -> Unit,
    onBarHeight: (Int) -> Unit = {},
) {
    HolyTheme(appearance) {
        val density = LocalDensity.current
        val ime = WindowInsets.ime.getBottom(density)
        LaunchedEffect(ime) { onKeyboard(ime > 0) }
        val showBar = ShellNavigation.showBar(place, landscape, chromeVisible, ime > 0)
        val sdk = android.os.Build.VERSION.SDK_INT
        val surface = AppearancePolicy.barSurface(place, appearance, sdk)
        val catalogBackdrop = rememberCatalogBackdrop()
        // The floating bar samples this layer. Official glass does not: that layer
        // moves with the shell view, and a bar outside the shell then reads
        // different pixels on each side.
        val layer = catalogBackdrop?.takeIf {
            !appearance.floatingBar || AppearancePolicy.recordsBackdrop(surface)
        }
        SideEffect { slot.backdrop = layer }
        DisposableEffect(catalogBackdrop) {
            onDispose {
                if (slot.backdrop === catalogBackdrop) slot.backdrop = null
            }
        }
        val extraBottom = with(density) { extraBottomPx.toDp() }
        val pageBackdrop = rememberCatalogPageBackdrop()
        val officialBackdrop = rememberOfficialPageBackdrop()
        val officialInShell = ShellNavigation.officialBarInShell(appearance.floatingBar, showBar)
        CompositionLocalProvider(LocalCatalogPageBackdrop provides pageBackdrop) {
            Box(Modifier.fillMaxSize()) {
            Box(
                Modifier
                    .fillMaxSize()
                    .then(if (layer != null) Modifier.layerBackdrop(layer) else Modifier),
            ) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .then(
                            if (officialInShell && officialBackdrop != null) {
                                Modifier.layerBackdrop(officialBackdrop)
                            } else {
                                Modifier
                            },
                        ),
                ) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .then(if (pageBackdrop != null) Modifier.layerBackdrop(pageBackdrop) else Modifier),
                ) {
                    CatalogWash()
                }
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
                    onOpenAbout = onOpenAbout,
                    onBackAbout = onBackAbout,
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
            }
            if (officialInShell) {
                OfficialGlassBar(
                    selected = place.tab,
                    onSelect = onTab,
                    onHeight = { height ->
                        if (place.tab != MainTab.Play) onBarHeight(height)
                    },
                    backdrop = officialBackdrop,
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
            }
        }
    }
}

@Composable
internal fun CatalogTabPager(
    place: ShellPlace,
    onTab: (MainTab) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable (Int) -> Unit,
) {
    val pager = rememberPagerState(
        initialPage = if (place.tab == MainTab.Settings) 1 else 0,
        pageCount = { 2 },
    )
    val motion = rememberAnimatorScale() > 0f
    val follow = remember { CatalogFollow(if (place.tab == MainTab.Settings) 1 else 0) }
    val beginGesture = remember(follow) { { follow.beginGesture() } }
    var catalogTab by remember { mutableStateOf(place.tab) }
    LaunchedEffect(place.tab, place.page) {
        val previous = catalogTab
        catalogTab = place.tab
        if (place.tab == MainTab.Play || place.page != ShellPage.Root) return@LaunchedEffect
        val target = if (place.tab == MainTab.Settings) 1 else 0
        val fromCatalog = previous == MainTab.Resources || previous == MainTab.Settings
        if (fromCatalog && motion) ScreenLog.action("tab", "spring")
        driveCatalogPager(pager, follow, target, animate = fromCatalog && motion)
    }
    LaunchedEffect(pager.settledPage) {
        if (place.tab == MainTab.Play || place.page != ShellPage.Root) return@LaunchedEffect
        val page = follow.gestureSettled(pager.settledPage) ?: return@LaunchedEffect
        val tab = if (page == 0) MainTab.Resources else MainTab.Settings
        if (tab != place.tab) onTab(tab)
    }
    val scroll = place.page == ShellPage.Root && place.tab != MainTab.Play
    HorizontalPager(
        modifier = modifier
            .fillMaxSize()
            .catalogPageSwipe(
                pager = pager,
                enabled = scroll,
                rightToLeft = LocalLayoutDirection.current == LayoutDirection.Rtl,
                onGesture = beginGesture,
            ),
        state = pager,
        beyondViewportPageCount = 1,
        userScrollEnabled = false,
        flingBehavior = PagerDefaults.flingBehavior(
            state = pager,
            snapAnimationSpec = pacedCatalogSpring(),
        ),
    ) { page ->
        // Each page's glass is drawn 24dp past its own edge. Without this clip
        // the next page's left edge stays painted on top of the current page.
        Box(Modifier.fillMaxSize().clipToBounds()) {
            content(page)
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
    onOpenAbout: () -> Unit,
    onBackAbout: () -> Unit,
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
    CatalogTabPager(place = place, onTab = onTab) { page ->
        if (page == 0) {
            LibraryScreen(
                model = library,
                onImport = onOpenImport,
                onExportAll = onExportAll,
                extraBottom = extraBottom,
                active = place.tab == MainTab.Resources,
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
                onOpenAbout = onOpenAbout,
                extraBottom = extraBottom,
            )
        }
    }
    val motion = rememberAnimatorScale() > 0f
    val ease = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
    val themeOpen = place.tab == MainTab.Settings && place.page == ShellPage.Theme
    AnimatedVisibility(
        visible = themeOpen,
        modifier = Modifier.fillMaxSize(),
        enter = if (motion) {
            slideInHorizontally(animationSpec = tween(durationMillis = MotionPace.tweenMs(320), easing = ease)) { it }
        } else {
            EnterTransition.None
        },
        exit = if (motion) {
            slideOutHorizontally(animationSpec = tween(durationMillis = MotionPace.tweenMs(260), easing = ease)) { it }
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
            slideInHorizontally(animationSpec = tween(durationMillis = MotionPace.tweenMs(320), easing = ease)) { it }
        } else {
            EnterTransition.None
        },
        exit = if (motion) {
            slideOutHorizontally(animationSpec = tween(durationMillis = MotionPace.tweenMs(260), easing = ease)) { it }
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
    val aboutOpen = place.tab == MainTab.Settings && place.page == ShellPage.About
    AnimatedVisibility(
        visible = aboutOpen,
        modifier = Modifier.fillMaxSize(),
        enter = if (motion) {
            slideInHorizontally(animationSpec = tween(durationMillis = MotionPace.tweenMs(320), easing = ease)) { it }
        } else {
            EnterTransition.None
        },
        exit = if (motion) {
            slideOutHorizontally(animationSpec = tween(durationMillis = MotionPace.tweenMs(260), easing = ease)) { it }
        } else {
            ExitTransition.None
        },
    ) {
        AboutScreen(onBack = onBackAbout, extraBottom = extraBottom)
    }
}



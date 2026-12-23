package com.holyvideo.app.ui.compose

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.Animatable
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.draw.clipToBounds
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
import com.holyvideo.app.shell.cmsHomePlace
import com.holyvideo.app.shell.cmsSourceLayerPlace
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
    updateSummary: String = "",
    updateEnabled: Boolean = true,
    onCheckUpdate: () -> Unit = {},
    xCollect: XCollectViewModel,
    telegramCollect: TelegramCollectViewModel,
    onOpenImport: () -> Unit,
    onBackImport: () -> Unit,
    onPickFile: () -> Unit,
    onExportGenerated: (String, String) -> Unit,
    onExportAll: () -> Unit,
    slot: CatalogBackdropSlot,
    onKeyboard: (Boolean) -> Unit,
    catalogBackground: ImageBitmap? = null,
    onPickBackground: () -> Unit = {},
    catalogBar: CatalogBarLink = CatalogBarLink(),
    language: String = "",
    onLanguage: (String) -> Unit = {},
) {
    HostLocalization(language) {
    HolyTheme(appearance) {
        val density = LocalDensity.current
        val ime = WindowInsets.ime.getBottom(density)
        LaunchedEffect(ime) { onKeyboard(ime > 0) }
        val showBar = ShellNavigation.showBar(place, landscape, chromeVisible, ime > 0)
        val sdk = android.os.Build.VERSION.SDK_INT
        val surface = AppearancePolicy.barSurface(place, appearance, sdk)
        val catalogBackdrop = rememberCatalogBackdrop()
        // The resident bar samples this layer through CatalogBackdropSlot.
        // It is recorded only when blur or liquid glass is on. The picture, when
        // there is one, is already inside the wash, so this is not a second reader
        // of the shell's window position.
        val layer = catalogBackdrop?.takeIf { AppearancePolicy.recordsBackdrop(surface) }
        SideEffect { slot.backdrop = layer }
        DisposableEffect(catalogBackdrop) {
            onDispose {
                if (slot.backdrop === catalogBackdrop) slot.backdrop = null
            }
        }
        val extraBottom = with(density) { extraBottomPx.toDp() }
        // Resources/Settings stay composed under About/Theme/Import. Keep their
        // bar clearance so the scroll content height does not shrink and clamp.
        // Overlay pages do not show the bar, so they take 0 below.
        val pageBackdrop = rememberCatalogPageBackdrop()
        val wash = CatalogWashPaint(
            image = catalogBackground,
            photo = appearance.backgroundOpacity / 100f,
        )
        CompositionLocalProvider(
            LocalCatalogPageBackdrop provides pageBackdrop,
            LocalCatalogBarePage provides appearance.customBackground,
            LocalCatalogWash provides wash,
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .then(if (layer != null) Modifier.layerBackdrop(layer) else Modifier),
            ) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .then(if (pageBackdrop != null) Modifier.layerBackdrop(pageBackdrop) else Modifier),
                ) {
                    CatalogWash(
                        image = wash.image,
                        photo = wash.photo,
                    )
                }
                CatalogPager(
                    place = place,
                    player = player,
                    muted = muted,
                    library = library,
                    appearance = appearance,
                    extraBottom = extraBottom,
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
                    updateSummary = updateSummary,
                    updateEnabled = updateEnabled,
                    onCheckUpdate = onCheckUpdate,
                    xCollect = xCollect,
                    telegramCollect = telegramCollect,
                    onOpenImport = onOpenImport,
                    onBackImport = onBackImport,
                    onPickFile = onPickFile,
                    onExportGenerated = onExportGenerated,
                    onExportAll = onExportAll,
                    onPickBackground = onPickBackground,
                    catalogBar = catalogBar,
                    language = language,
                    onLanguage = onLanguage,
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
    catalogBar: CatalogBarLink? = null,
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
    val pagerPosition = pager.currentPage + pager.currentPageOffsetFraction
    val pageGesture = follow.ownsGesture() && place.page == ShellPage.Root && place.tab != MainTab.Play
    SideEffect {
        if (pageGesture) catalogBar?.track(pagerPosition) else catalogBar?.rest()
    }
    LaunchedEffect(pager.settledPage, pager.isScrollInProgress) {
        if (place.tab == MainTab.Play || place.page != ShellPage.Root) return@LaunchedEffect
        if (pager.isScrollInProgress || !follow.ownsGesture()) return@LaunchedEffect
        val page = follow.gestureSettled(pager.settledPage)
        catalogBar?.rest()
        if (page == null) return@LaunchedEffect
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
    updateSummary: String = "",
    updateEnabled: Boolean = true,
    onCheckUpdate: () -> Unit = {},
    xCollect: XCollectViewModel,
    telegramCollect: TelegramCollectViewModel,
    onOpenImport: () -> Unit,
    onBackImport: () -> Unit,
    onPickFile: () -> Unit,
    onExportGenerated: (String, String) -> Unit,
    onExportAll: () -> Unit,
    onPickBackground: () -> Unit,
    catalogBar: CatalogBarLink,
    language: String = "",
    onLanguage: (String) -> Unit = {},
) {
    CatalogTabPager(place = place, onTab = onTab, catalogBar = catalogBar) { page ->
        if (page == 0) {
            LibraryScreen(
                model = library,
                onImport = onOpenImport,
                onExportAll = onExportAll,
                extraBottom = extraBottom,
                active = place.tab == MainTab.Resources,
            )
        } else {
            val allowHttp by library.allowHttpSources.collectAsStateWithLifecycle()
            SettingsScreen(
                settings = player,
                muted = muted,
                onSettings = onSettings,
                onMuted = onMuted,
                onClearCache = onClearCache,
                onExportDebug = onExportDebug,
                updateSummary = updateSummary,
                updateEnabled = updateEnabled,
                onCheckUpdate = onCheckUpdate,
                onOpenTheme = onOpenTheme,
                onOpenAbout = onOpenAbout,
                extraBottom = extraBottom,
                allowHttpSources = allowHttp,
                onAllowHttpSources = library::setAllowHttpSources,
                language = language,
                onLanguage = onLanguage,
            )
        }
    }
    val themeOpen = place.tab == MainTab.Settings && place.page == ShellPage.Theme
    CatalogPageSlide(visible = themeOpen, animate = true) {
        ThemeScreen(
            appearance = appearance,
            onAppearance = onAppearance,
            onBack = onBackTheme,
            extraBottom = 0.dp,
            onPickBackground = onPickBackground,
        )
    }
    val importOpen = place.tab == MainTab.Resources && place.page == ShellPage.Import
    CatalogPageSlide(visible = importOpen, animate = true) {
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
    val cmsSourceOpen = place.page == ShellPage.CmsSource || place.page == ShellPage.CmsDetail || place.page == ShellPage.CmsList || place.page == ShellPage.CmsDramaSpace
    var heldCms by remember { mutableStateOf(place) }
    val cmsPlace = cmsSourceLayerPlace(cmsSourceOpen, place, heldCms)
    SideEffect {
        if (cmsSourceOpen) heldCms = place
    }
    val libraryState by library.ui.collectAsStateWithLifecycle()
    val parkLayer = cmsPlace.cmsCatalogId.startsWith("park-") &&
        libraryState.catalogs.none { it.id == cmsPlace.cmsCatalogId && it.sourcePlatform != "park" }
    CatalogPageSlide(visible = cmsSourceOpen, animate = true) {
        val home = if (cmsPlace.page == ShellPage.CmsSource) cmsPlace else cmsHomePlace(cmsPlace)
        if (parkLayer) {
            val context = LocalContext.current
            LaunchedEffect(cmsPlace.cmsCatalogId) {
                openLeePark(context)
                library.requestPlace(ShellNavigation.back(cmsPlace) ?: cmsPlace)
            }
        } else {
            CmsSourceScreen(
                library = library,
                place = home,
                showPanels = cmsPlace.page == ShellPage.CmsSource,
                onBack = { library.requestPlace(ShellNavigation.back(cmsPlace) ?: cmsPlace) },
                onOpenDetail = { vodId, title, pic, stream ->
                    library.requestPlace(ShellNavigation.openCmsDetail(cmsPlace, vodId, title, pic, stream))
                },
                onOpenList = { kind, id, title ->
                    library.requestPlace(ShellNavigation.openCmsList(cmsPlace, kind, id, title))
                },
                onOpenFavorites = {
                    library.requestPlace(ShellNavigation.openDramaSpace(cmsPlace, com.holyvideo.app.cms.DramaSpaceStore.FOCUS_FAVORITES))
                },
                onOpenHistory = {
                    library.requestPlace(ShellNavigation.openDramaSpace(cmsPlace, com.holyvideo.app.cms.DramaSpaceStore.FOCUS_HISTORY))
                },
                onContinueWatch = {
                    library.requestPlace(ShellNavigation.openDramaSpace(cmsPlace, com.holyvideo.app.cms.DramaSpaceStore.FOCUS_HISTORY))
                },
            )
        }
    }
    if (!parkLayer) {
        CmsListSlides(place, library)
        CmsDetailSlides(place, library)
        DramaSpaceSlides(place, library)
    }
    val aboutOpen = place.tab == MainTab.Settings && place.page == ShellPage.About
    CatalogPageSlide(visible = aboutOpen, animate = true) {
        AboutScreen(onBack = onBackAbout, extraBottom = 0.dp)
    }
}

@Composable
internal fun CatalogPageSlide(
    visible: Boolean,
    animate: Boolean,
    onReady: () -> Unit = {},
    content: @Composable () -> Unit,
) {
    androidx.compose.runtime.SideEffect(onReady)
    val motion = animate && rememberAnimatorScale() > 0f
    val ease = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
    // Keep one graphicsLayer for the whole enter/exit so clip and child
    // rounded corners do not snap when a tween finishes and AnimatedVisibility
    // would have torn its transition modifiers off.
    val progress = remember { Animatable(if (visible) 1f else 0f) }
    var held by remember { mutableStateOf(visible) }
    LaunchedEffect(visible, motion) {
        if (!motion) {
            progress.snapTo(if (visible) 1f else 0f)
            held = visible
            return@LaunchedEffect
        }
        if (visible) {
            held = true
            if (progress.value < 1f) {
                progress.animateTo(
                    1f,
                    tween(durationMillis = MotionPace.pageTweenMs(320), easing = ease),
                )
            }
        } else if (progress.value > 0f) {
            progress.animateTo(
                0f,
                tween(durationMillis = MotionPace.pageTweenMs(260), easing = ease),
            )
            held = false
        } else {
            held = false
        }
    }
    if (!held && progress.value <= 0.001f) return
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                val width = size.width
                translationX = if (width > 0f) width * (1f - progress.value) else 0f
                clip = true
            },
    ) {
        content()
    }
}

@Composable
private fun DramaSpaceSlides(place: ShellPlace, library: LibraryViewModel) {
    val open = place.page == ShellPage.CmsDramaSpace
    CatalogPageSlide(visible = open, animate = true) {
        if (open) {
            Box(Modifier.fillMaxSize()) {
                // Behind the page, so blank taps stop here instead of reaching
                // the source homepage, while controls on top still receive them.
                Box(
                    Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) {
                            awaitPointerEventScope {
                                while (true) {
                                    val event = awaitPointerEvent()
                                    event.changes.forEach { change -> change.consume() }
                                }
                            }
                        },
                )
                DramaSpaceScreen(
                    library = library,
                    place = place,
                    onBack = { library.requestPlace(ShellNavigation.back(place) ?: place) },
                    onOpenDetail = { vodId, title, pic, stream ->
                        library.requestPlace(ShellNavigation.openCmsDetail(place, vodId, title, pic, stream))
                    },
                )
            }
        }
    }
}

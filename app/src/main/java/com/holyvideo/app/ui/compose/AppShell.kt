package com.holyvideo.app.ui.compose

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.holyvideo.app.catalog.PlayerSettings
import com.holyvideo.app.shell.Appearance
import com.holyvideo.app.shell.AppearancePolicy
import com.holyvideo.app.shell.MainTab
import com.holyvideo.app.shell.ShellNavigation
import com.holyvideo.app.shell.ShellPage
import com.holyvideo.app.shell.ShellPlace
import com.holyvideo.app.ui.LibraryViewModel
import android.provider.Settings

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
    onCollectX: () -> Unit,
    onCollectTelegram: () -> Unit,
    onImport: (Boolean) -> Unit,
    onExportAll: () -> Unit,
    onBarHeight: (Int) -> Unit,
    onKeyboard: (Boolean) -> Unit,
) {
    HolyTheme(appearance) {
        val density = LocalDensity.current
        val ime = WindowInsets.ime.getBottom(density)
        val reportsHost = playbackChrome == (place.tab == MainTab.Play)
        LaunchedEffect(ime, reportsHost) {
            if (reportsHost) onKeyboard(ime > 0)
        }
        val showBar = ShellNavigation.showBar(place, landscape, chromeVisible, ime > 0)
        val surface = AppearancePolicy.barSurface(place, appearance, android.os.Build.VERSION.SDK_INT)
        val layer = rememberGraphicsLayer()
        var pageOrigin by remember { mutableStateOf(Offset.Zero) }
        val extraBottom = with(density) { extraBottomPx.toDp() }
        val motion = rememberAnimatorScale() > 0f
        val pageKey = place.tab to place.page
        val contentAlpha = remember { Animatable(1f) }
        LaunchedEffect(pageKey, motion) {
            if (!motion || place.tab == MainTab.Play) {
                contentAlpha.snapTo(1f)
            } else {
                contentAlpha.snapTo(0f)
                contentAlpha.animateTo(1f, tween(160))
            }
        }
        SyncSystemBars(forceDark = place.tab == MainTab.Play)
        val colors = top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme
        Box(if (playbackChrome) Modifier else Modifier.fillMaxSize()) {
            if (!playbackChrome) Box(
                Modifier
                    .fillMaxSize()
                    .onPlaced { pageOrigin = it.positionInRoot() }
                    .background(GroupedSurface.page(colors))
                    .then(
                        if (AppearancePolicy.recordsBackdrop(surface)) {
                            Modifier.drawWithContent {
                                val scope = this
                                layer.record { scope.drawContent() }
                                drawLayer(layer)
                            }
                        } else {
                            Modifier
                        },
                    ),
            ) {
                Box(Modifier.graphicsLayer { alpha = contentAlpha.value }) {
                    Kept(place.tab == MainTab.Resources && place.page == ShellPage.Root) {
                        LibraryScreen(
                            model = library,
                            onCollectX = onCollectX,
                            onCollectTelegram = onCollectTelegram,
                            onImport = onImport,
                            onExportAll = onExportAll,
                            extraBottom = if (showBar) extraBottom else 0.dp,
                        )
                    }
                    Kept(place.tab == MainTab.Settings && place.page == ShellPage.Root) {
                        SettingsScreen(
                            settings = player,
                            muted = muted,
                            onSettings = onSettings,
                            onMuted = onMuted,
                            onClearCache = onClearCache,
                            onExportDebug = onExportDebug,
                            onOpenTheme = onOpenTheme,
                            extraBottom = if (showBar) extraBottom else 0.dp,
                        )
                    }
                    Kept(place.tab == MainTab.Settings && place.page == ShellPage.Theme) {
                        ThemeScreen(
                            appearance = appearance,
                            onAppearance = onAppearance,
                            onBack = onBackTheme,
                        )
                    }
                }
            }
            val reportsHeight = playbackChrome == (place.tab == MainTab.Play)
            if (showBar && (playbackChrome || place.tab != MainTab.Play)) {
                MainTabBar(
                    selected = place.tab,
                    floating = appearance.floatingBar,
                    surface = surface,
                    backdrop = if (AppearancePolicy.recordsBackdrop(surface)) layer else null,
                    pageOrigin = pageOrigin,
                    onSelect = onTab,
                    onHeight = { height -> if (reportsHeight) onBarHeight(height) },
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            } else if (reportsHeight) {
                LaunchedEffect(showBar) { onBarHeight(0) }
            }
        }
    }
}

@Composable
private fun rememberAnimatorScale(): Float {
    val resolver = LocalContext.current.contentResolver
    return remember {
        runCatching { Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE) }.getOrDefault(1f)
    }
}

@Composable
private fun Kept(visible: Boolean, content: @Composable () -> Unit) {
    Box(if (visible) Modifier.fillMaxSize() else Modifier.placeIf(false)) {
        content()
    }
}

private fun Modifier.placeIf(visible: Boolean): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    if (visible) {
        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    } else {
        layout(0, 0) {}
    }
}

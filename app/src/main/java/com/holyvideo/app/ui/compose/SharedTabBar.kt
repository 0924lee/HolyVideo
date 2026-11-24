package com.holyvideo.app.ui.compose

import android.os.Build
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import com.holyvideo.app.shell.Appearance
import com.holyvideo.app.shell.AppearancePolicy
import com.holyvideo.app.shell.MainTab
import com.holyvideo.app.shell.ShellNavigation
import com.holyvideo.app.shell.ShellPlace

/**
 * The only tab bar. It stays in its own ComposeView, above the player and the
 * sliding catalog shell. Changing [place] updates the selection. It does not
 * build a second bar, and it does not follow the shell's translation.
 *
 * Catalog pages pass the shell's [CatalogBackdropSlot] into miuix blur or
 * liquid glass. The play page, when those effects are on, draws a dark
 * translucent veil so the TextureView shows through. That veil is not a
 * refraction of the video. [playDark] stays set while the catalog shell is
 * still sliding across the player, then the same composition takes the user theme.
 */
@Composable
fun SharedTabBar(
    place: ShellPlace,
    appearance: Appearance,
    landscape: Boolean,
    chromeVisible: Boolean,
    slot: CatalogBackdropSlot,
    onTab: (MainTab) -> Unit,
    onBarHeight: (Int) -> Unit,
    onKeyboard: (Boolean) -> Unit,
    playDark: Boolean = false,
    onInstance: (Any) -> Unit = {},
) {
    val instance = remember { Any() }
    SideEffect { onInstance(instance) }
    val shown = if (playDark || place.tab == MainTab.Play) appearance.forPlayBar() else appearance
    HolyTheme(shown) {
        val density = LocalDensity.current
        val ime = WindowInsets.ime.getBottom(density)
        LaunchedEffect(ime) { onKeyboard(ime > 0) }
        val showBar = ShellNavigation.showBar(place, landscape, chromeVisible, ime > 0)
        SyncSystemBars(forceDark = place.tab == MainTab.Play)
        if (!showBar) {
            LaunchedEffect(showBar) { onBarHeight(0) }
            return@HolyTheme
        }
        val sdk = Build.VERSION.SDK_INT
        val surface = AppearancePolicy.barSurface(place, appearance, sdk)
        val catalog = slot.backdrop
        val overCatalog = place.tab != MainTab.Play
        val sample = overCatalog && catalog != null && AppearancePolicy.recordsBackdrop(surface)
        val clear = place.tab == MainTab.Play && AppearancePolicy.showsVideoThrough(appearance, sdk)
        val chain = AppearancePolicy.barChain(surface, sdk, sample)
        LaunchedEffect(chain, clear, appearance.floatingBar, appearance.liquidGlass, appearance.blur) {
            ScreenLog.action(
                "bar",
                "float=${appearance.floatingBar} surface=$surface chain=${if (clear) "play-clear" else chain} sdk=$sdk glass=${appearance.liquidGlass} blur=${appearance.blur}",
            )
        }
        MainTabBar(
            selected = place.tab,
            floating = appearance.floatingBar,
            surface = surface,
            backdrop = if (sample && !clear) catalog else null,
            videoUnderlay = clear,
            onSelect = onTab,
            onHeight = onBarHeight,
        )
    }
}

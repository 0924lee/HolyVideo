package com.holyvideo.app.ui.compose

import android.os.Build
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import com.holyvideo.app.shell.Appearance
import com.holyvideo.app.shell.AppearancePolicy
import com.holyvideo.app.shell.BarTone
import com.holyvideo.app.shell.MainTab
import com.holyvideo.app.shell.ShellNavigation
import com.holyvideo.app.shell.ShellPlace
import top.yukonga.miuix.kmp.theme.Colors
import top.yukonga.miuix.kmp.theme.ThemeController

/**
 * Floating bar, and the official play bar. Both stay in their own ComposeView,
 * above the player. [catalogMix] is how far the shell covers that view.
 *
 * With floating off, catalog and settings draw [OfficialGlassBar] inside the
 * page shell. This view then stays empty, so a video frame cannot remain.
 * The play page still copies the TextureView into this view's own layer.
 *
 * The floating bar reads [CatalogBackdropSlot] once the shell covers it.
 * Official glass never receives that slot.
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
    catalogMix: Float = if (place.tab == MainTab.Play) 0f else 1f,
    onInstance: (Any) -> Unit = {},
) {
    val instance = remember { Any() }
    SideEffect { onInstance(instance) }
    val chrome = remember { BarChrome() }
    val observeSample = remember(slot) { { slot.sampleEpoch } }
    val playScheme = rememberBarScheme(appearance.forPlayBar())
    val userScheme = rememberBarScheme(appearance)
    val mix = catalogMix.coerceIn(0f, 1f)
    val sdk = Build.VERSION.SDK_INT
    val effect = AppearancePolicy.effective(appearance, sdk)
    val showsVideoThrough = AppearancePolicy.showsVideoThrough(appearance, sdk)
    val paint = barPaint(playScheme, userScheme, mix, effect.glass, effect.blur && !effect.glass, showsVideoThrough)
    chrome.apply(paint)
    HolyTheme(appearance) {
        val density = LocalDensity.current
        val ime = WindowInsets.ime.getBottom(density)
        LaunchedEffect(ime) { onKeyboard(ime > 0) }
        val showBar = ShellNavigation.showBar(place, landscape, chromeVisible, ime > 0)
        SyncSystemBars(forceDark = place.tab == MainTab.Play || mix < 0.5f)
        if (!showBar) {
            LaunchedEffect(showBar) { onBarHeight(0) }
            return@HolyTheme
        }
        if (ShellNavigation.officialBarInShell(appearance.floatingBar, showBar) && place.tab != MainTab.Play) {
            return@HolyTheme
        }
        val surface = AppearancePolicy.barSurface(place, appearance, sdk)
        val catalog = slot.backdrop
        val sample = mix > 0f && catalog != null && AppearancePolicy.recordsBackdrop(surface)
        val material = BarTone.material(paint.glass, paint.blur, mix)
        val label = if (mix <= 0f && showsVideoThrough) "play-clear" else material
        LaunchedEffect(label, appearance.floatingBar, appearance.liquidGlass, appearance.blur) {
            ScreenLog.action(
                "bar",
                "float=${appearance.floatingBar} surface=$surface chain=$label material=$material sdk=$sdk glass=${appearance.liquidGlass} blur=${appearance.blur}",
            )
        }
        MainTabBar(
            selected = place.tab,
            floating = appearance.floatingBar,
            surface = surface,
            backdrop = if (appearance.floatingBar && sample) catalog else null,
            videoUnderlay = !appearance.floatingBar,
            onSelect = onTab,
            onHeight = onBarHeight,
            chrome = chrome,
            paint = paint,
            observeSample = observeSample,
        )
    }
}

private fun barPaint(
    play: Colors,
    user: Colors,
    mix: Float,
    glass: Boolean,
    blur: Boolean,
    veil: Boolean,
): BarPaint {
    val playFill = if (veil) play.surface.copy(alpha = 0.62f) else GroupedSurface.card(play)
    val userFill = GroupedSurface.card(user)
    val surface = BarTone.blend(playFill, userFill, mix)
    val onSurface = BarTone.blend(play.onSurface, user.onSurface, mix)
    val primary = BarTone.blend(play.primary, user.primary, mix)
    val playPill = play.surfaceContainerHigh.copy(alpha = if (veil) 0.78f else 1f)
    val userPill = if (userFill.red + userFill.green + userFill.blue > 1.5f) {
        user.surfaceContainerHigh
    } else {
        user.surfaceContainerHighest
    }
    val pill = BarTone.blend(playPill, userPill, mix)
    val playLine = Color.White.copy(alpha = if (veil) 0.42f else 0.16f)
    val userLine = Color.White.copy(alpha = if (glass) 0.16f else 0.10f)
    val hairline = BarTone.blend(playLine, userLine, mix)
    val glassTint = BarTone.blend(
        play.surfaceContainer.copy(alpha = 0.5f),
        user.surfaceContainer.copy(alpha = 0.4f),
        mix,
    )
    val divider = BarTone.blend(Color.White.copy(alpha = 0.28f), user.dividerLine, mix)
    return BarPaint(
        catalog = mix,
        glass = glass,
        blur = blur,
        veil = veil,
        dark = onSurface.luminance() > 0.6f,
        surface = surface,
        onSurface = onSurface,
        primary = primary,
        pill = pill,
        hairline = hairline,
        glassTint = glassTint,
        divider = divider,
    )
}

@Composable
private fun rememberBarScheme(appearance: Appearance): Colors {
    val effect = AppearancePolicy.effective(appearance, Build.VERSION.SDK_INT)
    val controller = remember(effect.scheme, effect.monet) {
        ThemeController(
            colorSchemeMode = effect.scheme.toMiuix(),
            keyColor = if (effect.monet) null else Color(Appearance.ACCENT),
        )
    }
    return controller.currentColors()
}

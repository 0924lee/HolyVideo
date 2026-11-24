package com.holyvideo.app.ui.compose

import android.app.Activity
import android.graphics.Color as AndroidColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.holyvideo.app.HolyVideoApp
import com.holyvideo.app.shell.Appearance
import com.holyvideo.app.shell.AppearancePolicy
import com.holyvideo.app.shell.SchemeKind
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

@Composable
fun HolyTheme(content: @Composable () -> Unit) {
    val app = LocalView.current.context.applicationContext as? HolyVideoApp
    if (app == null) {
        MiuixTheme(controller = ThemeController(colorSchemeMode = ColorSchemeMode.Dark), content = content)
        return
    }
    val appearance by app.settings.appearance.collectAsStateWithLifecycle(Appearance())
    HolyTheme(appearance, content)
}

@Composable
fun HolyTheme(appearance: Appearance, content: @Composable () -> Unit) {
    val effect = AppearancePolicy.effective(appearance, android.os.Build.VERSION.SDK_INT)
    val controller = remember(effect.scheme, effect.monet) {
        ThemeController(
            colorSchemeMode = effect.scheme.toMiuix(),
            keyColor = if (effect.monet) null else Color(Appearance.ACCENT),
        )
    }
    MiuixTheme(controller = controller, content = content)
}

@Composable
fun SyncSystemBars(forceDark: Boolean = false) {
    val view = LocalView.current
    val page = GroupedSurface.page(MiuixTheme.colorScheme)
    DisposableEffect(forceDark, page) {
        val activity = view.context as? Activity
        if (activity != null) {
            val light = !forceDark && page.luminance() > 0.6f
            val bars = WindowCompat.getInsetsController(activity.window, view)
            bars.isAppearanceLightStatusBars = light
            bars.isAppearanceLightNavigationBars = light
        }
        onDispose { }
    }
}

internal fun SchemeKind.toMiuix(): ColorSchemeMode = when (this) {
    SchemeKind.System -> ColorSchemeMode.System
    SchemeKind.Light -> ColorSchemeMode.Light
    SchemeKind.Dark -> ColorSchemeMode.Dark
    SchemeKind.MonetSystem -> ColorSchemeMode.MonetSystem
    SchemeKind.MonetLight -> ColorSchemeMode.MonetLight
    SchemeKind.MonetDark -> ColorSchemeMode.MonetDark
}

private fun Color.luminance(): Float {
    val argb = toArgb()
    val red = AndroidColor.red(argb) / 255f
    val green = AndroidColor.green(argb) / 255f
    val blue = AndroidColor.blue(argb) / 255f
    return 0.299f * red + 0.587f * green + 0.114f * blue
}

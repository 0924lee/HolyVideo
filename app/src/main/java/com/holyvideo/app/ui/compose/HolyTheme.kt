package com.holyvideo.app.ui.compose

import androidx.compose.runtime.Composable
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

@Composable
fun HolyTheme(content: @Composable () -> Unit) {
    MiuixTheme(controller = ThemeController(colorSchemeMode = ColorSchemeMode.Dark), content = content)
}

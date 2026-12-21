package com.holyvideo.app.leepark

import android.app.Activity
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import org.json.JSONObject
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController
import java.io.File

/**
 * 宿主 `LeeParkThemeSnapshot` 文件（`filesDir/leepark_theme`）的只读解析。
 * 宿主主进程在设置外观时写入；:leepark 独立进程直接读同一文件，不触碰 DataStore。
 */
data class ParkAppearance(
    val theme: String = "system",
    val monet: Boolean = false,
    val blur: Boolean = false,
    val glass: Boolean = false,
    val floatingBar: Boolean = true,
    val accent: Int = DEFAULT_ACCENT,
) {
    companion object {
        const val DEFAULT_ACCENT: Int = 0xFF3482FF.toInt()

        fun parse(raw: String?): ParkAppearance {
            if (raw.isNullOrBlank()) return ParkAppearance()
            val trimmed = raw.trim()
            if (trimmed == "system" || trimmed == "light" || trimmed == "dark") {
                return ParkAppearance(theme = trimmed)
            }
            return runCatching {
                val json = JSONObject(trimmed)
                val theme = json.optString("theme").takeIf { it in setOf("system", "light", "dark") } ?: "system"
                ParkAppearance(
                    theme = theme,
                    monet = json.optBoolean("monet", false),
                    blur = json.optBoolean("blur", false),
                    glass = json.optBoolean("glass", false),
                    floatingBar = json.optBoolean("floatingBar", true),
                    accent = json.optInt("accent", DEFAULT_ACCENT),
                )
            }.getOrDefault(ParkAppearance())
        }

        fun read(context: Context): ParkAppearance {
            val file = File(context.filesDir, "leepark_theme")
            return parse(if (file.isFile) runCatching { file.readText() }.getOrNull() else null)
        }
    }
}

/** 把宿主外观映射到 Miuix 0.9.5-rc06 的 ThemeController。 */
@Composable
fun ParkTheme(appearance: ParkAppearance, content: @Composable () -> Unit) {
    val mode = when (appearance.theme) {
        "light" -> if (appearance.monet) ColorSchemeMode.MonetLight else ColorSchemeMode.Light
        "dark" -> if (appearance.monet) ColorSchemeMode.MonetDark else ColorSchemeMode.Dark
        else -> if (appearance.monet) ColorSchemeMode.MonetSystem else ColorSchemeMode.System
    }
    val controller = remember(mode, appearance.accent) {
        ThemeController(
            colorSchemeMode = mode,
            keyColor = Color(appearance.accent),
        )
    }
    MiuixTheme(controller = controller) {
        val view = LocalView.current
        val page = MiuixTheme.colorScheme.background
        val light = page.red * 0.299f + page.green * 0.587f + page.blue * 0.114f > 0.55f
        SideEffect {
            val activity = view.context as? Activity ?: return@SideEffect
            val bars = WindowCompat.getInsetsController(activity.window, view)
            bars.isAppearanceLightStatusBars = light
            bars.isAppearanceLightNavigationBars = light
        }
        content()
    }
}

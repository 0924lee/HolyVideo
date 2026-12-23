package com.holyvideo.app.leepark

import android.app.Activity
import android.content.Context
import android.os.Build
import android.os.FileObserver
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.holyvideo.app.data.CatalogBackgroundStore
import com.holyvideo.app.shell.Appearance
import com.holyvideo.app.shell.AppearancePolicy
import com.holyvideo.app.shell.ThemeChoice
import com.holyvideo.app.ui.compose.CatalogWash
import com.holyvideo.app.ui.compose.CatalogWashPaint
import com.holyvideo.app.ui.compose.GroupedSurface
import com.holyvideo.app.ui.compose.LocalCatalogBarePage
import com.holyvideo.app.ui.compose.LocalCatalogPageBackdrop
import com.holyvideo.app.ui.compose.LocalCatalogWash
import com.holyvideo.app.ui.compose.catalogPageGlass
import com.holyvideo.app.ui.compose.rememberCatalogBackdrop
import com.holyvideo.app.ui.compose.rememberCatalogPageBackdrop
import com.holyvideo.app.ui.compose.toMiuix
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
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
    val customBackground: Boolean = false,
    val backgroundOpacity: Int = 100,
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
                    customBackground = json.optBoolean("customBackground", false),
                    backgroundOpacity = json.optInt("backgroundOpacity", 100).coerceIn(0, 100),
                )
            }.getOrDefault(ParkAppearance())
        }

        fun read(context: Context): ParkAppearance {
            val file = File(context.filesDir, "leepark_theme")
            return parse(if (file.isFile) runCatching { file.readText() }.getOrNull() else null)
        }
    }
}

fun ParkAppearance.toHostAppearance(): Appearance = Appearance(
    choice = when (theme) {
        "light" -> ThemeChoice.Light
        "dark" -> ThemeChoice.Dark
        else -> ThemeChoice.System
    },
    monet = monet,
    blur = blur,
    floatingBar = floatingBar,
    liquidGlass = glass,
    customBackground = customBackground,
    backgroundOpacity = backgroundOpacity.coerceIn(0, 100),
)

val LocalParkAppearance = staticCompositionLocalOf { ParkAppearance() }

/**
 * 整页最终背景（wash / 自定义图片 + 宿主整页玻璃）录制层，供根布局折页/渐进模糊顶栏与
 * 底栏采样；与宿主 AppShell 的 shell layer 中 “wash + PagePlate” 部分一致，避免只采样裸 wash
 * 造成浅色底栏偏蓝或状态栏与顶栏色差断层。
 */
val LocalParkBackgroundBackdrop = staticCompositionLocalOf<top.yukonga.miuix.kmp.blur.Backdrop?> { null }

/**
 * 监听宿主写入的 `leepark_theme` 快照。宿主切换深浅色、迷你底栏、模糊、液态玻璃、
 * 自定义背景或透明度后，LeePark 进程无需重启即可跟随刷新。
 */
@Composable
fun rememberParkAppearance(context: Context): State<ParkAppearance> {
    val state = remember(context) { mutableStateOf(ParkAppearance.read(context)) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(context, lifecycle) {
        val handler = Handler(Looper.getMainLooper())
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val triggers = Channel<Unit>(Channel.CONFLATED)
        scope.launch {
            for (@Suppress("UNUSED_VARIABLE") unit in triggers) {
                val next = ParkAppearance.read(context)
                withContext(Dispatchers.Main.immediate) {
                    if (next != state.value) state.value = next
                }
            }
        }
        fun refresh() {
            triggers.trySend(Unit)
        }
        val observer = object : FileObserver(context.filesDir.absolutePath, CLOSE_WRITE or MOVED_TO or CREATE or DELETE or MOVED_FROM or ATTRIB) {
            override fun onEvent(event: Int, path: String?) {
                if (path == null || path == "leepark_theme" || path.startsWith("leepark_theme.")) refresh()
            }
        }
        runCatching { observer.startWatching() }
        // 轮询兜底：部分设备 FileObserver 在退后台/重进时丢事件；仅在前台启用，实际读盘在 IO 协程执行。
        var active = true
        var polling = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        val poll = object : Runnable {
            override fun run() {
                if (!active || !polling) return
                refresh()
                handler.postDelayed(this, 600L)
            }
        }
        if (polling) handler.postDelayed(poll, 600L)
        val lifecycleObserver = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    polling = true
                    refresh()
                    handler.removeCallbacks(poll)
                    handler.postDelayed(poll, 600L)
                }
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> {
                    polling = false
                    handler.removeCallbacks(poll)
                }
                else -> Unit
            }
        }
        lifecycle.addObserver(lifecycleObserver)
        onDispose {
            active = false
            polling = false
            handler.removeCallbacks(poll)
            runCatching { observer.stopWatching() }
            lifecycle.removeObserver(lifecycleObserver)
            triggers.close()
            scope.cancel()
        }
    }
    return state
}

private fun Color.isLightColor(): Boolean = luminance() > 0.6f

/** 把宿主外观映射到 Miuix 0.9.5-rc06 的 ThemeController，与宿主 HolyTheme 完全同源。 */
@Composable
fun ParkTheme(appearance: ParkAppearance, content: @Composable () -> Unit) {
    val hostAppearance = remember(appearance) { appearance.toHostAppearance() }
    val effect = AppearancePolicy.effective(hostAppearance, Build.VERSION.SDK_INT)
    val controller = remember(effect.scheme, effect.monet, appearance.accent) {
        ThemeController(
            colorSchemeMode = effect.scheme.toMiuix(),
            keyColor = if (effect.monet) null else Color(appearance.accent),
        )
    }
    MiuixTheme(controller = controller) {
        val context = LocalContext.current
        val view = LocalView.current
        val page = GroupedSurface.page(MiuixTheme.colorScheme)
        val light = page.isLightColor()
        // 阅读器沉浸时强制黑色系统栏（图标白色），退出后按宿主外观恢复。
        val readerSystemBars = (view.context as? com.hentaipark.hentai_park.MainActivity)?.readerSystemBars == true
        SideEffect {
            val activity = view.context as? Activity ?: return@SideEffect
            val bars = WindowCompat.getInsetsController(activity.window, view)
            val lightBars = !readerSystemBars && light
            bars.isAppearanceLightStatusBars = lightBars
            bars.isAppearanceLightNavigationBars = lightBars
            // 与宿主 SyncSystemBars 一致：不覆盖系统栏底色，让页面渐变一直铺到状态栏/导航栏，
            // 避免状态栏纯色与页面 wash 之间出现一条横向色带。
        }
        // 自定义背景图与宿主共用 filesDir/catalog-background.jpg；照片透明度来自快照。
        val background by produceState<ImageBitmap?>(null, appearance.customBackground) {
            value = if (appearance.customBackground) {
                withContext(Dispatchers.IO) {
                    runCatching { CatalogBackgroundStore.load(context) }.getOrNull()
                }
            } else null
        }
        val pageBackdrop = rememberCatalogPageBackdrop()
        val backgroundBackdrop = rememberCatalogBackdrop()
        val wash = CatalogWashPaint(
            image = background,
            photo = appearance.backgroundOpacity / 100f,
        )
        CompositionLocalProvider(
            LocalParkAppearance provides appearance,
            LocalCatalogPageBackdrop provides pageBackdrop,
            LocalParkBackgroundBackdrop provides backgroundBackdrop,
            LocalCatalogBarePage provides appearance.customBackground,
            LocalCatalogWash provides wash,
        ) {
            Box(Modifier.fillMaxSize()) {
                Box(
                    Modifier.fillMaxSize().then(
                        if (backgroundBackdrop != null) Modifier.layerBackdrop(backgroundBackdrop) else Modifier,
                    ),
                ) {
                    when {
                        appearance.customBackground -> {
                            // 与宿主 PagePlate 自定义背景分支一致：只画渐变+用户图片，不再蒙一层整页玻璃。
                            if (pageBackdrop != null) {
                                Box(Modifier.fillMaxSize().layerBackdrop(pageBackdrop)) {
                                    CatalogWash(image = wash.image, photo = wash.photo)
                                }
                            } else CatalogWash(image = wash.image, photo = wash.photo)
                        }
                        pageBackdrop != null && isRuntimeShaderSupported() -> {
                            // 与宿主 AppShell/HolyPage(pageGlass=true) 相同的目录页玻璃。
                            Box(Modifier.fillMaxSize().layerBackdrop(pageBackdrop)) {
                                CatalogWash(image = wash.image, photo = wash.photo)
                            }
                            Box(Modifier.fillMaxSize().catalogPageGlass(pageBackdrop))
                        }
                        else -> Box(Modifier.fillMaxSize().background(page))
                    }
                }
                content()
            }
        }
    }
}

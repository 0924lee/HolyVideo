package com.holyvideo.app.leepark

import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import org.json.JSONObject
import java.io.File

/**
 * LeePark 原生界面入口（Compose + Miuix 0.9.5-rc06），运行在独立 `:leepark` 进程。
 *
 * - 进程隔离与 WebView 数据目录后缀由 HolyVideoApp / HolyVideoProcess 在进程启动时完成。
 * - 书库与设置沿用 `<filesDir>/park/`（park.db schema 10、settings.json、sources.json）。
 * - 预测性返回关闭（manifest enableOnBackInvokedCallback=false）；返回键完全由 Compose 处理：
 *   非发现 tab 先回发现，发现 tab 需 2 秒内再按一次退出。
 */
class LeeParkNativeActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applyRefreshPreference()
        setContent {
            var appearance by remember { mutableStateOf(ParkAppearance.read(this)) }
            val lifecycleOwner = LocalLifecycleOwner.current
            DisposableEffect(lifecycleOwner) {
                val observer = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_RESUME) {
                        appearance = ParkAppearance.read(this@LeeParkNativeActivity)
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
            }
            ParkTheme(appearance) { LeeParkApp() }
        }
    }

    override fun onResume() {
        super.onResume()
        applyRefreshPreference()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (event != null && event.repeatCount == 0 && ParkKeyRouter.dispatch(keyCode)) return true
        return super.onKeyDown(keyCode, event)
    }

    /** 沿用旧 LeePark 的刷新率偏好（park/settings.json 的 refreshRate，0 表示取最高）。 */
    private fun applyRefreshPreference() {
        if (Build.VERSION.SDK_INT < 23) return
        runCatching {
            val file = File(filesDir, "park/settings.json")
            if (!file.isFile) return
            val target = JSONObject(file.readText()).optInt("refreshRate", 0)
            val display = if (Build.VERSION.SDK_INT >= 30) this.display else windowManager.defaultDisplay
            if (display == null) return@runCatching
            val currentMode: android.view.Display.Mode = display.mode ?: return@runCatching
            val widthPx = currentMode.physicalWidth
            val heightPx = currentMode.physicalHeight
            val modes = display.supportedModes.filter {
                it.physicalWidth == widthPx && it.physicalHeight == heightPx
            }
            if (modes.isEmpty()) return
            val chosen = (if (target <= 0) modes.maxByOrNull { it.refreshRate }
            else modes.minByOrNull { kotlin.math.abs(it.refreshRate - target) }) ?: return
            val attrs = window.attributes
            if (attrs.preferredDisplayModeId != chosen.modeId) {
                attrs.preferredDisplayModeId = chosen.modeId
                attrs.preferredRefreshRate = chosen.refreshRate
                window.attributes = attrs
            }
        }
    }
}

package com.holyvideo.app.leepark

import android.view.KeyEvent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState

/**
 * 当前页面的硬件按键路由（音量键翻页等）。Activity.onKeyDown 转发到这里；
 * 页面只在自身显示期间注册，离开时恢复。
 */
object ParkKeyRouter {
    @Volatile
    var handler: ((Int) -> Boolean)? = null

    fun dispatch(keyCode: Int): Boolean = handler?.invoke(keyCode) ?: false
}

@Composable
fun RegisterVolumeKeys(enabled: Boolean, onVolumeKey: (Int) -> Boolean) {
    val current by rememberUpdatedState(onVolumeKey)
    val enabledState by rememberUpdatedState(enabled)
    DisposableEffect(Unit) {
        val handler: (Int) -> Boolean = { key ->
            if (!enabledState) false
            else when (key) {
                KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN -> current(key)
                else -> false
            }
        }
        ParkKeyRouter.handler = handler
        onDispose {
            if (ParkKeyRouter.handler === handler) ParkKeyRouter.handler = null
        }
    }
}

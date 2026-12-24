package com.hentaipark.hentai_park

import android.app.Activity
import com.holyvideo.app.leepark.miuix3.*
import android.content.pm.ActivityInfo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember

/**
 * 播放器横竖屏只由 displayMode 决定。
 *
 * 记录方向时曾把方向还原放进带 windowFocusCount 的 DisposableEffect：关闭清晰度/倍速/更多等
 * 弹层后 Activity 重新获得焦点，effect 重启先还原旧方向（竖屏或 UNSPECIFIED），再重新请求
 * 横屏，于是每次点调节项都会闪回竖屏。方向 effect 不得依赖窗口焦点，也不得在模式切换时还原。
 */
internal fun videoOrientationRequest(
    display: VideoDisplay,
    initial: Int = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED,
): Int = when (display) {
    VideoDisplay.Inline -> initial
    VideoDisplay.Portrait -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
    VideoDisplay.Landscape -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
}

@Composable
internal fun VideoOrientationKeeper(
    activity: Activity?,
    display: VideoDisplay,
    enabled: Boolean = true,
) {
    // 所有组合调用必须保持固定顺序：用 key 控制 effect，而不是在 remember 之前提前 return。
    val restore = remember(activity) {
        activity?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }
    LaunchedEffect(activity, display, enabled) {
        val host = activity ?: return@LaunchedEffect
        if (!enabled) return@LaunchedEffect
        val next = videoOrientationRequest(display, restore)
        if (host.requestedOrientation != next) host.requestedOrientation = next
    }
    DisposableEffect(activity, enabled) {
        onDispose {
            val host = activity
            if (enabled && host != null && host.requestedOrientation != restore) {
                host.requestedOrientation = restore
            }
        }
    }
}

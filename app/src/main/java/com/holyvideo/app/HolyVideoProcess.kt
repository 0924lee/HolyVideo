package com.holyvideo.app

import android.app.Application
import android.os.Build
import android.webkit.WebView
import java.io.File

/** 嵌入的 LeePark 使用的进程后缀。完整进程名是 `com.holyvideo.app:leepark`。 */
internal const val LEEPARK_PROCESS_SUFFIX = ":leepark"

/**
 * 本进程 WebView 数据目录后缀。只能是字母数字。
 * 主进程继续用默认目录，ChallengeActivity 和 ParkWebWindow 不用改。
 */
internal const val LEEPARK_WEBVIEW_SUFFIX = "leepark"

internal fun isLeeParkProcess(processName: String): Boolean =
    processName.endsWith(LEEPARK_PROCESS_SUFFIX)

/** API 28 及以上用 [Application.getProcessName]；更早的系统读 `/proc/self/cmdline`。 */
internal fun currentProcessName(): String {
    if (Build.VERSION.SDK_INT >= 28) {
        val named = try {
            Application.getProcessName()
        } catch (_: Throwable) {
            ""
        }
        if (named.isNotBlank()) return named
    }
    return try {
        File("/proc/self/cmdline").readBytes()
            .toString(Charsets.ISO_8859_1)
            .substringBefore('\u0000')
            .trim()
    } catch (_: Exception) {
        ""
    }
}

/**
 * 必须在本进程创建任何 WebView（含 flutter_inappwebview）之前调用。
 * 两个进程共用默认数据目录会直接崩。
 */
internal fun isolateLeeParkWebViewDirectory() {
    if (Build.VERSION.SDK_INT < 28) return
    WebView.setDataDirectorySuffix(LEEPARK_WEBVIEW_SUFFIX)
}

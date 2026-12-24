package com.holyvideo.app.ui.compose

import android.app.Activity
import android.app.ActivityOptions
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.os.Build

internal const val EXTRA_LEEPARK_MORPH_ENTRY = "leepark_morph_entry"
internal const val EXTRA_LEEPARK_MORPH_DARK = "leepark_morph_dark"

/** 提前释放主进程播放器解码器（两进程不可共用解码器）。 */
internal fun releaseLeeParkPlayers(context: Context) {
    feedActivity(context)?.releasePlayersForBackground()
}

/** 打开嵌入的 LeePark。资源页「秘密基地」、顶栏星芒胶囊和已有网站资源卡都走这里。 */
internal fun openLeePark(
    context: Context,
    skipDefaultTransition: Boolean = false,
    morphEntry: Boolean = false,
    darkTheme: Boolean? = null,
) {
    // Compose 的 Context 可能包了一层。两个进程不能共用播放器，先在主进程放掉解码器。
    releaseLeeParkPlayers(context)
    // 保证 :leepark 首次读取前，宿主已将本次启动的主题快照落盘。
    (context.applicationContext as? com.holyvideo.app.HolyVideoApp)?.awaitStartupThemeSnapshot()
    // 原生 Compose + Miuix 界面（Rust 核心），仍运行在 :leepark 独立进程。
    val intent = Intent(context, com.holyvideo.app.leepark.LeeParkNativeActivity::class.java).apply {
        if (morphEntry) putExtra(EXTRA_LEEPARK_MORPH_ENTRY, true)
        if (darkTheme != null) putExtra(EXTRA_LEEPARK_MORPH_DARK, darkTheme)
    }
    if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    if (skipDefaultTransition && context is Activity) {
        val options = ActivityOptions.makeCustomAnimation(context, 0, 0).toBundle()
        context.startActivity(intent, options)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            context.overrideActivityTransition(Activity.OVERRIDE_TRANSITION_OPEN, 0, 0)
        } else {
            @Suppress("DEPRECATION")
            context.overridePendingTransition(0, 0)
        }
    } else {
        context.startActivity(intent)
    }
}

private tailrec fun feedActivity(context: Context?): com.holyvideo.app.ui.FeedActivity? = when (context) {
    null -> null
    is com.holyvideo.app.ui.FeedActivity -> context
    is ContextWrapper -> feedActivity(context.baseContext)
    else -> null
}

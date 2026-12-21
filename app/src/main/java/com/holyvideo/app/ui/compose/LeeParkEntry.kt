package com.holyvideo.app.ui.compose

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent

/** 打开嵌入的 LeePark。资源页「秘密基地」和已有网站资源卡都走这里。 */
internal fun openLeePark(context: Context) {
    // Compose 的 Context 可能包了一层。两个进程不能共用播放器，先在主进程放掉解码器。
    feedActivity(context)?.releasePlayersForBackground()
    // 原生 Compose + Miuix 界面（Rust 核心），仍运行在 :leepark 独立进程。
    // 旧 Flutter MainActivity 保留为未覆盖功能的回退入口，不删 leepark/android。
    val intent = Intent(context, com.holyvideo.app.leepark.LeeParkNativeActivity::class.java)
    if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    context.startActivity(intent)
}

private tailrec fun feedActivity(context: Context?): com.holyvideo.app.ui.FeedActivity? = when (context) {
    null -> null
    is com.holyvideo.app.ui.FeedActivity -> context
    is ContextWrapper -> feedActivity(context.baseContext)
    else -> null
}

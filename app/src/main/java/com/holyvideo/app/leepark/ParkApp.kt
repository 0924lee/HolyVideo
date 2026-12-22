package com.holyvideo.app.leepark

import android.content.Context
import android.content.Intent

/** 旧 Flutter LeePark 界面兜底入口（仍在 `:leepark` 进程）。原生界面以 Hentai-Park 8d9452a 为准。 */
object LeeparkLegacyBridge {
    fun openLegacy(context: Context) {
        val intent = Intent(context, com.Leepark.Lee_park.MainActivity::class.java)
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        context.startActivity(intent)
    }

    fun openLegacyNow(context: Context) = openLegacy(context)
}

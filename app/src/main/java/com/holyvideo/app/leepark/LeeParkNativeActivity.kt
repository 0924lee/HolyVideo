package com.holyvideo.app.leepark

import android.graphics.drawable.ColorDrawable
import android.os.Bundle

/**
 * LeePark 原生界面入口（`:leepark` 独立进程）。
 * 页面、布局、交互、手势、动效与人机校验均来自 Hentai-Park Android 客户端；
 * 仅将 Material3 组件替换为 Miuix 0.9.5-rc06 兼容实现（`com.holyvideo.app.leepark.miuix3`），
 * 并通过 [ParkTheme] 读取宿主外观快照应用宿主配色/深浅色。
 */
class LeeParkNativeActivity : com.hentaipark.hentai_park.MainActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        val hasTheme = intent?.hasExtra("leepark_morph_dark") == true
        if (hasTheme) {
            val dark = intent.getBooleanExtra("leepark_morph_dark", false)
            window?.setBackgroundDrawable(ColorDrawable(if (dark) 0xFF152033.toInt() else 0xFFC5D9EE.toInt()))
        }
        super.onCreate(savedInstanceState)
    }
}

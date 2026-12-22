package com.holyvideo.app.leepark

/**
 * LeePark 原生界面入口（`:leepark` 独立进程）。
 * 页面、布局、交互、手势、动效与人机校验均来自 Hentai-Park 8d9452a Android 客户端；
 * 仅将 Material3 组件替换为 Miuix 0.9.5-rc06 兼容实现（`com.holyvideo.app.leepark.miuix3`），
 * 并通过 [ParkTheme] 读取宿主外观快照应用宿主配色/深浅色。
 */
class LeeParkNativeActivity : com.hentaipark.hentai_park.MainActivity()

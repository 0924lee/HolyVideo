package com.holyvideo.app.telegram

object TelegramNative {
    val loaded: Boolean = runCatching {
        System.loadLibrary("tdjni")
        true
    }.getOrDefault(false)

    fun requireLoaded() {
        if (!loaded) {
            throw TelegramException("这台设备没有载入 Telegram 组件。")
        }
    }
}

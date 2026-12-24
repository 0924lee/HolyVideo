package com.hentaipark.hentai_park

import android.content.Context

/**
 * 统一委托给主实现 [com.Leepark.Lee_park.NativeCrashLog]，避免双进程合并后
 * 重复注册 UncaughtExceptionHandler 与并发读写同一份 crash_diagnostics 存储。
 */
object NativeCrashLog {
    fun install(context: Context) = com.Leepark.Lee_park.NativeCrashLog.install(context)

    fun read(context: Context, done: (List<Map<String, Any?>>?, Throwable?) -> Unit) =
        com.Leepark.Lee_park.NativeCrashLog.read(context, done)
}

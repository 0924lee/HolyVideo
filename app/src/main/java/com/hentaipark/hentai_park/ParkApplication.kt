package com.hentaipark.hentai_park

import android.app.Application
import android.content.Context
import java.io.IOException
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI
import java.util.concurrent.atomic.AtomicBoolean

private val loopbackProxyInstalled = AtomicBoolean(false)
private val parkRuntimeInitialized = AtomicBoolean(false)

class ParkApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        installLoopbackProxyBypass()
        com.Leepark.Lee_park.NativeCrashLog.install(this)
        ensureParkRuntimeInitialized(this)
    }
}

/**
 * 单进程合并后的 LeePark 按需懒初始化入口。
 *
 * - 仅在首次进入 LeePark 页面或启动其后台 Service / Job / Receiver 时执行一次。
 * - 不在主进程冷启动加载 `libpark_ffi.so`，也不打开 `ProgressStore`。
 * - 不再覆盖全局 `androidx.media3.common.util.Log.setLogger`，避免干扰宿主播放日志与统计。
 */
internal fun ensureParkRuntimeInitialized(context: Context) {
    val app = context.applicationContext ?: context
    installLoopbackProxyBypass()
    if (!parkRuntimeInitialized.compareAndSet(false, true)) return
    ParkSettingsCache.prewarm(app)
    RuntimeJournal.start(app)
}

internal fun installParkProcess(context: Context) {
    com.Leepark.Lee_park.NativeCrashLog.install(context)
    ensureParkRuntimeInitialized(context)
}

// 仅本机 HTTP 播放端口直连，远端媒体继续由原生传输层处理代理；使用 AtomicBoolean 保证全进程只包装一次。
internal fun installLoopbackProxyBypass() {
    if (!loopbackProxyInstalled.compareAndSet(false, true)) return
    val system = ProxySelector.getDefault() ?: run {
        loopbackProxyInstalled.set(false)
        return
    }
    ProxySelector.setDefault(object : ProxySelector() {
        override fun select(uri: URI): List<Proxy> {
            if (uri.port > 0 && uri.scheme.equals("http", ignoreCase = true)) {
                when (uri.host?.lowercase()) {
                    "127.0.0.1", "localhost", "::1", "[::1]" -> return listOf(Proxy.NO_PROXY)
                }
            }
            return system.select(uri)
        }

        override fun connectFailed(uri: URI?, address: SocketAddress?, failure: IOException?) {
            system.connectFailed(uri, address, failure)
        }
    })
}

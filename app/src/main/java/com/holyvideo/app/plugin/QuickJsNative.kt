package com.holyvideo.app.plugin

import java.io.File
import java.util.concurrent.ConcurrentHashMap

sealed class PluginCall {
    data class Value(val json: String) : PluginCall()
    data object Missing : PluginCall()
}

interface PluginRuntime : AutoCloseable {
    fun install(code: String, timeoutMs: Int)
    fun call(method: String, argsJson: String, timeoutMs: Int): PluginCall
}

object QuickJsNative {
    private val hosts = ConcurrentHashMap<Long, PluginHost>()
    @Volatile private var loaded = false

    fun ensureLoaded(): Boolean {
        if (loaded) return true
        synchronized(this) {
            if (loaded) return true
            val configured = System.getProperty("hv.qjs.path").orEmpty()
            val path = configured.ifBlank { locateTestLibrary()?.absolutePath.orEmpty() }
            try {
                if (path.isNotBlank()) System.load(path) else System.loadLibrary("hv_qjs")
                loaded = true
            } catch (_: UnsatisfiedLinkError) {
                loaded = false
            }
        }
        return loaded
    }

    fun open(host: PluginHost): Long {
        if (!ensureLoaded()) throw PluginInputException("这台设备还不能运行插件脚本。")
        val token = nativeCreate()
        if (token == 0L) throw PluginInputException("插件运行时没有启动。")
        hosts[token] = host
        return token
    }

    fun close(token: Long) {
        hosts.remove(token)
        if (token != 0L && loaded) nativeDestroy(token)
    }

    fun install(token: Long, code: String, timeoutMs: Int) {
        read(nativeInstall(token, code, timeoutMs))
    }

    fun call(token: Long, method: String, argsJson: String, timeoutMs: Int): PluginCall {
        val body = read(nativeCall(token, method, argsJson, timeoutMs))
        return if (body.contains("\"__hv\":\"missing\"") || body.contains("\"__hv\": \"missing\"")) {
            PluginCall.Missing
        } else {
            PluginCall.Value(body)
        }
    }

    @JvmStatic
    fun dispatch(token: Long, op: String, payload: String): String {
        val host = hosts[token] ?: return """{"ok":false,"message":"运行时已经关闭。"}"""
        return host.dispatch(op, payload)
    }

    private fun read(raw: String): String {
        if (raw.startsWith("0\n")) return raw.substring(2)
        val message = raw.substringAfter('\n', raw).trim().ifBlank { "脚本运行失败。" }
        val readable = when {
            message.contains("out of memory", ignoreCase = true) -> "脚本超出内存上限。"
            message.contains("超时") -> "脚本运行超时。"
            message.startsWith("脚本") -> message
            else -> "脚本出错。"
        }
        throw PluginInputException(readable)
    }

    private fun locateTestLibrary(): File? {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(6) {
            val current = dir ?: return@repeat
            val found = File(current, "app/src/test/resources/natives/linux-x86_64/libhv_qjs.so")
            if (found.isFile) return found
            dir = current.parentFile
        }
        return null
    }

    @JvmStatic
    private external fun nativeCreate(): Long

    @JvmStatic
    private external fun nativeDestroy(token: Long)

    @JvmStatic
    private external fun nativeInstall(token: Long, code: String, timeoutMs: Int): String

    @JvmStatic
    private external fun nativeCall(token: Long, method: String, argsJson: String, timeoutMs: Int): String
}

class QuickJsRuntime(host: PluginHost) : PluginRuntime {
    private val token = QuickJsNative.open(host)

    override fun install(code: String, timeoutMs: Int) = QuickJsNative.install(token, code, timeoutMs)

    override fun call(method: String, argsJson: String, timeoutMs: Int): PluginCall {
        return QuickJsNative.call(token, method, argsJson, timeoutMs)
    }

    override fun close() = QuickJsNative.close(token)
}

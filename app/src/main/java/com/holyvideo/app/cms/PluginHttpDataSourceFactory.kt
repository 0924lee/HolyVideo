package com.holyvideo.app.cms

import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import java.util.concurrent.TimeUnit
import okhttp3.CookieJar
import okhttp3.OkHttpClient
import okhttp3.Protocol

internal const val PLUGIN_WIRE_TAG = "HvPluginWire"

/**
 * 插件播放的取流通道：OkHttp 使用 Android 系统 TLS，并通过 ALPN 协商 HTTP/2。
 *
 * DefaultHttpDataSource 的底层是平台 HttpURLConnection，实测在 Android 上只发
 * HTTP/1.1；只换 TLS 实现而协议仍是 1.1，站点 CDN 依旧会拒绝播放列表和分片。
 * 这里让清单、分片、密钥共用同一个 OkHttpClient 和同一套请求头。
 *
 * 不做 TLS 指纹伪造，也不新增自动绕过人机验证的逻辑。CookieJar 显式置空，
 * 挑战页或 WebView 里的认证 Cookie 不会进入这条取流通道。HTTP/2 只在这条
 * 插件路径上协商，不是全局开关。
 */
@OptIn(UnstableApi::class)
class PluginHttpDataSourceFactory(
    private val headers: Map<String, String>,
) : DataSource.Factory {
    override fun createDataSource(): DataSource {
        // OkHttpDataSource 用 addHeader 追加 User-Agent。默认属性里再放一份会
        // 出现重复的 User-Agent 头，所以统一交给 setUserAgent 提供。
        val defaults = LinkedHashMap(headers)
        defaults.keys.removeAll { it.equals("User-Agent", ignoreCase = true) }
        return OkHttpDataSource.Factory(PluginWire.client)
            .setUserAgent(CmsHeaderPolicy.USER_AGENT)
            .setDefaultRequestProperties(defaults)
            .createDataSource()
    }
}

/** 同一个客户端实例，保证 HLS 的清单、分片、密钥落在同一连接池和同一协议上。 */
internal object PluginWire {
    val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .protocols(listOf(Protocol.HTTP_2, Protocol.HTTP_1_1))
            .cookieJar(CookieJar.NO_COOKIES)
            .followRedirects(true)
            .followSslRedirects(true)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            // Media3 会强制 Accept-Encoding: identity。去掉后由 OkHttp 按常规
            // 方式处理压缩，避免给 CDN 留下一个明显非浏览器的请求头。
            .addInterceptor { chain ->
                val request = chain.request()
                val next = if (request.header("Accept-Encoding") == "identity") {
                    request.newBuilder().removeHeader("Accept-Encoding").build()
                } else {
                    request
                }
                chain.proceed(next)
            }
            // 记录真实协商到的协议与响应码，真机上可用 logcat 直接确认是 h2 还是 http/1.1。
            .addNetworkInterceptor { chain ->
                val request = chain.request()
                val response = chain.proceed(request)
                Log.d(
                    PLUGIN_WIRE_TAG,
                    "${request.method} ${request.url.host} " +
                        "code=${response.code} proto=${response.protocol} " +
                        "referer=${request.header("Referer") != null} " +
                        "origin=${request.header("Origin") != null}",
                )
                response
            }
            .build()
    }
}

/** Media3 的 InvalidResponseCodeException 消息形如 "Response code: 403"。 */
internal fun httpStatusOf(error: Throwable): Int? {
    val text = generateSequence(error) { it.cause }
        .mapNotNull { it.message }
        .joinToString(" ")
    return Regex("""Response code:\s*(\d{3})""").find(text)?.groupValues?.getOrNull(1)?.toIntOrNull()
}

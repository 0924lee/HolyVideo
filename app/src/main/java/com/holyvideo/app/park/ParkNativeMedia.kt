package com.holyvideo.app.park

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.InputStream
import java.net.URI
import java.util.concurrent.TimeUnit

internal class ParkFetched(val bytes: ByteArray, val url: String)

/**
 * Native playback transport. Session cookies and the WebView user agent
 * travel with the request. Redirects are checked one hop at a time.
 */
internal class ParkNativeMedia(
    val policy: ParkMediaPolicy,
    supplied: Map<String, String>,
) : ParkMediaPipe {
    private val headers = policy.requestHeaders(supplied)
    private val client = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(40, TimeUnit.SECONDS)
        .build()

    override suspend fun bytes(url: String, maxBytes: Int): ParkFetched = withContext(Dispatchers.IO) {
        open(url, null).use { opened ->
            val body = opened.stream.readBytes()
            if (body.isEmpty()) throw ParkException("媒体资源为空或不完整", "NETWORK", url = opened.url)
            if (body.size > maxBytes) throw ParkException("媒体资源过大", "NETWORK", url = opened.url)
            ParkFetched(body, opened.url)
        }
    }

    fun open(url: String, range: String?): Opened {
        var target = url
        repeat(8) {
            policy.validate(target)
            val builder = Request.Builder()
                .url(target)
                .header("Referer", "${policy.origin.trimEnd('/')}/")
                .header("Accept-Encoding", "identity")
            val agent = ParkUserAgent.current()
            if (agent.isNotBlank()) builder.header("User-Agent", agent)
            val cookie = ParkSessionCookies.combined(policy.site, target)
            if (cookie.isNotBlank()) builder.header("Cookie", cookie)
            policy.headersFor(target, headers).forEach { (name, value) -> builder.header(name, value) }
            if (!range.isNullOrBlank()) builder.header("Range", range)
            val response = client.newCall(builder.build()).execute()
            val status = response.code
            if (status in REDIRECTS) {
                val location = response.header("Location")
                response.close()
                if (location.isNullOrBlank()) throw ParkException("媒体重定向地址缺失", "NETWORK", url = target)
                target = URI(target).resolve(location).toString()
                if (policy.session) policy.authorize(target)
                return@repeat
            }
            if (status !in 200..299) {
                response.close()
                throw ParkException("媒体请求失败", "NETWORK", status = status, url = target)
            }
            val stream = response.body.byteStream()
            return Opened(status, response.header("Content-Type").orEmpty(), response.header("Content-Range"), response.header("Content-Length"), stream, target) {
                response.close()
            }
        }
        throw ParkException("媒体重定向次数过多", "NETWORK", url = url)
    }

    override fun close() {
        client.dispatcher.cancelAll()
        client.connectionPool.evictAll()
    }

    internal class Opened(
        val status: Int,
        val type: String,
        val range: String?,
        val length: String?,
        val stream: InputStream,
        val url: String,
        private val release: () -> Unit,
    ) : AutoCloseable {
        override fun close() = release()
    }

    private companion object {
        val REDIRECTS = setOf(301, 302, 303, 307, 308)
    }
}

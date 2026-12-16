package com.Leepark.Lee_park

import android.os.Handler
import android.os.Looper
import io.flutter.plugin.common.BinaryMessenger
import io.flutter.plugin.common.MethodChannel
import okhttp3.Authenticator
import okhttp3.Call
import okhttp3.Callback
import okhttp3.CompressionInterceptor
import okhttp3.ConnectionPool
import okhttp3.Credentials
import okhttp3.Dispatcher
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.brotli.Brotli
import okhttp3.zstd.Zstd
import okio.BufferedSource
import okio.GzipSource
import okio.Source
import java.io.IOException
import java.net.ConnectException
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException

/**
 * Native HTTP transport for LeePark source API and image downloads.
 *
 * Policy stays in Dart (per-source domains, redirect allowlist, cookie
 * partition, TLS error classification). This channel performs one HTTP hop
 * with OkHttp's shared HTTP/2 connection pool, supports brotli/zstd/gzip,
 * never follows redirects or reads/writes cookies, and can be cancelled by id.
 */
class LeeParkHttp(messenger: BinaryMessenger) {
    private val channel = MethodChannel(messenger, "Lee_park/http")
    private val main = Handler(Looper.getMainLooper())
    private val calls = ConcurrentHashMap<String, Call>()
    private val clients = ConcurrentHashMap<String, OkHttpClient>()

    init {
        channel.setMethodCallHandler { call, result ->
            when (call.method) {
                "request" -> request(call.arguments as? Map<*, *>, result)
                "cancel" -> {
                    val id = (call.arguments as? Map<*, *>)?.get("id") as? String
                        ?: call.arguments as? String
                    if (id != null) calls.remove(id)?.cancel()
                    result.success(null)
                }
                "clearPool" -> {
                    for (client in clients.values) {
                        client.dispatcher.cancelAll()
                        client.connectionPool.evictAll()
                    }
                    result.success(null)
                }
                else -> result.notImplemented()
            }
        }
    }

    fun dispose() {
        channel.setMethodCallHandler(null)
        for (call in calls.values) call.cancel()
        calls.clear()
        for (client in clients.values) {
            client.dispatcher.cancelAll()
            client.connectionPool.evictAll()
        }
        clients.clear()
    }

    private fun request(arguments: Map<*, *>?, result: MethodChannel.Result) {
        val args = arguments
        val id = args?.get("id") as? String
        val url = args?.get("url") as? String
        if (id.isNullOrBlank() || url.isNullOrBlank()) {
            result.success(error("CONFIG", "request arguments invalid"))
            return
        }
        val method = ((args["method"] as? String) ?: "GET").uppercase()
        val rawHeaders = args["headers"] as? Map<*, *>
        val headers = LinkedHashMap<String, String>()
        if (rawHeaders != null) {
            for ((key, value) in rawHeaders) {
                val name = key as? String ?: continue
                val text = value?.toString() ?: continue
                if (text.isEmpty()) continue
                headers[name] = text
            }
        }
        val timeoutMs = ((args["timeoutMs"] as? Number)?.toLong() ?: 60_000L)
            .coerceIn(1_000L, 120_000L)
        val body = when (val raw = args["body"]) {
            is ByteArray -> raw
            is String -> raw.toByteArray(Charsets.UTF_8)
            else -> null
        }
        val mediaType = headers.entries
            .firstOrNull { it.key.equals("content-type", true) }
            ?.value
            ?.substringBefore(";")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.toMediaTypeOrNull()
        val builder = Request.Builder().url(url)
        var hasUserAgent = false
        for ((name, value) in headers) {
            val lower = name.lowercase()
            if (lower == "content-length" || lower == "host" || lower == "connection" ||
                lower == "transfer-encoding" || lower == "accept-encoding"
            ) {
                continue
            }
            if (lower == "user-agent") hasUserAgent = true
            builder.header(name, value)
        }
        if (!hasUserAgent) {
            builder.header(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 " +
                    "(KHTML, like Gecko) Chrome/130.0.0.0 Mobile Safari/537.36",
            )
        }
        val requestBody = if (method == "GET" || method == "HEAD") {
            null
        } else {
            (body ?: ByteArray(0)).toRequestBody(mediaType)
        }
        builder.method(method, requestBody)
        val proxy = args["proxy"] as? Map<*, *>
        val client = clientFor(proxy)
        val call = client.newCall(builder.build())
        calls[id] = call
        call.timeout().timeout(timeoutMs, TimeUnit.MILLISECONDS)
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                calls.remove(id)
                post { result.success(error(classify(e), e.javaClass.simpleName)) }
            }

            override fun onResponse(call: Call, response: Response) {
                calls.remove(id)
                try {
                    response.use { res ->
                        val bytes = res.body.bytes()
                        if (bytes.size > MAX_RESPONSE_BYTES) {
                            post { result.success(error("NETWORK", "response too large")) }
                            return
                        }
                        val outHeaders = LinkedHashMap<String, MutableList<String>>()
                        val names = res.headers
                        for (index in 0 until names.size) {
                            val name = names.name(index).lowercase()
                            outHeaders.getOrPut(name) { ArrayList() }.add(names.value(index))
                        }
                        val out = HashMap<String, Any?>()
                        out["status"] = res.code
                        out["headers"] = outHeaders
                        out["bytes"] = bytes
                        out["url"] = res.request.url.toString()
                        out["protocol"] = res.protocol.name
                        post { result.success(out) }
                    }
                } catch (e: IOException) {
                    post { result.success(error(classify(e), e.javaClass.simpleName)) }
                } catch (e: Throwable) {
                    post { result.success(error("NETWORK", e.javaClass.simpleName)) }
                }
            }
        })
    }

    private fun post(action: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) action() else main.post(action)
    }

    private fun error(kind: String, message: String): Map<String, Any?> =
        mapOf("error" to kind, "message" to message)

    private fun classify(e: IOException): String = when (e) {
        is SocketTimeoutException -> {
            val message = e.message?.lowercase() ?: ""
            if (message.contains("connect")) "CONNECT_TIMEOUT" else "RECEIVE_TIMEOUT"
        }
        is UnknownHostException -> "DNS"
        is SSLPeerUnverifiedException -> "TLS_CERTIFICATE"
        is SSLHandshakeException -> {
            if (e.message == "Connection terminated during handshake") {
                "TLS_HANDSHAKE_TERMINATED"
            } else if (e.message?.contains("certificate", true) == true) {
                "TLS_CERTIFICATE"
            } else {
                "TLS_HANDSHAKE"
            }
        }
        is ConnectException -> "CONNECTION"
        else -> {
            val message = e.message?.lowercase() ?: ""
            when {
                message.contains("canceled") || message.contains("cancelled") -> "CANCELLED"
                message.contains("failed to connect") || message.contains("unexpected end") -> "CONNECTION"
                else -> "NETWORK"
            }
        }
    }

    private fun clientFor(proxy: Map<*, *>?): OkHttpClient {
        val host = (proxy?.get("host") as? String)?.trim().orEmpty()
        val port = (proxy?.get("port") as? Number)?.toInt() ?: 0
        val username = (proxy?.get("username") as? String).orEmpty()
        val password = (proxy?.get("password") as? String).orEmpty()
        val key = if (host.isNotEmpty() && port in 1..65535) {
            "$host:$port:$username:$password"
        } else {
            ""
        }
        return clients[key] ?: run {
            val builder = OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(60, TimeUnit.SECONDS)
                .writeTimeout(60, TimeUnit.SECONDS)
                .followRedirects(false)
                .followSslRedirects(false)
                .retryOnConnectionFailure(true)
                .addInterceptor(
                    CompressionInterceptor(GzipDecompression, Brotli, Zstd),
                )
            val dispatcher = Dispatcher().apply {
                maxRequests = 64
                maxRequestsPerHost = 8
            }
            builder.dispatcher(dispatcher)
            builder.connectionPool(ConnectionPool(8, 2, TimeUnit.MINUTES))
            if (key.isNotEmpty()) {
                builder.proxy(Proxy(Proxy.Type.HTTP, InetSocketAddress(host, port)))
                if (username.isNotEmpty() || password.isNotEmpty()) {
                    builder.proxyAuthenticator(Authenticator { _, response ->
                        if (response.request.header("Proxy-Authorization") != null) {
                            null
                        } else {
                            response.request.newBuilder()
                                .header(
                                    "Proxy-Authorization",
                                    Credentials.basic(username, password),
                                )
                                .build()
                        }
                    })
                }
            }
            val created = builder.build()
            val existing = clients.putIfAbsent(key, created)
            if (existing != null) {
                created.dispatcher.cancelAll()
                created.connectionPool.evictAll()
                existing
            } else {
                created
            }
        }
    }

    private object GzipDecompression : CompressionInterceptor.DecompressionAlgorithm {
        override val encoding: String = "gzip"
        override fun decompress(compressedSource: BufferedSource): Source =
            GzipSource(compressedSource)
    }

    companion object {
        private const val MAX_RESPONSE_BYTES = 24 * 1024 * 1024
    }
}

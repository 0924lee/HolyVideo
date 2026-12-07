package com.holyvideo.app.park

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okio.Buffer
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.Base64
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException

data class ParkRequest(
    val method: String,
    val url: String,
    val headers: Map<String, String>,
    val body: String?,
    val bodyBase64: String?,
    val mode: String,
    val timeoutMs: Long,
    val followRedirects: Boolean,
    val responseBase64: Boolean,
    val source: String,
    val origin: String = "",
)

data class ParkHttpResult(
    val status: Int,
    val headers: Map<String, String>,
    val body: String,
    val url: String,
)

/**
 * Native HTTP for a source partition. Browser mode is a separate WebView
 * because a script WebView must not navigate away from its runtime.
 */
class ParkHttp(
    private val cookies: ParkCookies,
    private val browser: suspend (ParkRequest) -> ParkHttpResult,
) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()
    private val noRedirect = client.newBuilder().followRedirects(false).followSslRedirects(false).build()

    suspend fun execute(request: ParkRequest): ParkHttpResult {
        if (!request.url.startsWith("https://") && !request.url.startsWith("http://")) {
            throw ParkException("访问受限", "BLOCKED", url = request.url)
        }
        if (request.mode == "browser") return browser(request)
        return native(request)
    }

    private fun native(request: ParkRequest): ParkHttpResult {
        val target = request.url.toHttpUrlOrNull() ?: throw ParkException("地址无效", "CONFIG", url = request.url)
        val builder = Request.Builder().url(target)
        var hasUa = false
        var contentType = "application/octet-stream"
        request.headers.forEach { (key, value) ->
            if (key.equals("cookie", true) || key.equals("host", true) || key.equals("content-length", true)) return@forEach
            if (key.equals("user-agent", true)) hasUa = true
            if (key.equals("content-type", true)) contentType = value
            builder.header(key, value)
        }
        if (!hasUa) {
            val agent = ParkUserAgent.current()
            if (agent.isNotBlank()) builder.header("User-Agent", agent)
        }
        val cookie = cookies.header(request.source, request.url)
        if (cookie.isNotBlank()) builder.header("Cookie", cookie)
        val bytes = when {
            !request.bodyBase64.isNullOrBlank() -> Base64.getDecoder().decode(request.bodyBase64)
            request.body != null -> request.body.toByteArray(Charsets.UTF_8)
            else -> null
        }
        val method = request.method.ifBlank { "GET" }.uppercase()
        val body = if (bytes == null || method == "GET" || method == "HEAD") {
            null
        } else {
            bytes.toRequestBody(contentType.substringBefore(";").trim().ifBlank { "application/octet-stream" }.toMediaType())
        }
        builder.method(method, if (method == "GET" || method == "HEAD") null else body ?: ByteArray(0).toRequestBody(null))
        val call = (if (request.followRedirects) client else noRedirect).newCall(builder.build())
        call.timeout().timeout(request.timeoutMs.coerceIn(1_000L, 120_000L), TimeUnit.MILLISECONDS)
        try {
            call.execute().use { response ->
                response.headers("set-cookie").forEach { cookies.storeSetCookie(request.source, response.request.url.toString(), it) }
                val payload = readBody(response.body, request.responseBase64)
                if (challenge(response.code, payload)) {
                    throw ParkException(
                        message = "需要浏览器验证",
                        code = "CLOUDFLARE",
                        status = response.code,
                        url = response.request.url.toString(),
                        diagnostics = mapOf("host" to target.host, "transport" to "native", "reason" to "CONNECTION"),
                    )
                }
                val headers = linkedMapOf<String, String>()
                for (index in 0 until response.headers.size) {
                    val name = response.headers.name(index)
                    if (name.equals("set-cookie", true)) continue
                    val value = response.headers.value(index)
                    headers[name] = value
                    headers.putIfAbsent(name.lowercase(), value)
                }
                return ParkHttpResult(response.code, headers, payload, response.request.url.toString())
            }
        } catch (error: ParkException) {
            throw error
        } catch (error: IOException) {
            throw network(error, request.url)
        }
    }

    private fun challenge(status: Int, body: String): Boolean {
        if (status == 403 || status == 429 || status == 503) {
            val sample = body.take(8_000).lowercase()
            return "challenges.cloudflare.com" in sample || "cf-challenge" in sample || "just a moment" in sample
        }
        return false
    }

    private fun readBody(body: okhttp3.ResponseBody?, base64: Boolean): String {
        if (body == null) return ""
        val source = body.source()
        val buffer = Buffer()
        val max = 4_000_000L
        while (buffer.size <= max) {
            val read = source.read(buffer, 64 * 1024)
            if (read == -1L) break
        }
        if (buffer.size > max) throw ParkException("响应过大", "NETWORK")
        val bytes = buffer.readByteArray()
        return if (base64) Base64.getEncoder().encodeToString(bytes) else String(bytes, Charsets.UTF_8)
    }

    private fun network(error: IOException, url: String): ParkException {
        val reason = when (error) {
            is UnknownHostException -> "DNS"
            is SocketTimeoutException -> if (error.message?.contains("connect", true) == true) "CONNECT_TIMEOUT" else "RECEIVE_TIMEOUT"
            is SSLPeerUnverifiedException -> "TLS_CERTIFICATE"
            is SSLHandshakeException -> "TLS_HANDSHAKE"
            is ConnectException -> "CONNECTION"
            else -> "NETWORK"
        }
        val host = ParkCookies.hostOf(url)
        return ParkException(
            message = "网络连接失败",
            code = "NETWORK",
            url = url,
            diagnostics = mapOf("host" to host, "transport" to "native", "reason" to reason),
        )
    }

    companion object {
        fun parse(obj: JsonObject, fallbackSource: String): ParkRequest {
            val headers = linkedMapOf<String, String>()
            (obj["headers"] as? JsonObject)?.forEach { (key, value) ->
                val text = (value as? JsonPrimitive)?.content ?: return@forEach
                headers[key] = text
            }
            val timeout = (obj["timeout"] as? JsonPrimitive)?.content?.toLongOrNull() ?: 30_000L
            return ParkRequest(
                method = obj.str("method").ifBlank { "GET" },
                url = obj.str("url"),
                headers = headers,
                body = (obj["body"] as? JsonPrimitive)?.content,
                bodyBase64 = (obj["bodyBase64"] as? JsonPrimitive)?.content,
                mode = obj.str("mode").ifBlank { "native" },
                timeoutMs = timeout,
                followRedirects = obj["followRedirects"]?.jsonPrimitive?.content != "false",
                responseBase64 = obj.str("responseType") == "base64",
                source = obj.str("source").ifBlank { fallbackSource },
                origin = obj.str("origin"),
            )
        }
    }
}

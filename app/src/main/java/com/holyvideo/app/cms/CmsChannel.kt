package com.holyvideo.app.cms

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.ConnectException
import java.net.InetAddress
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.cert.CertificateException
import java.security.cert.CertificateExpiredException
import java.security.cert.CertificateNotYetValidException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import javax.net.ssl.SSLPeerUnverifiedException

fun interface HostLookup {
    fun lookup(host: String): List<InetAddress>
}

enum class CmsRoute { System, PublicDns, FakeIp }

/**
 * System DNS first. A recoverable handshake or connection failure may be
 * retried through public DNS. The request URL stays on the original host, so
 * SNI and certificate checks are not switched to the resolved IP.
 * Addresses in 198.18.0.0/15 are left on the system resolver.
 */
class CmsConnector(
    private val system: HostLookup = SystemHostLookup,
    private val publicDns: HostLookup = AliyunDohLookup(),
    private val client: OkHttpClient = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .build(),
    private val exchange: CmsExchange = OkHttpExchange,
) {
    fun execute(url: String, timeoutMs: Long): CmsHttpResult {
        val host = CmsUrls.host(url).ifBlank { "未知站点" }
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("User-Agent", CmsHeaderPolicy.USER_AGENT)
            .build()
        return try {
            exchange.exchange(clientFor(timeoutMs, null), request)
        } catch (error: Exception) {
            if (!recoverable(error)) throw explain(error, host, CmsRoute.System, publicTried = false)
            val systemAddresses = runCatching { system.lookup(host) }.getOrDefault(emptyList())
            if (systemAddresses.any { CmsDns.isFakeIp(it) }) {
                throw explain(error, host, CmsRoute.FakeIp, publicTried = false)
            }
            val resolved = try {
                publicDns.lookup(host)
            } catch (dns: Exception) {
                throw explain(error, host, CmsRoute.System, publicTried = true)
            }
            if (resolved.isEmpty()) throw explain(error, host, CmsRoute.PublicDns, publicTried = true)
            try {
                exchange.exchange(clientFor(timeoutMs, FixedDns(host, resolved)), request)
            } catch (again: Exception) {
                throw explain(again, host, CmsRoute.PublicDns, publicTried = true)
            }
        }
    }

    private fun clientFor(timeoutMs: Long, dns: Dns?): OkHttpClient {
        val builder = client.newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .readTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .callTimeout(timeoutMs + 2_000, TimeUnit.MILLISECONDS)
        if (dns != null) builder.dns(dns)
        return builder.build()
    }

    companion object {
        fun recoverable(error: Throwable): Boolean {
            if (error is CmsError) return false
            return generateSequence(error) { it.cause }.any { item ->
                item is SSLException ||
                    item is CertificateException ||
                    item is SocketTimeoutException ||
                    item is UnknownHostException ||
                    item is ConnectException ||
                    item is NoRouteToHostException ||
                    item.message.orEmpty().contains("connection closed", true) ||
                    item.message.orEmpty().contains("connection reset", true) ||
                    item.message.orEmpty().contains("unexpected end of stream", true)
            }
        }

        fun explain(error: Throwable, host: String, route: CmsRoute, publicTried: Boolean): CmsError {
            if (error is CmsError) return error
            val text = CmsMessages.describe(host, route, error, publicTried)
            val chain = generateSequence(error) { it.cause }
            return when {
                chain.any { it is CertificateException || it is SSLPeerUnverifiedException || it is SSLException } ->
                    CmsError.Certificate(text)
                chain.any { it is SocketTimeoutException } -> CmsError.Timeout(text)
                else -> CmsError.Network(text)
            }
        }
    }
}

fun interface CmsExchange {
    fun exchange(client: OkHttpClient, request: Request): CmsHttpResult
}

data class CmsHttpResult(
    val code: Int,
    val location: String?,
    val contentType: String,
    val body: ByteArray,
)

object OkHttpExchange : CmsExchange {
    override fun exchange(client: OkHttpClient, request: Request): CmsHttpResult {
        client.newCall(request).execute().use { response ->
            return CmsHttpResult(
                code = response.code,
                location = response.header("Location"),
                contentType = response.header("Content-Type").orEmpty(),
                body = response.body.bytes(),
            )
        }
    }
}

object SystemHostLookup : HostLookup {
    override fun lookup(host: String): List<InetAddress> = InetAddress.getAllByName(host).toList()
}

class AliyunDohLookup(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .callTimeout(6, TimeUnit.SECONDS)
        .build(),
) : HostLookup {
    override fun lookup(host: String): List<InetAddress> {
        val addresses = (query(host, 1) + query(host, 28)).mapNotNull { data ->
            runCatching { InetAddress.getByName(data) }.getOrNull()
        }
        if (addresses.isEmpty()) throw UnknownHostException(host)
        return addresses
    }

    private fun query(host: String, type: Int): List<String> {
        val name = java.net.URLEncoder.encode(host, Charsets.UTF_8.name())
        val request = Request.Builder()
            .url("https://dns.alidns.com/resolve?name=$name&type=$type")
            .header("Accept", "application/dns-json")
            .build()
        client.newCall(request).execute().use { response ->
            if (response.code !in 200..299) return emptyList()
            return CmsDns.dohAnswers(response.body.string())
        }
    }
}

private class FixedDns(
    private val host: String,
    private val addresses: List<InetAddress>,
) : Dns {
    override fun lookup(hostname: String): List<InetAddress> {
        if (hostname.equals(host, ignoreCase = true)) return addresses
        return Dns.SYSTEM.lookup(hostname)
    }
}

object CmsDns {
    /** 198.18.0.0/15, the range commonly used as a TUN fake-ip. */
    fun isFakeIp(address: InetAddress): Boolean {
        val bytes = address.address
        if (bytes.size != 4) return false
        val first = bytes[0].toInt() and 0xff
        val second = bytes[1].toInt() and 0xff
        return first == 198 && (second == 18 || second == 19)
    }

    fun dohAnswers(json: String): List<String> {
        val root = runCatching {
            Json { ignoreUnknownKeys = true }.parseToJsonElement(json) as? JsonObject
        }.getOrNull() ?: return emptyList()
        val status = (root["Status"] as? JsonPrimitive)?.intOrNull ?: return emptyList()
        if (status != 0) return emptyList()
        val answer = root["Answer"] as? JsonArray ?: return emptyList()
        return answer.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val type = (obj["type"] as? JsonPrimitive)?.intOrNull
            val data = (obj["data"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            if ((type == 1 || type == 28) && data.isNotBlank()) data else null
        }
    }
}

object CmsMessages {
    fun describe(host: String, route: CmsRoute, error: Throwable, publicTried: Boolean): String {
        val safeHost = host.substringBefore("/").substringBefore("?").ifBlank { "未知站点" }
        return "${headline(error)}。主机 $safeHost。阶段：${phase(error)}。${routeLine(route, publicTried)}"
    }

    fun headline(error: Throwable): String {
        val chain = generateSequence(error) { it.cause }.toList()
        if (chain.any { it is CertificateExpiredException || it is CertificateNotYetValidException }) return "证书过期"
        if (chain.any { it is SSLPeerUnverifiedException }) return "主机名不匹配"
        if (chain.any { it is CertificateException }) return "证书不被信任"
        val blob = chain.joinToString(" ") { it.message.orEmpty() }.lowercase()
        if (chain.any { it is SSLException } && ("closed" in blob || "reset" in blob || "handshake" in blob)) return "握手被关闭"
        if ("connection closed" in blob || "connection reset" in blob || "unexpected end of stream" in blob) return "连接被关闭"
        if (chain.any { it is SocketTimeoutException } || "timeout" in blob) return "连接超时"
        if (chain.any { it is UnknownHostException }) return "DNS 失败"
        if (error is CmsError.Http) return "HTTP ${error.code}"
        if (error is CmsError.NotJson) return "响应不是 JSON"
        if (error is CmsError.Html) return "这是网页，不是订阅清单"
        if (error is IOException && error.message.isNullOrBlank()) return "连接失败"
        return "连接失败"
    }

    fun phase(error: Throwable): String {
        val chain = generateSequence(error) { it.cause }
        return when {
            chain.any { it is SSLException || it is CertificateException } -> "握手"
            chain.any { it is UnknownHostException } -> "解析"
            error is CmsError.Http || error is CmsError.NotJson || error is CmsError.Html -> "响应"
            else -> "连接"
        }
    }

    fun routeLine(route: CmsRoute, publicTried: Boolean): String = when (route) {
        CmsRoute.FakeIp -> "解析：系统 DNS。因 FakeIP 未改走公共 DNS。"
        CmsRoute.PublicDns -> "解析：公共 DNS。已尝试公共 DNS 仍失败。"
        CmsRoute.System -> if (publicTried) "解析：系统 DNS。已尝试公共 DNS 仍失败。" else "解析：系统 DNS。"
    }
}

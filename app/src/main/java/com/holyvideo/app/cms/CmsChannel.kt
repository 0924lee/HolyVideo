package com.holyvideo.app.cms

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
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
import java.net.URI
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import javax.net.ssl.SSLPeerUnverifiedException

fun interface HostLookup {
    fun lookup(host: String): List<InetAddress>
}

enum class CmsRoute { System, PublicDns, FakeIp }

/**
 * 订阅通道先用系统 DNS。可恢复的握手或连接失败才用公共 DNS 重试。
 * 请求 URL 始终是原来的主机名，SNI 和证书校验不改成 IP。
 * 系统结果里有 198.18.0.0/15 时不改走公共 DNS。
 * 真正的 TLS 在 rustls 里完成，这里只决定解析路线和系统代理。
 */
class CmsConnector(
    private val system: HostLookup = SystemHostLookup,
    private val publicDns: HostLookup = AliyunDohLookup(),
    private val exchange: CmsExchange = RustlsCmsExchange,
) {
    fun execute(url: String, timeoutMs: Long): CmsHttpResult {
        return IdempotentRetry.get { once(url, timeoutMs) }
    }

    private fun once(url: String, timeoutMs: Long): CmsHttpResult {
        val headers = linkedMapOf(
            "Accept" to "application/json",
            "Accept-Encoding" to "gzip",
            "User-Agent" to CmsHeaderPolicy.USER_AGENT,
        )
        val proxy = runCatching { CmsProxy.choose(URI(url)) }.getOrDefault(CmsProxyChoice("none"))
        return withRoute(url, proxy) { addresses ->
            exchange.exchange(
                CmsCall(
                    url = url,
                    headers = headers,
                    addresses = addresses,
                    connectTimeoutMs = timeoutMs,
                    readTimeoutMs = timeoutMs,
                    proxy = proxy,
                    maxBody = MAX_BODY,
                ),
            )
        }
    }

    fun <T> withRoute(url: String, proxy: CmsProxyChoice, block: (List<InetAddress>?) -> T): T {
        val host = CmsUrls.host(url).ifBlank { "未知站点" }
        return try {
            block(null)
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
                block(resolved)
            } catch (again: Exception) {
                throw explain(again, host, CmsRoute.PublicDns, publicTried = true)
            }
        }
    }

    companion object {
        const val MAX_BODY = 4 * 1024 * 1024

        fun recoverable(error: Throwable): Boolean {
            if (error is CmsError) return false
            val signal = generateSequence(error) { it.cause }.filterIsInstance<CmsTlsSignal>().firstOrNull()
            if (signal != null) {
                return signal.kind != CmsTlsSignal.Kind.Proxy && signal.kind != CmsTlsSignal.Kind.Library
            }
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
            val signal = generateSequence(error) { it.cause }.filterIsInstance<CmsTlsSignal>().firstOrNull()
            if (signal != null) {
                return when (signal.kind) {
                    CmsTlsSignal.Kind.CertExpired,
                    CmsTlsSignal.Kind.CertName,
                    CmsTlsSignal.Kind.CertUntrusted,
                    CmsTlsSignal.Kind.Handshake,
                    -> CmsError.Certificate(text)
                    CmsTlsSignal.Kind.Timeout -> CmsError.Timeout(text)
                    else -> CmsError.Network(text)
                }
            }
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

data class CmsCall(
    val url: String,
    val headers: Map<String, String>,
    val addresses: List<InetAddress>?,
    val connectTimeoutMs: Long,
    val readTimeoutMs: Long,
    val proxy: CmsProxyChoice,
    val maxBody: Int,
)

data class CmsProxyChoice(
    val kind: String,
    val host: String = "",
    val port: Int = 0,
    /** True when this is a plugin-source request that deliberately ignores the system proxy. */
    val pluginDirect: Boolean = false,
) {
    companion object {
        val NONE = CmsProxyChoice("none")

        /**
         * Plugin sources connect directly, like HGhubX on Android: no Wi-Fi/system or
         * JVM proxy; a VPN/TUN app still takes the traffic at the OS level.
         */
        val PLUGIN_DIRECT = CmsProxyChoice("none", pluginDirect = true)
    }
}

class CmsTlsSignal(
    val kind: Kind,
    val stack: String,
    val proxy: String,
    /** ALPN result when the failure happened after TLS: "h2", "http/1.1", or blank. */
    val protocol: String = "",
    /** Who resolved the host for this attempt: "system", "given" (addresses handed in), "proxy". */
    val resolution: String = "",
    val proxyHost: String = "",
    val proxyPort: Int = 0,
    val pluginDirect: Boolean = false,
) : IOException(kind.name) {
    enum class Kind {
        Handshake,
        CertExpired,
        CertName,
        CertUntrusted,
        Timeout,
        Dns,
        Connect,
        Reset,
        Proxy,
        Library,
    }
}

fun interface CmsExchange {
    fun exchange(call: CmsCall): CmsHttpResult
}

data class CmsHttpResult(
    val code: Int,
    val location: String?,
    val contentType: String,
    val body: ByteArray,
)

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
        val signal = generateSequence(error) { it.cause }.filterIsInstance<CmsTlsSignal>().firstOrNull()
        val resolve = if (signal?.resolution == "proxy") proxyResolveLine(publicTried) else routeLine(route, publicTried)
        val base = "${headline(error)}。主机 $safeHost。阶段：${phase(error)}。$resolve"
        if (signal == null) return base
        return "$base 通道：${signal.stack}。代理：${proxyText(signal)}。协议：${protocolText(signal)}。"
    }

    /** CONNECT / SOCKS carried the hostname, so the proxy resolved it, not this phone. */
    fun proxyResolveLine(publicTried: Boolean): String =
        if (publicTried) "解析：交给代理解析主机名。已尝试公共 DNS 仍失败。" else "解析：交给代理解析主机名，本机未解析。"

    fun proxyText(signal: CmsTlsSignal): String {
        val target = if (signal.proxyHost.isNotBlank() && signal.proxyPort > 0) " ${signal.proxyHost}:${signal.proxyPort}" else ""
        return when (signal.proxy) {
            "socks" -> "SOCKS$target"
            "http" -> "HTTP$target"
            else -> if (signal.pluginDirect) "无（插件源直连，不走系统代理）" else "无"
        }
    }

    fun protocolText(signal: CmsTlsSignal): String = when (signal.protocol) {
        "h2" -> "HTTP/2（h2）"
        "http/1.1" -> "HTTP/1.1"
        else -> "未协商（TLS 未完成）"
    }

    fun headline(error: Throwable): String {
        val chain = generateSequence(error) { it.cause }.toList()
        chain.filterIsInstance<CmsTlsSignal>().firstOrNull()?.let { signal ->
            return when (signal.kind) {
                CmsTlsSignal.Kind.Handshake -> "握手被关闭"
                CmsTlsSignal.Kind.CertExpired -> "证书过期"
                CmsTlsSignal.Kind.CertName -> "主机名不匹配"
                CmsTlsSignal.Kind.CertUntrusted -> "证书不被信任"
                CmsTlsSignal.Kind.Timeout -> "连接超时"
                CmsTlsSignal.Kind.Dns -> "DNS 失败"
                CmsTlsSignal.Kind.Reset -> "连接被关闭"
                CmsTlsSignal.Kind.Proxy -> "系统代理连不上"
                CmsTlsSignal.Kind.Library -> "本地通道没有装上"
                CmsTlsSignal.Kind.Connect -> "连接失败"
            }
        }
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
        chain.filterIsInstance<CmsTlsSignal>().firstOrNull()?.let { signal ->
            return when (signal.kind) {
                CmsTlsSignal.Kind.Handshake,
                CmsTlsSignal.Kind.CertExpired,
                CmsTlsSignal.Kind.CertName,
                CmsTlsSignal.Kind.CertUntrusted,
                -> "握手"
                CmsTlsSignal.Kind.Dns -> "解析"
                else -> "连接"
            }
        }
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

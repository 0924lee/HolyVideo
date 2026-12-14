package com.holyvideo.app.plugin

import com.holyvideo.app.cms.AliyunDohLookup
import com.holyvideo.app.cms.CmsCall
import com.holyvideo.app.cms.CmsConnector
import com.holyvideo.app.cms.CmsDns
import com.holyvideo.app.cms.CmsProxy
import com.holyvideo.app.cms.CmsProxyChoice
import com.holyvideo.app.cms.CmsRoute
import com.holyvideo.app.cms.CmsRustls
import com.holyvideo.app.cms.CmsUrls
import com.holyvideo.app.cms.SystemHostLookup
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.URI
import kotlinx.coroutines.CancellationException

/**
 * One HTTPS hop through the existing rustls client and the system proxy.
 * Redirects are decided by the caller so each hop can be checked again.
 *
 * Address selection for plugin fetch is shaped here (IPv6-first, drop FakeIP
 * ULA AAAA, keep 198.18 FakeIP IPv4) so subscription / LeePark / cover paths
 * that use CmsConnector + cms-tls defaults are unchanged.
 */
class RustlsPluginWire(
    private val systemLookup: com.holyvideo.app.cms.HostLookup = SystemHostLookup,
    private val publicLookup: com.holyvideo.app.cms.HostLookup = AliyunDohLookup(),
) : PluginWire {
    override fun exchange(request: PluginHttpRequest): PluginHttpResponse {
        val idempotent = request.method.equals("GET", ignoreCase = true) && request.body.isEmpty()
        return if (idempotent) {
            com.holyvideo.app.cms.IdempotentRetry.get { hop(request) }
        } else {
            hop(request)
        }
    }

    private fun hop(request: PluginHttpRequest): PluginHttpResponse {
        if (!request.url.startsWith("https://")) throw PluginInputException("只接受 HTTPS。")
        if (CmsUrls.blockedHost(CmsUrls.host(request.url))) throw PluginInputException("不能访问内网或本机地址。")
        val host = CmsUrls.host(request.url).ifBlank { "未知站点" }
        val proxy = runCatching { CmsProxy.choose(URI(request.url)) }.getOrDefault(CmsProxyChoice("none"))
        // HTTP proxy: do not pin the system-resolved IP, so CONNECT carries the
        // hostname and the proxy resolves it (same as HGhubX). Direct and SOCKS
        // keep the shaped system addresses.
        val httpProxy = proxy.kind == "http"
        val systemAddresses = if (httpProxy) {
            emptyList()
        } else {
            runCatching { systemLookup.lookup(host) }.getOrDefault(emptyList())
        }
        val shaped = PluginNetAddrs.shape(systemAddresses)
        return try {
            openAndRead(request, if (httpProxy) null else shaped.ifEmpty { null })
        } catch (error: Exception) {
            // Mirror CmsConnector.withRoute DNS fallback, but only when no proxy
            // and the system answer was not FakeIP (same policy as subscriptions).
            if (proxy.kind != "none" || !CmsConnector.recoverable(error)) {
                throw CmsConnector.explain(error, host, CmsRoute.System, publicTried = false)
            }
            if (systemAddresses.any { CmsDns.isFakeIp(it) }) {
                throw CmsConnector.explain(error, host, CmsRoute.FakeIp, publicTried = false)
            }
            val resolved = try {
                publicLookup.lookup(host)
            } catch (_: Exception) {
                throw CmsConnector.explain(error, host, CmsRoute.System, publicTried = true)
            }
            if (resolved.isEmpty()) throw CmsConnector.explain(error, host, CmsRoute.PublicDns, publicTried = true)
            try {
                openAndRead(request, PluginNetAddrs.shape(resolved))
            } catch (again: Exception) {
                throw CmsConnector.explain(again, host, CmsRoute.PublicDns, publicTried = true)
            }
        }
    }

    private fun openAndRead(request: PluginHttpRequest, addresses: List<InetAddress>?): PluginHttpResponse {
        val opened = open(request, addresses)
        try {
            val bytes = CmsRustls.readAll(opened.handle, PluginHost.RESPONSE_LIMIT)
            return response(request, opened, bytes)
        } finally {
            CmsRustls.close(opened.handle)
        }
    }

    override fun exchange(request: PluginHttpRequest, cancelled: () -> Boolean): PluginHttpResponse {
        if (cancelled()) throw CancellationException("封面请求已取消")
        val opened = open(request, null)
        return try {
            if (cancelled()) throw CancellationException("封面请求已取消")
            val out = ByteArrayOutputStream()
            CoverRead.pump(
                cancelled,
                { buffer -> CmsRustls.read(opened.handle, buffer, 0, buffer.size) },
            ) { buffer, size ->
                if (out.size() + size > PluginHost.RESPONSE_LIMIT) throw PluginInputException("响应太大。")
                out.write(buffer, 0, size)
            }
            response(request, opened, out.toByteArray())
        } finally {
            CmsRustls.close(opened.handle)
        }
    }

    private fun open(request: PluginHttpRequest, addresses: List<InetAddress>?): CmsRustls.Opened {
        if (!request.url.startsWith("https://")) throw PluginInputException("只接受 HTTPS。")
        if (CmsUrls.blockedHost(CmsUrls.host(request.url))) throw PluginInputException("不能访问内网或本机地址。")
        val proxy = runCatching { CmsProxy.choose(URI(request.url)) }.getOrDefault(CmsProxyChoice("none"))
        val call = CmsCall(
            url = request.url,
            headers = request.headers,
            addresses = addresses,
            connectTimeoutMs = request.timeoutMs.toLong(),
            readTimeoutMs = request.timeoutMs.toLong(),
            proxy = proxy,
            maxBody = PluginHost.RESPONSE_LIMIT,
        )
        return if (request.body.isEmpty() && request.method.equals("GET", ignoreCase = true)) {
            CmsRustls.open(call)
        } else {
            CmsRustls.openWithBody(call, request.method, request.body)
        }
    }

    private fun response(request: PluginHttpRequest, opened: CmsRustls.Opened, bytes: ByteArray): PluginHttpResponse {
        return PluginHttpResponse(
            ok = opened.code in 200..299,
            status = opened.code,
            url = request.url,
            headers = opened.headers,
            body = bytes,
        )
    }
}

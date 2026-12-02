package com.holyvideo.app.plugin

import com.holyvideo.app.cms.CmsCall
import com.holyvideo.app.cms.CmsProxy
import com.holyvideo.app.cms.CmsProxyChoice
import com.holyvideo.app.cms.CmsRustls
import com.holyvideo.app.cms.CmsUrls
import java.io.ByteArrayOutputStream
import java.net.URI
import kotlinx.coroutines.CancellationException

/**
 * One HTTPS hop through the existing rustls client and the system proxy.
 * Redirects are decided by the caller so each hop can be checked again.
 */
class RustlsPluginWire : PluginWire {
    override fun exchange(request: PluginHttpRequest): PluginHttpResponse {
        val opened = open(request)
        return try {
            val bytes = CmsRustls.readAll(opened.handle, PluginHost.RESPONSE_LIMIT)
            response(request, opened, bytes)
        } finally {
            CmsRustls.close(opened.handle)
        }
    }

    override fun exchange(request: PluginHttpRequest, cancelled: () -> Boolean): PluginHttpResponse {
        if (cancelled()) throw CancellationException("封面请求已取消")
        val opened = open(request)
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

    private fun open(request: PluginHttpRequest): CmsRustls.Opened {
        if (!request.url.startsWith("https://")) throw PluginInputException("只接受 HTTPS。")
        if (CmsUrls.blockedHost(CmsUrls.host(request.url))) throw PluginInputException("不能访问内网或本机地址。")
        val proxy = runCatching { CmsProxy.choose(URI(request.url)) }.getOrDefault(CmsProxyChoice("none"))
        val call = CmsCall(
            url = request.url,
            headers = request.headers,
            addresses = null,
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

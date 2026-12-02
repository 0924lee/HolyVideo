package com.holyvideo.app.plugin

import com.holyvideo.app.cms.CmsCall
import com.holyvideo.app.cms.CmsProxy
import com.holyvideo.app.cms.CmsProxyChoice
import com.holyvideo.app.cms.CmsRustls
import com.holyvideo.app.cms.CmsUrls
import java.net.URI

/**
 * One HTTPS hop through the existing rustls client and the system proxy.
 * Redirects are decided by the caller so each hop can be checked again.
 */
class RustlsPluginWire : PluginWire {
    override fun exchange(request: PluginHttpRequest): PluginHttpResponse {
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
        val opened = if (request.body.isEmpty() && request.method.equals("GET", ignoreCase = true)) {
            CmsRustls.open(call)
        } else {
            CmsRustls.openWithBody(call, request.method, request.body)
        }
        return try {
            val bytes = CmsRustls.readAll(opened.handle, PluginHost.RESPONSE_LIMIT)
            PluginHttpResponse(
                ok = opened.code in 200..299,
                status = opened.code,
                url = request.url,
                headers = opened.headers,
                body = bytes,
            )
        } finally {
            CmsRustls.close(opened.handle)
        }
    }
}

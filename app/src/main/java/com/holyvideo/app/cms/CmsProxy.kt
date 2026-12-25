package com.holyvideo.app.cms

import com.holyvideo.app.business.HostBusinessCaller
import com.holyvideo.app.business.HostBusinessNative
import com.holyvideo.app.business.HostBusinessResult
import com.holyvideo.app.business.expectJsonObject
import com.holyvideo.app.business.invalidShape
import com.holyvideo.app.business.objInt
import com.holyvideo.app.business.objString
import com.holyvideo.app.business.strictMap
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.URI

object CmsProxy {
    /**
     * Proxy for one media request (player, head probe, preheat). Plugin-source media
     * goes direct like the plugin wire; subscription and CMS media keep the system proxy.
     * [startUrl] is the URL the open started from, so redirect hops of a plugin stream
     * stay direct too.
     */
    fun forMedia(url: String, startUrl: String = url): CmsProxyChoice {
        if (com.holyvideo.app.plugin.PluginDirectRoutes.covers(startUrl) ||
            com.holyvideo.app.plugin.PluginDirectRoutes.covers(url)
        ) {
            return CmsProxyChoice.PLUGIN_DIRECT
        }
        return runCatching { choose(URI(url)) }.getOrDefault(CmsProxyChoice.NONE)
    }

    fun choose(uri: URI): CmsProxyChoice {
        val selected = runCatching { ProxySelector.getDefault()?.select(uri).orEmpty() }.getOrDefault(emptyList())
        val https = uri.scheme.equals("https", ignoreCase = true)
        return decide(
            https = https,
            socksHost = System.getProperty("socksProxyHost").orEmpty(),
            socksPort = System.getProperty("socksProxyPort")?.toIntOrNull() ?: 1080,
            httpHost = System.getProperty("http.proxyHost").orEmpty(),
            httpPort = System.getProperty("http.proxyPort")?.toIntOrNull() ?: 80,
            httpsHost = System.getProperty("https.proxyHost").orEmpty(),
            httpsPort = System.getProperty("https.proxyPort")?.toIntOrNull() ?: 443,
            selected = selected,
        )
    }

    internal fun decide(
        https: Boolean,
        socksHost: String,
        socksPort: Int,
        httpHost: String,
        httpPort: Int,
        httpsHost: String,
        httpsPort: Int,
        selected: List<Proxy>,
        caller: HostBusinessCaller = HostBusinessNative,
    ): CmsProxyChoice {
        if (caller === HostBusinessNative) {
            return decideLegacy(https, socksHost, socksPort, httpHost, httpPort, httpsHost, httpsPort, selected)
        }
        when (val result = caller.call("cmsProxy.decide", buildJsonObject {
            put("https", https)
            put("socksHost", socksHost)
            put("socksPort", socksPort)
            put("httpHost", httpHost)
            put("httpPort", httpPort)
            put("httpsHost", httpsHost)
            put("httpsPort", httpsPort)
            put("selected", buildJsonArray {
                selected.forEach { proxy ->
                    val address = proxy.address() as? InetSocketAddress
                    add(buildJsonObject {
                        put("type", proxy.type().name.lowercase())
                        put("hasAddress", address != null)
                        put("host", address?.hostString?.trim().orEmpty())
                        put("port", address?.port ?: 0)
                    })
                }
            })
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("cmsProxy.decide") { data ->
                    val obj = expectJsonObject(data, "cmsProxy.decide")
                    val what = "cmsProxy.decide"
                    val kind = objString(obj, "kind", what)
                    if (kind != "none" && kind != "socks" && kind != "http") invalidShape("$what.kind=$kind")
                    val host = objString(obj, "host", what)
                    val port = objInt(obj, "port", what)
                    if (kind != "none" && (host.isBlank() || port !in 1..65535)) invalidShape("$what 代理地址无效")
                    CmsProxyChoice(kind, host, port)
                }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return decideLegacy(https, socksHost, socksPort, httpHost, httpPort, httpsHost, httpsPort, selected)
    }

    internal fun decideLegacy(
        https: Boolean,
        socksHost: String,
        socksPort: Int,
        httpHost: String,
        httpPort: Int,
        httpsHost: String,
        httpsPort: Int,
        selected: List<Proxy>,
    ): CmsProxyChoice {
        if (socksHost.isNotBlank() && socksPort in 1..65535) {
            return CmsProxyChoice("socks", socksHost.trim(), socksPort)
        }
        selected.firstNotNullOfOrNull { proxy -> socksChoice(proxy) }?.let { return it }
        selected.firstNotNullOfOrNull { proxy -> httpChoice(proxy) }?.let { return it }
        val propertyHost = if (https) httpsHost.ifBlank { httpHost } else httpHost
        val propertyPort = if (https && httpsHost.isNotBlank()) httpsPort else httpPort
        if (propertyHost.isNotBlank() && propertyPort in 1..65535) {
            return CmsProxyChoice("http", propertyHost.trim(), propertyPort)
        }
        return CmsProxyChoice("none")
    }

    private fun socksChoice(proxy: Proxy): CmsProxyChoice? {
        if (proxy.type() != Proxy.Type.SOCKS) return null
        val address = proxy.address() as? InetSocketAddress ?: return null
        val host = address.hostString?.trim().orEmpty()
        if (host.isBlank()) return null
        return CmsProxyChoice("socks", host, address.port.takeIf { it in 1..65535 } ?: 1080)
    }

    private fun httpChoice(proxy: Proxy): CmsProxyChoice? {
        if (proxy.type() != Proxy.Type.HTTP) return null
        val address = proxy.address() as? InetSocketAddress ?: return null
        val host = address.hostString?.trim().orEmpty()
        if (host.isBlank()) return null
        return CmsProxyChoice("http", host, address.port.takeIf { it in 1..65535 } ?: 80)
    }
}

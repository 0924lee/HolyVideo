package com.holyvideo.app.cms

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

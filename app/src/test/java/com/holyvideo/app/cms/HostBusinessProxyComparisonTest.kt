package com.holyvideo.app.cms

import com.holyvideo.app.business.HostBusinessNative
import java.net.InetSocketAddress
import java.net.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HostBusinessProxyComparisonTest {
    @Test
    fun proxyDecisionMatchesLegacy() {
        assertTrue("native unavailable: ${HostBusinessNative.lastError}", HostBusinessNative.isAvailable())
        val selectedCases = listOf(
            emptyList(),
            listOf(Proxy.NO_PROXY),
            listOf(Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", 7890))),
            listOf(Proxy(Proxy.Type.SOCKS, InetSocketAddress.createUnresolved("proxy.local", 0))),
            listOf(
                Proxy(Proxy.Type.HTTP, InetSocketAddress.createUnresolved("http.sel", 8081)),
                Proxy(Proxy.Type.SOCKS, InetSocketAddress.createUnresolved("socks.sel", 1081)),
            ),
            listOf(
                Proxy.NO_PROXY,
                Proxy(Proxy.Type.HTTP, InetSocketAddress.createUnresolved("good.sel", 8080)),
            ),
        )
        val propertyCases = listOf(
            arrayOf("", "1080", "", "80", "", "443"),
            arrayOf("socks.prop", "1080", "", "80", "", "443"),
            arrayOf("socks.prop", "0", "http.prop", "8080", "", "443"),
            arrayOf("", "1080", "http.prop", "8080", "https.prop", "443"),
            arrayOf("", "1080", "http.prop", "8080", "https.prop", "bad"),
            arrayOf("  ", "1080", " http.prop ", "65535", "", "443"),
        )
        listOf(true, false).forEach { https ->
            selectedCases.forEach { selected ->
                propertyCases.forEach { props ->
                    val socksPort = props[1].toIntOrNull() ?: 1080
                    val httpPort = props[3].toIntOrNull() ?: 80
                    val httpsPort = props[5].toIntOrNull() ?: 443
                    assertEquals(
                        CmsProxy.decideLegacy(https, props[0], socksPort, props[2], httpPort, props[4], httpsPort, selected),
                        CmsProxy.decide(https, props[0], socksPort, props[2], httpPort, props[4], httpsPort, selected),
                    )
                }
            }
        }
    }
}

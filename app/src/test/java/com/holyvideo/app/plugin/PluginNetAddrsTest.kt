package com.holyvideo.app.plugin

import com.holyvideo.app.cms.CmsError
import com.holyvideo.app.cms.CmsTlsSignal
import java.net.InetAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginNetAddrsTest {
    @Test
    fun dropsFakeUlaIpv6AndKeepsFakeIpv4() {
        val fakeV4 = InetAddress.getByName("198.18.0.7")
        val clashUla = InetAddress.getByName("fdfe:dcba:9876::7")
        val publicV4 = InetAddress.getByName("1.1.1.1")
        val shaped = PluginNetAddrs.shape(listOf(fakeV4, clashUla, publicV4))
        assertEquals(listOf(fakeV4), shaped)
    }

    @Test
    fun prefersIpv6WhenNoFakeIp() {
        val v4a = InetAddress.getByName("18.65.214.45")
        val v6a = InetAddress.getByName("2600:9000:221c:5000:3:fdd6:fcc0:93a1")
        val v4b = InetAddress.getByName("18.65.214.3")
        val v6b = InetAddress.getByName("2600:9000:221c:4000:3:fdd6:fcc0:93a1")
        val shaped = PluginNetAddrs.shape(listOf(v4a, v6a, v4b, v6b))
        assertEquals(listOf(v6a, v6b, v4a, v4b), shaped)
    }

    @Test
    fun recognizesSingBoxAndSurgeFakeUla() {
        assertTrue(PluginNetAddrs.isFakeUlaIpv6(InetAddress.getByName("fc00::7")))
        assertTrue(PluginNetAddrs.isFakeUlaIpv6(InetAddress.getByName("fc3f::1")))
        assertFalse(PluginNetAddrs.isFakeUlaIpv6(InetAddress.getByName("fc40::1")))
        assertTrue(PluginNetAddrs.isFakeUlaIpv6(InetAddress.getByName("fd00:6152::1")))
        assertFalse(PluginNetAddrs.isFakeUlaIpv6(InetAddress.getByName("2001:db8::1")))
        assertFalse(PluginNetAddrs.isFakeUlaIpv6(InetAddress.getByName("198.18.0.1")))
    }

    @Test
    fun onlyFakeUlaLeftFallsBackToOriginalPoolOrderPreferringIpv6() {
        val ula = InetAddress.getByName("fdfe:dcba:9876::7")
        val shaped = PluginNetAddrs.shape(listOf(ula))
        assertEquals(listOf(ula), shaped)
    }
}

class PluginHostCallMessageTest {
    @Test
    fun dispatchSurfacesCmsNetworkMessageInsteadOfGenericHostFailure() {
        val host = PluginHost(
            PluginFacts("com.example.source", "1.0.0", listOf("https://example.com"), emptyList(), emptyList()),
            MemoryPluginStorage(),
            PluginWire {
                throw CmsError.Network("DNS 失败。主机 example.com。阶段：解析。解析：系统 DNS。")
            },
        )
        val body = host.dispatch("fetch", """{"url":"https://example.com/a"}""")
        assertTrue(body, body.contains("DNS 失败"))
        assertFalse(body, body.contains(""""message":"宿主调用失败。""""))
    }

    @Test
    fun dispatchSurfacesTlsSignalHeadline() {
        val host = PluginHost(
            PluginFacts("com.example.source", "1.0.0", listOf("https://example.com"), emptyList(), emptyList()),
            MemoryPluginStorage(),
            PluginWire {
                throw CmsTlsSignal(CmsTlsSignal.Kind.Timeout, "rustls", "none")
            },
        )
        val body = host.dispatch("fetch", """{"url":"https://example.com/a"}""")
        assertTrue(body, body.contains("连接超时"))
        assertFalse(body, body.contains(""""message":"宿主调用失败。""""))
    }
}

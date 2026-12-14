package com.holyvideo.app.cms

import java.net.InetAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** 1.7.234: native results carry the negotiated protocol; the failure text reports what was really used. */
class CmsRustlsProtocolTest {
    private fun call(proxy: CmsProxyChoice, addresses: List<InetAddress>? = null) = CmsCall(
        url = "https://www.youtube.com/youtubei/v1/browse",
        headers = emptyMap(),
        addresses = addresses,
        connectTimeoutMs = 1000,
        readTimeoutMs = 1000,
        proxy = proxy,
        maxBody = 1024,
    )

    private fun failure(raw: String, call: CmsCall): CmsTlsSignal {
        try {
            CmsRustls.parseOpened(raw, call)
        } catch (signal: CmsTlsSignal) {
            return signal
        }
        fail("expected a signal")
        error("unreachable")
    }

    @Test
    fun okLineCarriesProtocolAndHeaders() {
        val opened = CmsRustls.parseOpened(
            "OK\t7\t200\th2\tcontent-type\u0001application/json\u0002content-encoding\u0001gzip\u0002",
            call(CmsProxyChoice.PLUGIN_DIRECT),
        )
        assertEquals(7L, opened.handle)
        assertEquals(200, opened.code)
        assertEquals("h2", opened.protocol)
        assertEquals("application/json", opened.header("content-type"))
        val h1 = CmsRustls.parseOpened("OK\t8\t206\thttp/1.1\t", call(CmsProxyChoice.NONE))
        assertEquals("http/1.1", h1.protocol)
        assertEquals(206, h1.code)
    }

    @Test
    fun pluginDirectFailureSaysDirectSystemDnsAndH2() {
        val addresses = listOf(InetAddress.getByName("142.250.0.1"))
        val signal = failure("ERR\treset\th2", call(CmsProxyChoice.PLUGIN_DIRECT, addresses))
        assertEquals("h2", signal.protocol)
        val text = CmsMessages.describe("www.youtube.com", CmsRoute.System, signal, publicTried = false)
        assertTrue(text, text.contains("解析：系统 DNS。"))
        assertTrue(text, text.contains("代理：无（插件源直连，不走系统代理）"))
        assertTrue(text, text.contains("协议：HTTP/2（h2）"))
    }

    @Test
    fun httpProxyWithoutAddressesSaysTheProxyResolvedTheHost() {
        val signal = failure("ERR\thandshake\t", call(CmsProxyChoice("http", "127.0.0.1", 7890)))
        val text = CmsMessages.describe("cms.example", CmsRoute.System, signal, publicTried = false)
        assertTrue(text, text.contains("握手被关闭"))
        assertTrue(text, text.contains("解析：交给代理解析主机名"))
        assertFalse(text, text.contains("解析：系统 DNS"))
        assertTrue(text, text.contains("代理：HTTP 127.0.0.1:7890"))
        assertTrue(text, text.contains("协议：未协商"))
    }

    @Test
    fun oldNativeErrLineWithoutProtocolStillParses() {
        val signal = failure("ERR\ttimeout\t", call(CmsProxyChoice.NONE))
        assertEquals(CmsTlsSignal.Kind.Timeout, signal.kind)
        assertEquals("", signal.protocol)
        assertEquals("system", signal.resolution)
    }
}

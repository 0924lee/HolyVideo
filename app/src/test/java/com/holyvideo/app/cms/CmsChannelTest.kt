package com.holyvideo.app.cms

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URI
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.cert.CertificateException
import java.security.cert.CertificateExpiredException
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException

class CmsChannelTest {
    @Test
    fun fakeIpSkipsPublicDns() {
        assertTrue(CmsDns.isFakeIp(InetAddress.getByName("198.18.0.8")))
        assertTrue(CmsDns.isFakeIp(InetAddress.getByName("198.19.4.4")))
        assertFalse(CmsDns.isFakeIp(InetAddress.getByName("198.17.0.1")))
        var publicCalls = 0
        var exchanges = 0
        val connector = connector(
            system = { listOf(InetAddress.getByName("198.18.1.9")) },
            publicDns = {
                publicCalls += 1
                emptyList()
            },
        ) { _ ->
            exchanges += 1
            throw SSLHandshakeException("connection closed")
        }
        val error = runCatching { connector.execute("https://cdn.example/api.php?ac=list", 1_000) }.exceptionOrNull()
        assertTrue(error is CmsError.Certificate)
        assertTrue(error!!.message!!.contains("因 FakeIP 未改走公共 DNS"))
        assertTrue(error.message!!.contains("cdn.example"))
        assertFalse(error.message!!.contains("api.php"))
        assertFalse(error.message!!.contains("ac="))
        assertEquals(0, publicCalls)
        assertEquals(1, exchanges)
    }

    @Test
    fun publicDnsRetryKeepsTheOriginalHost() {
        val public = InetAddress.getByName("203.0.113.9")
        var exchanges = 0
        var seenHost = ""
        var seenAgent = ""
        var seenAddress = ""
        var seenUrl = ""
        val connector = connector(
            system = { listOf(InetAddress.getByName("203.0.113.5")) },
            publicDns = { listOf(public) },
        ) { call ->
            exchanges += 1
            seenUrl = call.url
            seenHost = URI(call.url).host.orEmpty()
            seenAgent = call.headers["User-Agent"].orEmpty()
            if (exchanges == 1) {
                assertEquals(null, call.addresses)
                throw IOException("connection closed while reading https://cdn.example/api.php?ac=detail")
            }
            seenAddress = call.addresses.orEmpty().single().hostAddress.orEmpty()
            CmsHttpResult(200, null, "application/json", "{}".toByteArray())
        }
        val result = connector.execute("https://cdn.example/api.php?ac=detail&pg=1", 1_000)
        assertEquals(200, result.code)
        assertEquals(2, exchanges)
        assertEquals("cdn.example", seenHost)
        assertEquals(CmsHeaderPolicy.USER_AGENT, seenAgent)
        assertEquals("203.0.113.9", seenAddress)
        assertFalse(seenUrl.contains("203.0.113.9"))
    }

    @Test
    fun publicDnsFailureStaysInChinese() {
        val connector = connector(
            system = { listOf(InetAddress.getByName("203.0.113.5")) },
            publicDns = { listOf(InetAddress.getByName("203.0.113.9")) },
        ) { _ ->
            throw IOException("connection closed")
        }
        val error = runCatching { connector.execute("https://cdn.example/source.json", 1_000) }.exceptionOrNull()
        val message = error!!.message.orEmpty()
        assertTrue(message.contains("连接被关闭"))
        assertTrue(message.contains("已尝试公共 DNS 仍失败"))
        assertTrue(message.contains("阶段：连接"))
        assertFalse(message.contains("connection closed"))
        assertFalse(message.contains("source.json"))
    }

    @Test
    fun httpStatusDoesNotChangeResolver() {
        var publicCalls = 0
        val connector = connector(
            system = { listOf(InetAddress.getByName("203.0.113.5")) },
            publicDns = {
                publicCalls += 1
                emptyList()
            },
        ) { _ ->
            throw CmsError.Http(403)
        }
        val error = runCatching { connector.execute("https://cdn.example/api.php", 1_000) }.exceptionOrNull()
        assertTrue(error is CmsError.Http)
        assertEquals(403, (error as CmsError.Http).code)
        assertEquals(0, publicCalls)
    }

    @Test
    fun messagesNameTheFailureWithoutTheRequestPath() {
        val expired = SSLHandshakeException("handshake").apply { initCause(CertificateExpiredException()) }
        assertTrue(CmsMessages.headline(expired).contains("证书过期"))
        assertEquals("主机名不匹配", CmsMessages.headline(SSLPeerUnverifiedException("Hostname mismatch")))
        assertEquals("证书不被信任", CmsMessages.headline(SSLHandshakeException("bad").apply { initCause(CertificateException("anchor")) }))
        assertEquals("握手被关闭", CmsMessages.headline(SSLHandshakeException("handshake_failure")))
        assertEquals("连接超时", CmsMessages.headline(SocketTimeoutException("timeout")))
        assertEquals("DNS 失败", CmsMessages.headline(UnknownHostException("cdn.example")))
        val closed = CmsMessages.describe(
            "cdn.example",
            CmsRoute.System,
            IOException("connection closed while reading https://cdn.example/api.php?ac=detail&ids=9"),
            publicTried = false,
        )
        assertTrue(closed.contains("连接被关闭"))
        assertTrue(closed.contains("解析：系统 DNS"))
        assertFalse(closed.contains("api.php"))
        assertFalse(closed.contains("ids="))
        assertFalse(closed.contains("connection closed"))
        val answers = CmsDns.dohAnswers(
            """{"Status":0,"Answer":[{"type":5,"data":"alias.example"},{"type":1,"data":"203.0.113.10"},{"type":28,"data":"2001:db8::8"}]}""",
        )
        assertEquals(listOf("203.0.113.10", "2001:db8::8"), answers)
    }

    @Test
    fun probeStaysWithinSixCallsAndUsesTheShortTimeout() = runBlocking {
        val inFlight = AtomicInteger()
        val max = AtomicInteger()
        val timeouts = mutableListOf<Long>()
        val transport = CmsTransport { url, timeout ->
            synchronized(timeouts) { timeouts += timeout }
            assertTrue(url.startsWith("https://"))
            assertTrue(url.contains("ac=detail"))
            assertTrue(url.contains("pg=1"))
            val now = inFlight.incrementAndGet()
            max.updateAndGet { current -> maxOf(current, now) }
            Thread.sleep(60)
            inFlight.decrementAndGet()
            """{"page":1,"pagecount":1,"total":0,"list":[]}"""
        }
        val seen = mutableListOf<String>()
        val results = CmsProbe.run((1..7).map { "https://s$it.example/api.php" }, transport) { seen += it.api }
        assertEquals(0, results.count { it.ok })
        assertEquals(7, results.count { !it.ok })
        assertEquals(7, seen.size)
        assertTrue(results.all { it.detail.contains("空列表") })
        assertEquals("已检测 2/4 · 通过 1 · 未通过 1", CmsProbe.progress(2, 4, 1, 1))
        assertTrue(max.get() in 2..6)
        assertTrue(timeouts.all { it == CmsProbe.TIMEOUT_MS })
    }

    @Test
    fun httpSwitchAndMissingCardsStayExplicit() {
        val text = """{"api_site":{"plain":"http://cdn.example/api.php","safe":"https://cdn.example/v.php"}}"""
        val closed = SubscriptionParser.parse(text, allowHttp = false)
        assertEquals(1, closed.httpSkipped)
        assertEquals(listOf("safe"), closed.items.map { it.name })
        assertTrue("http://cdn.example/api.php" in closed.listedApis)
        val opened = SubscriptionParser.parse(text, allowHttp = true)
        assertEquals(0, opened.httpSkipped)
        assertTrue(opened.items.single { it.name == "plain" }.cleartext)
        assertFalse(opened.items.single { it.name == "safe" }.cleartext)
        val existing = listOf(
            CmsCardSeed("maccms.cdn.example", "https://cdn.example/v.php", "还在", ""),
            CmsCardSeed("maccms.gone.example", "https://gone.example/api.php", "旧站", "我的名字"),
        )
        val missing = CmsImportPlan.missing(existing, closed.listedApis)
        assertEquals(listOf("maccms.gone.example"), missing.map { it.id })
        assertTrue(CmsCardCopy.needsCover("", true))
        assertFalse(CmsCardCopy.needsCover("https://cdn.example/a.jpg", true))
        assertFalse(CmsCardCopy.needsCover("", false))
    }

    @Test
    fun explicitProxyPrefersSocksAndRustlsNamesTheRoute() {
        val socksProperty = CmsProxy.decide(
            https = true,
            socksHost = "127.0.0.1",
            socksPort = 1080,
            httpHost = "",
            httpPort = 80,
            httpsHost = "127.0.0.1",
            httpsPort = 8080,
            selected = listOf(Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", 8080))),
        )
        assertEquals("socks", socksProperty.kind)
        val selectorSocks = CmsProxy.decide(
            https = true,
            socksHost = "",
            socksPort = 1080,
            httpHost = "",
            httpPort = 80,
            httpsHost = "",
            httpsPort = 443,
            selected = listOf(Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", 1080))),
        )
        assertEquals("socks", selectorSocks.kind)
        assertEquals(1080, selectorSocks.port)
        val propertyHttp = CmsProxy.decide(
            https = true,
            socksHost = "",
            socksPort = 1080,
            httpHost = "",
            httpPort = 80,
            httpsHost = "127.0.0.1",
            httpsPort = 8443,
            selected = listOf(Proxy.NO_PROXY),
        )
        assertEquals("http", propertyHttp.kind)
        assertEquals(8443, propertyHttp.port)
        val direct = CmsProxy.decide(true, "", 1080, "", 80, "", 443, listOf(Proxy.NO_PROXY))
        assertEquals("none", direct.kind)
        val text = CmsMessages.describe(
            "cdn.example",
            CmsRoute.FakeIp,
            CmsTlsSignal(CmsTlsSignal.Kind.Handshake, "rustls", "none"),
            publicTried = false,
        )
        assertTrue(text.contains("握手被关闭"))
        assertTrue(text.contains("阶段：握手"))
        assertTrue(text.contains("因 FakeIP 未改走公共 DNS"))
        assertTrue(text.contains("通道：rustls"))
        assertTrue(text.contains("代理：无"))
        assertFalse(text.contains("api.php"))
        val media = sourceFile("app/src/main/java/com/holyvideo/app/cms/CmsHttpDataSourceFactory.kt")
        assertFalse(media.contains("DefaultHttpDataSource"))
        assertTrue(media.contains("CmsRustlsDataSource"))
        assertTrue(media.contains("CONNECT_TIMEOUT_MS = 10_000"))
        val rust = File(repoRoot(), "rust/cms-tls/src").walkTopDown().filter { it.extension == "rs" }.joinToString("\n") { it.readText() }
        assertFalse(rust.contains("dangerous()"))
        assertTrue(rust.contains("with_root_certificates"))
        assertTrue(rust.contains("webpki_roots"))
    }

    private fun connector(
        system: HostLookup,
        publicDns: HostLookup,
        exchange: CmsExchange,
    ): CmsConnector {
        return CmsConnector(
            system = system,
            publicDns = publicDns,
            exchange = exchange,
        )
    }

    private fun sourceFile(relative: String): String = File(repoRoot(), relative).readText()

    private fun repoRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(6) {
            val current = dir ?: return@repeat
            if (File(current, "settings.gradle.kts").isFile) return current
            dir = current.parentFile
        }
        error("repo root not found")
    }
}

package com.holyvideo.app.plugin

import com.holyvideo.app.cms.CmsProxy
import com.holyvideo.app.cms.CmsProxyChoice
import java.io.File
import java.net.InetAddress
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.7.234: plugin traffic connects directly like HGhubX on Android. The system /
 * JVM proxy is not read for plugin requests, package downloads, covers, or
 * plugin media; subscription and CMS media still use CmsProxy.choose.
 */
class RustlsPluginWireProxyTest {
    @After
    fun reset() {
        System.clearProperty("https.proxyHost")
        System.clearProperty("https.proxyPort")
        System.clearProperty("http.proxyHost")
        System.clearProperty("http.proxyPort")
        PluginDirectRoutes.clear()
    }

    private fun wire(): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(5) {
            val current = dir ?: error("RustlsPluginWire.kt not found")
            val candidate = File(current, "app/src/main/java/com/holyvideo/app/plugin/RustlsPluginWire.kt")
            if (candidate.isFile) return candidate.readText()
            dir = current.parentFile
        }
        error("RustlsPluginWire.kt not found")
    }

    @Test
    fun pluginCallIgnoresTheSystemHttpProxy() {
        System.setProperty("https.proxyHost", "127.0.0.1")
        System.setProperty("https.proxyPort", "7890")
        val request = PluginHttpRequest(
            url = "https://www.youtube.com/youtubei/v1/browse",
            method = "POST",
            headers = emptyMap(),
            body = ByteArray(0),
            timeoutMs = 15_000,
        )
        val addresses = listOf(InetAddress.getByName("142.250.0.1"))
        val call = RustlsPluginWire().callFor(request, addresses)
        assertEquals("none", call.proxy.kind)
        assertTrue(call.proxy.pluginDirect)
        assertEquals(addresses, call.addresses)
        // Subscriptions / CMS still see the same system proxy.
        assertEquals("http", CmsProxy.choose(java.net.URI("https://cms.example/api.php")).kind)
    }

    @Test
    fun wireNoLongerReadsCmsProxyAndKeepsShapedAddressesWithPublicDnsFallback() {
        val text = wire()
        assertFalse(text.contains("CmsProxy.choose"))
        assertFalse(text.contains("httpProxy"))
        assertTrue(text.contains("val shaped = PluginNetAddrs.shape(systemAddresses)"))
        assertTrue(text.contains("openAndRead(request, shaped.ifEmpty { null })"))
        assertTrue(text.contains("openAndRead(request, PluginNetAddrs.shape(resolved))"))
        assertTrue(text.contains("systemAddresses.any { CmsDns.isFakeIp(it) }"))
    }

    @Test
    fun coverDownloadStillOpensWithoutAddress() {
        assertTrue(wire().contains("val opened = open(request, null)"))
    }

    @Test
    fun pluginMediaHostsGoDirectWhileOtherMediaKeepsTheProxy() {
        System.setProperty("https.proxyHost", "127.0.0.1")
        System.setProperty("https.proxyPort", "7890")
        PluginDirectRoutes.remember(listOf("https://www.youtube.com", "https://*.googlevideo.com"))
        val segment = "https://rr5---sn-4g5e6nzl.googlevideo.com/videoplayback?itag=137"
        assertEquals(CmsProxyChoice.PLUGIN_DIRECT, CmsProxy.forMedia(segment))
        assertEquals(CmsProxyChoice.PLUGIN_DIRECT, CmsProxy.forMedia("https://manifest.googlevideo.com/api/manifest/hls_variant/x"))
        // A redirect hop of a plugin stream stays direct.
        assertEquals(CmsProxyChoice.PLUGIN_DIRECT, CmsProxy.forMedia("https://cdn.other.example/a.ts", startUrl = segment))
        val cms = CmsProxy.forMedia("https://vod.cms.example/index.m3u8")
        assertEquals("http", cms.kind)
        assertEquals("127.0.0.1", cms.host)
        assertEquals(7890, cms.port)
        assertFalse(cms.pluginDirect)
    }

    @Test
    fun routePatternsAreStrict() {
        assertEquals("*.googlevideo.com", PluginDirectRoutes.patternOf("https://*.googlevideo.com"))
        assertEquals("www.youtube.com", PluginDirectRoutes.patternOf("https://www.youtube.com/watch?v=1"))
        assertEquals("i.ytimg.com", PluginDirectRoutes.patternOf("i.ytimg.com"))
        assertEquals(null, PluginDirectRoutes.patternOf("https://*.com"))
        assertEquals(null, PluginDirectRoutes.patternOf(""))
        PluginDirectRoutes.remember(listOf("https://*.googlevideo.com"))
        assertTrue(PluginDirectRoutes.covers("https://googlevideo.com/x"))
        assertFalse(PluginDirectRoutes.covers("https://evilgooglevideo.com/x"))
        assertFalse(PluginDirectRoutes.covers("https://www.youtube.com/"))
    }
}

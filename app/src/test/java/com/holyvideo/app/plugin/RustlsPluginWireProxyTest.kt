package com.holyvideo.app.plugin

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.7.233: HTTP proxy plugin hops hand no address to rustls, so CONNECT uses the
 * hostname. Direct and SOCKS hops keep the shaped system addresses.
 *
 * RustlsPluginWire.hop calls the native CmsRustls directly, so the address it
 * passes cannot be observed from a JVM unit test without restructuring. This
 * test pins the source contract instead.
 */
class RustlsPluginWireProxyTest {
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
    fun httpProxyHopPassesNoAddressAndSkipsSystemLookup() {
        val text = wire()
        assertTrue(text.contains("val httpProxy = proxy.kind == \"http\""))
        assertTrue(text.contains("openAndRead(request, if (httpProxy) null else shaped.ifEmpty { null })"))
        assertTrue(text.contains("val systemAddresses = if (httpProxy) {"))
    }

    @Test
    fun directAndSocksKeepShapedAddressesAndFallbackUnchanged() {
        val text = wire()
        assertFalse(text.contains("proxy.kind == \"socks\""))
        assertTrue(text.contains("val shaped = PluginNetAddrs.shape(systemAddresses)"))
        assertTrue(text.contains("if (proxy.kind != \"none\" || !CmsConnector.recoverable(error))"))
        assertTrue(text.contains("openAndRead(request, PluginNetAddrs.shape(resolved))"))
    }

    @Test
    fun coverDownloadStillOpensWithoutAddress() {
        assertTrue(wire().contains("val opened = open(request, null)"))
    }
}

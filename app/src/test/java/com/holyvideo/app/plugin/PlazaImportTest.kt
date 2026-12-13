package com.holyvideo.app.plugin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PlazaImportTest {
    @Test
    fun deeplinkRoutesToFetch() {
        val routed = ImportFormatRouter.route(
            "hghubx://import?url=https%3A%2F%2Fhghubx-plaza.vercel.app%2Fs%2Fcom.hghubx.zip0.json",
        )
        assertTrue(routed is ImportDecision.Fetch)
        assertEquals(
            "https://hghubx-plaza.vercel.app/s/com.hghubx.zip0.json",
            (routed as ImportDecision.Fetch).url,
        )
    }

    @Test
    fun bareHttpsRoutesToFetch() {
        val routed = ImportFormatRouter.route("https://hghubx-plaza.vercel.app/s/com.hghubx.zip0.json")
        assertTrue(routed is ImportDecision.Fetch)
        assertEquals(
            "https://hghubx-plaza.vercel.app/s/com.hghubx.zip0.json",
            (routed as ImportDecision.Fetch).url,
        )
        assertTrue(ImportFormatRouter.route("http://example.com/pack.json") is ImportDecision.Plain)
    }

    @Test
    fun wildcardOriginsNormalizeToBareHost() {
        val pack = """
            {
              "schemaVersion": 1,
              "manifest": {
                "id": "com.example.wild",
                "name": "通配源",
                "version": "1.0.0",
                "apiVersion": "1",
                "runtime": {"kind": "quickjs", "entry": "inline"},
                "network": {
                  "origins": ["https://*.example.com"],
                  "mediaOrigins": ["https://*.cdn.example.com"]
                },
                "capabilities": {"home": true}
              },
              "code": "module.exports = {}"
            }
        """.trimIndent()
        val document = PluginPackageParser.parse(pack)
        assertEquals(listOf("https://example.com"), document.origins)
        assertEquals(listOf("https://cdn.example.com"), document.mediaOrigins)
        assertTrue(hostMatches("https://a.example.com/x", document.origins))
        assertTrue(hostMatches("https://example.com/x", document.origins))
        assertFalse(hostMatches("https://evil.com/x", document.origins))
        val mid = runCatching {
            PluginPackageParser.parse(
                pack.replace("https://*.example.com", "https://foo.*.example.com"),
            )
        }.exceptionOrNull()
        assertTrue(mid is PluginInputException)
        assertTrue(mid!!.message!!.contains("*.") || mid.message!!.contains("通配"))
    }

    @Test
    fun missingUpdateUrlsStillCountsAsPackage() {
        val pack = """
            {
              "schemaVersion": 1,
              "manifest": {
                "id": "com.example.noupdate",
                "name": "无更新",
                "version": "1.0.0",
                "apiVersion": "1",
                "runtime": {"kind": "quickjs", "entry": "inline"},
                "network": {"origins": ["https://example.com"]},
                "capabilities": {"home": true}
              },
              "code": "module.exports = {}"
            }
        """.trimIndent()
        assertTrue(PluginPackageParser.looksLikePackage(pack))
        val document = PluginPackageParser.parse(pack)
        assertTrue(document.updateUrls.isEmpty())
        assertTrue(ImportFormatRouter.route(pack) is ImportDecision.Plugin)
    }

    @Test
    fun bundleExpandsAndSkipsBrokenSources() {
        val good = """
            {
              "schemaVersion": 1,
              "manifest": {
                "id": "com.example.good",
                "name": "好源",
                "version": "1.0.0",
                "apiVersion": "1",
                "runtime": {"kind": "quickjs", "entry": "inline"},
                "network": {"origins": ["https://example.com"]},
                "capabilities": {"home": true}
              },
              "code": "module.exports = {}",
              "updateUrls": []
            }
        """.trimIndent()
        val bad = """
            {
              "schemaVersion": 1,
              "manifest": {
                "id": "com.example.bad",
                "name": "坏源",
                "version": "1.0.0",
                "apiVersion": "9",
                "runtime": {"kind": "quickjs", "entry": "inline"},
                "network": {"origins": ["https://example.com"]},
                "capabilities": {"home": true}
              },
              "code": "module.exports = {}"
            }
        """.trimIndent()
        val bundle = """{"bundleVersion":1,"sources":[$good,$bad]}"""
        val routed = ImportFormatRouter.route(bundle)
        assertTrue(routed is ImportDecision.Plugins)
        val plugins = routed as ImportDecision.Plugins
        assertEquals(listOf("com.example.good"), plugins.documents.map { it.id })
        assertEquals(1, plugins.skipped.size)
        assertTrue(plugins.skipped.single().contains("坏源"))
    }

    @Test
    fun plazaSamplePackagesAllParse() {
        val dir = find("plaza-samples")
        val files = dir.listFiles()?.filter { it.extension == "json" }?.sortedBy { it.name }.orEmpty()
        assertTrue("expected plaza samples", files.isNotEmpty())
        val failed = mutableListOf<String>()
        files.forEach { file ->
            val decision = ImportFormatRouter.route(file.readText())
            if (decision !is ImportDecision.Plugin) {
                failed += "${file.name}: $decision"
            }
        }
        assertTrue("plaza samples failed: $failed", failed.isEmpty())
        assertEquals(25, files.size)
    }

    @Test
    fun plazaBundleSampleExpands() {
        val bundle = find("plaza-bundle2.json")
        val routed = ImportFormatRouter.route(bundle.readText())
        assertTrue(routed is ImportDecision.Plugins || routed is ImportDecision.Plugin)
        when (routed) {
            is ImportDecision.Plugins -> assertTrue(routed.documents.size >= 2)
            is ImportDecision.Plugin -> Unit
            else -> error("unexpected $routed")
        }
    }

    private fun hostMatches(url: String, origins: List<String>): Boolean {
        val host = com.holyvideo.app.cms.CmsUrls.host(url)
        if (host.isBlank()) return false
        return origins.any { origin ->
            val allowed = com.holyvideo.app.cms.CmsUrls.host(origin)
            host == allowed || host.endsWith(".$allowed")
        }
    }

    private fun find(relative: String): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(8) {
            val current = dir ?: return@repeat
            val found = File(current, relative)
            if (found.exists()) return found
            val underTest = File(current, "app/src/test/resources/$relative")
            if (underTest.exists()) return underTest
            dir = current.parentFile
        }
        error("$relative not found")
    }

    @Test
    fun bareHostPathRoutesToFetch() {
        val routed = ImportFormatRouter.route("cdn.example/list.json")
        assertTrue(routed is ImportDecision.Fetch)
        assertEquals("https://cdn.example/list.json", (routed as ImportDecision.Fetch).url)
    }

    @Test
    fun subscriptionJsonStillRoutesToMacCms() {
        val json = """{"api_site":{"one":{"name":"甲","api":"https://cdn.example/api.php"}}}"""
        val routed = ImportFormatRouter.route(json)
        assertTrue(routed is ImportDecision.MacCms)
    }

}

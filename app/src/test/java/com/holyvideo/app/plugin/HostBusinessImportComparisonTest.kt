package com.holyvideo.app.plugin

import com.holyvideo.app.business.HostBusinessNative
import com.holyvideo.app.business.HostBusinessResult
import com.holyvideo.app.cms.CmsPayload
import com.holyvideo.app.cms.SubscriptionDraft
import com.holyvideo.app.cms.SubscriptionParser
import java.io.File
import java.util.Base64
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HostBusinessImportComparisonTest {
    @Test
    fun pluginPackageParsingAndErrorsMatchLegacy() {
        assertTrue("native unavailable: ${HostBusinessNative.lastError}", HostBusinessNative.isAvailable())
        val texts = mutableListOf<String>()
        val sampleDir = find("plaza-samples")
        sampleDir.listFiles()?.filter { it.extension == "json" }?.sortedBy { it.name }?.forEach { texts += it.readText() }
        texts += listOf(
            samplePackage(),
            samplePackage(entry = "index.js"),
            samplePackage(entry = "../x.js"),
            samplePackage(entry = "https://cdn.example/a.js"),
            samplePackage(entry = "C:/a.js"),
            samplePackage(code = "   "),
            samplePackage(apiVersion = "9"),
            samplePackage(runtime = "other"),
            samplePackage(id = ""),
            samplePackage(id = "a".repeat(121)),
            samplePackage(id = "bad\u0001id"),
            samplePackage(updateUrls = listOf("http://cdn.example/a.json")),
            samplePackage(updateUrls = listOf("https://127.0.0.1/a.json")),
            samplePackage(origins = listOf("https://*.example.com")),
            samplePackage(origins = listOf("https://foo.*.example.com")),
            samplePackage(origins = listOf("https://*.bad*.example.com")),
            samplePackage(origins = listOf("")),
            samplePackage(origins = listOf("http://example.com")),
            samplePackage(coverExtra = ""","cover":{"algorithm":"rot13","key":"a","iv":"b"}"""),
            samplePackage(coverExtra = ""","cover":{"algorithm":"aes-128-cbc","key":"a"}"""),
            samplePackage(coverExtra = ""","images":{"url":"https://cdn.example/poster.jpg"}"""),
            samplePackage(coverExtra = ""","cover":{"algorithm":"aes-128-cbc","key":"k","iv":"i","url":"https://127.0.0.1/x.jpg"}"""),
            fullPackage(),
            """{"schemaVersion":1}""",
            """{"schemaVersion":1,"manifest":{},"code":"x"}""",
            """{"schemaVersion":1,"manifest":{"schemaVersion":2},"code":"x"}""",
            """{"schemaVersion":"1","manifest":{"id":"x","runtime":{"kind":"quickjs","entry":"inline"}},"code":"c"}""",
            """{"schemaVersion":1,"manifest":{"id":"x","apiVersion":"1","runtime":{"kind":"quickjs","entry":"inline"}},"code":"c","signature":null}""",
            """{"schemaVersion":1,"manifest":{"id":"x","apiVersion":"1","runtime":{"kind":"quickjs","entry":"inline"},"capabilities":{"account":true}},"code":"c"}""",
            """{"schemaVersion":1,"manifest":{"id":"x","apiVersion":"1","runtime":{"kind":"quickjs","entry":"inline"},"capabilities":{"account":true},"account":{"login":{"enabled":false}}},"code":"c"}""",
            """{"schemaVersion":1,"manifest":{"id":"x","apiVersion":"1","runtime":{"kind":"quickjs","entry":"inline"},"capabilities":{"account":true},"account":{"login":{"fields":[{"name":"a","type":"text"},{"name":"b","type":"email","required":false,"minLength":2,"maxLength":9},{"name":"c","type":"bad"},{"name":""}]}}},"code":"c"}""",
            """{"schemaVersion":1,"manifest":{"id":"x","apiVersion":"1","runtime":{"kind":"quickjs","entry":"inline"},"catalog":{"shortcuts":[{"id":"a","label":"A","sorts":["hot",{"key":"new","name":"New","default":true}]},{"key":"b","sort":["x"]}],"channels":[{"id":"c","preview":{"moreLabel":"更多","moreKind":"post","cate":"route"},"sorts":["s1"]}]}},"code":"c"}""",
            """{"schemaVersion":1,"manifest":{"id":"x","apiVersion":"1","runtime":{"kind":"quickjs","entry":"inline"},"capabilities":{"topics":true,"authors":1,"rankings":"true","posts":false}},"code":"c"}""",
            "{}", "", "   ", "{bad json", "{posts:[{id:1}]}",
        )
        for ((index, text) in texts.withIndex()) {
            val label = "package #$index"
            assertEquals("$label looksLike", PluginPackageParser.looksLikePackageLegacy(text), PluginPackageParser.looksLikePackage(text))
            assertEquals("$label parse", outcome { PluginPackageParser.parseLegacy(text) }, outcome { PluginPackageParser.parse(text) })
            assertEquals("$label route", outcome { ImportFormatRouter.routeLegacy(text) }, outcome { ImportFormatRouter.route(text) })
        }
        val bundleDir = find("plaza-bundle2.json")
        val bundleSample = bundleDir.readText()
        val good = samplePackage()
        val bad = samplePackage(apiVersion = "9")
        val bundles = listOf(
            bundleSample,
            """{"bundleVersion":1,"sources":[$good]}""",
            """{"bundleVersion":1,"sources":[$good,$bad,42]}""",
            """{"bundleVersion":1,"sources":[$bad]}""",
            """{"bundleVersion":1,"sources":[]}""",
            """{"bundleVersion":2,"sources":[$good]}""",
            """{"bundleVersion":1,"sources":[$good],"extra":1}""",
            """{"bundleVersion":1}""",
            "{bad bundle",
        )
        for ((index, text) in bundles.withIndex()) {
            val label = "bundle #$index"
            assertEquals("$label looksLike", PluginPackageParser.looksLikeBundleLegacy(text), PluginPackageParser.looksLikeBundle(text))
            assertEquals("$label parseBundle", outcome { PluginPackageParser.parseBundleLegacy(text) }, outcome { PluginPackageParser.parseBundle(text) })
            assertEquals("$label route", outcome { ImportFormatRouter.routeLegacy(text) }, outcome { ImportFormatRouter.route(text) })
        }
    }

    @Test
    fun shareCodeAndRouterDecisionsMatchLegacy() {
        val packageJson = samplePackage()
        val valid = ShareCode.encode(packageJson)
        assertEquals(packageJson, ShareCode.decode(valid))
        assertEquals(ShareCode.decodeLegacy(valid), ShareCode.decode(valid))
        val spaced = "  " + ShareCode.PREFIX + "  " + valid.removePrefix(ShareCode.PREFIX).chunked(20).joinToString(" \n ") + "  "
        assertEquals(ShareCode.decodeLegacy(spaced), ShareCode.decode(spaced))
        assertEquals(outcome { ShareCode.decodeLegacy(packageJson) }, outcome { ShareCode.decode(packageJson) })
        assertEquals(outcome { ShareCode.decodeBodyLegacy(packageJson) }, outcome { ShareCode.decodeBody(packageJson) })
        val gzipHello = gzip("hello")
        val gzipBom = gzip("\uFEFF  {\"a\":1}  ")
        val gzipLong = gzip("a".repeat(2 * 1024 * 1024 + 5))
        val broken = listOf(
            "", "   ", "not base64!!", "AAAA", ShareCode.PREFIX, ShareCode.PREFIX + "AAAA",
            ShareCode.PREFIX + "A".repeat(512 * 1024 + 1),
            valid.removePrefix(ShareCode.PREFIX),
            Base64.getUrlEncoder().withoutPadding().encodeToString(gzipHello),
            Base64.getUrlEncoder().withoutPadding().encodeToString(gzipBom),
            Base64.getUrlEncoder().withoutPadding().encodeToString(gzipLong),
            Base64.getUrlEncoder().withoutPadding().encodeToString(gzip(packageJson)),
        )
        for ((index, raw) in broken.withIndex()) {
            assertEquals("share #$index", outcome { ShareCode.decodeLegacy(raw) }, outcome { ShareCode.decode(raw) })
            assertEquals("shareBody #$index", outcome { ShareCode.decodeBodyLegacy(raw) }, outcome { ShareCode.decodeBody(raw) })
        }
        val routes = listOf(
            "", "   ", "\uFEFF", "\uFEFF  plain text  ", "{\"title\":\"普通目录\"}",
            "https://cdn.example/pack.json", "http://cdn.example/pack.json", "cdn.example/list.json",
            "https://user:pw@cdn.example/pack.json", "https://127.0.0.1/pack.json", "https://localhost/a",
            "https://example.com/a?x=1#frag", "https://example.com:443/", "https://example.com:8443/a/",
            "example.com", "example.com/", ".com/a", "a:b/c", "ftp://example.com/a",
            "hghubx://import?url=https%3A%2F%2Fcdn.example%2Fpack.json",
            "hghubx://import?src=https://cdn.example/src.json&url=https://cdn.example/url.json",
            "hghubx://import?url=&src=https://cdn.example/src.json",
            "hghubx://import?url=+&code=" + valid,
            "hghubx://import?code=" + valid.removePrefix(ShareCode.PREFIX),
            "hghubx://import?url=http%3A%2F%2Fcdn.example%2Fa.json",
            "hghubx://import", "hghubx://import?", "hghubx://other?url=https://a/b",
            "hghubx://import@evil?url=https://a/b", "hghubx://user:pw@import?url=https://a/b",
            "hghubx://import/import?url=https://a/b", "hghubx://import/%69mport?url=https://a/b",
            "hghubx://import?url=https://a%ZZ/b", "hghubx://import?url=a+b",
            valid, broken[5], broken[7], broken[8], broken[9], broken[10],
            packageJson, packageJson.replace("\"apiVersion\": \"1\"", "\"apiVersion\": \"9\""),
            """{"bundleVersion":1,"sources":[$packageJson]}""",
            """{"bundleVersion":1,"sources":[$packageJson,{"schemaVersion":1,"manifest":{"id":"bad"}}]}""",
            """{"posts":[{"account":"demo","postId":"1","postUrl":"https://example.com/p/1","videos":[]}]}""",
            """{"posts":[]}""", """{"posts":"no"}""", """{"api_site":{"one":{"name":"甲","api":"https://cdn.example/api.php"}}}""",
            """{"sites":[{"name":"示例","api":"https://example.com/api.php/provide/vod"}]}""",
            """{"sites":[]}""", """{"data":[{"id":"1"}]}""",
        )
        for ((index, raw) in routes.withIndex()) {
            assertEquals("route #$index ($raw)", outcome { ImportFormatRouter.routeLegacy(raw) }, outcome { ImportFormatRouter.route(raw) })
        }
        val revealSources = listOf(
            packageJson,
            """{"bundleVersion":1,"sources":[$packageJson]}""",
            """{"posts":[{"account":"a","postId":"1"}]}""",
            """{"api_site":{"a":"https://cdn.example/api.php"}}""",
            """{posts:[{id:1}]}""",
        )
        for (json in revealSources) {
            val bytes = json.toByteArray()
            val encodings = listOf(
                CmsPayload.encodeBase58(bytes),
                Base64.getEncoder().encodeToString(bytes),
                Base64.getUrlEncoder().withoutPadding().encodeToString(bytes),
                "\uFEFF " + Base64.getEncoder().encodeToString(bytes) + " ",
                "base58:" + CmsPayload.encodeBase58(bytes),
                CmsPayload.encodeBase58("not json".toByteArray()),
                Base64.getEncoder().encodeToString("not json".toByteArray()),
            )
            for (encoded in encodings) {
                assertEquals("reveal route $encoded", outcome { ImportFormatRouter.routeLegacy(encoded) }, outcome { ImportFormatRouter.route(encoded) })
            }
        }
    }

    @Test
    fun subscriptionParsingAndMergingMatchLegacy() {
        val docs = listOf(
            "",
            "   ",
            "not json",
            "[1,2]",
            "{}",
            """{"api_site":{}}""",
            """{"sites":[]}""",
            """
            {
              "cache_time": 3600,
              "detail": "ignored",
              "api_site": {
                "one": { "name": "甲站", "api": "https://Example.com/api.php/" },
                "two": "https://cdn.example/provide/vod",
                "three": {"title": "  ", "api": "https://t.example/a/"},
                "four": "http://plain.example/api.php",
                "five": "https://user:pass@cdn.example/api.php",
                "six": "https://127.0.0.1/api.php",
                "seven": "https://10.1.2.3/api.php",
                "eight": "https://[::1]/api.php",
                "nine": "not-a-url",
                "ten": ["array"],
                "eleven": {"name":"乙","api":"https://cdn.example/api.php"} 
              }
            }
            """,
            """
            {
              "sites": [
                { "key": "a", "name": "甲", "type": 1, "api": "https://a.example/api.php" },
                { "key": "b", "name": "乙", "type": "1", "api": "https://b.example/api.php/" },
                { "key": "c", "name": "丙", "type": 0, "api": "https://c.example/provide/vod" },
                { "key": "d", "name": "丁", "type": 3, "api": "https://d.example/other" },
                { "id": "e", "title": "戊", "type": "01", "api": "https://e.example/PROVIDE/VOD/x" },
                "bad", null, 42,
                { "key": "f", "type": 1, "api": "http://f.example/api.php" },
                { "key": "g", "type": true, "api": "https://g.example/a" },
                { "key": "h", "type": 1, "api": "  https://H.example/api.php  " }
              ]
            }
            """,
            """{"api_site":{"a":"https://a.example/x","b":"https://A.example/x/"}}""",
            "\uFEFF{\"api_site\":{\"a\":\"https://a.example/x\"}}",
            "{api_site:{a:\"https://a.example/x\"}}",
            "{bad",
            (1..205).joinToString(",", prefix = """{"api_site":{""", postfix = "}}") { i -> """"$i":"https://s$i.example/api.php"""" },
        )
        for ((index, doc) in docs.withIndex()) {
            for (allowHttp in listOf(false, true)) {
                val expected = SubscriptionParser.parseLegacy(doc, allowHttp)
                val actual = SubscriptionParser.parse(doc, allowHttp)
                assertEquals("parse #$index allow=$allowHttp", expected, actual)
                assertEquals("looks #$index", SubscriptionParser.looksLikeLegacy(doc), SubscriptionParser.looksLike(doc))
            }
        }
        val valid = """{"api_site":{"one":{"name":"甲","api":"https://cdn.example/api.php"}}}"""
        val direct = HostBusinessNative.call(
            "subscription.parse",
            buildJsonObject {
                put("text", valid)
                put("allowHttp", false)
            },
        )
        assertTrue("subscription native call: $direct (${HostBusinessNative.lastError})", direct is HostBusinessResult.Success)
        val groups = listOf(
            emptyList(),
            listOf(valid),
            listOf(valid, """{"api_site":{"two":"https://cdn.example/api.php","three":"http://x.example/a"}}"""),
            listOf(docs[7], docs[8], valid, "not json"),
            listOf("not json", ""),
        )
        for ((index, group) in groups.withIndex()) {
            for (allowHttp in listOf(false, true)) {
                assertEquals("merge #$index allow=$allowHttp", SubscriptionParser.mergeLegacy(group, allowHttp), SubscriptionParser.merge(group, allowHttp))
            }
        }
    }

    private fun samplePackage(
        entry: String = "inline",
        code: String = "module.exports = {}",
        apiVersion: String = "1",
        runtime: String = "quickjs",
        id: String = "com.example.source",
        updateUrls: List<String> = listOf("https://cdn.example/pack.json"),
        origins: List<String> = listOf("https://example.com"),
        coverExtra: String = "",
    ): String {
        val updates = updateUrls.joinToString(",") { "\"$it\"" }
        val originList = origins.joinToString(",") { "\"$it\"" }
        return """
            {
              "schemaVersion": 1,
              "manifest": {
                "id": "$id",
                "name": "示例源",
                "version": "1.0.0",
                "apiVersion": "$apiVersion",
                "runtime": {"kind": "$runtime", "entry": "${entry.replace("\\", "\\\\").replace("\"", "\\\"")}"},
                "network": {"origins": [$originList], "mediaOrigins": ["https://cdn.example"]},
                "capabilities": {"home": true, "search": true, "lines": true, "catalog": {"categories": true}, "detail": {"episodes": true, "related": true}, "playback": {"hls": true}}$coverExtra
              },
              "code": "${code.replace("\\", "\\\\").replace("\"", "\\\"")}",
              "updateUrls": [$updates]
            }
        """.trimIndent()
    }

    private fun fullPackage(): String = """
        {
          "schemaVersion": 1,
          "manifest": {
            "schemaVersion": 1,
            "id": " com.example.full ",
            "name": " 完整源 ",
            "version": "2.0",
            "apiVersion": 1,
            "description": "desc",
            "publisher": "pub",
            "owner": "own",
            "runtime": {"kind": "QuickJS", "entry": "Inline"},
            "network": {"origins": ["https://*.example.com"], "mediaOrigins": ["https://*.cdn.example.com/"], "publishOrigins": ["https://pub.example.com"]},
            "capabilities": {"home": true, "search": 1, "lines": "true", "topics": false, "catalog": {"categories": true, "tags": true, "topics": true, "authors": true, "rankings": true, "posts": true}, "detail": {"episodes": true, "related": true, "comments": true}, "playback": {"hls": true, "mp4": 1}, "account": true},
            "catalog": {
              "shortcuts": [{"id": "s1", "label": "短片", "sorts": ["hot", {"key": "new", "name": "最新"}]}, {"key": "s2"}],
              "channels": [{"id": "c1", "preview": {"moreLabel": "更多", "moreKind": "post", "cate": "cat"}, "sorts": [{"id": "x", "label": "X", "default": true}]}],
              "sorts": ["hot", {"key": "top", "name": "顶"}]
            },
            "cover": {"algorithm": "AES-128-CBC", "key": "0123456789abcdef", "iv": "abcdef0123456789", "url": "https://cdn.example/p.jpg"},
            "account": {"login": {"fields": [{"name": "user", "type": "Email", "label": "邮箱", "placeholder": "a@b", "required": "true", "minLength": 3, "maxLength": 80}]}},
            "poster": "https://cdn.example/poster.jpg"
          },
          "code": "module.exports = {}",
          "signature": "sig",
          "updateUrls": ["https://cdn.example/update.json", " ", "https://cdn2.example/u.json"]
        }
    """.trimIndent()

    private fun gzip(text: String): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        java.util.zip.GZIPOutputStream(out).use { it.write(text.toByteArray(Charsets.UTF_8)) }
        return out.toByteArray()
    }

    private fun outcome(block: () -> Any?): String {
        return try {
            "OK:" + block()
        } catch (error: Throwable) {
            "ERR:" + error.javaClass.name + ":" + error.message
        }
    }

    private fun find(relative: String): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(8) {
            val current = dir ?: return@repeat
            val direct = File(current, relative)
            if (direct.exists()) return direct
            val underTest = File(current, "app/src/test/resources/$relative")
            if (underTest.exists()) return underTest
            dir = current.parentFile
        }
        error("$relative not found")
    }
}

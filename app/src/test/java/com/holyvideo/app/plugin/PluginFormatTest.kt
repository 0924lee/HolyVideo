package com.holyvideo.app.plugin

import com.holyvideo.app.cms.CmsPlayRoute
import com.holyvideo.app.ui.PluginPreviewUi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

class PluginFormatTest {
    @Test
    fun shareCodeRoundTripsAndStaysOutOfMacCms() {
        val code = ShareCode.encode(samplePackage())
        assertTrue(code.startsWith("hghubx-src://"))
        val routed = ImportFormatRouter.route(code)
        assertTrue(routed is ImportDecision.Plugin)
        assertEquals("com.example.source", (routed as ImportDecision.Plugin).document.id)
        assertEquals(samplePackage(), ShareCode.decode(code))
    }

    @Test
    fun deeplinkPrefersUrlThenSrcThenCodeAndRejectsCleartext() {
        val https = ImportFormatRouter.route("hghubx://import?src=http://cdn.example/a.json&url=https://cdn.example/pack.json")
        assertEquals("https://cdn.example/pack.json", (https as ImportDecision.Fetch).url)
        val code = ImportFormatRouter.route("hghubx://import?code=${ShareCode.encode(samplePackage()).removePrefix("hghubx-src://")}")
        assertTrue(code is ImportDecision.Plugin)
        val clear = ImportFormatRouter.route("hghubx://import?url=http://cdn.example/pack.json")
        assertTrue(clear is ImportDecision.Failed)
        assertTrue((clear as ImportDecision.Failed).message.contains("HTTPS"))
    }

    @Test
    fun brokenPluginDoesNotFallThroughAndExistingFormatsStay() {
        val broken = samplePackage().replace(""""apiVersion": "1"""", """"apiVersion": "9"""")
        val failed = ImportFormatRouter.route(broken)
        assertTrue(failed is ImportDecision.Failed)
        assertFalse((failed as ImportDecision.Failed).message.contains("maccms"))
        val sites = """{"sites":[{"name":"示例","api":"https://example.com/api.php/provide/vod"}]}"""
        assertTrue(ImportFormatRouter.route(sites) is ImportDecision.MacCms)
        val posts = """{"posts":[{"account":"demo","postId":"1","postUrl":"https://example.com/p/1","videos":[]}]}"""
        assertTrue(ImportFormatRouter.route(posts) is ImportDecision.Playlist)
        val plain = """{"title":"普通目录"}"""
        assertTrue(ImportFormatRouter.route(plain) is ImportDecision.Plain)
    }

    @Test
    fun previewStartsUnselected() {
        val document = PluginPackageParser.parse(samplePackage())
        val preview = PluginPreviewUi(PluginPreview.items(listOf(document), setOf(document.id)))
        assertTrue(preview.selected.isEmpty())
        assertTrue(preview.items.single().installed)
    }

    @Test
    fun packagedCodeAcceptsInlineAndLocalEntryNames() {
        val script = "function sample(){return 1}"
        val inline = PluginPackageParser.parse(entryPackage("inline", script))
        val upper = PluginPackageParser.parse(entryPackage("INLINE", script))
        val mixed = PluginPackageParser.parse(entryPackage("Inline", script))
        assertEquals(script, inline.code)
        assertEquals(inline.code, upper.code)
        assertEquals(inline.code, mixed.code)
        assertEquals(inline.id, upper.id)
        assertEquals("com.example.source", inline.id)

        val source = PluginPackageParser.parse(entryPackage("source.js", script))
        val index = PluginPackageParser.parse(entryPackage("index.js", script))
        val blank = PluginPackageParser.parse(entryPackage("", script))
        assertEquals(script, source.code)
        assertEquals(script, index.code)
        assertEquals(script, blank.code)
        assertEquals(listOf<String>(), source.updateUrls)

        val missing = runCatching { PluginPackageParser.parse(entryPackage("source.js", "   ")) }.exceptionOrNull()
        assertEquals("插件没有脚本。", missing?.message)
        val missingInline = runCatching { PluginPackageParser.parse(entryPackage("inline", "")) }.exceptionOrNull()
        assertEquals("插件没有脚本。", missingInline?.message)

        val https = runCatching {
            PluginPackageParser.parse(entryPackage("https://cdn.example/source.js", script))
        }.exceptionOrNull()
        assertEquals("插件入口必须是内联脚本。", https?.message)
        val http = runCatching {
            PluginPackageParser.parse(entryPackage("http://cdn.example/source.js", script))
        }.exceptionOrNull()
        assertEquals("插件入口必须是内联脚本。", http?.message)
        listOf("../source.js", "/source.js", "C:/source.js", "dir\\source.js").forEach { entry ->
            val rejected = runCatching { PluginPackageParser.parse(entryPackage(entry, script)) }.exceptionOrNull()
            assertEquals(entry, "插件入口必须是内联脚本。", rejected?.message)
        }
    }

    @Test
    fun unknownRuntimeAndCoverAreReadable() {
        val runtime = samplePackage().replace("quickjs", "other")
        val message = runCatching { PluginPackageParser.parse(runtime) }.exceptionOrNull()?.message.orEmpty()
        assertTrue(message.contains("运行时"))
        val cover = PluginPackageParser.parse(samplePackage(cover = true))
        assertEquals("aes-128-cbc", cover.cover?.algorithm)
        val unknown = runCatching {
            PluginPackageParser.parse(
                samplePackage().replace(
                    """"capabilities":""",
                    """"cover": {"algorithm":"rot13","key":"0123456789abcdef","iv":"0123456789abcdef"}, "capabilities":""",
                ),
            )
        }.exceptionOrNull()?.message.orEmpty()
        assertTrue(unknown.contains("封面"))
    }

    @Test
    fun hostFetchStorageHtmlAndCryptoStayInsideThePolicy() {
        val seen = mutableListOf<String>()
        val wire = PluginWire { request ->
            seen += request.url
            if (request.url.endsWith("/next")) {
                PluginHttpResponse(false, 302, request.url, mapOf("Location" to "http://127.0.0.1/secret"), ByteArray(0))
            } else {
                PluginHttpResponse(true, 200, request.url, emptyMap(), "ok".toByteArray())
            }
        }
        val host = PluginHost(
            PluginFacts("com.example.source", "1.0.0", listOf("https://example.com"), listOf("https://cdn.example"), emptyList()),
            MemoryPluginStorage(),
            wire,
        )
        val denied = host.dispatch("fetch", """{"url":"http://example.com/a"}""")
        assertTrue(denied.contains("HTTPS"))
        assertTrue(seen.isEmpty())
        val offHost = host.dispatch("fetch", """{"url":"https://other.example/a"}""")
        assertTrue(offHost.contains("允许"))
        val local = host.dispatch("fetch", """{"url":"https://127.0.0.1/a"}""")
        assertTrue(local.contains("内网") || local.contains("本机"))
        val cookie = host.dispatch("fetch", """{"url":"https://example.com/a","headers":{"Cookie":"a=b"}}""")
        assertTrue(cookie.contains("请求头"))
        val ok = host.dispatch("fetch", """{"url":"https://example.com/a"}""")
        assertTrue(ok.contains(""""ok":true"""))
        val redirect = host.dispatch("fetch", """{"url":"https://example.com/next"}""")
        assertTrue(redirect.contains("内网") || redirect.contains("本机") || redirect.contains("HTTPS"))
        assertFalse(redirect.contains("secret"))
        host.dispatch("storage.set", """{"key":"session","val":"kept"}""")
        assertTrue(host.dispatch("storage.get", """{"key":"session"}""").contains("kept"))
        host.dispatch("storage.set", """{"key":"session","val":""}""")
        assertFalse(host.dispatch("storage.get", """{"key":"session"}""").contains("kept"))
        val html = host.dispatch("htmlQuery", """{"html":"<p class=\"t\">示例</p>","selector":"p.t"}""")
        assertTrue(html.contains("示例"))
        val digest = host.dispatch("crypto.sha256", """{"text":"example"}""")
        assertTrue(digest.contains("b64"))
        assertEquals("""{"token":""}""", host.dispatch("auth", "{}"))
        val info = host.dispatch("info", "{}")
        assertTrue(info.contains("https://example.com"))
        assertTrue(info.contains("publishOrigins"))
        val created = host.dispatch("crypto.ecdhP256Create", "{}")
        assertTrue(created.contains("publicKeyB64Url"))
        assertFalse(created.contains("privateKey"))
    }

    @Test
    fun scriptErrorsStaySpecificAndHkdfMatchesTheVector() {
        assertTrue(QuickJsNative.explain("Error: 示例原因").contains("示例原因"))
        assertFalse(QuickJsNative.explain("TypeError: host.crypto.ecdhP256Create is not a function") == "脚本出错。")
        assertEquals("脚本超出内存上限。", QuickJsNative.explain("out of memory"))
        val ikm = ByteArray(22) { 0x0b }
        val salt = ByteArray(13) { it.toByte() }
        val info = byteArrayOf(0xf0.toByte(), 0xf1.toByte(), 0xf2.toByte(), 0xf3.toByte(), 0xf4.toByte(), 0xf5.toByte(), 0xf6.toByte(), 0xf7.toByte(), 0xf8.toByte(), 0xf9.toByte())
        val out = PluginCrypto.hkdfSha256(ikm, salt, info, 32)
        assertEquals("3cb25f25faacd57a90434f64d0362f2a2d2d0a90cf1a5a4c5db02d56ecc4c5bf", out.joinToString("") { "%02x".format(it) })
        val nested = PluginPackageParser.parse(samplePackage().replace(""""capabilities":""", """"media":{"imageDecrypt":{"algorithm":"aes-128-cbc","key":"0123456789abcdef","iv":"abcdef0123456789"}},"capabilities":"""))
        assertEquals("aes-128-cbc", nested.cover?.algorithm)
        assertEquals("https://cdn.example/a.m3u8", acceptedPlaybackUrl("https://cdn.example/a.m3u8"))
        val clear = runCatching { acceptedPlaybackUrl("http://cdn.example/a.m3u8") }.exceptionOrNull()?.message.orEmpty()
        assertTrue(clear.contains("HTTPS"))
        val local = runCatching { acceptedPlaybackUrl("https://127.0.0.1/a.m3u8") }.exceptionOrNull()?.message.orEmpty()
        assertTrue(local.contains("内网") || local.contains("本机"))
    }

    @Test
    fun coverDecryptsWithTheDeclaredKey() {
        val key = "0123456789abcdef".toByteArray()
        val iv = "abcdef0123456789".toByteArray()
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        val encrypted = cipher.doFinal("cover".toByteArray())
        val plain = CoverCipher.decrypt(encrypted, CoverCipherSpec("aes-128-cbc", "0123456789abcdef", "abcdef0123456789"))
        assertEquals("cover", plain.toString(Charsets.UTF_8))
        val unknown = runCatching { CoverCipher.decrypt(encrypted, CoverCipherSpec("rot13", "0123456789abcdef", "abcdef0123456789")) }
        assertTrue(unknown.exceptionOrNull()?.message.orEmpty().contains("封面"))
    }

    @Test
    fun existingRoutesStayPut() {
        assertTrue(CmsPlayRoute.opensSource("maccms"))
        assertTrue(CmsPlayRoute.opensSource("plugin"))
        assertFalse(CmsPlayRoute.opensSource("x"))
        val repository = source("app/src/main/java/com/holyvideo/app/data/LibraryRepository.kt")
        assertTrue(repository.contains("SubscriptionParser.looksLike"))
        assertTrue(repository.contains("订阅源不会放进片单压缩包"))
        assertTrue(repository.contains("订阅源请在卡内刷新分类，或重新导入清单"))
        assertTrue(repository.contains("插件请在卡片上检查更新"))
        val play = source("app/src/main/java/com/holyvideo/app/ui/LibraryViewModel.kt")
        assertTrue(play.contains("订阅源请在卡内刷新分类，或重新导入清单"))
        assertTrue(play.contains("插件请在卡片上检查更新"))
        val quality = source("app/src/main/java/com/holyvideo/app/ui/QualitySheet.kt") +
            source("app/src/main/java/com/holyvideo/app/ui/compose/QualityScreen.kt")
        assertFalse(quality.contains("probeLine"))
        assertFalse(quality.contains("discoverMirrors"))
        val headers = source("app/src/main/java/com/holyvideo/app/player/MediaHeaders.kt")
        assertTrue(headers.contains("https://x.com/"))
        val gradle = source("app/build.gradle.kts")
        assertTrue(gradle.contains("minSdk = 26"))
        assertTrue(gradle.contains("versionName = \"1.7.141\""))
        val pluginRepository = source("app/src/main/java/com/holyvideo/app/plugin/PluginRepository.kt")
        assertFalse(pluginRepository.contains("runBlocking"))
        assertTrue(source("gradle/libs.versions.toml").contains("miuix = \"0.9.5-rc01\""))
        assertTrue(source("gradle/libs.versions.toml").contains("media3 = \"1.10.1\""))
        val cms = File(find("app/src/main/java/com/holyvideo/app/cms"), "")
        val banned = listOf("GSYVideoManager", "TwimgHttpFactory", "Exo2PlayerManager")
        cms.walkTopDown().filter { it.extension == "kt" }.forEach { file ->
            val text = file.readText()
            banned.forEach { token -> assertFalse(file.name + token, text.contains(token)) }
        }
    }

    private fun entryPackage(entry: String, code: String): String {
        return """
            {
              "schemaVersion": 1,
              "manifest": {
                "id": "com.example.source",
                "name": "示例源",
                "version": "1.0.0",
                "apiVersion": "1",
                "runtime": {"kind": "quickjs", "entry": ${jsonString(entry)}}
              },
              "code": ${jsonString(code)},
              "updateUrls": []
            }
        """.trimIndent()
    }

    private fun jsonString(value: String): String {
        val escaped = value.replace("\\", "\\\\").replace("\"", "\\\"")
        return "\"$escaped\""
    }

    private fun samplePackage(cover: Boolean = false): String {
        val coverJson = if (!cover) "" else ""","cover":{"algorithm":"aes-128-cbc","key":"0123456789abcdef","iv":"abcdef0123456789"}"""
        return """
            {
              "schemaVersion": 1,
              "manifest": {
                "id": "com.example.source",
                "name": "示例源",
                "version": "1.0.0",
                "apiVersion": "1",
                "runtime": {"kind": "quickjs", "entry": "inline"},
                "network": {"origins": ["https://example.com"], "mediaOrigins": ["https://cdn.example"]},
                "capabilities": {"home": true, "search": true, "lines": true, "catalog": {"categories": true}, "detail": {"episodes": true, "related": true}, "playback": {"hls": true}}$coverJson
              },
              "code": "module.exports = {}",
              "updateUrls": ["https://cdn.example/pack.json"]
            }
        """.trimIndent()
    }

    private fun source(relative: String): String = find(relative).readText()

    private fun find(relative: String): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(6) {
            val current = dir ?: return@repeat
            val found = File(current, relative)
            if (found.exists()) return found
            dir = current.parentFile
        }
        error("$relative not found")
    }
}

package com.holyvideo.app.cms

import java.io.File
import java.util.Base64
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaBrowserFallbackTest {
    @Test
    fun onlyARejectedPublicHttpsHostUsesTheBrowser() {
        val browser = FakeBrowser()
        val playlist = "https://cdn.example/a/playlist.m3u8"
        assertEquals(MediaBrowserFallback.Transport.Direct, MediaBrowserFallback.select(null, playlist, 403))
        assertEquals(MediaBrowserFallback.Transport.Direct, MediaBrowserFallback.select(browser, playlist, 200))
        assertEquals(MediaBrowserFallback.Transport.Direct, MediaBrowserFallback.select(browser, playlist, 404))
        assertEquals(MediaBrowserFallback.Transport.Direct, MediaBrowserFallback.select(browser, "http://cdn.example/a.m3u8", 403))
        assertEquals(MediaBrowserFallback.Transport.Direct, MediaBrowserFallback.select(browser, "https://127.0.0.1/a.m3u8", 403))
        assertEquals(MediaBrowserFallback.Transport.Direct, MediaBrowserFallback.select(browser, "https://10.1.2.3/a.m3u8", 403))
        assertEquals(MediaBrowserFallback.Transport.Direct, MediaBrowserFallback.select(browser, "https://x.com/a.m3u8", 403))
        listOf(401, 403, 429, 503, 525).forEach { status ->
            assertEquals(MediaBrowserFallback.Transport.Browser, MediaBrowserFallback.select(browser, playlist, status))
        }
        browser.remember(playlist)
        assertEquals(MediaBrowserFallback.Transport.Browser, MediaBrowserFallback.select(browser, playlist, null))
        assertEquals(
            MediaBrowserFallback.Transport.Browser,
            MediaBrowserFallback.select(browser, playlist, null, transportFailed = true),
        )
        assertEquals(
            MediaBrowserFallback.Transport.Direct,
            MediaBrowserFallback.select(null, playlist, null, transportFailed = true),
        )
        assertEquals(
            MediaBrowserFallback.Transport.Direct,
            MediaBrowserFallback.select(browser, "http://cdn.example/a.m3u8", null, transportFailed = true),
        )
        assertEquals(
            MediaBrowserFallback.Transport.Direct,
            MediaBrowserFallback.select(browser, "https://other.example/a.m3u8", null),
        )
    }

    @Test
    fun finalUrlStaysOnTheRedirectTargetAndRejectsAPrivateHop() {
        assertEquals(
            "https://cdn.example/uuid/720p/video.m3u8",
            MediaBrowserFallback.finalUrl(
                "https://cdn.example/uuid/playlist.m3u8",
                "https://cdn.example/uuid/720p/video.m3u8",
            ),
        )
        assertEquals(
            "https://cdn.example/uuid/playlist.m3u8",
            MediaBrowserFallback.finalUrl("https://cdn.example/uuid/playlist.m3u8", ""),
        )
        assertThrows(CmsError.Rejected::class.java) {
            MediaBrowserFallback.finalUrl("https://cdn.example/a.m3u8", "http://cdn.example/a.m3u8")
        }
        assertThrows(CmsError.Rejected::class.java) {
            MediaBrowserFallback.finalUrl("https://cdn.example/a.m3u8", "https://127.0.0.1/secret")
        }
        assertThrows(CmsError.Rejected::class.java) {
            MediaBrowserFallback.finalUrl("https://cdn.example/a.m3u8", "https://192.168.1.9/a.m3u8")
        }
    }

    @Test
    fun htmlIsNotMediaAndAFullBodyCanBeSliced() {
        assertTrue(MediaBrowserFallback.looksLikeHtml("<!DOCTYPE html><title>Attention Required</title>".toByteArray()))
        assertTrue(MediaBrowserFallback.looksLikeHtml("\n<html>".toByteArray()))
        assertFalse(MediaBrowserFallback.looksLikeHtml("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\n720p/video.m3u8\n".toByteArray()))
        assertFalse(MediaBrowserFallback.looksLikeHtml(byteArrayOf(0x47, 0x40, 0x11, 0x10)))
        val body = byteArrayOf(0, 1, 2, 3, 4, 5)
        assertArrayEquals(body, MediaBrowserFallback.slice(body, 200, 0, -1))
        assertArrayEquals(byteArrayOf(3, 4, 5), MediaBrowserFallback.slice(body, 200, 3, -1))
        assertArrayEquals(byteArrayOf(3, 4), MediaBrowserFallback.slice(body, 200, 3, 2))
        assertArrayEquals(body, MediaBrowserFallback.slice(body, 206, 3, -1))
        assertThrows(CmsError.Network::class.java) {
            MediaBrowserFallback.slice(body, 200, 9, -1)
        }
    }

    @Test
    fun responseDropsTransportEncodingAndKeepsTheServedLength() {
        val headers = MediaBrowserFallback.responseHeaders(
            mapOf(
                "content-type" to "image/jpeg",
                "content-encoding" to "gzip",
                "content-length" to "99",
                "transfer-encoding" to "chunked",
            ),
            4,
        )
        assertEquals(listOf("image/jpeg"), headers["Content-Type"])
        assertEquals(listOf("4"), headers["Content-Length"])
        assertFalse(headers.keys.any { it.equals("content-encoding", ignoreCase = true) })
        assertFalse(headers.keys.any { it.equals("transfer-encoding", ignoreCase = true) })
    }

    @Test
    fun chunksRoundTripAndAShortBodyDoesNotFinish() {
        val raw = ByteArray(20_000) { (it % 251).toByte() }
        raw[0] = 0x47
        raw[1] = 0
        raw[raw.lastIndex] = 0xFF.toByte()
        val assembler = MediaBodyAssembler()
        assembler.begin(200, "https://cdn.example/a/playlist.m3u8", mapOf("content-type" to "application/vnd.apple.mpegurl"), raw.size)
        var offset = 0
        while (offset < raw.size) {
            val end = minOf(offset + 12_288, raw.size)
            assembler.chunk(Base64.getEncoder().encodeToString(raw.copyOfRange(offset, end)))
            offset = end
        }
        val body = assembler.finish()
        assertEquals(200, body.status)
        assertEquals("https://cdn.example/a/playlist.m3u8", body.url)
        assertArrayEquals(raw, body.bytes)
        val short = MediaBodyAssembler()
        short.begin(200, "https://cdn.example/a.m3u8", emptyMap(), 4)
        short.chunk(Base64.getEncoder().encodeToString(byteArrayOf(1, 2)))
        assertThrows(IllegalStateException::class.java) { short.finish() }
        assertThrows(IllegalArgumentException::class.java) {
            MediaBodyAssembler().begin(200, "https://cdn.example/a.m3u8", emptyMap(), MediaFetchScript.BODY_LIMIT + 1)
        }
    }

    @Test
    fun theFetchScriptOmitsCredentialsAndDoesNotRunThePage() {
        assertFalse(CmsHeaderPolicy.USER_AGENT.contains("wv"))
        val origin = "https://site.example"
        val playlist = "https://cdn.example/uuid/playlist.m3u8"
        val script = MediaFetchScript.start(
            "id-1",
            playlist,
            mapOf(
                "Referer" to origin,
                "Origin" to origin,
                "Cookie" to "secret-cookie",
                "Range" to "bytes=0-1",
                "Accept" to "application/vnd.apple.mpegurl",
            ),
            origin,
        )
        assertTrue(script.contains("credentials:'omit'"))
        assertFalse(script.contains("credentials:'include'"))
        assertTrue(script.contains("arrayBuffer"))
        assertTrue(script.contains("btoa"))
        assertTrue(script.contains("redirect:'follow'"))
        assertFalse(script.contains("window.open"))
        assertFalse(script.contains("location"))
        assertFalse(script.contains("secret-cookie"))
        assertFalse(script.contains("bytes=0-1"))
        assertTrue(script.contains("application/vnd.apple.mpegurl"))
        assertTrue(script.contains("\"$origin/\""))
        assertEquals("$origin/", MediaFetchScript.referrer(mapOf("Referer" to origin), origin))
        assertEquals("$origin/", MediaFetchScript.referrer(mapOf("Referer" to "$origin/"), origin))
        assertEquals(
            "$origin/watch/1",
            MediaFetchScript.referrer(mapOf("Referer" to "$origin/watch/1"), origin),
        )
        assertEquals(
            "$origin/",
            MediaFetchScript.referrer(mapOf("Referer" to "https://cdn.example/a.m3u8"), origin),
        )
        val wire = source("app/src/main/java/com/holyvideo/app/cms/WebViewMediaFetch.kt")
        assertTrue(wire.contains("userAgentString = CmsHeaderPolicy.USER_AGENT"))
        assertTrue(wire.contains("memory.prefers"))
        assertTrue(wire.contains("memory.remember"))
        assertTrue(wire.contains("shouldOverrideUrlLoading"))
        assertTrue(wire.contains("javaScriptCanOpenWindowsAutomatically = false"))
        assertTrue(wire.contains("LOAD_NO_CACHE"))
        val media = source("app/src/main/java/com/holyvideo/app/cms/CmsHttpDataSourceFactory.kt")
        assertTrue(media.contains("MediaBrowserFallback.select"))
        assertTrue(media.contains("remember(current)"))
        assertTrue(media.contains("Uri.parse(servedUrl)"))
        assertFalse(media.contains("DefaultHttpDataSource"))
    }

    @Test
    fun theFallbackDoesNotNameASite() {
        listOf(
            "app/src/main/java/com/holyvideo/app/cms/MediaBrowserFallback.kt",
            "app/src/main/java/com/holyvideo/app/cms/MediaFetchScript.kt",
            "app/src/main/java/com/holyvideo/app/cms/WebViewMediaFetch.kt",
            "app/src/main/java/com/holyvideo/app/cms/CmsHttpDataSourceFactory.kt",
            "app/src/main/java/com/holyvideo/app/cms/CmsExoPlayback.kt",
        ).forEach { relative ->
            val text = source(relative).lowercase()
            listOf("missav", "surrit", "sixyik", "fourhoi", "mrstcdn").forEach { name ->
                assertFalse("$relative mentions $name", text.contains(name))
            }
        }
    }

    private fun source(relative: String): String = File(repoRoot(), relative).readText()

    private fun repoRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(6) {
            val current = dir ?: return@repeat
            if (File(current, "settings.gradle.kts").isFile) return current
            dir = current.parentFile
        }
        error("repo root not found")
    }

    private class FakeBrowser : BrowserMedia {
        private val memory = BrowserHostMemory()
        override fun prefers(url: String): Boolean = memory.prefers(url)
        override fun remember(url: String) = memory.remember(url)
        override fun get(url: String, headers: Map<String, String>, timeoutMs: Long): BrowserMediaBody {
            error("unused")
        }
    }
}

package com.holyvideo.app.cms

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.SocketTimeoutException
import java.security.cert.CertificateException
import javax.net.ssl.SSLHandshakeException

class SubscriptionListTest {
    @Test
    fun apiSiteObjectAndStringShareThePreviewRows() {
        val text = """
            {
              "cache_time": 3600,
              "detail": "ignored",
              "api_site": {
                "one": { "name": "甲站", "api": "https://Example.com/api.php/" },
                "two": "https://cdn.example/provide/vod"
              }
            }
        """.trimIndent()
        assertTrue(SubscriptionParser.looksLike(text))
        val draft = SubscriptionParser.parse(text)
        assertEquals(listOf("甲站", "two"), draft.items.map { it.name })
        assertEquals("https://example.com/api.php", draft.items[0].api)
        assertEquals("example.com", draft.items[0].host)
        assertEquals(0, draft.httpSkipped)
        assertEquals(0, draft.rejected)
    }

    @Test
    fun tvboxSitesKeepTypeOneAndVodApis() {
        val text = """
            {
              "sites": [
                { "key": "a", "name": "甲", "type": 1, "api": "https://a.example/api.php" },
                { "key": "b", "name": "乙", "type": "1", "api": "https://b.example/api.php" },
                { "key": "c", "name": "丙", "type": 0, "api": "https://c.example/provide/vod" },
                { "key": "d", "name": "丁", "type": 3, "api": "https://d.example/other" }
              ]
            }
        """.trimIndent()
        val draft = SubscriptionParser.parse(text)
        assertEquals(listOf("甲", "乙", "丙"), draft.items.map { it.name })
    }

    @Test
    fun missingNameUsesTheKeyAndDuplicatesCollapse() {
        val text = """
            {
              "api_site": {
                "kept": "https://cdn.example/api.php",
                "again": "https://CDN.example/api.php/",
                "plain": "http://cdn.example/api.php",
                "secret": "https://user:pass@cdn.example/api.php",
                "local": "https://127.0.0.1/api.php",
                "lan": "https://10.1.2.3/api.php"
              }
            }
        """.trimIndent()
        val draft = SubscriptionParser.parse(text)
        assertEquals(1, draft.items.size)
        assertEquals("kept", draft.items.single().name)
        assertEquals(1, draft.deduped)
        assertEquals(1, draft.httpSkipped)
        assertEquals(3, draft.rejected)
    }

    @Test
    fun moreThanTwoHundredSitesAreCapped() {
        val entries = (1..205).joinToString(",") { index ->
            """"$index":"https://s$index.example/api.php""""
        }
        val draft = SubscriptionParser.parse("""{"api_site":{$entries}}""")
        assertEquals(200, draft.items.size)
        assertEquals(5, draft.overLimit)
    }

    @Test
    fun listUrlAddsHttpsAndRefusesCleartext() {
        assertEquals(
            "https://example.com/source.json",
            CmsUrls.normalizeListUrl("example.com/source.json"),
        )
        assertEquals(
            "https://example.com/source.json",
            CmsUrls.normalizeListUrl("//example.com/source.json"),
        )
        val http = runCatching { CmsUrls.normalizeListUrl("http://example.com/source.json") }
        assertTrue(http.exceptionOrNull() is CmsError.Rejected)
        assertTrue(http.exceptionOrNull()!!.message!!.contains("明文 HTTP"))
        assertTrue(runCatching { CmsUrls.normalizeListUrl("https://user:pw@example.com/a.json") }.exceptionOrNull() is CmsError.Rejected)
        assertTrue(runCatching { CmsUrls.normalizeListUrl("https://127.0.0.1/a.json") }.exceptionOrNull() is CmsError.Rejected)
        assertTrue(runCatching { CmsUrls.normalizeListUrl("https://10.0.0.8/a.json") }.exceptionOrNull() is CmsError.Rejected)
        assertTrue(runCatching { CmsUrls.normalizeListUrl("localhost/a.json") }.exceptionOrNull() is CmsError.Rejected)
    }

    @Test
    fun fetchFollowsHttpsAndStopsOnHtmlOrPlainText() {
        val json = """{"api_site":{"one":"https://cdn.example/api.php"}}"""
        val calls = mutableListOf<String>()
        val fetched = SubscriptionFetcher.fetch("example.com/list.json") { url ->
            calls += url
            if (url.endsWith("/list.json")) {
                SubscriptionHop(302, "https://cdn.example/final.json", "", ByteArray(0))
            } else {
                SubscriptionHop(200, null, "application/json", json.toByteArray())
            }
        }
        assertEquals(listOf("https://example.com/list.json", "https://cdn.example/final.json"), calls)
        assertEquals(1, SubscriptionParser.parse(fetched).items.size)

        val html = fetchError("https://example.com/page") {
            SubscriptionHop(200, null, "text/html", "<!doctype html><title>x</title>".toByteArray())
        }
        assertTrue(html is CmsError.Html)

        val text = fetchError("https://example.com/note.txt") {
            SubscriptionHop(200, null, "text/plain", "not a list".toByteArray())
        }
        assertTrue(text is CmsError.NotJson)
    }

    @Test
    fun encodedBodiesBecomeTheSameJson() {
        val json = """{"api_site":{"one":"https://cdn.example/api.php?from=1"}}"""
        val base58 = CmsPayload.encodeBase58(json.toByteArray())
        val base64 = java.util.Base64.getEncoder().encodeToString(json.toByteArray())
        val urlSafe = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(json.toByteArray())
        assertEquals(1, SubscriptionParser.parse(SubscriptionFetcher.fetch("https://example.com/a") {
            SubscriptionHop(200, null, "text/plain", base58.toByteArray())
        }).items.size)
        assertEquals(1, SubscriptionParser.parse(SubscriptionFetcher.fetch("https://example.com/b") {
            SubscriptionHop(200, null, "text/plain", base64.toByteArray())
        }).items.size)
        assertEquals(1, SubscriptionParser.parse(SubscriptionFetcher.fetch("https://example.com/c") {
            SubscriptionHop(200, null, "text/plain", urlSafe.toByteArray())
        }).items.size)
        assertEquals(byteArrayOf(1).toList(), CmsPayload.decodeBase58("2")!!.toList())
        assertEquals(byteArrayOf(0, 0).toList(), CmsPayload.decodeBase58("11")!!.toList())
        val plain = SubscriptionParser.parse(json)
        assertTrue(plain.items.single().api.contains("?"))
    }

    @Test
    fun fetchRejectsHttpRedirectsTimeoutsAndCertificates() {
        val redirected = fetchError("https://example.com/list.json") {
            SubscriptionHop(302, "http://example.com/list.json", "", ByteArray(0))
        }
        assertTrue(redirected is CmsError.Rejected)
        assertTrue(redirected!!.message!!.contains("非 HTTPS"))

        val timeout = fetchError("https://example.com/list.json") {
            throw SocketTimeoutException("timeout")
        }
        assertTrue(timeout is CmsError.Timeout)
        assertTrue(timeout!!.message!!.contains("超时"))

        val certificate = fetchError("https://example.com/list.json") {
            throw SSLHandshakeException("certificate")
        }
        assertTrue(certificate is CmsError.Certificate)

        val wrapped = fetchError("https://example.com/list.json") {
            throw CertificateException("untrusted")
        }
        assertTrue(wrapped is CmsError.Certificate)

        val blocked = fetchError("http://example.com/list.json") { error("should not open") }
        assertTrue(blocked is CmsError.Rejected)
    }

    private fun fetchError(url: String, wire: SubscriptionWire): CmsError? {
        return runCatching { SubscriptionFetcher.fetch(url, wire) }.exceptionOrNull() as? CmsError
    }
}

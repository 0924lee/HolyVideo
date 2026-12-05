package com.holyvideo.app.challenge

import com.holyvideo.app.plugin.PluginHttpRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionFetchScriptTest {
    private val origin = "https://guarded.example"

    @Test
    fun browserOwnedHeadersAreNeverForwarded() {
        val kept = SessionFetchScript.headers(
            mapOf(
                "Accept" to "text/html",
                "X-Requested-With" to "XMLHttpRequest",
                "Cookie" to "cf_clearance=secret",
                "User-Agent" to "Fake/1.0",
                "Referer" to "https://guarded.example/",
                "Origin" to "https://guarded.example",
                "Sec-CH-UA" to "\"Fake\"",
                "Accept-Encoding" to "br",
                "Host" to "guarded.example",
            ),
        )
        assertEquals(mapOf("Accept" to "text/html", "X-Requested-With" to "XMLHttpRequest"), kept)
    }

    @Test
    fun onlyASameOriginRefererBecomesTheReferrer() {
        assertEquals("https://guarded.example/list", SessionFetchScript.referrer(mapOf("Referer" to "https://guarded.example/list"), origin))
        assertNull(SessionFetchScript.referrer(mapOf("Referer" to "https://elsewhere.example/"), origin))
        assertNull(SessionFetchScript.referrer(emptyMap(), origin))
    }

    @Test
    fun theScriptQuotesEverythingItCarries() {
        val tricky = "\"');alert(1);//\u2028</script>"
        val get = SessionFetchScript.start(
            "id-1",
            PluginHttpRequest("https://guarded.example/s?q=$tricky", "get", mapOf("X-Note" to tricky, "Cookie" to "nope"), ByteArray(0), 5_000),
            origin,
            1024,
        )
        assertTrue(get.contains("method:\"GET\""))
        assertTrue(get.contains("var d=null;"))
        assertTrue(get.contains("credentials:'include'"))
        assertFalse(get.contains("nope"))
        assertFalse(get.contains("q=\"');"))
        assertTrue(get.contains("q=\\\"');alert(1);//"))

        val post = SessionFetchScript.start(
            "id-2",
            PluginHttpRequest("https://guarded.example/api", "POST", emptyMap(), "a=\"b\"".toByteArray(), 5_000),
            origin,
            1024,
        )
        assertTrue(post.contains("var d=\"a=\\\"b\\\"\";"))
        assertTrue(SessionFetchScript.abort("id-2").contains("\"id-2\""))
    }

    @Test
    fun responseHeadersAreReadBackLowercased() {
        assertEquals(
            mapOf("cf-mitigated" to "challenge", "content-type" to "text/html"),
            SessionFetchScript.headersOf("""{"CF-Mitigated":"challenge","content-type":"text/html"}"""),
        )
        assertEquals(emptyMap<String, String>(), SessionFetchScript.headersOf("not json"))
        assertEquals("响应太大。", SessionFetchScript.failure("large"))
        assertEquals("请求已取消。", SessionFetchScript.failure("AbortError"))
    }
}

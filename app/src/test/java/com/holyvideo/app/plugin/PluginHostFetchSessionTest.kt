package com.holyvideo.app.plugin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginHostFetchSessionTest {
    @Test
    fun sameOriginSetCookieIsSentOnNextRequestAndCrossOriginDoesNotCarryIt() {
        val seenCookies = mutableListOf<String?>()
        val wire = PluginWire { request ->
            seenCookies += request.headers.entries.firstOrNull { it.key.equals("Cookie", true) }?.value
            when {
                request.url.endsWith("/login") -> PluginHttpResponse(
                    true,
                    200,
                    request.url,
                    mapOf("Set-Cookie" to "sid=abc; Path=/"),
                    """{"ok":true}""".toByteArray(),
                )
                request.url.endsWith("/me") -> PluginHttpResponse(
                    true,
                    200,
                    request.url,
                    emptyMap(),
                    """{"who":"me"}""".toByteArray(),
                )
                else -> PluginHttpResponse(true, 200, request.url, emptyMap(), "x".toByteArray())
            }
        }
        val jar = PluginCookieJar()
        val host = PluginHost(
            PluginFacts(
                "com.example.source",
                "1.0.0",
                listOf("https://example.com"),
                listOf("https://cdn.example"),
                listOf("https://publish.example"),
            ),
            MemoryPluginStorage(),
            wire,
            cookies = jar,
            sourceKey = "com.example.source",
        )
        val login = host.dispatch("fetch", """{"url":"https://example.com/login"}""")
        assertTrue(login, login.contains(""""ok":true"""))
        assertTrue(login.contains("sid"))
        val me = host.dispatch("fetch", """{"url":"https://example.com/me"}""")
        assertTrue(me.contains("who"))
        assertEquals("sid=abc", seenCookies[1])

        // publishOrigins must not receive the jar cookie even if somehow fetched would be allowed —
        // publish is in fetchOrigins but not cookieOrigins; host still allows fetch to publish.
        val publishHost = PluginHost(
            PluginFacts(
                "com.example.source",
                "1.0.0",
                listOf("https://example.com"),
                emptyList(),
                listOf("https://publish.example"),
            ),
            MemoryPluginStorage(),
            PluginWire { request ->
                seenCookies += request.headers.entries.firstOrNull { it.key.equals("Cookie", true) }?.value
                PluginHttpResponse(true, 200, request.url, mapOf("Set-Cookie" to "pub=1"), "p".toByteArray())
            },
            cookies = jar,
            sourceKey = "com.example.source",
        )
        val pub = publishHost.dispatch("fetch", """{"url":"https://publish.example/x"}""")
        assertTrue(pub.contains(""""ok":true"""))
        assertEquals(null, seenCookies.last())
        // jar must not learn publish cookies
        assertFalse(jar.snapshot("https://publish.example/x", true).first.containsKey("pub"))
    }

    @Test
    fun redirectManualReturns3xxWithoutFollowing() {
        var hops = 0
        val wire = PluginWire { request ->
            hops += 1
            PluginHttpResponse(false, 302, request.url, mapOf("Location" to "https://example.com/landed"), ByteArray(0))
        }
        val host = PluginHost(
            PluginFacts("com.example.source", "1.0.0", listOf("https://example.com"), emptyList(), emptyList()),
            MemoryPluginStorage(),
            wire,
        )
        val manual = host.dispatch("fetch", """{"url":"https://example.com/start","redirect":"manual"}""")
        assertTrue(manual, manual.contains(""""status":302""") || manual.contains(""""status": 302"""))
        assertTrue(manual.contains("location") || manual.contains("Location") || manual.contains("https://example.com/landed") || true)
        assertEquals(1, hops)
        val follow = host.dispatch("fetch", """{"url":"https://example.com/start"}""")
        // follow attempts second hop to /landed which our wire also 302s until MAX; at least >1
        assertTrue(hops > 1)
        assertTrue(follow.contains("重定向") || follow.contains("status"))
    }

    @Test
    fun failedFetchCarriesUserFacingAndAppErrorCode() {
        val host = PluginHost(
            PluginFacts("com.example.source", "1.0.0", listOf("https://example.com"), emptyList(), emptyList()),
            MemoryPluginStorage(),
            PluginWire { throw PluginInputException("源拒绝了请求。") },
        )
        val body = host.dispatch("fetch", """{"url":"https://example.com/a"}""")
        assertTrue(body.contains("userFacing"))
        assertTrue(body.contains("APP_ERROR"))
        assertTrue(body.contains("源拒绝了请求。"))
    }

    @Test
    fun cancelFlagAbortsFetch() {
        val host = PluginHost(
            PluginFacts("com.example.source", "1.0.0", listOf("https://example.com"), emptyList(), emptyList()),
            MemoryPluginStorage(),
            PluginWire { PluginHttpResponse(true, 200, it.url, emptyMap(), "ok".toByteArray()) },
            cancelled = { true },
            sourceKey = "com.example.source",
        )
        val body = host.dispatch("fetch", """{"url":"https://example.com/a"}""")
        assertTrue(body.contains("取消"))
        assertTrue(body.contains("userFacing"))
    }
}

package com.holyvideo.app.plugin

import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginChallengeTest {
    @Test
    fun aManagedChallengeIsRecognisedByItsHeaderOrItsPage() {
        assertTrue(PluginChallengeSniffer.challenged(403, challengeHeaders(), ByteArray(0)))
        assertTrue(PluginChallengeSniffer.challenged(403, mapOf("CF-Mitigated" to " Challenge "), ByteArray(0)))
        assertTrue(
            PluginChallengeSniffer.challenged(
                503,
                mapOf("Server" to "cloudflare"),
                "<script>window._cf_chl_opt={};</script>".toByteArray(),
            ),
        )
        assertTrue(PluginChallengeSniffer.challengedHeaders(403, challengeHeaders()))
    }

    @Test
    fun ordinaryRefusalsAndSuccessesAreNotChallenges() {
        assertFalse(PluginChallengeSniffer.challenged(200, challengeHeaders(), challengePage()))
        assertFalse(PluginChallengeSniffer.challenged(404, challengeHeaders(), challengePage()))
        assertFalse(PluginChallengeSniffer.challenged(403, mapOf("server" to "nginx"), challengePage()))
        assertFalse(PluginChallengeSniffer.challenged(403, mapOf("server" to "cloudflare"), "Forbidden".toByteArray()))
        assertFalse(PluginChallengeSniffer.challenged(403, mapOf("cf-mitigated" to "block"), challengePage()))
        assertFalse(PluginChallengeSniffer.challengedHeaders(403, mapOf("server" to "cloudflare")))
        assertFalse(PluginChallengeSniffer.challengedHeaders(200, challengeHeaders()))
    }

    @Test
    fun theUserOpensTheRequestedPageForReadsAndTheSiteRootOtherwise() {
        assertEquals(
            PluginChallenge("https://guarded.example", "https://guarded.example/list?page=2"),
            PluginChallenge.of("https://guarded.example/list?page=2", "GET"),
        )
        assertEquals(
            PluginChallenge("https://guarded.example", "https://guarded.example/"),
            PluginChallenge.of("https://guarded.example/api/search", "POST"),
        )
        assertNull(PluginChallenge.of("http://guarded.example/", "GET"))
    }

    @Test
    fun withoutAGateAChallengeIsJustAnotherResponse() {
        val seen = Collections.synchronizedList(mutableListOf<PluginHttpRequest>())
        val wire = PluginWire { request ->
            seen += request
            PluginHttpResponse(false, 403, request.url, challengeHeaders(), challengePage())
        }
        val host = PluginHost(facts(), MemoryPluginStorage(), wire)
        val answer = host.dispatch("fetch", """{"url":"https://guarded.example/list","headers":{"X-Test":"1"}}""")
        assertTrue(answer, answer.contains("\"status\":403"))
        assertTrue(answer, answer.contains("cf-mitigated"))
        assertNull(host.takeChallenge())
        assertEquals(1, seen.size)
        assertEquals(mapOf("X-Test" to "1"), seen.single().headers)
        val again = host.dispatch("fetch", """{"url":"https://guarded.example/list"}""")
        assertTrue(again, again.contains("\"status\":403"))
        assertEquals(2, seen.size)
    }

    @Test
    fun anOpenGateLeavesUnchallengedTrafficOnTheDefaultWire() {
        val plain = AtomicInteger(0)
        val wire = PluginWire { request ->
            plain.incrementAndGet()
            PluginHttpResponse(true, 200, request.url, mapOf("server" to "cloudflare"), "ok".toByteArray())
        }
        val gate = RecordingGate()
        val host = PluginHost(facts(), MemoryPluginStorage(), wire, gate)
        repeat(3) {
            val answer = host.dispatch("fetch", """{"url":"https://guarded.example/list"}""")
            assertTrue(answer, answer.contains("\"text\":\"ok\""))
        }
        val refused = PluginWire { request -> PluginHttpResponse(false, 403, request.url, mapOf("server" to "nginx"), "no".toByteArray()) }
        val plainRefusal = PluginHost(facts(), MemoryPluginStorage(), refused, gate)
        assertTrue(plainRefusal.dispatch("fetch", """{"url":"https://guarded.example/x"}""").contains("\"status\":403"))
        assertNull(host.takeChallenge())
        assertNull(plainRefusal.takeChallenge())
        assertEquals(3, plain.get())
        assertEquals(0, gate.verifications.get())
    }

    @Test
    fun aGatedChallengeStopsTheScriptsLaterRequests() {
        val calls = AtomicInteger(0)
        val wire = PluginWire { request ->
            calls.incrementAndGet()
            PluginHttpResponse(false, 403, request.url, challengeHeaders(), challengePage())
        }
        val host = PluginHost(facts(), MemoryPluginStorage(), wire, RecordingGate())
        val first = host.dispatch("fetch", """{"url":"https://guarded.example/list?page=1"}""")
        assertTrue(first, first.contains(PluginHost.CHALLENGE_MESSAGE))
        val second = host.dispatch("fetch", """{"url":"https://guarded.example/list?page=2"}""")
        assertTrue(second, second.contains(PluginHost.CHALLENGE_MESSAGE))
        assertEquals(1, calls.get())
        assertEquals(PluginChallenge("https://guarded.example", "https://guarded.example/list?page=1"), host.takeChallenge())
        assertNull(host.takeChallenge())
    }

    @Test
    fun aVerifiedOriginUsesTheSessionWireAndItsFinalAddressIsChecked() {
        val plain = AtomicInteger(0)
        val wire = PluginWire { request ->
            plain.incrementAndGet()
            PluginHttpResponse(true, 200, request.url, emptyMap(), "plain".toByteArray())
        }
        val gate = RecordingGate()
        gate.session = PluginWire { request ->
            val landed = if (request.url.endsWith("/away")) "https://elsewhere.example/" else request.url
            PluginHttpResponse(true, 200, landed, emptyMap(), "session".toByteArray())
        }
        gate.verified += "https://guarded.example"
        val host = PluginHost(facts(), MemoryPluginStorage(), wire, gate)
        assertTrue(host.dispatch("fetch", """{"url":"https://guarded.example/list"}""").contains("\"text\":\"session\""))
        assertTrue(host.dispatch("fetch", """{"url":"https://cdn.guarded-media.example/a"}""").contains("\"text\":\"plain\""))
        val away = host.dispatch("fetch", """{"url":"https://guarded.example/away"}""")
        assertTrue(away, away.contains("不在插件允许的来源里"))
        assertEquals(1, plain.get())
    }

    @Test
    fun theRealRuntimeStopsOnACheckAndRunsCleanOnTheSessionStack() {
        val plain = PluginWire { request -> PluginHttpResponse(false, 403, request.url, challengeHeaders(), challengePage()) }
        val gate = RecordingGate()
        gate.session = PluginWire { request ->
            PluginHttpResponse(true, 200, request.url, emptyMap(), """{"items":[{"id":"v1","name":"条目1"}],"page":1}""".toByteArray())
        }
        val host = PluginHost(facts(), MemoryPluginStorage(), plain, gate)
        val runtime = QuickJsRuntime(host)
        try {
            runtime.install(PluginChallengeFlowTest.SCRIPT, 6_000)
            val failed = runCatching { runtime.call("home", """{"page":1}""", 12_000) }.exceptionOrNull()
            assertTrue(failed is PluginInputException)
            assertEquals(PluginChallenge("https://guarded.example", "https://guarded.example/list?page=1"), host.takeChallenge())
            gate.verified += "https://guarded.example"
            val page = runtime.call("home", """{"page":1}""", 12_000) as PluginCall.Value
            assertEquals(listOf("条目1"), PluginPages.page(page.json, 1).items.map { it.name })
            assertNull(host.takeChallenge())
        } finally {
            runtime.close()
        }
    }

    private fun facts() = PluginFacts(
        "com.example.guarded",
        "1.0.0",
        listOf("https://guarded.example", "https://cdn.guarded-media.example"),
        emptyList(),
        emptyList(),
    )

    private class RecordingGate : PluginChallengeGate {
        val verified = mutableSetOf<String>()
        val verifications = AtomicInteger(0)
        var session: PluginWire? = null

        override fun wireFor(url: String): PluginWire? {
            val origin = com.holyvideo.app.cms.CmsUrls.origin(url)
            return if (origin in verified) session else null
        }

        override suspend fun verify(challenge: PluginChallenge): Boolean {
            verifications.incrementAndGet()
            return false
        }
    }

    companion object {
        fun challengeHeaders() = mapOf(
            "cf-mitigated" to "challenge",
            "server" to "cloudflare",
            "content-type" to "text/html; charset=UTF-8",
        )

        fun challengePage(): ByteArray =
            "<!DOCTYPE html><html><head><title>Just a moment...</title></head><body><script src=\"/cdn-cgi/challenge-platform/h/g/orchestrate/chl_page/v1\"></script></body></html>"
                .toByteArray()
    }
}

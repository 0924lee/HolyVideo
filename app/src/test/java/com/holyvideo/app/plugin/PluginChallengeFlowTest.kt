package com.holyvideo.app.plugin

import androidx.room.Room
import com.holyvideo.app.cms.CmsUrls
import com.holyvideo.app.data.HolyVideoDatabase
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The whole plugin path, with the real QuickJS runtime and fake wires on both stacks. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class)
class PluginChallengeFlowTest {
    @Test
    fun aChallengedPageLoadsAfterTheUserPassesAndLaterPagesStayOnTheSessionStack() = runBlocking {
        val sites = Sites()
        sites.plainChallenges = true
        val gate = UserGate(sites)
        withRepository(sites, gate) { plugins ->
            val first = plugins.browse(CATALOG, null, 1, force = true)
            assertEquals(listOf("条目1"), first.items.map { it.name })
            assertEquals(1, gate.asked.get())
            assertEquals(listOf("https://guarded.example/list?page=1"), gate.pages)
            assertEquals(1, sites.plain.get())

            val second = plugins.browse(CATALOG, null, 2, force = true)
            assertEquals(listOf("条目2"), second.items.map { it.name })
            assertEquals(1, gate.asked.get())
            assertEquals(1, sites.plain.get())

            val url = plugins.resolvePlayback(CATALOG, "v1", "1")
            assertEquals("https://media.example/v1/playlist.m3u8", url)
            assertEquals(1, sites.plain.get())
            assertEquals(3, sites.session.get())
        }
    }

    @Test
    fun aCheckRaisedAgainMidSessionIsAnsweredAndTheSameCallResumes() = runBlocking {
        val sites = Sites()
        sites.plainChallenges = true
        val gate = UserGate(sites)
        withRepository(sites, gate) { plugins ->
            plugins.browse(CATALOG, null, 1, force = true)
            sites.sessionChallengesLeft.set(1)
            val page = plugins.browse(CATALOG, null, 3, force = true)
            assertEquals(listOf("条目3"), page.items.map { it.name })
            assertEquals(2, gate.asked.get())
            val playback = plugins.resolvePlayback(CATALOG, "v9", "1")
            assertEquals("https://media.example/v9/playlist.m3u8", playback)
            assertEquals(2, gate.asked.get())
        }
    }

    @Test
    fun aScriptThatSwallowsTheFailureIsStillRetriedAfterTheCheck() = runBlocking {
        val sites = Sites()
        sites.plainChallenges = true
        val gate = UserGate(sites)
        withRepository(sites, gate, code = SWALLOWING) { plugins ->
            val page = plugins.browse(CATALOG, null, 1, force = true)
            assertEquals(listOf("条目1"), page.items.map { it.name })
            assertEquals(1, gate.asked.get())
        }
    }

    @Test
    fun cancellingTheCheckFailsWithAMessageAndKeepsTheSourceUsable() = runBlocking {
        val sites = Sites()
        sites.plainChallenges = true
        val gate = UserGate(sites, answer = false)
        withRepository(sites, gate) { plugins ->
            val error = runCatching { plugins.browse(CATALOG, null, 1, force = true) }.exceptionOrNull()
            assertTrue(error is PluginInputException)
            assertTrue(error?.message.orEmpty(), error?.message.orEmpty().contains("人机验证"))
            assertEquals(1, gate.asked.get())
            assertEquals(1, sites.plain.get())

            gate.answer = true
            val page = plugins.browse(CATALOG, null, 1, force = true)
            assertEquals(listOf("条目1"), page.items.map { it.name })
            assertEquals(2, gate.asked.get())
        }
    }

    @Test
    fun aSiteThatKeepsChallengingStopsAfterAFewRounds() = runBlocking {
        val sites = Sites()
        sites.plainChallenges = true
        sites.sessionChallengesLeft.set(Int.MAX_VALUE)
        val gate = UserGate(sites)
        withRepository(sites, gate) { plugins ->
            val error = runCatching { plugins.browse(CATALOG, null, 1, force = true) }.exceptionOrNull()
            assertTrue(error?.message.orEmpty(), error?.message.orEmpty().contains("仍在拦截"))
            assertEquals(PluginRepository.CHALLENGE_ROUNDS, gate.asked.get())
        }
    }

    @Test
    fun parallelCallsHeldByTheCheckBothResumeOnceItIsPassed() = runBlocking {
        val sites = Sites()
        sites.plainChallenges = true
        val release = CompletableDeferred<Boolean>()
        val gate = UserGate(sites, hold = release)
        withRepository(sites, gate) { plugins ->
            val one = async { plugins.browse(CATALOG, null, 1, force = true) }
            val two = async { plugins.browse(CATALOG, null, 2, force = true) }
            withTimeout(10_000) { while (gate.asked.get() < 2) kotlinx.coroutines.delay(10) }
            release.complete(true)
            assertEquals(listOf("条目1"), one.await().items.map { it.name })
            assertEquals(listOf("条目2"), two.await().items.map { it.name })
        }
    }

    @Test
    fun aSourceThatIsNeverChallengedNeverAsksOrLeavesItsWire() = runBlocking {
        val sites = Sites()
        val gate = UserGate(sites)
        withRepository(sites, gate) { plugins ->
            assertEquals(listOf("条目1"), plugins.browse(CATALOG, null, 1, force = true).items.map { it.name })
            assertEquals("https://media.example/v1/playlist.m3u8", plugins.resolvePlayback(CATALOG, "v1", "1"))
            assertEquals(0, gate.asked.get())
            assertEquals(0, sites.session.get())
            assertEquals(2, sites.plain.get())
            assertTrue(sites.plainHeaders.all { it == mapOf("Accept" to "text/html") })
        }
        val off = Sites()
        withRepository(off, PluginChallengeGate.Off) { plugins ->
            off.plainChallenges = true
            val error = runCatching { plugins.browse(CATALOG, null, 1, force = true) }.exceptionOrNull()
            assertTrue(error?.message.orEmpty(), error?.message.orEmpty().contains("403"))
            assertEquals(0, off.session.get())
        }
    }

    private suspend fun withRepository(
        sites: Sites,
        gate: PluginChallengeGate,
        code: String = SCRIPT,
        block: suspend (PluginRepository) -> Unit,
    ) {
        val context = RuntimeEnvironment.getApplication()
        val db = Room.inMemoryDatabaseBuilder(context, HolyVideoDatabase::class.java).build()
        try {
            val plugins = PluginRepository(context, db, sites.plainWire, gate) { host -> QuickJsRuntime(host) }
            plugins.install(listOf(PluginPackageParser.parse(packageJson(code))), "")
            try {
                block(plugins)
            } finally {
                plugins.delete(CATALOG)
            }
        } finally {
            db.close()
        }
    }

    /** The default stack is refused by the site; the session stack works once the user has passed. */
    private class Sites {
        @Volatile var plainChallenges = false
        val plain = AtomicInteger(0)
        val session = AtomicInteger(0)
        val sessionChallengesLeft = AtomicInteger(0)
        val plainHeaders: MutableList<Map<String, String>> = Collections.synchronizedList(mutableListOf())

        val plainWire = PluginWire { request ->
            plain.incrementAndGet()
            plainHeaders += request.headers
            if (plainChallenges) challenge(request) else content(request)
        }

        val sessionWire = PluginWire { request ->
            session.incrementAndGet()
            if (sessionChallengesLeft.getAndUpdate { if (it > 0) it - 1 else it } > 0) challenge(request) else content(request)
        }

        private fun challenge(request: PluginHttpRequest) = PluginHttpResponse(
            false,
            403,
            request.url,
            PluginChallengeTest.challengeHeaders(),
            PluginChallengeTest.challengePage(),
        )

        private fun content(request: PluginHttpRequest): PluginHttpResponse {
            val path = request.url.substringAfter("https://guarded.example")
            val body = when {
                path.startsWith("/list") -> {
                    val page = path.substringAfter("page=").toInt()
                    """{"items":[{"id":"v$page","name":"条目$page"}],"page":$page,"pagecount":9}"""
                }
                path.startsWith("/v/") -> """{"url":"https://media.example/${path.removePrefix("/v/")}/playlist.m3u8"}"""
                else -> "{}"
            }
            return PluginHttpResponse(true, 200, request.url, emptyMap(), body.toByteArray())
        }
    }

    /** Stands in for the user answering the check page. */
    private class UserGate(
        private val sites: Sites,
        @Volatile var answer: Boolean = true,
        private val hold: CompletableDeferred<Boolean>? = null,
    ) : PluginChallengeGate {
        val asked = AtomicInteger(0)
        val pages: MutableList<String> = Collections.synchronizedList(mutableListOf())
        private val passed = Collections.synchronizedSet(mutableSetOf<String>())

        override fun wireFor(url: String): PluginWire? = if (CmsUrls.origin(url) in passed) sites.sessionWire else null

        override suspend fun verify(challenge: PluginChallenge): Boolean {
            asked.incrementAndGet()
            pages += challenge.pageUrl
            val ok = hold?.await() ?: answer
            if (ok) passed += challenge.origin
            return ok
        }
    }

    companion object {
        const val CATALOG = "plugin.com.example.guarded"

        val SCRIPT = """
            module.exports = {
              home: function(args) {
                var r = host.fetch({ url: host.info.baseUrl + '/list?page=' + args.page, headers: { Accept: 'text/html' } });
                if (!r.ok) throw new Error('HTTP ' + r.status);
                return JSON.parse(r.text);
              },
              playback: function(args) {
                var r = host.fetch({ url: 'https://guarded.example/v/' + args.id, headers: { Accept: 'text/html' } });
                if (!r.ok) throw new Error('HTTP ' + r.status);
                return { url: JSON.parse(r.text).url };
              }
            };
        """.trimIndent()

        val SWALLOWING = """
            module.exports = {
              home: function(args) {
                try {
                  var r = host.fetch({ url: host.info.baseUrl + '/list?page=' + args.page });
                  return JSON.parse(r.text);
                } catch (e) {
                  return { items: [], page: args.page, pagecount: 0 };
                }
              }
            };
        """.trimIndent()

        fun packageJson(code: String): String {
            val quoted = kotlinx.serialization.json.JsonPrimitive(code).toString()
            return """
                {
                  "schemaVersion": 1,
                  "manifest": {
                    "id": "com.example.guarded",
                    "name": "验证样例",
                    "version": "1.0.0",
                    "apiVersion": "1",
                    "runtime": {"kind": "quickjs", "entry": "inline"},
                    "network": {"origins": ["https://guarded.example"], "mediaOrigins": ["https://media.example"]},
                    "capabilities": {"home": true}
                  },
                  "code": $quoted,
                  "updateUrls": []
                }
            """.trimIndent()
        }
    }
}

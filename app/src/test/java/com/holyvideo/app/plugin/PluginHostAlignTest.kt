package com.holyvideo.app.plugin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Host gaps vs hghubx public plugin contract: second-arg host, this binding,
 * auth token, fetchAsync, browserFetch, cover_fallbacks.
 */
class PluginHostAlignTest {
    @Test
    fun secondArgHostAndGlobalOnlyBothWork() {
        assumeTrue("native QuickJS missing", QuickJsNative.ensureLoaded())
        val runtime = runtime()
        try {
            runtime.install(
                """
                module.exports = {
                  withHost: function(args, host) {
                    if (!host || typeof host.fetch !== 'function') throw new Error('second host missing');
                    return { ok: true, via: 'second', page: args.page || 0 };
                  },
                  globalOnly: function(args) {
                    if (typeof host === 'undefined' || typeof host.fetch !== 'function') throw new Error('global host missing');
                    return { ok: true, via: 'global', page: args.page || 0 };
                  }
                };
                """.trimIndent(),
                6_000,
            )
            val second = json(runtime.call("withHost", """{"page":2}""", 12_000))
            assertTrue(second, second.contains("\"via\":\"second\"") || second.contains("\"via\": \"second\""))
            val global = json(runtime.call("globalOnly", """{"page":3}""", 12_000))
            assertTrue(global, global.contains("global"))
        } finally {
            runtime.close()
        }
    }

    @Test
    fun thisBindsToExports() {
        assumeTrue("native QuickJS missing", QuickJsNative.ensureLoaded())
        val runtime = runtime()
        try {
            runtime.install(
                """
                module.exports = {
                  helper: function() { return 'from-this'; },
                  home: function() {
                    if (typeof this.helper !== 'function') throw new Error('this not bound');
                    return { label: this.helper() };
                  }
                };
                """.trimIndent(),
                6_000,
            )
            val body = json(runtime.call("home", "{}", 12_000))
            assertTrue(body, body.contains("from-this"))
        } finally {
            runtime.close()
        }
    }

    @Test
    fun authTokenRoundTripThroughHost() {
        assumeTrue("native QuickJS missing", QuickJsNative.ensureLoaded())
        val host = PluginHost(
            PluginFacts("com.example.source", "1.0.0", listOf("https://example.com"), emptyList(), emptyList()),
            MemoryPluginStorage(),
            PluginWire { PluginHttpResponse(true, 200, it.url, emptyMap(), ByteArray(0)) },
        )
        host.authToken = """{"v":1,"cookies":{"sid":"abc"}}"""
        val runtime = QuickJsRuntime(host)
        try {
            runtime.install(
                """
                module.exports = {
                  me: function() {
                    return { token: host.auth.token };
                  },
                  login: function() {
                    return { token: 'saved-token', user: { id: 1, name: '示例' } };
                  }
                };
                """.trimIndent(),
                6_000,
            )
            val me = json(runtime.call("me", "{}", 12_000))
            assertTrue(me, me.contains("sid"))
            assertEquals("""{"v":1,"cookies":{"sid":"abc"}}""", host.authToken)
            // login return is not auto-captured at runtime layer; repository does that.
            val login = json(runtime.call("login", "{}", 12_000))
            assertTrue(login, login.contains("saved-token"))
        } finally {
            runtime.close()
        }
    }

    @Test
    fun fetchAsyncReturnsRealPromiseWithoutCopyingFieldsOntoIt() {
        assumeTrue("native QuickJS missing", QuickJsNative.ensureLoaded())
        val host = PluginHost(
            PluginFacts("com.example.source", "1.0.0", listOf("https://example.com"), emptyList(), emptyList()),
            MemoryPluginStorage(),
            PluginWire {
                PluginHttpResponse(true, 200, it.url, mapOf("content-type" to "application/json"), """{"n":1}""".toByteArray())
            },
        )
        val runtime = QuickJsRuntime(host)
        try {
            runtime.install(
                """
                module.exports = {
                  pull: async function() {
                    var p = host.fetchAsync({ url: 'https://example.com/a' });
                    if (!p || typeof p.then !== 'function') throw new Error('fetchAsync not a Promise');
                    if (typeof p.status === 'number') throw new Error('fetchAsync should not copy status onto Promise');
                    var r = await p;
                    if (r.status !== 200) throw new Error('bad status');
                    return { text: r.text, status: r.status };
                  },
                  syncStillWorks: function() {
                    var r = host.fetch({ url: 'https://example.com/b' });
                    if (r.status !== 200) throw new Error('sync fetch broken');
                    return { status: r.status, text: r.text };
                  }
                };
                """.trimIndent(),
                6_000,
            )
            val asyncBody = json(runtime.call("pull", "{}", 12_000))
            assertTrue(asyncBody, asyncBody.contains("\"status\":200") || asyncBody.contains("status\":200"))
            assertTrue(asyncBody, asyncBody.contains("text") && asyncBody.contains("n"))
            val syncBody = json(runtime.call("syncStillWorks", "{}", 12_000))
            assertTrue(syncBody, syncBody.contains("200"))
        } finally {
            runtime.close()
        }
    }

    @Test
    fun browserFetchGetWorksAndRejectsPost() {
        assumeTrue("native QuickJS missing", QuickJsNative.ensureLoaded())
        val host = PluginHost(
            PluginFacts("com.example.source", "1.0.0", listOf("https://example.com"), emptyList(), emptyList()),
            MemoryPluginStorage(),
            PluginWire {
                PluginHttpResponse(true, 200, it.url, emptyMap(), "<html>ok</html>".toByteArray())
            },
        )
        val runtime = QuickJsRuntime(host)
        try {
            runtime.install(
                """
                module.exports = {
                  page: function() {
                    var r = host.browserFetch({ url: 'https://example.com/p', waitMs: 10, render: true });
                    if (r.status !== 200) throw new Error('browserFetch failed');
                    return { text: r.text };
                  },
                  bad: function() {
                    return host.browserFetch({ url: 'https://example.com/p', method: 'POST' });
                  }
                };
                """.trimIndent(),
                6_000,
            )
            val page = json(runtime.call("page", "{}", 12_000))
            assertTrue(page, page.contains("ok"))
            val error = runCatching { runtime.call("bad", "{}", 12_000) }.exceptionOrNull()?.message.orEmpty()
            assertTrue(error, error.contains("GET") || error.contains("browserFetch") || error.contains("脚本"))
        } finally {
            runtime.close()
        }
    }

    @Test
    fun coverFallbacksAreReadIntoPics() {
        val page = PluginPages.page(
            """{"items":[{"id":"1","title":"示例","cover":"https://cdn.example/a.jpg","cover_fallbacks":["https://cdn.example/b.jpg","https://cdn.example/c.jpg"]}]}""",
            1,
        )
        assertEquals("https://cdn.example/a.jpg", page.items.single().pic)
        assertEquals(
            listOf("https://cdn.example/a.jpg", "https://cdn.example/b.jpg", "https://cdn.example/c.jpg"),
            page.items.single().pics,
        )
    }

    @Test
    fun repositoryRememberAuthPersistsTokenForNextHost() {
        val storage = MemoryPluginStorage()
        val host = PluginHost(
            PluginFacts("com.example.source", "1.0.0", listOf("https://example.com"), emptyList(), emptyList()),
            storage,
            PluginWire { PluginHttpResponse(true, 200, it.url, emptyMap(), ByteArray(0)) },
        )
        // Simulate what PluginRepository.rememberAuth writes.
        val token = """{"v":1,"cookies":{"sid":"x"}}"""
        host.authToken = token
        storage.set("__hv.session.token", token)
        val restored = PluginHost(
            PluginFacts("com.example.source", "1.0.0", listOf("https://example.com"), emptyList(), emptyList()),
            storage,
            PluginWire { PluginHttpResponse(true, 200, it.url, emptyMap(), ByteArray(0)) },
        ).also { it.authToken = storage.get("__hv.session.token").orEmpty() }
        assertEquals(token, restored.authToken)
        val auth = restored.dispatch("auth", "{}")
        assertTrue(auth, auth.contains("sid"))
    }

    private fun runtime(): QuickJsRuntime {
        return QuickJsRuntime(
            PluginHost(
                PluginFacts("com.example.source", "1.0.0", listOf("https://example.com"), listOf("https://cdn.example"), emptyList()),
                MemoryPluginStorage(),
                PluginWire { PluginHttpResponse(true, 200, it.url, emptyMap(), "ok".toByteArray()) },
            ),
        )
    }

    private fun json(call: PluginCall): String = when (call) {
        is PluginCall.Value -> call.json
        is PluginCall.Missing -> error("missing method")
    }
}

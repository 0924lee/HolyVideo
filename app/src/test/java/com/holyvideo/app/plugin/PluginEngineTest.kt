package com.holyvideo.app.plugin

import java.util.concurrent.CountDownLatch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginEngineTest {
    @Test
    fun scriptHomeSearchDetailPlaybackLinesAndMirrors() {
        val wire = PluginWire { request ->
            PluginHttpResponse(true, 200, request.url, emptyMap(), "<em>示例</em>".toByteArray())
        }
        val host = PluginHost(
            PluginFacts("com.example.source", "1.0.0", listOf("https://example.com"), listOf("https://cdn.example"), emptyList()),
            MemoryPluginStorage(),
            wire,
        )
        val runtime = QuickJsRuntime(host)
        try {
            runtime.install(script(), 6_000)
            val home = json(runtime.call("home", """{"page":1}""", 12_000))
            assertEquals("示例条目", PluginPages.page(home, 1).items.single().name)
            val searched = PluginPages.page(json(runtime.call("search", """{"q":"关键词"}""", 12_000)), 1)
            assertEquals("关键词", searched.items.single().name)
            val detail = PluginPages.detail(json(runtime.call("detail", """{"id":"demo"}""", 12_000)), "demo")
            assertEquals("标签", detail.tags.single())
            assertEquals("相关", detail.related.single().name)
            assertEquals("1", detail.lines.single().episodes.single().token)
            val playback = PluginPages.playbackUrl(json(runtime.call("playback", """{"id":"demo","ep":"1"}""", 12_000)))
            assertEquals("https://cdn.example/a.m3u8", playback)
            val mirrors = PluginPages.mirrors(json(runtime.call("discoverMirrors", "{}", 12_000)))
            assertEquals("https://cdn.example/mirror", mirrors.single().second)
            val probe = json(runtime.call("probeLine", """{"baseUrl":"https://example.com"}""", 12_000))
            assertTrue(probe.contains("example.com"))
            val fetched = json(runtime.call("pull", "{}", 12_000))
            assertTrue(fetched.contains("示例"))
        } finally {
            runtime.close()
        }
    }

    @Test
    fun initReadsInfoFieldsAndKeepsItsOwnError() {
        val runtime = runtime()
        try {
            runtime.install(
                """
                module.exports = {
                  init: function() {
                    var base = host.info.baseUrl || (host.info.origins && host.info.origins[0]) || '';
                    if (!base) throw new Error('未配置可用线路地址');
                    if (typeof host.auth.token !== 'string') throw new Error('登录态字段缺失');
                    return { ok: true, base: base };
                  }
                };
                """.trimIndent(),
                6_000,
            )
            val ready = json(runtime.call("init", "{}", 6_000))
            assertTrue(ready.contains("https://example.com"))
        } finally {
            runtime.close()
        }
        val failing = runtime()
        try {
            failing.install("module.exports = { init: function() { throw new Error('示例原因'); } };", 6_000)
            val error = runCatching { failing.call("init", "{}", 6_000) }.exceptionOrNull()
            val message = error?.message.orEmpty()
            assertTrue(message, message.contains("示例原因"))
            assertFalse(message, message == "脚本出错。")
        } finally {
            failing.close()
        }
    }

    @Test
    fun hostShapesRoundTripWithoutSwallowing() {
        val runtime = runtime()
        try {
            runtime.install(
                """
                module.exports = {
                  check: function() {
                    var nodes = host.htmlQuery('<a href="/v/1">示例</a>', 'a');
                    if (!nodes.length || nodes[0].attrs.href !== '/v/1') throw new Error('选择结果不是列表');
                    var encoded = host.crypto.base64Encode('示例');
                    if (host.crypto.base64Decode(encoded.b64) !== '示例') throw new Error('编码往返失败');
                    var kp = host.crypto.ecdhP256Create();
                    var nonce = host.crypto.base64Encode('012345678901').b64;
                    var keys = host.crypto.ecdhP256Derive(kp.handle, kp.publicKeyB64Url, encoded.b64, ['left', 'right']);
                    var enc = host.crypto.aes256GcmEncrypt({ keyB64: keys[0], nonceB64: nonce, plaintextUtf8: '示例明文', aadUtf8: 'aad' });
                    var dec = host.crypto.aes256GcmDecrypt({ keyB64: keys[0], nonceB64: nonce, ciphertextB64Url: enc.ciphertextB64Url, aadUtf8: 'aad' });
                    if (dec.plaintextUtf8 !== '示例明文') throw new Error('加密往返失败');
                    return { ok: true };
                  }
                };
                """.trimIndent(),
                6_000,
            )
            assertTrue(json(runtime.call("check", "{}", 6_000)).contains("true"))
            val missing = runCatching {
                runtime.install("module.exports = { boom: function() { return host.missing(); } };", 6_000)
                runtime.call("boom", "{}", 6_000)
            }.exceptionOrNull()?.message.orEmpty()
            assertTrue(missing, missing.contains("方法") || missing.contains("脚本"))
            assertFalse(missing, missing == "脚本出错。")
        } finally {
            runtime.close()
        }
    }

    @Test
    fun aRuntimeMovedToAnotherThreadDoesNotReportAFalseStackOverflow() {
        val holder = java.util.concurrent.atomic.AtomicReference<QuickJsRuntime>()
        val parked = CountDownLatch(1)
        val callFromParked = CountDownLatch(1)
        val failures = mutableListOf<String>()
        val parkedThread = Thread({
            parked.countDown()
            if (callFromParked.await(8, java.util.concurrent.TimeUnit.SECONDS)) {
                val runtime = holder.get()
                if (runtime != null) synchronized(failures) { failures += callPing(runtime, 200, "200") }
            }
        }, "qjs-parked")
        parkedThread.start()
        assertTrue(parked.await(8, java.util.concurrent.TimeUnit.SECONDS))
        val openerReady = CountDownLatch(1)
        val runDeep = CountDownLatch(1)
        val deepDone = CountDownLatch(1)
        val deepMessage = java.util.concurrent.atomic.AtomicReference("")
        val opener = Thread({
            val runtime = runtime()
            runtime.install(
                """
                module.exports = {
                  ping: function(args) {
                    function dive(n) { return n <= 0 ? 0 : dive(n - 1) + 1; }
                    return dive(args.n);
                  }
                };
                """.trimIndent(),
                6_000,
            )
            holder.set(runtime)
            openerReady.countDown()
            if (runDeep.await(8, java.util.concurrent.TimeUnit.SECONDS)) {
                deepMessage.set(runCatching { runtime.call("ping", """{"n":20000}""", 6_000) }.exceptionOrNull()?.message.orEmpty())
                deepDone.countDown()
            }
            runtime.close()
        }, "qjs-open")
        opener.start()
        assertTrue(openerReady.await(8, java.util.concurrent.TimeUnit.SECONDS))
        callFromParked.countDown()
        parkedThread.join(8_000)
        repeat(4) { index ->
            val caller = Thread({
                val runtime = holder.get()
                if (runtime != null) synchronized(failures) { failures += callPing(runtime, 200, "200") }
            }, "qjs-call-$index")
            caller.start()
            caller.join(8_000)
        }
        runDeep.countDown()
        assertTrue(deepDone.await(8, java.util.concurrent.TimeUnit.SECONDS))
        opener.join(8_000)
        assertEquals(listOf("", "", "", "", ""), failures)
        assertTrue(deepMessage.get(), deepMessage.get().contains("Maximum call stack size exceeded"))
    }

    @Test
    fun pagesReadPaginationEpisodeNumberAndDescription() {
        val page = PluginPages.page("""{"items":[{"id":"1","title":"示例","description":"简介"}],"pagination":{"page":2,"pages":4,"total":9}}""", 1)
        assertEquals("示例", page.items.single().name)
        assertEquals("简介", page.items.single().blurb)
        assertEquals(2, page.page)
        assertEquals(4, page.pageCount)
        assertEquals(9, page.total)
        val detail = PluginPages.detail("""{"id":"1","title":"示例","description":"简介","episodes":[{"title":"第一集","ep_num":3}]}""", "1")
        assertEquals("简介", detail.item.blurb)
        assertEquals("3", detail.lines.single().episodes.single().token)
        val playback = PluginPages.playbackUrl("""{"streams":{"main":"https://cdn.example/a.m3u8"}}""")
        assertEquals("https://cdn.example/a.m3u8", playback)
    }

    private fun runtime(): QuickJsRuntime {
        return QuickJsRuntime(
            PluginHost(
                PluginFacts("com.example.source", "1.0.0", listOf("https://example.com"), listOf("https://cdn.example"), listOf("https://publish.example")),
                MemoryPluginStorage(),
                PluginWire { PluginHttpResponse(true, 200, it.url, emptyMap(), ByteArray(0)) },
            ),
        )
    }

    private fun callPing(runtime: QuickJsRuntime, depth: Int, expected: String): String {
        return try {
            val body = json(runtime.call("ping", """{"n":$depth}""", 6_000)).trim()
            if (body == expected) "" else body
        } catch (error: Throwable) {
            error.message ?: error.toString()
        }
    }

    private fun json(call: PluginCall): String = (call as PluginCall.Value).json

    private fun script(): String = """
        module.exports = {
          init: function() { host.storage.set('ready', '1'); return {ok:true}; },
          home: function() { return {items:[{id:'demo', name:'示例条目', type:'剧情', area:'示例'}], page:1, pagecount:1}; },
          search: function(args) { return {items:[{id:'s', name:args.q}], page:1, pagecount:1}; },
          detail: function(args) { return {id:args.id, name:'详情', tags:['标签'], lines:[{name:'线路甲', episodes:[{name:'第1集', ep:'1'}]}], related:[{id:'r', name:'相关'}]}; },
          playback: function() { return {streams:{main:'https://cdn.example/a.m3u8', hevc:''}}; },
          discoverMirrors: function() { return {mirrors:[{name:'镜像甲', url:'https://cdn.example/mirror'}]}; },
          probeLine: function(args) { return {ok:true, baseUrl:args.baseUrl}; },
          pull: function() { return host.fetch({url:'https://example.com/page'}); }
        };
    """.trimIndent()
}

package com.holyvideo.app.plugin

import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class QuickJsBridgeLoopTest {
    @Test
    fun manyHostBridgeCallsInOneInvokeStayStableAcrossRepeatedCalls() {
        assumeTrue("native QuickJS missing", QuickJsNative.ensureLoaded())
        val host = PluginHost(
            PluginFacts("com.example.loop", "1.0.0", listOf("https://example.com"), emptyList(), emptyList()),
            MemoryPluginStorage(),
            PluginWire { PluginHttpResponse(true, 200, it.url, emptyMap(), ByteArray(0)) },
        )
        val runtime = QuickJsRuntime(host)
        try {
            runtime.install(
                """
                module.exports = {
                  burst: function() {
                    var last = '';
                    for (var i = 0; i < 400; i++) {
                      last = host.crypto.sha256Hex('value-' + i);
                      host.htmlQuery('<ul><li data-i="' + i + '">x</li></ul>', 'li');
                    }
                    return { count: 400, last: last };
                  }
                };
                """.trimIndent(),
                6_000,
            )
            repeat(3) { round ->
                val call = runtime.call("burst", "{}", 20_000)
                val body = (call as? PluginCall.Value)?.json ?: error("missing result in round $round")
                assertTrue(body, body.contains("400"))
                assertTrue(body, body.contains("last"))
            }
        } finally {
            runtime.close()
        }
    }
}

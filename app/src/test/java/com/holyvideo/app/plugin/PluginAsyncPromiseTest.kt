package com.holyvideo.app.plugin

import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class PluginAsyncPromiseTest {
    @Test
    fun asyncMethodResolvesInsideDeadline() {
        assumeTrue("native QuickJS missing", QuickJsNative.ensureLoaded())
        val host = PluginHost(
            PluginFacts("com.example.source", "1.0.0", listOf("https://example.com"), emptyList(), emptyList()),
            MemoryPluginStorage(),
            PluginWire { PluginHttpResponse(true, 200, it.url, emptyMap(), ByteArray(0)) },
        )
        val runtime = QuickJsRuntime(host)
        try {
            runtime.install(
                """
                module.exports = {
                  home: async function() {
                    return { page: 1, pagecount: 1, total: 1, list: [{ vod_id: '1', vod_name: '异步条目' }] };
                  }
                };
                """.trimIndent(),
                6_000,
            )
            val json = when (val call = runtime.call("home", "{}", 12_000)) {
                is PluginCall.Value -> call.json
                is PluginCall.Missing -> error("missing")
            }
            assertTrue(json, json.contains("异步条目"))
        } finally {
            runtime.close()
        }
    }
}

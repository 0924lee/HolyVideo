package com.holyvideo.app.plugin

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class PluginBrowserFetchTest {
    @Test
    fun renderBrowserFetchUsesEngineInsteadOfPlainWire() {
        assumeTrue("native QuickJS missing", QuickJsNative.ensureLoaded())
        val engine = object : PluginBrowserEngine {
            override fun load(request: PluginBrowserRequest): PluginHttpResponse {
                assertTrue(request.waitForSelector.orEmpty().contains("module"))
                return PluginHttpResponse(
                    true,
                    200,
                    request.url,
                    mapOf("content-type" to "text/html"),
                    """<html><body><a class="module-poster-item" href="/v/demo.html">演示</a></body></html>""".toByteArray(),
                )
            }
        }
        val plain = PluginWire { error("plain wire must not run for render browserFetch") }
        val host = PluginHost(
            PluginFacts("me.kankanya.video", "1.4.0", listOf("https://www.kankanya.pro"), emptyList(), emptyList()),
            MemoryPluginStorage(),
            plain,
            browser = engine,
        )
        val runtime = QuickJsRuntime(host)
        try {
            runtime.install(
                """
                module.exports = {
                  home: function() {
                    var r = host.browserFetch({
                      url: "https://www.kankanya.pro/",
                      waitForSelector: ".module, .main, .header",
                      timeoutMs: 18000,
                      render: true,
                      interactive: true
                    });
                    if (!r || !r.ok) throw new Error("browserFetch failed");
                    return { text: String(r.text || ""), status: r.status };
                  }
                };
                """.trimIndent(),
                6_000,
            )
            val page = when (val call = runtime.call("home", "{}", 45_000)) {
                is PluginCall.Value -> call.json
                is PluginCall.Missing -> error("missing")
            }
            assertTrue(page, page.contains("module-poster-item"))
            assertFalse(page, page.contains("人机验证"))
        } finally {
            runtime.close()
        }
    }
}

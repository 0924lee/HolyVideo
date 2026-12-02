package com.holyvideo.app.plugin

import org.junit.Assert.assertEquals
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

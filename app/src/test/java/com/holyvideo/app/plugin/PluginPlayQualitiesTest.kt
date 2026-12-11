package com.holyvideo.app.plugin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginPlayQualitiesTest {
    @Test
    fun qualitiesBackfillWhenVideoUrlMissing() {
        val json = """
{"title":"t","qualities":[
{"id":"auto","label":"Auto","url":"https://cdn.example/auto.m3u8","auto":true},
{"id":"1080","label":"1080p","url":"https://cdn.example/1080.mp4","default":true}
]}
""".trimIndent()
        val parsed = PluginPlayInfo.parse(json)
        assertEquals("https://cdn.example/1080.mp4", parsed.url)
        assertEquals(2, parsed.qualities.size)
    }

    @Test
    fun inlinePlaylistRegistersMemoryUrl() {
        PluginInlinePlaylists.clear()
        val playlist = "#EXTM3U\n#EXTINF:1,\nseg0.ts\n"
        val json = "{" +
            "\"playlist\":\"" + playlist.replace("\n", "\\n") + "\"" + "," +
            "\"playlistBaseUrl\":\"https://cdn.example/play/\"" +
            "}"
        val parsed = PluginPlayInfo.parse(json, "plugin.demo")
        assertTrue(PluginInlinePlaylists.isInlineUrl(parsed.url))
        assertTrue(parsed.url.startsWith("https://cdn.example/"))
        val entry = PluginInlinePlaylists.get(parsed.url)!!
        val text = entry.body.toString(Charsets.UTF_8)
        assertTrue(text.contains("https://cdn.example/play/seg0.ts") || text.contains("seg0.ts"))
        PluginInlinePlaylists.dropSource("plugin.demo")
        assertEquals(null, PluginInlinePlaylists.get(parsed.url))
    }
}

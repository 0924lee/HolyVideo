package com.holyvideo.app.plugin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    @Test
    fun singleQualityPlaylistBecomesPlayableUrl() {
        val owner = "plugin.quality-playlist-single"
        PluginInlinePlaylists.dropSource(owner)
        val playlist = "#EXTM3U\n#EXTINF:4,\nseg/a.ts\n#EXT-X-ENDLIST"
        val json = """
{"qualities":[
{"id":"hd","label":"1080P","default":true,"playlist":${quote(playlist)},"playlistBaseUrl":"https://cdn.example/play/"}
],"playlistBaseUrl":"https://cdn.example/play/"}
""".trimIndent()
        val parsed = PluginPlayInfo.parse(json, owner)
        val quality = parsed.qualities.single()
        assertTrue(quality.url.startsWith("https://cdn.example/"))
        assertTrue(PluginInlinePlaylists.isInlineUrl(quality.url))
        assertEquals(quality.url, parsed.url)
        assertEquals(quality.url, acceptedPlaybackUrl(parsed.url))
        val body = PluginInlinePlaylists.get(quality.url)!!.body.toString(Charsets.UTF_8)
        assertTrue(body.contains("https://cdn.example/play/seg/a.ts"))
        PluginInlinePlaylists.dropSource(owner)
        assertTrue(PluginInlinePlaylists.get(quality.url) == null)
    }

    @Test
    fun qualityPlaylistUsesInlineChildrenAndDoesNotDropTier() {
        val owner = "plugin.quality-playlist-child"
        PluginInlinePlaylists.dropSource(owner)
        val master = "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1000\nvideo\n"
        val child = "#EXTM3U\n#EXTINF:4,\nseg/1.ts\n"
        val json = """
{"video_url":"https://cdn.example/master.m3u8","inlinePlaylists":{"video":${quote(child)}},
 "qualities":[
  {"id":"sd","label":"480P","url":"https://cdn.example/master.m3u8"},
  {"id":"hd","label":"1080P","playlist":${quote(master)},"playlistBaseUrl":"https://cdn.example/"}
 ]}
""".trimIndent()
        val parsed = PluginPlayInfo.parse(json, owner)
        assertEquals("https://cdn.example/master.m3u8", parsed.url)
        assertEquals(2, parsed.qualities.size)
        assertEquals("https://cdn.example/master.m3u8", parsed.qualities[0].url)
        val hd = parsed.qualities[1]
        assertTrue(PluginInlinePlaylists.isInlineUrl(hd.url))
        val body = PluginInlinePlaylists.get(hd.url)!!.body.toString(Charsets.UTF_8)
        assertTrue(body.contains(PluginInlinePlaylists.PATH_MARK))
        assertTrue(body.lines().any { it.endsWith("/video.m3u8") })
        assertFalse(body.lines().any { it.trim() == "video" })
        PluginInlinePlaylists.dropSource(owner)
    }

    @Test
    fun qualityWithoutPlaylistKeepsHttpsAddressAndNoQualitiesStaysEmpty() {
        val direct = PluginPlayInfo.parse(
            """{"qualities":[{"id":"hd","label":"1080P","url":"https://cdn.example/a.m3u8"}]}""",
        )
        assertEquals("https://cdn.example/a.m3u8", direct.url)
        assertEquals("https://cdn.example/a.m3u8", direct.qualities.single().url)
        val none = PluginPlayInfo.parse("""{"video_url":"https://cdn.example/a.m3u8"}""")
        assertTrue(none.qualities.isEmpty())
        assertEquals("https://cdn.example/a.m3u8", none.url)
    }

    private fun quote(text: String): String =
        kotlinx.serialization.json.JsonPrimitive(text).toString()
}

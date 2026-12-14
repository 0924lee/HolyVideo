package com.holyvideo.app.plugin

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.7.234, aligned with HGhubX media_referer:
 * - video_url stays the default; playlistHevc only fills the HEVC/spare slot.
 * - without video_url: playlist first, then playlistHevc.
 * - inline playlists register without an HTTPS base.
 */
class PluginPlaySelectionTest {
    private val master = "https://manifest.googlevideo.com/api/manifest/hls_variant/id/1/file/index.m3u8"
    private val top = "#EXTM3U\n#EXT-X-TARGETDURATION:5\n#EXTINF:5,\nhttps://rr1---sn-a.googlevideo.com/videoplayback?itag=313&sq=1\n#EXT-X-ENDLIST"
    private val adaptive = "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1000\nhttps://rr2---sn-b.googlevideo.com/videoplayback?itag=137\n"

    @After
    fun clear() {
        PluginInlinePlaylists.clear()
    }

    private fun json(vararg pairs: Pair<String, String>): String =
        pairs.joinToString(",", "{", "}") { (k, v) -> "\"$k\":" + kotlinx.serialization.json.JsonPrimitive(v).toString() }

    @Test
    fun videoUrlStaysDefaultWhenPlaylistHevcIsPresent() {
        val result = PluginPlayInfo.parse(
            json("video_url" to master, "playlistHevc" to top, "playlistBaseUrl" to master),
            "com.hghubx.youtube",
        )
        assertEquals(master, result.url)
        assertTrue(PluginInlinePlaylists.isInlineUrl(result.hevcUrl))
        assertTrue(PluginInlinePlaylists.get(result.hevcUrl)!!.body.toString(Charsets.UTF_8).contains("itag=313"))
    }

    @Test
    fun withoutVideoUrlPlaylistComesBeforePlaylistHevc() {
        val both = PluginPlayInfo.parse(json("playlist" to adaptive, "playlistHevc" to top), "yt")
        assertTrue(PluginInlinePlaylists.isInlineUrl(both.url))
        assertTrue(PluginInlinePlaylists.get(both.url)!!.body.toString(Charsets.UTF_8).contains("itag=137"))
        assertTrue(PluginInlinePlaylists.get(both.hevcUrl)!!.body.toString(Charsets.UTF_8).contains("itag=313"))

        val onlyHevc = PluginPlayInfo.parse(json("playlistHevc" to top), "yt")
        assertTrue(PluginInlinePlaylists.isInlineUrl(onlyHevc.url))
        assertTrue(PluginInlinePlaylists.get(onlyHevc.url)!!.body.toString(Charsets.UTF_8).contains("itag=313"))
        assertEquals("", onlyHevc.hevcUrl)
    }

    @Test
    fun streamsHevcIsASpareNotTheDefault() {
        val result = PluginPlayInfo.parse(
            """{"streams":{"main":"$master","hevc":"https://cdn.example/hevc.m3u8"}}""",
            "yt",
        )
        assertEquals(master, result.url)
        assertEquals("https://cdn.example/hevc.m3u8", result.hevcUrl)
    }

    @Test
    fun inlinePlaylistRegistersWithoutAnyBase() {
        // The adaptive YouTube path: playlist + playlistHevc + no video_url, no playlistBaseUrl.
        val result = PluginPlayInfo.parse(json("playlist" to adaptive), "yt-nobase")
        assertTrue(result.url.startsWith(PluginInlinePlaylists.DETACHED_ORIGIN + PluginInlinePlaylists.PATH_MARK))
        // acceptedPlaybackUrl no longer throws "没有可播地址。"
        assertEquals(result.url, acceptedPlaybackUrl(result.url))
        val body = PluginInlinePlaylists.get(result.url)!!.body.toString(Charsets.UTF_8)
        assertTrue(body.contains("https://rr2---sn-b.googlevideo.com/videoplayback?itag=137"))
        assertTrue(PluginInlinePlaylists.mediaHosts("yt-nobase").contains("rr2---sn-b.googlevideo.com"))
        assertFalse(PluginInlinePlaylists.mediaHosts("yt-nobase").contains("inline.holyvideo.invalid"))
    }

    @Test
    fun withoutBaseChildKeysResolveAndOtherRelativeUrisAreLeftAlone() {
        val url = PluginInlinePlaylists.register(
            sourceId = "s",
            playlist = "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\nvideo\n#EXT-X-MEDIA:TYPE=AUDIO,URI=\"audio\"\nrel/seg.m3u8",
            baseUrl = null,
            children = mapOf("video" to "#EXTM3U\nseg1.ts", "audio" to "#EXTM3U\nhttps://a.example/x.ts"),
        )
        val body = PluginInlinePlaylists.get(url)!!.body.toString(Charsets.UTF_8)
        val lines = body.lines()
        assertTrue(lines[2].startsWith(PluginInlinePlaylists.DETACHED_ORIGIN + PluginInlinePlaylists.PATH_MARK))
        assertTrue(lines[3].contains("URI=\"" + PluginInlinePlaylists.DETACHED_ORIGIN))
        assertEquals("rel/seg.m3u8", lines[4])
        assertEquals(null, PluginInlinePlaylists.get(PluginInlinePlaylists.DETACHED_ORIGIN + PluginInlinePlaylists.PATH_MARK + "x/rel/seg.m3u8"))
    }

    @Test
    fun withHttpsBaseRelativeUrisStillResolveAgainstIt() {
        val url = PluginInlinePlaylists.register("s", "#EXTM3U\nseg/1.ts", "https://cdn.example/path/index.m3u8")
        assertTrue(url.startsWith("https://cdn.example" + PluginInlinePlaylists.PATH_MARK))
        assertTrue(PluginInlinePlaylists.get(url)!!.body.toString(Charsets.UTF_8).contains("https://cdn.example/path/seg/1.ts"))
    }
}

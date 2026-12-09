package com.holyvideo.app.cms

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CmsHlsPreheatTest {
    @Test
    fun mediaPlaylistExtractsKeyMapAndFirstTwoSegments() {
        val playlist = """
            #EXTM3U
            #EXT-X-VERSION:3
            #EXT-X-KEY:METHOD=AES-128,URI="keys/1.key",IV=0x1
            #EXT-X-MAP:URI="init.mp4"
            #EXTINF:4.0,
            seg0.ts
            #EXTINF:4.0,
            seg1.ts
            #EXTINF:4.0,
            seg2.ts
        """.trimIndent()
        val targets = CmsHlsPreheat.extractTargets(
            playlist,
            "https://cdn.example/vod/index.m3u8",
            initialSegments = 2,
        )
        assertNull(targets.variantUrl)
        assertEquals(4, targets.assetUrls.size)
        assertEquals("https://cdn.example/vod/keys/1.key", targets.assetUrls[0])
        assertEquals("https://cdn.example/vod/init.mp4", targets.assetUrls[1])
        assertEquals("https://cdn.example/vod/seg0.ts", targets.assetUrls[2])
        assertEquals("https://cdn.example/vod/seg1.ts", targets.assetUrls[3])
        assertTrue(targets.assetUrls.none { it.endsWith("seg2.ts") })
        assertEquals(3, targets.segmentUrls.size)
    }

    @Test
    fun masterPlaylistPicksFirstVariant() {
        val playlist = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=640x360
            low.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=2000000,RESOLUTION=1280x720
            hi.m3u8
        """.trimIndent()
        val targets = CmsHlsPreheat.extractTargets(playlist, "https://cdn.example/master.m3u8")
        assertEquals("https://cdn.example/low.m3u8", targets.variantUrl)
        assertTrue(targets.assetUrls.isEmpty())
    }

    @Test
    fun skipsMethodNoneKey() {
        val playlist = """
            #EXTM3U
            #EXT-X-KEY:METHOD=NONE
            #EXTINF:2.0,
            a.ts
            #EXTINF:2.0,
            b.ts
        """.trimIndent()
        val targets = CmsHlsPreheat.extractTargets(playlist, "https://cdn.example/p.m3u8", 2)
        assertEquals(
            listOf("https://cdn.example/a.ts", "https://cdn.example/b.ts"),
            targets.assetUrls,
        )
    }

    @Test
    fun snifferSeesExtM3uWithoutM3u8InUrl() {
        val head = "#EXTM3U\n#EXTINF:1,\nx.ts\n".toByteArray()
        assertEquals(CmsMediaKind.Hls, CmsContentSniffer.classify("https://cdn.example/play", head))
        assertEquals(CmsMediaKind.Unknown, CmsContentSniffer.classify("https://cdn.example/play"))
    }

    @Test
    fun guessTypePrefersPlaylistBody() {
        val body = "#EXTM3U\n".toByteArray()
        assertEquals(CmsHlsPreheat.TYPE_PLAYLIST, CmsHlsPreheat.guessType("https://cdn.example/play", body))
        assertEquals(CmsHlsPreheat.TYPE_SEGMENT, CmsHlsPreheat.guessType("https://cdn.example/a.ts", ByteArray(4)))
    }
}

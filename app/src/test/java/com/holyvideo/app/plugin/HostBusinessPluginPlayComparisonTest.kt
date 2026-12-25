package com.holyvideo.app.plugin

import com.holyvideo.app.business.HostBusinessNative
import com.holyvideo.app.business.HostBusinessResult
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HostBusinessPluginPlayComparisonTest {
    private val scopeRegex = Regex("[0-9a-f]{16}")

    @Test
    fun inlinePlaylistRegistrationMatchesLegacy() {
        assertTrue("native unavailable: ${HostBusinessNative.lastError}", HostBusinessNative.isAvailable())
        val childA = "#EXTM3U\n#EXTINF:1,\nvideo.ts\n"
        val childB = "#EXTM3U\n#EXTINF:1,\nhttps://cdn.example/abs.ts\n"
        val master = "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1000\nvideo\n#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"a\",URI=\"audio\"\n#EXT-X-MEDIA:TYPE=AUDIO,URI=\"rel.m3u8\"\n#EXT-X-MEDIA:TYPE=AUDIO,URI=\"https://other.example/x\"\n"
        val cases = listOf(
            Triple("#EXTM3U\n#EXTINF:1,\nseg0.ts\n", null as String?, emptyMap()),
            Triple("  #EXTM3U\n#EXTINF:1,\nseg/a.ts\n#EXT-X-ENDLIST", "https://cdn.example/play/", emptyMap()),
            Triple("#EXTM3U\r\n#EXTINF:1,\r\nseg.ts\r\n", "https://CDN.Example/play/", emptyMap()),
            Triple(master, "https://cdn.example/play/", linkedMapOf("video" to childA, "audio" to childB)),
            Triple(master, "https://cdn.example", linkedMapOf("video" to childA, "audio" to childB)),
            Triple(master, "https://cdn.example/play?v=1#frag", linkedMapOf("video" to childA)),
            Triple("#EXTM3U\nline\n", "https://cdn.example:8443/a/b/", emptyMap()),
            Triple("#EXTM3U\nline\n", "https://user:pw@cdn.example/a/", emptyMap()),
            Triple("#EXTM3U\nline\n", "http://cdn.example/a/", emptyMap()),
            Triple("#EXTM3U\nline\n", " https://cdn.example/a/ ", emptyMap()),
            Triple("#EXTM3U\nline\n", "not a url", emptyMap()),
            Triple("#EXTM3U\nline\n", "", emptyMap()),
            Triple("#EXTM3U\nline\n", null, emptyMap()),
            Triple("#EXTM3U\n#EXT-X-MEDIA:URI=\"a\"\n#EXT-X-MEDIA:URI=\"rel?x=1\"\n#EXT-X-MEDIA:URI=\"data:text/plain,hi\"\n", "https://cdn.example/a/", emptyMap()),
            Triple("#EXTM3U\n#EXTINF:1,\n  https://x/y.ts  \n  rel.ts  \n\n#COMMENT\n", "https://cdn.example/a/", emptyMap()),
            Triple("\uFEFF#EXTM3U\nline", "https://cdn.example/a/", emptyMap()),
            Triple("   ", null, emptyMap()),
            Triple("not playlist", null, emptyMap()),
            Triple("#EXTM3U\nline\n", null, linkedMapOf("" to childA)),
            Triple("#EXTM3U\nline\n", null, linkedMapOf("a b" to childA)),
            Triple("#EXTM3U\nline\n", null, linkedMapOf("a/b" to childA)),
            Triple("#EXTM3U\nline\n", null, linkedMapOf("a".repeat(64) to childA)),
            Triple("#EXTM3U\nline\n", null, linkedMapOf("a".repeat(65) to childA)),
            Triple("#EXTM3U\nline\n", null, linkedMapOf("key" to "bad child")),
            Triple("#EXTM3U\nline\n", null, linkedMapOf("key" to " " + childA)),
            Triple("#EXTM3U\nline\n", null, linkedMapOf("key" to "#EXTM3U\n" + "a".repeat(512 * 1024))),
            Triple("#EXTM3U\n" + "a".repeat(1024 * 1024), null, emptyMap()),
            Triple("#EXTM3U\nline\n", null, (1..17).associate { "k$it" to childA }),
            Triple("#EXTM3U\nline\n", null, (1..16).associate { "k$it" to "#EXTM3U\n" + "x".repeat(512 * 1024) }),
            Triple("#EXTM3U\nline\n", null, linkedMapOf("a" to childA, " a " to childB)),
            Triple("#EXTM3U\n#EXTINF:1,\nseg.ts", "https://cdn.example/a/../b/./", linkedMapOf("k" to "#EXTM3U\nbad space.ts\n")),
        )
        for ((index, triple) in cases.withIndex()) {
            val (playlist, base, children) = triple
            PluginInlinePlaylists.clear()
            val legacyOutcome = outcome {
                val url = PluginInlinePlaylists.registerLegacy("owner", playlist, base, children)
                Triple(normalize(url), snapshotNormalized(), PluginInlinePlaylists.mediaHosts("owner"))
            }
            PluginInlinePlaylists.clear()
            val rustOutcome = outcome {
                val url = PluginInlinePlaylists.register("owner", playlist, base, children)
                Triple(normalize(url), snapshotNormalized(), PluginInlinePlaylists.mediaHosts("owner"))
            }
            assertEquals("register #$index", legacyOutcome, rustOutcome)
            PluginInlinePlaylists.clear()
        }
        PluginInlinePlaylists.clear()
        val direct = HostBusinessNative.call(
            "pluginInline.register",
            buildJsonObject {
                put("sourceId", "owner")
                put("playlist", "#EXTM3U\nseg.ts\n")
                put("baseUrl", "https://cdn.example/play/")
                put("children", kotlinx.serialization.json.buildJsonArray {})
                put("scope", "0123456789abcdef")
            },
        )
        assertTrue("native register: $direct (${HostBusinessNative.lastError})", direct is HostBusinessResult.Success)
        PluginInlinePlaylists.clear()
    }

    @Test
    fun playInfoParsingHeadersDecryptQualitiesAndInlineMatchLegacy() {
        val cases = listOf(
            "",
            "   ",
            "{}",
            "not json",
            """{video_url:"https://cdn.example/lenient.mp4"}""",
            """{"video_url":"https://cdn.example/a.mp4"}""",
            """{"streams":{"main":"https://cdn.example/main.m3u8","hevc":"https://cdn.example/hevc.m3u8"},"url":"https://cdn.example/u.mp4"}""",
            """{"streams":{"hevc":"https://cdn.example/hevc.m3u8"}}""",
            """{"data":{"video_url":"https://cdn.example/data.mp4","video_url_hevc":"https://cdn.example/data-hevc.mp4"}}""",
            """{"video_url":"https://cdn.example/same.mp4","video_url_hevc":"https://cdn.example/same.mp4"}""",
            """{"streams":{"main":""},"video_url_hevc":"https://cdn.example/h.hevc","url":"https://cdn.example/u"}""",
            """{"title":"t","qualities":[
                {"id":"auto","label":"Auto","url":"https://cdn.example/auto.m3u8","auto":true},
                {"id":"1080","label":"1080p","url":"https://cdn.example/1080.mp4","default":true}
            ]}""",
            """{"video_url":"https://cdn.example/main.mp4","qualities":[
                {"id":"","label":"","url":"https://cdn.example/a.mp4"},
                {"key":"k","name":"标清","video_url":"http://cdn.example/b.mp4"},
                {"name":"无URL"},
                {"id":"auto","auto":"1","streams":{"hevc":"https://cdn.example/hevc-quality"}},
                {"id":"s","streams":{"main":"https://cdn.example/smain","hevc":"https://cdn.example/shevc"}},
                {"id":"flag","default":"TRUE","label":"f","url":"https://cdn.example/f"},
                {"id":"flag2","isDefault":"1","isAuto":"true","label":"g","url":"https://cdn.example/g"}
            ]}""",
            """{"qualities":[${(1..20).joinToString(",") { """{"id":"q$it","label":"L$it","url":"https://cdn.example/$it.mp4"}""" }}]}""",
            """{"qualities":[{"id":"q0","label":"x","url":"http://cdn.example/a.mp4"},{"id":"q1","label":"y","url":"/relative.mp4"},{"id":"q2","label":"z","url":"   "},null,42]}""",
            """{"qualities":"no"}""",
            """{"video_url":"https://cdn.example/a.mp4","headers":{
                "referer":" https://site.example/page ",
                "user-agent":"Agent/1.0",
                "origin":"https://site.example",
                "Cookie":"a=b",
                "Authorization":"secret",
                "Referer2":"https://other.example"
            }}""",
            """{"headers":{"Referer":"https://x.com/a","User-Agent":"bad\u0001agent","Origin":"http://site.example"}}""",
            """{"headers":{"referer":"https://site.example/ok","user-agent":"${"a".repeat(300)}","origin":"https://mobile.twitter.com/x"}}""",
            """{"headers":{"Referer":"ftp://site.example","User-Agent":"中文Agent","Origin":"https://example.com/path?x=1"}}""",
            """{"headers":{"REFERER":"https://site.example/lower","USER-AGENT":"Ua ok","ORIGIN":"http://site.example"}}""",
            """{"headers":{"Referer":"   ","referer":"https://site.example/second","User-Agent":"a","Origin":"https://site.example"}}""",
            """{"headers":{}}""",
            """{"headers":"no"}""",
            """{"video_url":"https://cdn.example/a.mp4","decrypt":{"kind":"mp4-cenc","key":"00112233445566778899aabbccddeeff","encoding":"hex","kid":"ffeeddccbbaa99887766554433221100"}}""",
            """{"decrypt":{"kind":"MP4-CENC","key":"00112233445566778899aabbccddeeff","encoding":"HEX","kid":"0011"}}""",
            """{"decrypt":{"kind":"mp4-cenc","key":"ABEiM0RVZneImaq7zN3u/w==","encoding":"base64","kid":"/+3dzLupqIh2Z1RUMiEQAA"}}""",
            """{"decrypt":{"kind":"mp4-cenc","key":"ABEiM0RVZneImaq7zN3u_w","encoding":"base64url","kid":"__3dzLupqIh2Z1RUMiEQAA"}}""",
            """{"decrypt":{"kind":"mp4-cenc","key":"00112233445566778899aabbccddeeff","encoding":"weird","kid":"ffeeddccbbaa99887766554433221100"}}""",
            """{"decrypt":{"kind":"mp4-cenc","key":"0123456789abcdef","encoding":"utf8"}}""",
            """{"decrypt":{"kind":"mp4-cenc","key":"0123456789abcde","encoding":"utf8"}}""",
            """{"decrypt":[{"kind":"bytes","steps":[]},{"kind":"mp4-cenc","key":"short","encoding":"hex"},{"kind":"mp4-cenc","key":"0123456789abcdef0123456789abcdef","encoding":"hex"}]}""",
            """{"decrypt":{"kind":"mp4-cenc","key":"0123456789abcdef0123456789abcdef","encoding":"hex","kid":"zz"}}""",
            """{"decrypt":{"kind":"mp4-cenc","key":"0123456789abcdef0123456789abcdef","encoding":"base64"}}""",
            """{"decrypt":{"kind":"mp4-cenc","key":"YQ==","encoding":"base64"}}""",
            """{"decrypt":[${(1..9).joinToString(",") { """{"kind":"mp4-cenc","key":"0123456789abcdef0123456789abcdef","encoding":"hex"}""" }}]}""",
            """{"playlist":"#EXTM3U\\n#EXTINF:1,\\nseg0.ts\\n","playlistBaseUrl":"https://cdn.example/play/"}""",
            """{"playlist":"#EXTM3U\\n#EXTINF:1,\\nvideo\\n","inlinePlaylists":{"video":"#EXTM3U\\n#EXTINF:1,\\nseg/1.ts\\n"},"playlistBaseUrl":"https://cdn.example/"}""",
            """{"playlist":"#BAD","video_url":"https://cdn.example/fallback.mp4"}""",
            """{"playlist":"#EXTM3U\\nline\\n","playlistBaseUrl":"http://cdn.example/a/"}""",
            """{"playlist":"#EXTM3U\\nvideo\\n","inlinePlaylists":{"video":"#EXTM3U\\nseg.ts\\n"},"playlistHevc":"#EXTM3U\\nhevc.ts\\n","video_url":"https://cdn.example/main.mp4","video_url_hevc":"https://cdn.example/hevc.mp4"}""",
            """{"playlist":"#EXTM3U\\nline\\n","playlistHevc":"#EXTM3U\\nhevc.ts\\n","video_url_hevc":"https://cdn.example/h"}""",
            """{"inlinePlaylists":{${(1..18).joinToString(",") { """"k$it":"#EXTM3U\\nseg$it.ts\\n"""" }},"k1":"#EXTM3U\\nignored?\\n"},"playlist":"#EXTM3U\\nk1\\n","playlistBaseUrl":"https://cdn.example/"}""",
            """{"playlistBaseUrl":"https://cdn.example/play/","qualities":[
                {"id":"hd","label":"1080p","default":true,"playlist":"#EXTM3U\\n#EXTINF:4,\\nseg/a.ts\\n","playlistBaseUrl":"https://cdn.example/play/"},
                {"id":"sd","label":"480p","url":"https://cdn.example/master.m3u8","playlistBaseUrl":"https://cdn.example/base/"}
            ]}""",
            """{"video_url":"https://cdn.example/master.m3u8","inlinePlaylists":{"video":"#EXTM3U\\n#EXTINF:4,\\nseg/1.ts\\n"},"qualities":[
                {"id":"sd","url":"https://cdn.example/master.m3u8"},
                {"id":"hd","label":"1080P","playlist":"#EXTM3U\\n#EXT-X-STREAM-INF:BANDWIDTH=1000\\nvideo\\n","playlistBaseUrl":"https://cdn.example/"}
            ]}""",
            """{"video_url":"https://cdn.example/master.m3u8","qualities":[
                {"id":"hd","url":"https://cdn.example/direct.m3u8","playlist":"#EXTM3U\\nbad child?\\n","inlinePlaylists":{"x":"bad child"},"playlistBaseUrl":"https://cdn.example/"}
            ]}""",
        )
        for ((index, text) in cases.withIndex()) {
            for (sourceId in listOf("", "plugin.demo", "play")) {
                PluginInlinePlaylists.clear()
                val expected = runPlay(text, sourceId) { PluginPlayInfo.parseLegacy(text, sourceId) }
                PluginInlinePlaylists.clear()
                val actual = runPlay(text, sourceId) { PluginPlayInfo.parse(text, sourceId) }
                assertEquals("play #$index/$sourceId", expected, actual)
                PluginInlinePlaylists.clear()
            }
        }
        val direct = HostBusinessNative.call(
            "pluginPlay.parse",
            buildJsonObject {
                put("text", """{"video_url":"https://cdn.example/a.mp4"}""")
                put("sourceId", "demo")
                put("scopeSeed", "0000000000000000")
            },
        )
        assertTrue("native play: $direct (${HostBusinessNative.lastError})", direct is HostBusinessResult.Success)
    }

    private fun runPlay(text: String, sourceId: String, parse: () -> PluginPlayResult): Any {
        return try {
            val result = parse()
            val owner = sourceId.ifBlank { "play" }
            val rawSnapshot = PluginInlinePlaylists.snapshot()
            val mapping = linkedMapOf<String, String>()
            fun mapScopes(value: String, token: String) {
                scopeRegex.findAll(value).forEach { match ->
                    if (match.value !in mapping) mapping[match.value] = "<$token>"
                }
            }
            mapScopes(result.url, "S_URL")
            mapScopes(result.hevcUrl, "S_HEVC")
            result.qualities.forEachIndexed { index, quality -> mapScopes(quality.url, "S_Q$index") }
            fun norm(value: String): String = scopeRegex.replace(value) { match ->
                mapping[match.value] ?: "<SCOPE>"
            }
            val snapshot = rawSnapshot.entries.groupBy { norm(it.key) }.mapValues { (_, entries) ->
                entries.map { norm(String(it.value.body, Charsets.UTF_8)) + "|" + it.value.contentType }.sorted()
            }.toSortedMap()
            val normalized = PluginPlayResult(
                url = norm(result.url),
                headers = result.headers,
                decrypt = result.decrypt,
                qualities = result.qualities.map { it.copy(url = norm(it.url)) },
                hevcUrl = norm(result.hevcUrl),
            )
            Triple(normalized, snapshot, PluginInlinePlaylists.mediaHosts(owner).toSortedSet())
        } catch (error: Throwable) {
            "ERR:" + error.javaClass.name + ":" + error.message
        }
    }

    private fun snapshotNormalized(): Map<String, String> {
        return PluginInlinePlaylists.snapshot().mapKeys { normalize(it.key) }
            .mapValues { normalize(String(it.value.body, Charsets.UTF_8)) + "|" + it.value.contentType }
            .toSortedMap()
    }

    private fun normalize(value: String): String = scopeRegex.replace(value, "<SCOPE>")

    private fun outcome(block: () -> Any?): String {
        return try {
            "OK:" + block()
        } catch (error: Throwable) {
            "ERR:" + error.javaClass.name + ":" + error.message
        }
    }
}

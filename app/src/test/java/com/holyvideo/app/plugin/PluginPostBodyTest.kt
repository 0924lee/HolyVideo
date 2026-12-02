package com.holyvideo.app.plugin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginPostBodyTest {
    @Test
    fun videosBecomeEpisodesAndDirectUrlIsOnlyAFallback() {
        val playback = """
            {"mode":1,"videos":[
              {"index":2,"url":"https://cdn.example/b.m3u8"},
              {"index":1,"url":"http://cdn.example/a.m3u8"},
              {"index":3,"url":"http://10.0.0.1/hidden.m3u8"}
            ],"video_url":"https://cdn.example/fallback.m3u8"}
        """.trimIndent()
        val parsed = PluginPages.detail(
            """{"id":"42","title":"示例","video_url":"https://cdn.example/from-post.m3u8","content":"<p>正文</p>"}""",
            "42",
        )
        val attached = PluginPages.attachPlayback(parsed, "", playback, "https://cdn.example")
        val episodes = attached.lines.single().episodes
        assertEquals(listOf("1", "2"), episodes.map { it.token })
        assertEquals("https://cdn.example/a.m3u8", episodes[0].url)
        assertEquals("https://cdn.example/b.m3u8", episodes[1].url)
        assertEquals(1, attached.lines.size)
        val blocked = """{"videos":[{"index":1,"url":"http://127.0.0.1/a.m3u8"}],"streams":{"main":"https://cdn.example/main.m3u8"}}"""
        val fallback = PluginPages.attachPlayback(parsed, "", blocked, "https://cdn.example")
        assertEquals("https://cdn.example/main.m3u8", fallback.lines.single().episodes.single().url)
        val fromPost = PluginPages.attachPlayback(parsed, parsed.item.let { "" }, "", "https://cdn.example")
        assertEquals("", fromPost.lines.single().episodes.single().url)
        val postPayload = """{"id":42,"video_url":"/clip.m3u8"}"""
        val recovered = PluginPages.attachPlayback(parsed, postPayload, """{"videos":[]}""", "https://cdn.example")
        assertEquals("https://cdn.example/clip.m3u8", recovered.lines.single().episodes.single().url)
        val mixed = """{"streams":{"main":"https://cdn.example/main.m3u8"},"videos":[{"index":1,"url":"https://cdn.example/seg.m3u8"}]}"""
        assertEquals("https://cdn.example/main.m3u8", PluginPages.playbackUrl(mixed))
    }

    @Test
    fun integerIdsStayNumbers() {
        assertEquals("42", PluginPages.idLiteral("42", ::quote))
        assertEquals("\"p1\"", PluginPages.idLiteral("p1", ::quote))
        assertEquals("\"01\"", PluginPages.idLiteral("01", ::quote))
        assertEquals("""{"id":42}""", PluginPages.idArgs("42", ::quote))
        assertEquals("""{"id":"note"}""", PluginPages.idArgs("note", ::quote))
    }

    @Test
    fun contentBecomesPlainTextAndImageUrls() {
        val html = """
            <script>bad()</script>
            <p>简介 &amp; 正文</p>
            <img src="/spacer.gif" data-src="https://cdn.example/one.jpg">
            <img src="javascript:alert(1)" data-original="/two.jpg?a=1&amp;b=2">
            <img data-lazy-src='https://cdn.example/three.jpg'>
            <img src="/four.jpg">
            <style>.x{}</style>
        """.trimIndent()
        val detail = PluginPages.detail(
            """{"id":"7","title":"示例","blurb":"简介 & 正文","content":${quote(html)}}""",
            "7",
        )
        assertEquals("简介 & 正文", detail.item.blurb)
        assertFalse(detail.item.blurb.contains("bad()"))
        assertFalse(detail.item.blurb.contains("<"))
        assertEquals(
            listOf("https://cdn.example/one.jpg", "/two.jpg?a=1&b=2", "https://cdn.example/three.jpg", "/four.jpg"),
            detail.bodyImages,
        )
        val covered = PluginPages.withCovers(detail, "https://cdn.example")
        assertEquals("https://cdn.example/two.jpg?a=1&b=2", covered.bodyImages[1])
        assertTrue(covered.bodyImages.none { it.startsWith("javascript:") })
        val both = PluginPages.detail(
            """{"id":"8","title":"示例","blurb":"单独简介","content":"<p>另一段</p><img src=\"javascript:alert(1)\">"}""",
            "8",
        )
        assertEquals("单独简介\n\n另一段", both.item.blurb)
        assertTrue(PluginPages.withCovers(both, "https://cdn.example").bodyImages.isEmpty())
    }

    private fun quote(text: String): String {
        val out = StringBuilder(text.length + 2)
        out.append('"')
        text.forEach { char ->
            when (char) {
                '\\' -> out.append("\\\\")
                '"' -> out.append("\\\"")
                '\n' -> out.append("\\n")
                '\r' -> out.append("\\r")
                else -> out.append(char)
            }
        }
        out.append('"')
        return out.toString()
    }
}

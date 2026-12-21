package com.holyvideo.app.leepark

import android.view.KeyEvent
import androidx.compose.ui.geometry.Offset
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Continue8LogicTest {
    private fun assertThrowsCode(code: String, block: () -> Unit) {
        val error = runCatching(block).exceptionOrNull()
        assertTrue("expected TavernChatException but got $error", error is TavernChatException)
        assertEquals(code, (error as TavernChatException).code)
    }

    @Test
    fun tavernEndpointPromptAndMessages() {
        val ok = TavernChatLogic.validateEndpoint("https://api.example.com/v1/", "sk-abc")
        assertNull(ok.failureCode)
        assertEquals("https://api.example.com/v1/chat/completions", ok.endpoint?.target)
        assertEquals("invalid_base", TavernChatLogic.validateEndpoint("http://api.example.com/v1", "sk").failureCode)
        assertNull(TavernChatLogic.validateEndpoint("http://127.0.0.1:8080/v1", "").failureCode)
        assertNull(TavernChatLogic.validateEndpoint("http://localhost:8080/v1", "").failureCode)
        assertEquals("insecure_key", TavernChatLogic.validateEndpoint("http://localhost:8080/v1", "sk").failureCode)
        assertEquals("invalid_base", TavernChatLogic.validateEndpoint("https://api.example.com/v1?x=1", "sk").failureCode)
        assertEquals("invalid_base", TavernChatLogic.validateEndpoint("https://user:pass@api.example.com/v1", "").failureCode)
        assertEquals("invalid_base", TavernChatLogic.validateEndpoint("ftp://api.example.com/v1", "").failureCode)
        assertEquals("invalid_base", TavernChatLogic.validateEndpoint("https://api.example.com/v1", "sk\u0001").failureCode)

        val api = TavernApiConfig(
            baseUrl = "https://api.example.com/v1/",
            model = " test-model ",
            apiKey = "k",
            temperature = 3.5,
            maxTokens = 99999,
            systemPrompt = "",
        )
        val cfg = TavernChatLogic.buildPromptConfig(api)
        assertEquals("https://api.example.com/v1", cfg.getString("baseUrl"))
        assertEquals("test-model", cfg.getString("model"))
        assertEquals(2.0, cfg.getDouble("temperature"), 0.0001)
        assertEquals(32768, cfg.getInt("maxTokens"))
        assertEquals(TavernChatLogic.MAX_TOKENS_CONTEXT, cfg.getInt("contextTokens"))
        assertEquals(TavernChatLogic.DEFAULT_SYSTEM_PROMPT, cfg.getString("systemPrompt"))
        assertTrue(TavernChatLogic.DEFAULT_SYSTEM_PROMPT.contains("简体中文"))

        val prompt = """
            {"trimmed":true,"explanations":[
              {"reason":"keyword"},{"reason":"constant"},{"reason":"unsupported"},{"reason":"other"}
            ]}
        """.trimIndent()
        val info = TavernChatLogic.parsePromptInfo(prompt)
        assertEquals(2, info.matchedEntries)
        assertTrue(info.trimmed)
        assertTrue(info.unsupportedLore)
        assertEquals(4, info.explanations.size)
        val emptyInfo = TavernChatLogic.parsePromptInfo("not json")
        assertEquals(0, emptyInfo.matchedEntries)
        assertFalse(emptyInfo.trimmed)
        assertFalse(emptyInfo.unsupportedLore)

        val formatted = TavernChatLogic.formatLastPrompt(
            "m1",
            """{"messages":[{"role":"system","content":"sys"},{"role":"user","content":"hi"}]}""",
        )
        assertEquals("m1\n\nsystem\nsys\n\nuser\nhi", formatted)
        assertEquals("raw", TavernChatLogic.formatLastPrompt("m", "raw"))

        assertEquals("回复达到输出上限，可继续生成。", TavernChatLogic.failureMessage("length"))
        assertEquals("已停止生成", TavernChatLogic.failureMessage("cancelled"))
        assertEquals("AI 服务返回 HTTP 429", TavernChatLogic.failureMessage("http", 429))
        assertTrue(TavernChatLogic.failureMessage("unknown").contains("AI 服务连接失败"))
        assertEquals("回复达到输出上限，可继续生成。", TavernChatLogic.messageStatusNote("length"))
        assertTrue(TavernChatLogic.messageStatusNote("network")!!.contains("尚未完成"))
        assertNull(TavernChatLogic.messageStatusNote("complete"))
        assertNull(TavernChatLogic.messageStatusNote(null))

        assertEquals("127.0.0.1" to 7890, TavernChatLogic.parseHttpProxy("http://127.0.0.1:7890/"))
        assertEquals("::1" to 8888, TavernChatLogic.parseHttpProxy("[::1]:8888"))
        assertEquals("proxy.local" to 1080, TavernChatLogic.parseHttpProxy("proxy.local:1080"))
        assertNull(TavernChatLogic.parseHttpProxy(""))
        assertNull(TavernChatLogic.parseHttpProxy("http://user@host:80"))
        assertNull(TavernChatLogic.parseHttpProxy("host:99999"))
        assertNull(TavernChatLogic.parseHttpProxy("host"))
    }

    @Test
    fun tavernSseParserFlowAndErrors() {
        val parser = TavernSseParser()
        assertTrue(parser.feedLine("data: {\"choices\":[{\"delta\":{\"content\":\"你\"},\"finish_reason\":null}]}").isEmpty())
        assertEquals(listOf("你"), parser.feedLine(""))
        assertTrue(parser.feedLine("data: {\"choices\":[],\"usage\":{\"total_tokens\":42}}").isEmpty())
        assertTrue(parser.feedLine("").isEmpty())
        assertEquals(42, parser.totalTokens)
        assertTrue(parser.feedLine("data: {\"choices\":[{\"delta\":{},\"finish_reason\":\"stop\"}]}").isEmpty())
        assertTrue(parser.feedLine("").isEmpty())
        assertTrue(parser.feedLine("data: [DONE]").isEmpty())
        assertTrue(parser.feedLine("").isEmpty())
        assertTrue(parser.done)
        assertEquals("stop", parser.finishReason)
        assertTrue(parser.finish().isEmpty())

        val lengthParser = TavernSseParser()
        assertTrue(lengthParser.feedLine("data: {\"choices\":[{\"delta\":{},\"finish_reason\":\"length\"}]}").isEmpty())
        lengthParser.feedLine("")
        lengthParser.feedLine("data: [DONE]")
        lengthParser.feedLine("")
        assertThrowsCode("length") { lengthParser.finish() }

        val incomplete = TavernSseParser()
        incomplete.feedLine("data: {\"choices\":[{\"delta\":{\"content\":\"x\"}}]}")
        incomplete.feedLine("")
        assertThrowsCode("incomplete") { incomplete.finish() }

        val errorParser = TavernSseParser()
        errorParser.feedLine("data: {\"error\":{\"message\":\"bad\"}}")
        assertThrowsCode("response") { errorParser.feedLine("") }

        val badDelta = TavernSseParser()
        badDelta.feedLine("data: {\"choices\":[{\"delta\":{\"content\":123}}]}")
        assertThrowsCode("response") { badDelta.feedLine("") }

        val badFinish = TavernSseParser()
        badFinish.feedLine("data: {\"choices\":[{\"delta\":{\"content\":\"x\"},\"finish_reason\":\"content_filter\"}]}")
        badFinish.feedLine("")
        badFinish.feedLine("data: [DONE]")
        assertThrowsCode("response") { badFinish.finish() }
    }

    @Test
    fun tavernMarkdownParsingAndRender() {
        val text = "# 标题 **粗**\n\n> 引用 *斜* ~~删~~ `代码` [链接](https://x) ![图片](https://img)\n```\ncode line\n```\n- 列表项\n普通"
        val lines = TavernMarkdownLogic.parse(text)
        val heading = lines.first { it.heading == 1 }
        assertTrue(heading.spans.any { it.bold && it.text == "粗" })
        val quote = lines.first { it.quote }
        assertTrue(quote.spans.any { it.italic && it.text == "斜" })
        assertTrue(quote.spans.any { it.strike && it.text == "删" })
        assertTrue(quote.spans.any { it.code && it.text == "代码" })
        assertTrue(quote.spans.any { it.link && it.text == "链接" })
        assertTrue(quote.spans.any { !it.link && it.text == "图片" })
        val codeBlock = lines.first { it.codeBlock }
        assertEquals("code line", codeBlock.spans.single().text)
        val bullet = lines.first { it.bullet }
        assertEquals("列表项", bullet.spans.joinToString("") { it.text })
        val plain = lines.last()
        assertEquals("普通", plain.spans.joinToString("") { it.text })

        val rendered = renderTavernMarkdown("- item\n> quote", androidx.compose.ui.graphics.Color.Blue)
        assertTrue(rendered.text.contains("• item"))
        assertTrue(rendered.text.contains("│ quote"))
        assertTrue(rendered.spanStyles.isNotEmpty())
    }

    @Test
    fun videoGestureAndLogic() {
        val seek = VideoGestureSession(Offset(500f, 250f), 1000f, 500f, 60_000L, 600_000L, 0.5f, 0.5f)
        assertNull(seek.update(Offset(504f, 250f)))
        assertEquals(VideoGestureAction.SEEK, seek.update(Offset(600f, 250f)))
        assertEquals(72_000L, seek.positionMs)
        assertEquals(true, VideoPlaybackLogic.danmakuAreaLabel("full") == "全屏")
        assertEquals("上半屏", VideoPlaybackLogic.danmakuAreaLabel("unknown"))

        val excludedTop = VideoGestureSession(Offset(500f, 10f), 1000f, 500f, 0L, 100_000L, 0.5f, 0.5f)
        assertNull(excludedTop.update(Offset(900f, 10f)))
        val excludedBottom = VideoGestureSession(Offset(500f, 470f), 1000f, 500f, 0L, 100_000L, 0.5f, 0.5f)
        assertNull(excludedBottom.update(Offset(900f, 470f)))

        val brightness = VideoGestureSession(Offset(100f, 250f), 1000f, 500f, 0L, 100_000L, 0.5f, 0.5f)
        assertEquals(VideoGestureAction.BRIGHTNESS, brightness.update(Offset(100f, 150f)))
        assertEquals(0.7f, brightness.brightness, 0.001f)
        val volume = VideoGestureSession(Offset(900f, 250f), 1000f, 500f, 0L, 100_000L, 0.5f, 0.4f)
        assertEquals(VideoGestureAction.VOLUME, volume.update(Offset(900f, 350f)))
        assertEquals(0.2f, volume.volume, 0.001f)
        val middle = VideoGestureSession(Offset(500f, 250f), 1000f, 500f, 0L, 100_000L, 0.5f, 0.5f)
        assertNull(middle.update(Offset(520f, 150f)))
        val live = VideoGestureSession(Offset(500f, 250f), 1000f, 500f, 0L, 100_000L, 0.5f, 0.5f, live = true)
        assertNull(live.update(Offset(800f, 250f)))

        assertEquals(-5_000L, VideoPlaybackLogic.doubleTapSeekMs(0.1f, false))
        assertEquals(-5_000L, VideoPlaybackLogic.doubleTapSeekMs(0.2f, false))
        assertNull(VideoPlaybackLogic.doubleTapSeekMs(0.5f, false))
        assertEquals(5_000L, VideoPlaybackLogic.doubleTapSeekMs(0.8f, false))
        assertEquals(5_000L, VideoPlaybackLogic.doubleTapSeekMs(0.95f, false))
        assertNull(VideoPlaybackLogic.doubleTapSeekMs(0.1f, true))
        assertEquals(0L, VideoPlaybackLogic.seekBy(3_000L, -10_000L, 100_000L))
        assertEquals(100_000L, VideoPlaybackLogic.seekBy(98_000L, 10_000L, 100_000L))
        assertEquals(0L, VideoPlaybackLogic.seekBy(13_000L, 500L, 0L))
        assertEquals(13_000L, VideoPlaybackLogic.seekBy(12_500L, 500L, 100_000L))

        assertEquals(listOf(1, 2, 0, 3), VideoPlaybackLogic.orderedLineIndexes(1, 2, 4))
        assertEquals(listOf(2, 0, 1, 3), VideoPlaybackLogic.orderedLineIndexes(-1, 2, 4))
        assertEquals(listOf(0, 1), VideoPlaybackLogic.orderedLineIndexes(0, 0, 2))
        assertTrue(VideoPlaybackLogic.orderedLineIndexes(0, 0, 0).isEmpty())
        assertEquals(4, VideoPlaybackLogic.danmakuAreas.size)
        assertEquals("已下载", VideoPlaybackLogic.itemDownloadBadge("c1", listOf("c1"), emptyList()))
        assertEquals("未完成", VideoPlaybackLogic.itemDownloadBadge("c2", emptyList(), listOf("c2")))
        assertNull(VideoPlaybackLogic.itemDownloadBadge("c3", listOf("c1"), listOf("c2")))

        assertEquals(
            VideoPlaybackLogic.KeyAction.PLAY_PAUSE,
            VideoPlaybackLogic.keyAction(KeyEvent.KEYCODE_SPACE, true, false, false),
        )
        assertEquals(
            VideoPlaybackLogic.KeyAction.NONE,
            VideoPlaybackLogic.keyAction(KeyEvent.KEYCODE_SPACE, true, true, false),
        )
        assertEquals(
            VideoPlaybackLogic.KeyAction.PLAY_PAUSE,
            VideoPlaybackLogic.keyAction(KeyEvent.KEYCODE_K, true, false, false),
        )
        assertEquals(
            VideoPlaybackLogic.KeyAction.SEEK_BACK,
            VideoPlaybackLogic.keyAction(KeyEvent.KEYCODE_DPAD_LEFT, true, false, false),
        )
        assertEquals(
            VideoPlaybackLogic.KeyAction.SEEK_FORWARD,
            VideoPlaybackLogic.keyAction(KeyEvent.KEYCODE_DPAD_RIGHT, false, false, false),
        )
        assertEquals(
            VideoPlaybackLogic.KeyAction.VOLUME_UP,
            VideoPlaybackLogic.keyAction(KeyEvent.KEYCODE_DPAD_UP, true, false, false),
        )
        assertEquals(
            VideoPlaybackLogic.KeyAction.VOLUME_DOWN,
            VideoPlaybackLogic.keyAction(KeyEvent.KEYCODE_DPAD_DOWN, true, false, false),
        )
        assertEquals(
            VideoPlaybackLogic.KeyAction.MUTE,
            VideoPlaybackLogic.keyAction(KeyEvent.KEYCODE_M, true, false, false),
        )
        assertEquals(
            VideoPlaybackLogic.KeyAction.FULLSCREEN,
            VideoPlaybackLogic.keyAction(KeyEvent.KEYCODE_F, true, false, false),
        )
        assertEquals(
            VideoPlaybackLogic.KeyAction.EXIT_FULLSCREEN,
            VideoPlaybackLogic.keyAction(KeyEvent.KEYCODE_ESCAPE, true, false, false),
        )
        assertEquals(
            VideoPlaybackLogic.KeyAction.NONE,
            VideoPlaybackLogic.keyAction(KeyEvent.KEYCODE_F, true, false, true),
        )
    }

    @Test
    fun authorPlaylistVisibleFilter() {
        val w1 = ParkWork("s", "1", "A", "", tags = listOf("ok"))
        val w2 = ParkWork("s", "2", "B", "", tags = listOf("blocked"))
        val w3 = ParkWork("s", "3", "C", "", tags = listOf("ok"))
        val data = AuthorPlaylistData("s", "u", "Alice", listOf(w1, w2, w3), currentIndex = 1)
        val empty = JSONObject()
        assertSame(data, AuthorPlaylistVisibleLogic.visible(empty, data))

        val blockedWork = JSONObject().put("blockedWorks", JSONObject().put("s:2", "B"))
        val filtered = AuthorPlaylistVisibleLogic.visible(blockedWork, data)
        assertNotNull(filtered)
        assertEquals(listOf("1", "3"), filtered!!.items.map { it.id })
        assertEquals(0, filtered.currentIndex)

        val blockedTags = JSONObject().put("blockedTags", JSONArray().put("blocked"))
        val byTag = AuthorPlaylistVisibleLogic.visible(blockedTags, data)
        assertEquals(listOf("1", "3"), byTag!!.items.map { it.id })

        val blockedAuthor = JSONObject().put("blockedAuthors", JSONObject().put("s:alice", "Alice"))
        assertNull(AuthorPlaylistVisibleLogic.visible(blockedAuthor, data))

        val allBlocked = JSONObject().put("blockedWorks", JSONObject()
            .put("s:1", "A").put("s:2", "B").put("s:3", "C"))
        assertNull(AuthorPlaylistVisibleLogic.visible(allBlocked, data))

        val keepCurrent = AuthorPlaylistData("s", "u", "Alice", listOf(w1, w2, w3), currentIndex = 2)
        val keepFiltered = AuthorPlaylistVisibleLogic.visible(blockedWork, keepCurrent)
        assertEquals(1, keepFiltered!!.currentIndex)
        assertEquals("3", keepFiltered.items[keepFiltered.currentIndex].id)
    }
}

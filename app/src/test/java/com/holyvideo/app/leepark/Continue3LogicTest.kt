package com.holyvideo.app.leepark

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Continue3LogicTest {
    @Test
    fun pastesAccountFieldsFromJsonTextAndCookies() {
        val keys = listOf("username", "password")
        assertEquals(
            mapOf("username" to "alice", "password" to "secret"),
            pastedAccountFields("""{"username":"alice","password":"secret"}""", keys, "password"),
        )
        assertEquals(
            mapOf("username" to "bob", "password" to "pw123"),
            pastedAccountFields("username: bob\npassword: pw123", keys, "password"),
        )
        assertEquals(
            mapOf("username" to "carol", "password" to "x y z"),
            pastedAccountFields("carol / x y z", keys, "password"),
        )
        assertEquals(
            mapOf("username" to "one", "password" to "two"),
            pastedAccountFields("one\ntwo", keys, "password"),
        )
        assertEquals(
            mapOf("session" to "raw-token"),
            pastedAccountFields("raw-token", listOf("session"), "session"),
        )
        assertEquals(
            mapOf("a" to "1", "b" to "2"),
            pastedAccountFields("""[{"name":"a","value":"1"},{"name":"b","value":"2"}]""", listOf("a", "b"), "cookies"),
        )
        assertTrue(pastedAccountFields("   ", keys, "password").isEmpty())
        assertTrue(pastedAccountFields("x".repeat(300000), keys, "password").isEmpty())
    }

    @Test
    fun parsesNovelRichTextImagesAndTranslations() {
        val text = "开头段落\n![封面](https://img.example.com/a.png)\n中间 <img src=\"https://img.example.com/b.jpg\" alt=\"x\"> 结尾"
        val images = NovelRichText.findImages(text)
        assertEquals(2, images.size)
        assertEquals("https://img.example.com/a.png", images[0].url)
        assertEquals("封面", images[0].alt)
        assertEquals("https://img.example.com/b.jpg", images[1].url)
        val plain = NovelRichText.paragraphText(text, images, emptyList(), showTranslation = false)
        assertTrue(plain.contains("[图片：封面]"))
        assertTrue(plain.contains("[图片：插图]"))
        assertFalse(plain.contains("https://img.example.com"))
        val translation = listOf(uniffi.park_ffi.TranslatedPassage(0, 2, "Start"))
        val translated = NovelRichText.paragraphText(text, images, translation, showTranslation = true)
        assertTrue(translated.contains("〔译〕Start"))
        val hidden = NovelRichText.paragraphText(text, images, translation, showTranslation = false)
        assertFalse(hidden.contains("〔译〕"))
        val annotated = NovelRichText.buildAnnotated(
            text, images, translation, showTranslation = true,
            accent = androidx.compose.ui.graphics.Color.Red,
        )
        assertFalse(annotated.text.contains("https://img.example.com/a.png"))
        assertTrue(annotated.text.contains("Start"))
        assertEquals(0, NovelRichText.findImages("没有图片的正文").size)
    }

    @Test
    fun selectsAllReaderTapLayouts() {
        assertEquals(ReaderTapAction.MENU, readerTapAction(0.5f, 0.5f, vertical = false, layoutIndex = 0))
        assertEquals(ReaderTapAction.PREV, readerTapAction(0.2f, 0.5f, vertical = false, layoutIndex = 1))
        assertEquals(ReaderTapAction.NEXT, readerTapAction(0.8f, 0.5f, vertical = false, layoutIndex = 1))
        // L 形：底部宽区域下一页，左上区域上一页
        assertEquals(ReaderTapAction.NEXT, readerTapAction(0.8f, 0.8f, vertical = false, layoutIndex = 2))
        assertEquals(ReaderTapAction.PREV, readerTapAction(0.2f, 0.2f, vertical = false, layoutIndex = 2))
        // Kindle：顶部菜单，左右翻页
        assertEquals(ReaderTapAction.MENU, readerTapAction(0.5f, 0.1f, vertical = false, layoutIndex = 3))
        assertEquals(ReaderTapAction.PREV, readerTapAction(0.1f, 0.6f, vertical = false, layoutIndex = 3))
        assertEquals(ReaderTapAction.NEXT, readerTapAction(0.9f, 0.6f, vertical = false, layoutIndex = 3))
        // 边缘：两侧下一页，中央下方上一页
        assertEquals(ReaderTapAction.NEXT, readerTapAction(0.1f, 0.5f, vertical = false, layoutIndex = 4))
        assertEquals(ReaderTapAction.PREV, readerTapAction(0.5f, 0.9f, vertical = false, layoutIndex = 4))
        assertEquals(ReaderTapAction.MENU, readerTapAction(0.5f, 0.5f, vertical = false, layoutIndex = 4))
        // 关闭：始终菜单
        assertEquals(ReaderTapAction.MENU, readerTapAction(0.05f, 0.05f, vertical = false, layoutIndex = 5))
        // invertH 与 rtl 组合相当于不镜像
        assertEquals(
            ReaderTapAction.NEXT,
            readerTapAction(0.9f, 0.5f, vertical = false, rtl = true, layoutIndex = 1, invertH = true),
        )
    }

    @Test
    fun mapsWebVideoMediaKeysAndChallengeStates() {
        assertEquals("toggle", WebVideoState.mediaKeyAction(android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
        // 方向键必须保留给网页自身（不抢走 DPAD_LEFT/RIGHT）
        assertEquals(null, WebVideoState.mediaKeyAction(android.view.KeyEvent.KEYCODE_DPAD_LEFT))
        assertEquals(null, WebVideoState.mediaKeyAction(android.view.KeyEvent.KEYCODE_DPAD_RIGHT))
        assertEquals("forward", WebVideoState.mediaKeyAction(android.view.KeyEvent.KEYCODE_MEDIA_NEXT))
        assertEquals("pause", WebVideoState.mediaKeyAction(android.view.KeyEvent.KEYCODE_MEDIA_STOP))
        assertEquals(null, WebVideoState.mediaKeyAction(android.view.KeyEvent.KEYCODE_A))
        assertTrue(WebVideoState.mediaKeyScript("rewind").contains("-10"))
        assertTrue(WebVideoState.mediaKeyScript("forward").contains("+10"))
        assertTrue(WebVideoState.mediaKeyScript("toggle").contains("m.paused"))
        val challengeJson = JSONObject().put("challenge", true).put("title", "Just a moment").toString()
        assertTrue(WebVideoState.parseChallengeState(JSONObject.quote(challengeJson)))
        assertTrue(WebVideoState.parseChallengeState(challengeJson))
        assertFalse(WebVideoState.parseChallengeState("""{"challenge":false,"title":""}"""))
        assertFalse(WebVideoState.parseChallengeState("null"))
        assertFalse(WebVideoState.parseChallengeState("not-json"))
    }

    @Test
    fun computesThumbnailSampleSizes() {
        assertEquals(1, ParkThumbnails.sampleSize(0, 0, 160))
        assertEquals(1, ParkThumbnails.sampleSize(100, 100, 160))
        assertEquals(2, ParkThumbnails.sampleSize(1000, 500, 200))
        assertEquals(16, ParkThumbnails.sampleSize(4000, 3000, 160))
        assertEquals(1, ParkThumbnails.sampleSize(500, 500, 0))
    }
}

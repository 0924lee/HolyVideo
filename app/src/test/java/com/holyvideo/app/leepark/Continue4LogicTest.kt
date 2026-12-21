package com.holyvideo.app.leepark

import androidx.compose.ui.geometry.Offset
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Continue4LogicTest {
    @Test
    fun voiceDirectoryFiltersAlignWithOldAllAudioVideoMixedAndLanguages() {
        val audio = JSONObject().put("id", "a1").put("name", "track01.mp3").put("type", "audio")
        val video = JSONObject().put("id", "v1").put("name", "track02.mp4").put("type", "video")
            .put("voiceLanguageStatus", "chineseSpoken")
        val zhSub = JSONObject().put("id", "s1").put("name", "track01.vtt").put("type", "subtitle")
            .put("subtitleLanguage", "zh")
        val folder = JSONObject().put("id", "dir").put("name", "Disc 1").put("type", "directory")
        val siblings = listOf(audio, video, zhSub, folder)

        val subtitles = VoiceFilterLogic.matchSubtitles(siblings)
        assertEquals("s1", subtitles["a1"]?.firstOrNull()?.optString("id"))
        assertEquals("chineseSubtitled", VoiceFilterLogic.trackLanguage(audio, siblings, "foreignOriginal"))
        assertEquals("chineseSpoken", VoiceFilterLogic.trackLanguage(video, siblings, null))
        assertEquals("中文配音", VoiceFilterLogic.languageLabel("chineseSpoken"))
        assertEquals("中文字幕", VoiceFilterLogic.languageLabel("chineseSubtitled"))

        // 目录节点始终显示；mixed 要求同目录同时存在 audio 与 video
        assertTrue(VoiceFilterLogic.included(folder, siblings, "mixed", "foreignOriginal", null))
        assertTrue(VoiceFilterLogic.included(audio, siblings, "mixed", "all", null))
        assertTrue(VoiceFilterLogic.included(video, siblings, "mixed", "all", null))
        assertFalse(VoiceFilterLogic.included(zhSub, siblings, "mixed", "all", null))
        assertFalse(VoiceFilterLogic.included(audio, siblings, "video", "all", null))
        assertTrue(VoiceFilterLogic.included(audio, siblings, "all", "chineseSubtitled", null))
        assertFalse(VoiceFilterLogic.included(audio, siblings, "all", "foreignOriginal", null))
        // 继承站点语言状态：无自身标记时使用父级
        val plain = JSONObject().put("id", "a2").put("name", "other.mp3").put("type", "audio")
        assertEquals("foreignOriginal", VoiceFilterLogic.trackLanguage(plain, siblings, "foreignOriginal"))
        assertTrue(VoiceFilterLogic.included(plain, siblings, "all", "foreignOriginal", "foreignOriginal"))
        assertFalse(VoiceFilterLogic.included(plain, siblings, "all", "chineseSpoken", "foreignOriginal"))
    }

    @Test
    fun pagedNovelBlocksRenderImagesAndTranslationsDirectly() {
        val text = "第一段\n![插图](https://img.example.com/a.png)\n第二段"
        val images = NovelRichText.findImages(text)
        assertEquals(1, images.size)
        val translation = listOf(uniffi.park_ffi.TranslatedPassage(0, 3, "First"))
        val blocks = buildNovelBlocks(text, images, translation, showTranslation = true)
        assertTrue(blocks.any { it.kind == NovelBlockKind.TEXT && it.text.contains("第一段") })
        assertTrue(blocks.any { it.kind == NovelBlockKind.IMAGE && it.imageIndex == 0 })
        assertTrue(blocks.any { it.kind == NovelBlockKind.TRANSLATION && it.text.contains("First") })
        assertFalse(blocks.any { it.kind == NovelBlockKind.TEXT && it.text.contains("![") })

        // 每页最多 3 行；插图占 2 行；文本按假测量每 4 字符一行切分
        val pages = paginateBlocks(blocks, linesPerPage = 3, lineEnds = { chunk ->
            chunk.chunked(4).runningFold(0) { acc, part -> acc + part.length }.drop(1)
                .filter { it in 1..chunk.length }
        }, imageLines = 2)
        assertTrue(pages.isNotEmpty())
        assertTrue(pages.all { page -> page.sumOf { block ->
            if (block.kind == NovelBlockKind.IMAGE) 2 else block.text.split('\n').sumOf { p ->
                if (p.isEmpty()) 1 else kotlin.math.ceil(p.length / 4f).toInt().coerceAtLeast(1)
            }
        } <= 6 })
        assertTrue(pages.any { page -> page.any { it.kind == NovelBlockKind.IMAGE } })
        assertTrue(pages.flatten().any { it.kind == NovelBlockKind.TRANSLATION })
        // 关闭译文且空正文仍返回一个空页
        assertEquals(1, paginateBlocks(emptyList(), 3, { emptyList() }, 2).size)
        assertTrue(buildNovelBlocks(text, images, translation, showTranslation = false).none { it.kind == NovelBlockKind.TRANSLATION })
    }

    @Test
    fun readerZoomIsRememberedPerPageClampedAndResetsCleanly() {
        val initial = ReaderZoomLogic.transform(ReaderZoom(), 2f, Offset.Zero, 1000f, 2000f)
        assertEquals(2f, initial.scale, 0.001f)
        assertEquals(500f, ReaderZoomLogic.clamp(ReaderZoom(2f, 9999f, -9999f), 1000f, 2000f).panX, 0.01f)
        val moved = ReaderZoomLogic.transform(initial, 1f, Offset(200f, -200f), 1000f, 2000f)
        assertEquals(2f, moved.scale, 0.001f)
        assertEquals(100f, moved.panX, 0.01f)
        assertEquals(-100f, moved.panY, 0.01f)
        // 旋转后视口变化：保留缩放并重新限制平移
        val rotated = ReaderZoomLogic.clamp(ReaderZoom(4f, 5000f, 5000f), 400f, 200f)
        assertEquals(4f, rotated.scale, 0.001f)
        assertEquals(600f, rotated.panX, 0.01f)
        assertEquals(300f, rotated.panY, 0.01f)
        // 缩小到 1x 清空平移
        assertEquals(ReaderZoom(), ReaderZoomLogic.transform(ReaderZoom(2f, 100f, 100f), 0.25f, Offset.Zero, 1000f, 2000f))
        // 双击 1x ↔ 2x
        val zoomed = ReaderZoomLogic.toggle(ReaderZoom(), 1000f, 2000f)
        assertEquals(2f, zoomed.scale, 0.001f)
        assertEquals(ReaderZoom(), ReaderZoomLogic.toggle(zoomed, 1000f, 2000f))
    }

    @Test
    fun webVideoLeavesArrowKeysToWebPageAndGameCacheKeysAreStable() {
        assertEquals("toggle", WebVideoState.mediaKeyAction(android.view.KeyEvent.KEYCODE_HEADSETHOOK))
        assertEquals("rewind", WebVideoState.mediaKeyAction(android.view.KeyEvent.KEYCODE_MEDIA_PREVIOUS))
        assertEquals("forward", WebVideoState.mediaKeyAction(android.view.KeyEvent.KEYCODE_MEDIA_FAST_FORWARD))
        assertEquals(null, WebVideoState.mediaKeyAction(android.view.KeyEvent.KEYCODE_DPAD_LEFT))
        assertEquals(null, WebVideoState.mediaKeyAction(android.view.KeyEvent.KEYCODE_DPAD_RIGHT))
        assertEquals(null, WebVideoState.mediaKeyAction(android.view.KeyEvent.KEYCODE_DPAD_UP))
        assertEquals(null, WebVideoState.mediaKeyAction(android.view.KeyEvent.KEYCODE_ENTER))
        assertTrue(WebVideoState.mediaKeyScript("toggle").contains("m.paused"))

        val key1 = GameResourceCache.key("src", "w1", "res1", "1.0", "ch1")
        val key2 = GameResourceCache.key("src", "w1", "res1", "1.0", "ch1")
        val key3 = GameResourceCache.key("src", "w1", "res1", "1.1", "ch1")
        assertEquals(key1, key2)
        assertFalse(key1 == key3)
        assertEquals(32, key1.length)
    }

    @Test
    fun tavernLoreEntriesParseAndLabelWithoutNativeCalls() {
        val content = JSONObject().put("name", "book").put(
            "entries",
            JSONArray()
                .put(JSONObject().put("keys", JSONArray().put("dragon").put("fire")).put("content", "A dragon appears").put("comment", "龙"))
                .put(JSONObject().put("key", JSONArray().put("sword")).put("content", "A magic sword")),
        ).toString()
        val (format, entries) = TavernLoreLogic.parse(content)
        assertEquals("array", format)
        assertEquals(2, entries.size)
        assertEquals(listOf("entries", "0"), entries[0].path)
        assertEquals("龙", TavernLoreLogic.entryLabel(entries[0].entry))
        assertEquals("sword", TavernLoreLogic.entryLabel(entries[1].entry))
        // 对象映射格式
        val mapContent = JSONObject().put("entries", JSONObject().put("7", JSONObject().put("keys", JSONArray().put("k")).put("content", "body"))).toString()
        val (mapFormat, mapEntries) = TavernLoreLogic.parse(mapContent)
        assertEquals("object", mapFormat)
        assertEquals(listOf("entries", "7"), mapEntries.single().path)
        val newEntry = TavernLoreLogic.newEntry()
        assertNotNull(newEntry.optJSONArray("keys"))
        assertTrue(newEntry.optBoolean("enabled"))
        assertEquals("missing", TavernLoreLogic.parse("{}").first)
    }
}

package com.holyvideo.app.leepark

import androidx.compose.ui.geometry.Offset
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Continue7LogicTest {
    @Test
    fun blocklistDetailRulesAndPersistence() {
        val detail = JSONObject()
            .put("title", "Test Work")
            .put("authors", JSONArray().put("Alice"))
            .put("uploader", "Bob")
            .put("tags", JSONArray().put(JSONObject()
                .put("namespace", "female")
                .put("label", "女性")
                .put("tags", JSONArray()
                    .put(JSONObject().put("name", "guro").put("keyword", "guro").put("count", 12))
                    .put(JSONObject().put("name", "scat").put("keyword", "female:scat")))))
        val groups = ParkDetailExtras.parseTagGroups(detail)
        assertEquals(1, groups.size)
        assertEquals("female", groups[0].namespace)
        assertEquals("女性", groups[0].label)
        assertEquals(listOf("guro", "scat"), groups[0].tags.map { it.name })
        assertEquals(12, groups[0].tags[0].count)
        assertEquals(listOf("Alice", "Bob"), ParkDetailExtras.parseAuthors(detail))
        assertTrue(ParkBlocklist.tagNamesOf(detail).contains("female:guro"))
        assertTrue(ParkBlocklist.tagNamesOf(detail).contains("female:scat"))

        val settings = JSONObject()
            .put("blockedTags", JSONArray().put("female:guro"))
            .put("blockedAuthors", JSONObject().put("src:alice", "Alice"))
        val hits = ParkBlocklist.matchDetail(settings, "src", "w1", "Test Work", detail.toString())
        assertTrue(hits.contains("female:guro"))
        assertTrue(hits.contains("已屏蔽作者"))
        assertTrue(ParkBlocklist.isBlocked(settings, "src", "w1", "Test Work", ParkBlocklist.tagNamesOf(detail), ParkBlocklist.authorsOf(detail)))

        val context = RuntimeEnvironment.getApplication()
        val file = ParkBlocklist.settingsFile(context)
        file.delete()
        assertTrue(ParkBlocklist.addBlockedTag(context, "female:scat"))
        assertTrue(ParkBlocklist.addBlockedTag(context, "female:scat"))
        val written = ParkBlocklist.readSettings(context).getJSONArray("blockedTags")
        assertEquals(1, written.length())
        assertEquals("female:scat", written.getString(0))
        file.delete()

        assertEquals("Title", ParkDetailExtras.searchableTitle("[Circle (Artist)] Title (Comic 100) [中国翻訳]"))
        assertEquals("No Brackets", ParkDetailExtras.searchableTitle("No Brackets"))
        val target = JSONObject(ParkDetailExtras.tagSubscriptionTarget(groups[0].tags[0]))
        assertEquals("guro", target.getString("keyword"))
        assertTrue(target.getJSONObject("filters").length() == 0)
    }

    @Test
    fun detailThumbnailsAndAuthorsParse() {
        val page = JSONObject()
            .put("hasNext", true)
            .put("thumbnails", JSONArray()
                .put("https://cdn.test/plain.jpg")
                .put(JSONObject().put("url", "https://cdn.test/sprite.jpg").put("index", 8)
                    .put("width", 800).put("height", 1200).put("offsetX", 0).put("offsetY", 120))
                .put(JSONObject().put("url", "https://cdn.test/nosprite.jpg").put("width", 800).put("height", 1200)))
        val (thumbs, hasNext) = ParkDetailExtras.parseThumbnailsPage(page.toString())
        assertEquals(3, thumbs.size)
        assertTrue(hasNext)
        assertFalse(thumbs[0].sprite)
        assertTrue(thumbs[1].sprite)
        assertEquals(8, thumbs[1].index)
        assertEquals(120.0, thumbs[1].offsetY, 0.001)
        assertEquals(800.0, thumbs[1].width!!, 0.001)
        // 只有 width/height、无 offset 时不算 sprite
        assertFalse(thumbs[2].sprite)
        assertTrue(ParkDetailExtras.parseThumbnailsPage("not-json").first.isEmpty())
        assertFalse(ParkDetailExtras.parseThumbnailsPage("not-json").second)

        val detail = JSONObject()
            .put("authors", JSONArray().put(JSONObject().put("name", "Alice")).put("Alice"))
            .put("author", JSONObject().put("name", "Carol"))
            .put("uploader", "Bob")
        assertEquals(listOf("Alice", "Carol", "Bob"), ParkDetailExtras.parseAuthors(detail))
    }

    @Test
    fun readerZoomAnchorAndToggle() {
        val anchored = ReaderZoomLogic.transformAt(ReaderZoom(), 2f, Offset.Zero, 100f, 50f, 1000f, 2000f)
        assertEquals(2f, anchored.scale, 0.001f)
        assertEquals(-100f, anchored.panX, 0.01f)
        assertEquals(-50f, anchored.panY, 0.01f)
        val panned = ReaderZoomLogic.transformAt(anchored, 1f, Offset(20f, -30f), 100f, 50f, 1000f, 2000f)
        assertEquals(-80f, panned.panX, 0.01f)
        assertEquals(-80f, panned.panY, 0.01f)
        val zoomed = ReaderZoomLogic.toggleAt(ReaderZoom(), 100f, -50f, 1000f, 2000f)
        assertEquals(2f, zoomed.scale, 0.001f)
        assertEquals(-100f, zoomed.panX, 0.01f)
        assertEquals(50f, zoomed.panY, 0.01f)
        assertEquals(ReaderZoom(), ReaderZoomLogic.toggleAt(zoomed, 100f, -50f, 1000f, 2000f))
        // 缩回 1x 清空
        assertEquals(ReaderZoom(), ReaderZoomLogic.transformAt(zoomed, 0.4f, Offset.Zero, 0f, 0f, 1000f, 2000f))
    }

    @Test
    fun voiceTimelineEffectiveFallback() {
        val durations = listOf(10_000L, 20_000L)
        val joined = VoiceTimelineLogic.effective(true, durations, 1, 3_000L, 20_000L)
        assertTrue(joined.joinedActive)
        assertFalse(joined.preparing)
        assertEquals(13_000L, joined.positionMs)
        assertEquals(30_000L, joined.durationMs)

        val unknown = listOf(10_000L, 0L)
        val fallback = VoiceTimelineLogic.effective(true, unknown, 1, 3_000L, 20_000L)
        assertFalse(fallback.joinedActive)
        assertTrue(fallback.preparing)
        assertEquals(3_000L, fallback.positionMs)
        assertEquals(20_000L, fallback.durationMs)

        val notJoined = VoiceTimelineLogic.effective(false, durations, 0, 4_000L, 10_000L)
        assertFalse(notJoined.joinedActive)
        assertFalse(notJoined.preparing)
        assertEquals(4_000L, notJoined.positionMs)
        assertEquals(10_000L, notJoined.durationMs)
    }

    @Test
    fun gameLinkDownloadPolicy() {
        val direct = GameLinkLogic.parse(JSONObject().put("direct", true).put("urls", JSONArray().put("https://cdn.test/a.zip")).toString())
        assertTrue(GameLinkLogic.canDownload(direct))
        val external = GameLinkLogic.parse(JSONObject().put("direct", false)
            .put("urls", JSONArray().put("https://pan.test/s/1"))
            .put("extractionCode", "abcd").toString())
        assertFalse(GameLinkLogic.canDownload(external))
        assertEquals("abcd", external.codeAt(0))
        val empty = GameLinkLogic.parse(JSONObject().put("direct", true).toString())
        assertFalse(GameLinkLogic.canDownload(empty))
        assertTrue(GameLinkLogic.parse("bad").urls.isEmpty())
    }

    @Test
    fun tavernEmbeddedBookGreetingsAndCount() {
        val card = JSONObject()
            .put("spec", "chara_card_v2")
            .put("data", JSONObject()
                .put("name", "Alice")
                .put("first_mes", "Hello")
                .put("alternate_greetings", JSONArray().put("Hi").put("Hey"))
                .put("character_book", JSONObject()
                    .put("name", "Alice Lore")
                    .put("entries", JSONObject()
                        .put("0", JSONObject().put("keys", JSONArray().put("k1")).put("content", "c1"))
                        .put("1", JSONObject().put("keys", JSONArray().put("k2")).put("content", "c2")))))
        val book = TavernRelatedLogic.embeddedBook(card.toString())
        assertNotNull(book)
        assertEquals("Alice Lore", book!!.title)
        assertEquals(2, book.entryCount)
        val parsedBook = JSONObject(book.json)
        assertEquals(2, parsedBook.getJSONArray("entries").length())
        assertEquals("Alice", TavernRelatedLogic.cardTitle(card.toString(), "fallback"))
        assertEquals("fallback", TavernRelatedLogic.cardTitle("{}", "fallback"))
        assertEquals(listOf("Hello", "Hi", "Hey"), TavernRelatedLogic.cardGreetings(card.toString()))
        assertEquals(2, TavernRelatedLogic.lorebookEntryCount(card.toString(), "character"))
        assertNull(TavernRelatedLogic.embeddedBook("{}"))

        val lore = JSONObject().put("name", "Book").put("entries", JSONArray().put(JSONObject().put("keys", JSONArray().put("a"))))
        assertEquals(1, TavernRelatedLogic.lorebookEntryCount(lore.toString(), "lorebook"))
    }

    @Test
    fun authorPlaylistOverviewSortsAndFormats() {
        val root = JSONObject()
        val older = AuthorPlaylistData("src", "https://a.test/1", "Older", listOf(ParkWork("src", "w1", "One", "")), 0, 100L)
        val newer = AuthorPlaylistData("src", "https://a.test/2", "Newer", listOf(ParkWork("src", "w2", "Two", ""), ParkWork("src", "w3", "Three", "")), 1, 200L)
        AuthorPlaylistStore.upsert(root, older)
        AuthorPlaylistStore.upsert(root, newer)
        val all = AuthorPlaylistStore.all(root)
        assertEquals(listOf("Newer", "Older"), all.map { it.author })
        assertEquals(1, all[0].currentIndex)
        assertEquals("1:01:01", formatPlaylistSeconds(3661))
        assertEquals("1:05", formatPlaylistSeconds(65))
        assertEquals("0:00", formatPlaylistSeconds(-5))
        assertTrue(AuthorPlaylistStore.all(JSONObject()).isEmpty())
    }

    @Test
    fun orderLogicMoveAndShift() {
        val items = listOf("a", "b", "c", "d")
        assertEquals(listOf("b", "c", "a", "d"), ParkOrderLogic.move(items, 0, 2))
        assertEquals(listOf("a", "c", "b", "d"), ParkOrderLogic.move(items, 1, 2))
        assertEquals(listOf("b", "a", "c", "d"), ParkOrderLogic.shift(items, 1, -1))
        assertEquals(listOf("a", "b", "c", "d"), ParkOrderLogic.shift(items, 0, -1))
        assertEquals(listOf("a", "b", "c", "d"), ParkOrderLogic.shift(items, 3, 1))
        assertEquals(items, ParkOrderLogic.move(items, 9, 0))
    }
}

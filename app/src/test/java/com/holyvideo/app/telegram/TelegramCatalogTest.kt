package com.holyvideo.app.telegram

import com.holyvideo.app.catalog.CatalogExport
import com.holyvideo.app.catalog.CatalogParsers
import com.holyvideo.app.catalog.CatalogRefresh
import com.holyvideo.app.catalog.CatalogSource
import com.holyvideo.app.catalog.RefreshKind
import com.holyvideo.app.catalog.SourceDocument
import com.holyvideo.app.catalog.SourceKind
import com.holyvideo.app.data.ClipEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TelegramCatalogTest {
    @Test
    fun channelTargetAndHistoryStopAtTheRealEnd() {
        assertEquals("demo", TelegramLinks.parseTarget("@demo")?.username)
        assertEquals("demo", TelegramLinks.parseTarget("https://t.me/demo")?.username)
        assertEquals("invitehash", TelegramLinks.parseTarget("https://t.me/+invitehash")?.invite)
        assertTrue(TelegramLinks.parseTarget("https://t.me/+invitehash")?.needsExplicitJoin == true)
        assertEquals(-1001234567890L, TelegramLinks.parseTarget("-1001234567890")?.chatId)
        assertNull(TelegramHistory.nextFrom(0, 0, 0))
        val page = listOf(video(3), video(2), video(2))
        val accepted = TelegramHistory.accept(emptyList(), page)
        assertEquals(2, accepted.first.size)
        assertEquals(2L, TelegramHistory.nextFrom(0, 2, 3))
        assertNull(TelegramHistory.nextFrom(2, 2, 1))
    }

    @Test
    fun protectedAndCancelledReadsDoNotReplaceACatalog() {
        val blocked = TelegramHistory.accept(emptyList(), listOf(video(8).copy(protectedContent = true)))
        assertTrue(blocked.first.isEmpty())
        assertEquals(1, blocked.second)
        val existing = listOf(clip("old"))
        val cancelled = CatalogRefresh.writeFor(existing, listOf(clip("new")), complete = false, kind = RefreshKind.Cancelled)
        val failed = CatalogRefresh.writeFor(existing, listOf(clip("new")), complete = false, kind = RefreshKind.Failed)
        assertNull(cancelled.clips)
        assertNull(failed.clips)
    }

    @Test
    fun telegramJsonRoundTripKeepsTheMessageRefAndDropsSecrets() {
        val json = TelegramCatalog.document(
            title = "演示频道",
            username = "demo",
            chatId = -1001234567890L,
            videos = listOf(video(42, caption = "一条公开视频")),
        )
        assertTrue(TelegramExportGuard.leaks(json).isEmpty())
        assertTrue(TelegramExportGuard.keepsReference(json, -1001234567890L, 42))
        assertFalse(json.contains("best_mp4_url"))
        val parsed = CatalogParsers.parseJson("演示频道.json", json)
        val item = parsed.posts.single().videos.single()
        assertEquals("telegram", item.mediaType)
        assertEquals("", item.mp4Url)
        assertEquals("-1001234567890:42", item.mediaKey)
        assertTrue(parsed.posts.single().postUrl.startsWith("https://t.me/demo/42"))
        val source = CatalogSource.resolve(SourceDocument(rawText = json, posts = parsed.posts), preferStored = false)
        assertEquals(SourceKind.Telegram, source.kind)
        assertEquals("@demo", source.handles.single())
        val privateJson = TelegramCatalog.document("私有频道", "", -1005L, listOf(video(7).copy(username = "")))
        assertTrue(privateJson.contains("\"account\":\"-1005\""))
        assertEquals("-1005", TelegramCatalog.refreshTarget("", -1005L))
        val x = CatalogParsers.parseJson(
            "x.json",
            """{"meta":{"source":"x","account":"Anaimiya"},"posts":[{"id":"1","url":"https://x.com/Anaimiya/status/1","videos":[{"best_mp4_url":"https://video.twimg.com/a.mp4"}]}]}""",
        )
        assertEquals("https://video.twimg.com/a.mp4", x.posts.single().videos.single().mp4Url)
        assertEquals(SourceKind.X, CatalogSource.resolve(SourceDocument(rawText = x.let { """{"meta":{"account":"Anaimiya"},"posts":[]}""" }, posts = x.posts), false).kind)
    }

    @Test
    fun exportOmitsSessionMaterialAndAuthStatesStayDistinct() {
        val parsed = CatalogParsers.parseJson(
            "演示频道.json",
            TelegramCatalog.document("演示频道", "demo", -1005L, listOf(video(7))),
        )
        val clip = clip("7").copy(
            mediaType = "telegram",
            mediaKey = "-1005:7",
            mp4Url = "",
            postUrl = "https://t.me/demo/7",
        )
        val catalog = com.holyvideo.app.data.CatalogEntity(
            id = "import:tg",
            name = "演示频道",
            sourceKind = "imported",
            fileName = "演示频道.json",
            storedPath = "/data/user/0/com.holyvideo.app/files/imports/secret.json",
            importedAt = 1L,
            clipCount = 1,
            playableCount = 1,
            sourcePlatform = "telegram",
            sourceAccounts = "@demo",
        )
        val exported = CatalogExport.document(catalog, CatalogExport.postsOf(listOf(clip)))
        assertTrue(TelegramExportGuard.leaks(exported).isEmpty())
        assertTrue(exported.contains("\"chat_id\":-1005"))
        assertFalse(exported.contains("best_mp4_url"))
        assertFalse(exported.contains(catalog.storedPath))
        assertEquals(TelegramPhase.NeedCode, TelegramAuth.phase("authorizationStateWaitCode"))
        assertEquals(TelegramPhase.NeedPassword, TelegramAuth.phase("authorizationStateWaitPassword"))
        assertEquals(TelegramPhase.Ready, TelegramAuth.phase("authorizationStateReady"))
        assertFalse(TelegramAuth.prompt(TelegramPhase.NeedCode).contains("短信"))
        assertTrue(parsed.posts.single().videos.single().mediaType == "telegram")
    }

    @Test
    fun playbackWaitsUntilTheSingleFileIsCached() {
        assertFalse(TelegramPlayback.ready("", false))
        assertFalse(TelegramPlayback.ready("/cache/a.mp4", false))
        assertTrue(TelegramPlayback.ready("/cache/a.mp4", true))
        assertEquals("/cache/a.mp4", TelegramPlayback.localPlaybackUrl("/cache/a.mp4"))
        assertNull(TelegramPlayback.localPlaybackUrl("https://video.twimg.com/a.mp4"))
        assertEquals(4_000L, TelegramPlayback.seekAfterBuffer(4_000L))
        assertEquals(20, TelegramFlood.seconds(429, "FLOOD_WAIT_20"))
        assertFalse(TelegramFlood.canWait(120))
        assertTrue(TelegramFlood.canWait(5))
    }

    private fun video(id: Long, caption: String = "v$id") = TelegramVideoMessage(
        chatId = -1001234567890L,
        messageId = id,
        dateUnix = 1_700_000_000L + id,
        caption = caption,
        width = 1280,
        height = 720,
        durationSec = 12,
        mime = "video/mp4",
        albumId = if (id == 2L) 9L else 0L,
        protectedContent = false,
        username = "demo",
    )

    private fun clip(id: String) = ClipEntity(
        catalogId = "c",
        itemKey = "$id#m",
        postId = id,
        mediaKey = "m",
        account = "",
        postUrl = "",
        caption = "",
        createdAtShanghai = "",
        createdAtEpochMs = 0L,
        possiblySensitive = false,
        mediaType = "video",
        durationMs = 0L,
        durationLabel = "",
        width = 0,
        height = 0,
        previewImageUrl = "",
        mp4Url = "https://video.twimg.com/$id.mp4",
        bitRate = 0,
        sortIndex = 0,
    )
}

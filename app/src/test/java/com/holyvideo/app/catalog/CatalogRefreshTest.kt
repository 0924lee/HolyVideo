package com.holyvideo.app.catalog

import com.holyvideo.app.data.CatalogEntity
import com.holyvideo.app.data.ClipEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogRefreshTest {
    @Test
    fun sourceUsesRecordedAccountsAndIgnoresTheDisplayName() {
        val naimi = CatalogSource.resolve(
            SourceDocument(
                rawText = """{"meta":{"name":"奶咪","accounts":{"Anaimiya":{"username":"Anaimiya","display_name":"Naimi奶咪"},"Anaimiya2":{"username":"Anaimiya2","display_name":"Naimi奶咪"}}}}""",
                posts = listOf(
                    post("Anaimiya", "https://x.com/Anaimiya/status/11", "https://video.twimg.com/a.mp4"),
                    post("Anaimiya2", "https://x.com/Anaimiya2/status/22", "https://video.twimg.com/b.mp4"),
                ),
                displayTitle = "我的奶咪",
                catalogName = "奶咪",
            ),
            preferStored = false,
        )
        assertEquals(SourceKind.X, naimi.kind)
        assertEquals(listOf("Anaimiya", "Anaimiya2"), naimi.handles)

        val renamed = CatalogSource.resolve(
            SourceDocument(
                posts = listOf(post("FXHMRW", "https://x.com/FXHMRW/status/33", "https://video.twimg.com/c.mp4")),
                displayTitle = "小仙云",
                catalogName = "FXHMRW",
            ),
            preferStored = false,
        )
        assertEquals(listOf("FXHMRW"), renamed.handles)

        val fantasy = CatalogSource.resolve(
            SourceDocument(
                posts = listOf(post("qiquwai1", "https://x.com/qiquwai1/status/44", "https://video.twimg.com/d.mp4")),
                displayTitle = "幻想坊",
                catalogName = "幻想坊",
            ),
            preferStored = false,
        )
        assertEquals(listOf("qiquwai1"), fantasy.handles)
        assertFalse(fantasy.handles.contains("幻想坊"))

        val youzi = CatalogSource.resolve(
            SourceDocument(
                posts = listOf(post("youzi0d000721", "https://x.com/youzi0d000721/status/55", "https://video.twimg.com/e.mp4")),
                displayTitle = "youzi0d000721",
                catalogName = "NotTheRealUser",
            ),
            preferStored = false,
        )
        assertEquals(listOf("youzi0d000721"), youzi.handles)
        assertFalse(youzi.handles.contains("NotTheRealUser"))
    }

    @Test
    fun aPrettyNameOrFileTitleIsNotEnoughToGuessAnAccount() {
        val onlyTitle = CatalogSource.resolve(
            SourceDocument(displayTitle = "qiquwai1", catalogName = "qiquwai1"),
            preferStored = false,
        )
        assertEquals(SourceKind.NeedsConfig, onlyTitle.kind)
        assertTrue(onlyTitle.handles.isEmpty())
        assertTrue(onlyTitle.message.contains("显示名"))
    }

    @Test
    fun storedSourceWinsOverTheDisplayName() {
        val resolved = CatalogSource.resolve(
            SourceDocument(
                posts = listOf(post("OtherUser", "https://x.com/OtherUser/status/1", "https://video.twimg.com/a.mp4")),
                displayTitle = "幻想坊",
                catalogName = "qiquwai1",
                storedPlatform = "x",
                storedAccounts = "qiquwai1",
            ),
            preferStored = true,
        )
        assertEquals(listOf("qiquwai1"), resolved.handles)
    }

    @Test
    fun bilibiliMediaIsUnsupportedEvenIfATitleLooksLikeAHandle() {
        val resolved = CatalogSource.resolve(
            SourceDocument(
                rawText = """{"meta":{"name":"某UP"},"posts":[{"url":"https://www.bilibili.com/video/BV1xx","videos":[{"best_mp4_url":"https://upos-sz-mirrorcos.bilivideo.com/ok.mp4"}]}]}""",
                posts = listOf(
                    post("up123456", "https://x.com/up123456/status/123", "https://upos-sz-mirrorcos.bilivideo.com/ok.mp4"),
                ),
                displayTitle = "up123456",
                catalogName = "up123456",
            ),
            preferStored = false,
        )
        assertEquals(SourceKind.Unsupported, resolved.kind)
        assertTrue(resolved.handles.isEmpty())
        assertTrue(resolved.message.contains("哔哩哔哩"))
        assertFalse(resolved.handles.contains("up123456"))
    }

    @Test
    fun oldCatalogWithoutMetaStillResolvesFromPostUrls() {
        val resolved = CatalogSource.resolve(
            SourceDocument(
                posts = listOf(post("youzi0d000721", "https://x.com/youzi0d000721/status/9", "https://video.twimg.com/old.mp4")),
                displayTitle = "旧目录",
                catalogName = "videos",
            ),
            preferStored = true,
        )
        assertEquals(listOf("youzi0d000721"), resolved.handles)
    }

    @Test
    fun explicitConfigureRejectsANonHandleAndKeepsARealOne() {
        val rejected = runCatching { CatalogSource.configure("幻想坊") }
        assertTrue(rejected.exceptionOrNull() is IllegalArgumentException)
        assertEquals(listOf("qiquwai1", "FXHMRW"), CatalogSource.configure("@qiquwai1 FXHMRW").handles)
    }

    @Test
    fun successfulRefreshReplacesOldPostsAndKeepsIdentity() {
        val existing = listOf(
            clip("100#13_1", "100", "13_1", "https://video.twimg.com/old.mp4", "old-variants"),
            clip("200#13_2", "200", "13_2", "https://video.twimg.com/keep.mp4", "keep-variants"),
        )
        val incoming = listOf(
            clip("100#13_1", "100", "13_1", "https://video.twimg.com/new.mp4", "new-variants"),
            clip("300#13_3", "300", "13_3", "https://video.twimg.com/added.mp4", "added-variants"),
        )
        val write = CatalogRefresh.writeFor(existing, incoming, complete = true, kind = RefreshKind.Updated)
        val stored = write.clips!!
        assertEquals(listOf("300", "100"), stored.map { it.postId })
        assertEquals("https://video.twimg.com/new.mp4", stored.first { it.postId == "100" }.mp4Url)
        assertEquals("new-variants", stored.first { it.postId == "100" }.variantsJson)
        assertFalse(stored.any { it.postId == "200" })
        assertEquals(1, write.removed)

        val before = CatalogEntity(
            id = "import:qiquwai1",
            name = "qiquwai1",
            sourceKind = "imported",
            fileName = "qiquwai1.json",
            storedPath = "/data/imports/qiquwai1.json",
            importedAt = 5L,
            clipCount = 2,
            playableCount = 2,
            customName = "幻想坊",
            sourcePlatform = "x",
            sourceAccounts = "qiquwai1",
        )
        val after = CatalogRefresh.rowAfter(before, stored, 99L)
        assertEquals(before.id, after.id)
        assertEquals(before.name, after.name)
        assertEquals("幻想坊", after.customName)
        assertEquals("qiquwai1", after.sourceAccounts)
        assertEquals("x", after.sourcePlatform)
        assertEquals(before.fileName, after.fileName)
        assertEquals(before.storedPath, after.storedPath)
        assertEquals(99L, after.refreshedAt)
        assertEquals(2, after.clipCount)
        assertEquals("", after.coverUrl)
    }

    @Test
    fun rowAfterUsesOnlyTheNewestHttpPreview() {
        val older = clip("1#a", "1", "a", "https://video.twimg.com/old.mp4", "").copy(
            previewImageUrl = "https://cdn.example/older.jpg",
            createdAtEpochMs = 1L,
        )
        val newest = clip("9#b", "9", "b", "https://video.twimg.com/new.mp4", "").copy(
            previewImageUrl = "https://cdn.example/newest.jpg?sig=keep",
            createdAtEpochMs = 9L,
            sortIndex = 4,
        )
        val stored = CatalogRefresh.writeFor(emptyList(), listOf(older, newest), complete = true, kind = RefreshKind.Updated).clips!!
        assertEquals(0, stored.first { it.postId == "9" }.sortIndex)
        val before = CatalogEntity(
            id = "import:qiquwai1",
            name = "qiquwai1",
            sourceKind = "imported",
            fileName = "qiquwai1.json",
            storedPath = "/data/imports/qiquwai1.json",
            importedAt = 5L,
            clipCount = 1,
            playableCount = 1,
            coverUrl = "https://cdn.example/stale.jpg",
        )
        val after = CatalogRefresh.rowAfter(before, stored, 5L)
        assertEquals("https://cdn.example/newest.jpg?sig=keep", after.coverUrl)
        assertEquals("qiquwai1.json", after.fileName)

        val missing = newest.copy(previewImageUrl = "")
        val cleared = CatalogRefresh.writeFor(emptyList(), listOf(older, missing), complete = true, kind = RefreshKind.Updated).clips.orEmpty()
        assertEquals("", CatalogRefresh.rowAfter(after, cleared, 6L).coverUrl)
        assertEquals("", CatalogRefresh.rowAfter(after, emptyList(), 7L).coverUrl)
        assertEquals(
            "",
            CatalogCover.fromFirst(
                listOf(
                    missing.copy(sortIndex = 0, previewImageUrl = "not a url"),
                    older.copy(sortIndex = 1),
                ),
            ),
        )
        assertEquals("", CatalogCover.httpUrl("file:///tmp/frame.jpg"))
        val telegram = missing.copy(sortIndex = 0, mediaType = "telegram", mediaKey = "100:7", previewImageUrl = "")
        val later = older.copy(sortIndex = 1, mediaType = "telegram", mediaKey = "100:8")
        assertEquals("tg:100:7", CatalogCover.fromFirst(listOf(later, telegram)))
        assertEquals("100:7", CatalogCover.telegramKey(" tg:100:7 "))
        assertEquals("", CatalogCover.telegramKey("https://cdn.example/a.jpg"))
        assertEquals("HTTPS://CDN.example/A.jpg", CatalogCover.httpUrl("  HTTPS://CDN.example/A.jpg  "))
        val renamed = CatalogNames.apply(after, "新名字")
        assertEquals(after.coverUrl, renamed.coverUrl)
        assertEquals("新名字", renamed.customName)
    }

    @Test
    fun failureCancelAndIncompleteDoNotReplaceTheCatalog() {
        val existing = listOf(clip("100#13_1", "100", "13_1", "https://video.twimg.com/old.mp4", "old-variants"))
        val incoming = listOf(clip("300#13_3", "300", "13_3", "https://video.twimg.com/new.mp4", "new-variants"))
        assertNull(CatalogRefresh.writeFor(existing, incoming, complete = true, RefreshKind.Failed).clips)
        assertNull(CatalogRefresh.writeFor(existing, incoming, complete = true, RefreshKind.Cancelled).clips)
        assertNull(CatalogRefresh.writeFor(existing, incoming, complete = true, RefreshKind.Retained).clips)
        assertNull(CatalogRefresh.writeFor(existing, incoming, complete = false, RefreshKind.Updated).clips)
        assertNull(CatalogRefresh.writeFor(existing, emptyList(), complete = false, RefreshKind.Updated).clips)
    }

    @Test
    fun aCompleteEmptyFetchReplacesWithNothing() {
        val existing = listOf(clip("100#13_1", "100", "13_1", "https://video.twimg.com/old.mp4", "old-variants"))
        val write = CatalogRefresh.writeFor(existing, emptyList(), complete = true, RefreshKind.Updated)
        assertEquals(emptyList<ClipEntity>(), write.clips)
        assertEquals(1, write.removed)
    }

    @Test
    fun batchKeepsAFailedCatalogAndReplacesOnlyTheSuccessfulOne() {
        val failedOld = listOf(clip("100#13_1", "100", "13_1", "https://video.twimg.com/old.mp4", "old-variants"))
        val otherOld = listOf(clip("9#13_9", "9", "13_9", "https://video.twimg.com/geek-old.mp4", "old"))
        val otherNew = listOf(clip("8#13_8", "8", "13_8", "https://video.twimg.com/geek-new.mp4", "new"))
        assertNull(CatalogRefresh.writeFor(failedOld, otherNew, complete = false, RefreshKind.Failed).clips)
        val replaced = CatalogRefresh.writeFor(otherOld, otherNew, complete = true, RefreshKind.Updated)
        assertEquals(listOf("8"), replaced.clips!!.map { it.postId })
        assertFalse(replaced.clips!!.any { it.postId == "100" || it.postId == "9" })
        var progress = CatalogRefresh.note(BatchProgress(), RefreshKind.Failed)
        progress = CatalogRefresh.note(progress, RefreshKind.Updated)
        assertEquals(1, progress.failed)
        assertEquals(1, progress.succeeded)
        assertNull(progress.stop)
    }

    @Test
    fun refreshedBundledContentIsNotReplacedByReseed() {
        assertFalse(CatalogRefresh.bundledContentStays(0L))
        assertTrue(CatalogRefresh.bundledContentStays(10L))
    }

    @Test
    fun batchCountsFailuresAndStopsAfterAuthOrCancel() {
        var progress = CatalogRefresh.note(BatchProgress(), RefreshKind.Updated)
        progress = CatalogRefresh.note(progress, RefreshKind.Failed)
        progress = CatalogRefresh.note(progress, RefreshKind.Skipped)
        progress = CatalogRefresh.note(progress, RefreshKind.Auth)
        progress = CatalogRefresh.note(progress, RefreshKind.Updated)
        assertEquals(1, progress.succeeded)
        assertEquals(2, progress.failed)
        assertEquals(1, progress.skipped)
        assertEquals(BatchProgress.Stop.Auth, progress.stop)

        var cancelled = CatalogRefresh.note(BatchProgress(), RefreshKind.Updated)
        cancelled = CatalogRefresh.note(cancelled, RefreshKind.Cancelled)
        cancelled = CatalogRefresh.note(cancelled, RefreshKind.Failed)
        assertEquals(1, cancelled.succeeded)
        assertEquals(0, cancelled.failed)
        assertEquals(BatchProgress.Stop.Cancel, cancelled.stop)
        assertEquals(1, CatalogRefresh.RATE_LIMIT_RETRIES)
    }

    @Test
    fun exportKeepsTheCustomTitleAndTheRealSourceAccount() {
        val catalog = CatalogEntity(
            id = "import:qiquwai1",
            name = "qiquwai1",
            sourceKind = "imported",
            fileName = "qiquwai1.json",
            storedPath = "auth_token=secret; ct0=hidden; holyvideo_x_cookies",
            importedAt = 1L,
            clipCount = 1,
            playableCount = 1,
            customName = "幻想坊",
            sourcePlatform = "x",
            sourceAccounts = "qiquwai1",
        )
        val json = CatalogExport.document(
            catalog,
            listOf(post("qiquwai1", "https://x.com/qiquwai1/status/44", "https://video.twimg.com/d.mp4")),
        )
        assertTrue(json.contains("\"name\":\"幻想坊\""))
        assertTrue(json.contains("\"account\":\"qiquwai1\""))
        assertFalse(json.contains("幻想坊\",\"account\""))
        assertFalse(json.contains("auth_token"))
        assertFalse(json.contains("ct0="))
        assertFalse(json.contains("holyvideo_x_cookies"))
        val again = CatalogSource.resolve(
            SourceDocument(rawText = json, displayTitle = "幻想坊", catalogName = "幻想坊"),
            preferStored = false,
        )
        assertEquals(listOf("qiquwai1"), again.handles)
    }

    private fun post(account: String, url: String, mp4: String) = PostRecord(
        account = account,
        postId = url.substringAfterLast('/'),
        postUrl = url,
        videos = listOf(VideoAsset(mp4Url = mp4, mediaKey = "m", account = account, postUrl = url)),
    )

    private fun clip(itemKey: String, postId: String, mediaKey: String, url: String, variants: String) = ClipEntity(
        catalogId = "c",
        itemKey = itemKey,
        postId = postId,
        mediaKey = mediaKey,
        account = "qiquwai1",
        postUrl = "https://x.com/qiquwai1/status/$postId",
        caption = "caption",
        createdAtShanghai = "2026-01-01 00:00",
        createdAtEpochMs = postId.toLong(),
        possiblySensitive = false,
        mediaType = "video",
        durationMs = 1_000L,
        durationLabel = "0:01",
        width = 720,
        height = 1280,
        previewImageUrl = "",
        mp4Url = url,
        bitRate = 100,
        sortIndex = 0,
        variantsJson = variants,
    )
}

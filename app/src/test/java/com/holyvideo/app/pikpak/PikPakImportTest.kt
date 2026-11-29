package com.holyvideo.app.pikpak

import com.holyvideo.app.catalog.CatalogParsers
import com.holyvideo.app.catalog.CatalogSource
import com.holyvideo.app.catalog.QualityTier
import com.holyvideo.app.catalog.SourceDocument
import com.holyvideo.app.catalog.SourceKind
import com.holyvideo.app.catalog.directlyPlayable
import com.holyvideo.app.player.PlaybackDebugLog
import com.holyvideo.app.ui.pikpakImportTitle
import com.holyvideo.app.ui.pikpakImportWrites
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PikPakImportTest {
    @Test
    fun catalogKeepsIdentityAndDropsSecrets() {
        val json = PikPakCatalog.document(
            title = "片子",
            accountId = "user-sub",
            folderId = "folder-1",
            folderPath = "片子",
            videos = listOf(
                PikPakNode(
                    id = "file-1",
                    name = "clip.mkv",
                    folder = false,
                    hash = "ABCDEF",
                    thumbnail = "https://cdn.example/thumb?expire=1",
                    durationSec = 12,
                    width = 1920,
                    height = 1080,
                    variants = listOf(
                        PikPakVariantDraft(null, "原文件", 1920, 1080, original = true),
                        PikPakVariantDraft("media-1080", "1080P", 1920, 1080),
                    ),
                ),
            ),
        )
        assertFalse(json.contains("access_token"))
        assertFalse(json.contains("refresh_token"))
        assertFalse(json.contains("password"))
        assertFalse(json.contains("best_mp4_url"))
        assertTrue(json.contains("\"source\": \"pikpak\"") || json.contains("\"source\":\"pikpak\""))
        assertTrue(json.contains("user-sub"))
        assertTrue(json.contains("ABCDEF"))
        assertTrue(json.contains("file-1"))
        assertFalse(json.contains("https://cdn.example/video"))
        val parsed = CatalogParsers.parseFile("片子.json", json)
        val video = parsed.posts.single().videos.single()
        assertEquals("pikpak", video.mediaType)
        assertEquals("", video.mp4Url)
        assertTrue(directlyPlayable(video.mediaType, video.mp4Url))
        val ref = PikPakRef.parse(video.mediaKey)
        assertEquals("ABCDEF", ref?.gcid)
        assertEquals("file-1", ref?.fileId)
        assertEquals("folder-1", ref?.folderId)
        assertNull(ref?.mediaId)
        assertEquals(2, video.variants.size)
        assertTrue(video.variants.all { it.url.startsWith("holyvideo-pp://") })
        assertTrue(video.variants.none { it.url.startsWith("http") })
        val source = CatalogSource.resolve(
            SourceDocument(rawText = json, posts = parsed.posts),
            preferStored = false,
        )
        assertEquals(SourceKind.PikPak, source.kind)
        assertEquals(listOf("user-sub"), source.handles)
    }

    @Test
    fun newImportUsesTheSelectedFolderName() {
        val path = listOf(
            PikPakFolder("parent", "Shared"),
            PikPakFolder("child", "Selected"),
        )
        assertEquals("Selected", pikpakImportTitle(path))
        assertEquals("Only", pikpakImportTitle(listOf(PikPakFolder("one", "Only"))))
        assertEquals("网盘根目录", pikpakImportTitle(emptyList()))
        assertEquals("未命名文件夹", pikpakImportTitle(listOf(PikPakFolder("blank", "  "))))
        val title = pikpakImportTitle(path)
        val browse = path.joinToString("/") { it.name }
        val json = PikPakCatalog.document(
            title = title,
            accountId = "account-id",
            folderId = "child",
            folderPath = browse,
            videos = listOf(video("clip")),
        )
        assertFalse(title.contains("/"))
        assertTrue(json.contains("\"name\": \"Selected\"") || json.contains("\"name\":\"Selected\""))
        assertTrue(json.contains("Shared/Selected"))
        val parsed = CatalogParsers.parseFile("$title.json", json)
        assertEquals("Selected", parsed.suggestedName)
    }

    @Test
    fun qualityDoesNotInventAMissingRung() {
        val options = PikPakQualities.fromDrafts(
            listOf(PikPakVariantDraft(null, "原文件", 1280, 720, original = true)),
        )
        assertEquals(1, options.size)
        assertTrue(options.single().original)
        assertEquals("原文件", options.single().label)
        val picked = PikPakQualities.select(options, QualityTier(QualityTier.SIDE, 1080))
        assertEquals(720, picked?.shortSide)
        val highest = PikPakQualities.select(
            PikPakQualities.fromDrafts(
                listOf(
                    PikPakVariantDraft(null, "原文件", 1920, 1080, original = true),
                    PikPakVariantDraft("m720", "720P", 1280, 720),
                ),
            ),
            QualityTier.HIGHEST,
        )
        assertEquals(1080, highest?.shortSide)
    }

    @Test
    fun walkStopsEarlyAndSaysSo() = runBlocking {
        val tree = mapOf(
            "" to listOf(PikPakNode("a", "A", folder = true), video("root")),
            "a" to listOf(PikPakNode("b", "B", folder = true), video("inside")),
            "b" to listOf(video("deep")),
        )
        val stopped = PikPakWalk.collect(
            rootId = "",
            list = { parent -> tree[parent].orEmpty() },
            limits = PikPakWalkLimits(maxFolders = 1, maxDepth = 8, maxMillis = 60_000),
        )
        assertEquals(PikPakWalkStop.Folders, stopped.stop)
        assertTrue(stopped.videos.isNotEmpty())
        val message = PikPakWalk.message("片子", stopped)
        assertTrue(message.contains("没有列完"))
        assertTrue(message.contains("没有写入"))
        assertFalse(message.contains("已写入"))
        assertFalse(pikpakImportWrites(stopped.stop, stopped.videos.size))
        val cancelled = PikPakWalk.collect(
            rootId = "",
            list = { parent -> tree[parent].orEmpty() },
            shouldContinue = { false },
        )
        assertEquals(PikPakWalkStop.Cancelled, cancelled.stop)
        assertEquals(0, cancelled.foldersListed)
        val cancelText = PikPakWalk.message("片子", cancelled)
        assertTrue(cancelText.contains("已取消"))
        assertFalse(cancelText.contains("已经列完"))
        assertFalse(cancelText.contains("没有视频"))
        assertFalse(pikpakImportWrites(cancelled.stop, cancelled.videos.size))
        val empty = PikPakWalk.collect(
            rootId = "gone",
            list = { emptyList() },
        )
        assertNull(empty.stop)
        assertEquals(0, empty.videos.size)
        assertEquals(1, empty.foldersListed)
        val emptyText = PikPakWalk.message("片子", empty)
        assertTrue(emptyText.contains("没有视频"))
        assertFalse(emptyText.contains("已取消"))
        assertFalse(pikpakImportWrites(empty.stop, empty.videos.size))
    }

    @Test
    fun nestedVideosSurvivePagingAndMixedFiles() = runBlocking {
        val pages = mapOf(
            "root" to listOf(
                PikPakPageBatch(
                    listOf(PikPakNode("sub", "子文件夹", folder = true), PikPakNode("note", "说明.txt", folder = false)),
                    "page-2",
                ),
                PikPakPageBatch(listOf(video("later")), ""),
            ),
            "sub" to listOf(PikPakPageBatch(listOf(video("inside")), "")),
        )
        val seen = mutableMapOf<String, Int>()
        val result = PikPakWalk.collect(
            rootId = "root",
            list = { parent ->
                val batches = pages[parent].orEmpty()
                val gathered = PikPakPages.gather(
                    load = { token ->
                        val index = if (token.isEmpty()) 0 else token.removePrefix("page-").toInt() - 1
                        batches[index]
                    },
                )
                seen[parent] = gathered.pages
                assertNull(gathered.stop)
                gathered.nodes
            },
        )
        assertNull(result.stop)
        assertEquals(setOf("hash-later", "hash-inside"), result.videos.map { it.hash }.toSet())
        assertEquals(2, seen["root"])
        assertEquals(1, seen["sub"])
        assertTrue(pikpakImportWrites(result.stop, result.videos.size))
        val text = PikPakWalk.message("片子", result)
        assertTrue(text.contains("收入 2 个视频"))
        assertFalse(text.contains("已取消"))
    }

    @Test
    fun pageGatherStopsOnRepeatTokenAndOnCancel() = runBlocking {
        val repeated = PikPakPages.gather(
            load = { PikPakPageBatch(listOf(video("only")), "again") },
            maxPages = 5,
        )
        assertEquals(PikPakWalkStop.Error, repeated.stop)
        assertEquals(2, repeated.pages)
        var calls = 0
        val cancelled = PikPakPages.gather(
            load = {
                calls += 1
                PikPakPageBatch(listOf(video("one")), "next")
            },
            shouldContinue = { calls == 0 },
        )
        assertEquals(PikPakWalkStop.Cancelled, cancelled.stop)
        assertEquals(1, cancelled.pages)
        var pageNumber = 0
        val capped = PikPakPages.gather(
            load = {
                pageNumber += 1
                PikPakPageBatch(listOf(video("page$pageNumber")), "token-$pageNumber")
            },
            maxPages = 2,
        )
        assertEquals(PikPakWalkStop.Pages, capped.stop)
        assertEquals(2, capped.pages)
        assertFalse(PikPakWalk.message("片子", PikPakWalkResult(emptyList(), 0, PikPakWalkStop.Pages)).contains("已写入"))
    }

    @Test
    fun finishedListingJobDoesNotCancelTheNextImport() {
        val finished = Job()
        finished.complete()
        val run = PikPakImportRun()
        val token = run.tryStart()
        assertTrue(token != null)
        assertFalse(finished.isActive)
        assertTrue(run.allow(token!!))
        assertNull(run.tryStart())
        run.cancel()
        assertFalse(run.allow(token))
        assertFalse(run.running())
        run.finish(token)
        val again = run.tryStart()
        assertTrue(again != null)
        assertTrue(run.allow(again!!))
        run.finish(again)
    }

    @Test
    fun videoDetectionKeepsDurationWithoutAMime() {
        val bare = PikPakNode("id", "无后缀", folder = false, durationSec = 12, hash = "abc")
        val text = PikPakNode("id2", "说明.txt", folder = false, mime = "text/plain")
        assertTrue(PikPakWalk.isVideo(bare))
        assertFalse(PikPakWalk.isVideo(text))
        assertFalse(PikPakWalk.isVideo(PikPakNode("id3", "目录", folder = true)))
    }

    @Test
    fun repeatLoginDoesNotStartASecondAttempt() {
        val gate = PikPakLoginGate()
        assertTrue(gate.tryStart())
        assertFalse(gate.tryStart())
        assertTrue(gate.isRunning())
        gate.finish()
        assertTrue(gate.tryStart())
        gate.finish()
    }

    @Test
    fun playbackDebugRedactsTokens() {
        val raw = "access_token=SECRET refresh_token: ALSOSECRET \"password\":\"hunter2\" bearer ABCDEF"
        val clean = PlaybackDebugLog.sanitize(raw)
        assertFalse(clean.contains("SECRET"))
        assertFalse(clean.contains("ALSOSECRET"))
        assertFalse(clean.contains("hunter2"))
        assertFalse(clean.contains("ABCDEF"))
        assertTrue(clean.contains("redacted"))
    }

    @Test
    fun streamUrlRoundTripDoesNotCarryASignature() {
        val url = PikPakPlayback.streamUrl("ABCDEF", "file-1", "media-1080")
        assertFalse(url.contains("expire"))
        assertFalse(url.contains("token"))
        val parsed = PikPakPlayback.parse(url)
        assertEquals("ABCDEF", parsed?.first)
        assertEquals("file-1", parsed?.second)
        assertEquals("media-1080", parsed?.third)
        assertTrue(directlyPlayable("pikpak", ""))
    }

    private fun video(name: String) = PikPakNode(
        id = "id-$name",
        name = "$name.mp4",
        folder = false,
        mime = "video/mp4",
        hash = "hash-$name",
    )
}

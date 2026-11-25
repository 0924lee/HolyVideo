package com.holyvideo.app.pikpak

import com.holyvideo.app.catalog.CatalogParsers
import com.holyvideo.app.catalog.CatalogSource
import com.holyvideo.app.catalog.QualityTier
import com.holyvideo.app.catalog.SourceDocument
import com.holyvideo.app.catalog.SourceKind
import com.holyvideo.app.catalog.directlyPlayable
import com.holyvideo.app.player.PlaybackDebugLog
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
        assertTrue(message.contains("文件夹"))
        val cancelled = PikPakWalk.collect(
            rootId = "",
            list = { parent -> tree[parent].orEmpty() },
            shouldContinue = { false },
        )
        assertEquals(PikPakWalkStop.Cancelled, cancelled.stop)
        assertTrue(PikPakWalk.message("片子", cancelled).contains("已取消"))
        assertFalse(com.holyvideo.app.ui.pikpakImportWrites(cancelled.stop))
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

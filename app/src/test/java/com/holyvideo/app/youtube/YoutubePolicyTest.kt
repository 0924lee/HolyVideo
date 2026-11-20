package com.holyvideo.app.youtube

import com.holyvideo.app.data.CatalogEntity
import com.holyvideo.app.catalog.CatalogExport
import com.holyvideo.app.catalog.CatalogParsers
import com.holyvideo.app.catalog.CatalogRefresh
import com.holyvideo.app.catalog.CatalogSource
import com.holyvideo.app.catalog.QualityTier
import com.holyvideo.app.catalog.RefreshKind
import com.holyvideo.app.catalog.SourceDocument
import com.holyvideo.app.catalog.SourceKind
import com.holyvideo.app.data.ClipEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class YoutubePolicyTest {
    @Test
    fun parsesWatchShortsPlaylistAndChannel() {
        assertEquals("jNQXAC9IVRw", YoutubeLinks.parse("https://www.youtube.com/watch?v=jNQXAC9IVRw")?.id)
        assertEquals(YoutubeTarget.Kind.Video, YoutubeLinks.parse("https://youtu.be/jNQXAC9IVRw")?.kind)
        assertEquals("jNQXAC9IVRw", YoutubeLinks.parse("https://www.youtube.com/shorts/jNQXAC9IVRw")?.id)
        assertEquals(YoutubeTarget.Kind.Playlist, YoutubeLinks.parse("https://www.youtube.com/playlist?list=PLabc")?.kind)
        assertEquals(YoutubeTarget.Kind.Channel, YoutubeLinks.parse("https://www.youtube.com/@Demo")?.kind)
        assertEquals(YoutubeTarget.Kind.Live, YoutubeLinks.parse("https://www.youtube.com/live/jNQXAC9IVRw")?.kind)
        assertEquals("jNQXAC9IVRw", YoutubeLinks.parse("/youtu.be/jNQXAC9IVRw?si=test")?.id)
        assertEquals("https://youtu.be/jNQXAC9IVRw?si=test", YoutubeLinks.normalizeInput("/youtu.be/jNQXAC9IVRw?si=test"))
        assertEquals("https://www.youtube.com/watch?v=jNQXAC9IVRw", YoutubeLinks.parse("https://www.youtube.com/watch?v=jNQXAC9IVRw")?.url)
        assertNull(YoutubeLinks.parse("https://x.com/demo/status/1"))
    }

    @Test
    fun pairsVideoOnlyWithAudioAndPrefersAvcAtTheHighestRung() {
        val videos = listOf(
            track(itag = 313, height = 2160, codec = "vp9", videoOnly = true, container = "webm"),
            track(itag = 137, height = 1080, codec = "avc1", videoOnly = true, container = "mp4"),
            track(itag = 22, height = 720, codec = "avc1", videoOnly = false, container = "mp4"),
        )
        val audios = listOf(
            YoutubeAudioTrack(140, "mp4a.40.2", 128000, original = true),
            YoutubeAudioTrack(251, "opus", 160000, original = true),
        )
        val pairs = YoutubeLadder.pairs(videos, audios)
        assertEquals(listOf(313, 137, 22), pairs.map { it.video.itag })
        assertEquals(251, pairs.first { it.video.itag == 313 }.audio?.itag)
        assertEquals(140, pairs.first { it.video.itag == 137 }.audio?.itag)
        assertNull(pairs.first { it.video.itag == 22 }.audio)
        assertEquals(313, YoutubeLadder.select(pairs, QualityTier.HIGHEST)?.video?.itag)
        val lower = YoutubeLadder.select(pairs, QualityTier.decode("side:720"))
        assertEquals(22, lower?.video?.itag)
    }

    @Test
    fun doesNotInventARungThatWasNotReturned() {
        val pairs = YoutubeLadder.pairs(
            listOf(track(18, 360, "avc1", videoOnly = false, container = "mp4")),
            emptyList(),
        )
        assertEquals(1, pairs.size)
        assertEquals(360, pairs.single().video.height)
        assertNull(YoutubeLadder.select(emptyList(), QualityTier.HIGHEST))
    }

    @Test
    fun cacheKeyIgnoresTheSignedUrlAndRetryStopsAfterOne() {
        val first = YoutubeLadder.mediaCacheKey("jNQXAC9IVRw", 137, "avc1.640028")
        val second = YoutubeLadder.mediaCacheKey("jNQXAC9IVRw", 137, "avc1.4d401f")
        assertEquals(first, second)
        assertFalse(first.contains("http"))
        assertTrue(YoutubeLadder.allowAnotherResolve(0))
        assertFalse(YoutubeLadder.allowAnotherResolve(1))
    }

    @Test
    fun qualityChangeKeepsPositionAndPauseUnlessTheRungIsTheSame() {
        val changed = YoutubeLadder.switch("holyvideo-yt://id/137/140/avc1", "holyvideo-yt://id/136/140/avc1", 15_000L, true)
        assertEquals(15_000L, changed?.seekMs)
        assertTrue(changed?.stayPaused == true)
        assertNull(YoutubeLadder.switch("same", "same", 15_000L, false))
    }

    @Test
    fun oldXJsonStillImportsAndYoutubeJsonKeepsTheWatchUrl() {
        val x = CatalogParsers.parseJson(
            "x.json",
            """{"meta":{"name":"奶咪","account":"Anaimiya"},"posts":[{"id":"1","url":"https://x.com/Anaimiya/status/1","videos":[{"best_mp4_url":"https://video.twimg.com/a.mp4"}]}]}""",
        )
        assertEquals("https://video.twimg.com/a.mp4", x.posts.single().videos.single().mp4Url)
        assertEquals("video", x.posts.single().videos.single().mediaType)
        val youtube = CatalogParsers.parseJson(
            "youtube.json",
            """{"meta":{"name":"演示","source":"youtube","account":"https://www.youtube.com/watch?v=jNQXAC9IVRw"},"posts":[{"id":"jNQXAC9IVRw","url":"https://www.youtube.com/watch?v=jNQXAC9IVRw","caption":"Me at the zoo","videos":[{"media_type":"youtube","media_key":"jNQXAC9IVRw","duration_ms":19000}]}]}""",
        )
        val video = youtube.posts.single().videos.single()
        assertEquals("youtube", video.mediaType)
        assertEquals("", video.mp4Url)
        assertEquals("https://www.youtube.com/watch?v=jNQXAC9IVRw", video.postUrl)
        assertEquals("jNQXAC9IVRw", video.mediaKey)
        val source = CatalogSource.resolve(
            SourceDocument(rawText = """{"meta":{"source":"youtube","account":"https://www.youtube.com/watch?v=jNQXAC9IVRw"}}""", posts = youtube.posts),
            preferStored = false,
        )
        assertEquals(SourceKind.Youtube, source.kind)
        assertEquals("https://www.youtube.com/watch?v=jNQXAC9IVRw", source.handles.single())
    }

    @Test
    fun exportKeepsWatchUrlAndDoesNotWriteASignedMediaUrl() {
        val catalog = CatalogEntity(
            id = "import:yt",
            name = "演示",
            sourceKind = "imported",
            fileName = "youtube.json",
            storedPath = "/tmp/youtube.json",
            importedAt = 1L,
            clipCount = 1,
            playableCount = 1,
            customName = "动物园",
            sourcePlatform = "youtube",
            sourceAccounts = "https://www.youtube.com/watch?v=jNQXAC9IVRw",
        )
        val clip = ClipEntity(
            catalogId = catalog.id,
            itemKey = "jNQXAC9IVRw#jNQXAC9IVRw",
            postId = "jNQXAC9IVRw",
            mediaKey = "jNQXAC9IVRw",
            account = "jawed",
            postUrl = "https://www.youtube.com/watch?v=jNQXAC9IVRw",
            caption = "Me at the zoo",
            createdAtShanghai = "",
            createdAtEpochMs = 0L,
            possiblySensitive = false,
            mediaType = "youtube",
            durationMs = 19_000L,
            durationLabel = "",
            width = 0,
            height = 0,
            previewImageUrl = "",
            mp4Url = "",
            bitRate = 0,
            sortIndex = 0,
        )
        val json = CatalogExport.document(catalog, CatalogExport.postsOf(listOf(clip)))
        assertTrue(json.contains(""""source":"youtube""""))
        assertTrue(json.contains(""""account":"https://www.youtube.com/watch?v=jNQXAC9IVRw""""))
        assertTrue(json.contains("动物园"))
        assertTrue(json.contains("watch?v=jNQXAC9IVRw"))
        assertFalse(json.contains("best_mp4_url"))
        assertFalse(json.contains("googlevideo"))
    }

    @Test
    fun incompleteRefreshDoesNotReplaceAndCompleteRefreshDropsOldPosts() {
        val oldClip = clip("old")
        val incoming = listOf(clip("new"))
        assertNull(CatalogRefresh.writeFor(listOf(oldClip), incoming, complete = false, RefreshKind.Updated).clips)
        val replaced = CatalogRefresh.writeFor(listOf(oldClip), incoming, complete = true, RefreshKind.Updated)
        assertEquals(listOf("new"), replaced.clips!!.map { it.postId })
        assertFalse(replaced.clips!!.any { it.postId == "old" })
    }

    private fun track(itag: Int, height: Int, codec: String, videoOnly: Boolean, container: String) = YoutubeVideoTrack(
        itag = itag,
        width = height * 16 / 9,
        height = height,
        fps = 30,
        codec = codec,
        bitrate = height * 1000,
        videoOnly = videoOnly,
        container = container,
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
        mediaType = "youtube",
        durationMs = 0L,
        durationLabel = "",
        width = 0,
        height = 0,
        previewImageUrl = "",
        mp4Url = "",
        bitRate = 0,
        sortIndex = 0,
    )
}

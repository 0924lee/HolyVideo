package com.holyvideo.app.catalog

import com.holyvideo.app.data.ClipEntity
import com.holyvideo.app.data.playbackUrl
import com.holyvideo.app.data.playbackVariants
import com.holyvideo.app.player.SeekMath
import com.holyvideo.app.ui.PlaylistNavigation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackFeatureTest {
    @Test
    fun oldBestMp4StaysASingleRealSource() {
        val parsed = CatalogParsers.parseJson("videos.json", ONLY_BEST)
        val asset = parsed.posts.single().videos.single()
        assertEquals("https://video.twimg.com/amplify_video/1/vid/avc1/1080x1920/abc.mp4", asset.mp4Url)
        assertEquals(1, asset.variants.size)
        assertEquals(asset.mp4Url, asset.variants.single().url)
        assertEquals(1080, asset.variants.single().width)
        assertEquals(1920, asset.variants.single().height)
        assertEquals(10_368_000, asset.variants.single().bitRate)
        val note = SourceVariants.limitation(asset.variants, QualityTier.HIGHEST)
        assertTrue(note.contains("不会编造"))
        assertTrue(note.contains("凭据"))
        assertFalse(asset.variants.any { it.url.contains("720x1280") })
    }

    @Test
    fun realVariantsDefaultToHighestAndIgnorePlaylistAndInventedRungs() {
        val parsed = CatalogParsers.parseJson("videos.json", WITH_VARIANTS)
        val asset = parsed.posts.single().videos.single()
        assertEquals(
            listOf(HIGH, LOW),
            asset.variants.map { it.url },
        )
        assertEquals(HIGH, SourceVariants.select(asset.variants, QualityTier.HIGHEST)?.url)
        assertEquals(LOW, SourceVariants.select(asset.variants, QualityTier.forVariant(asset.variants.last()))?.url)
        assertEquals("1080×1920 · 10.4 Mbps", SourceVariants.menuTitle(asset.variants.first()))
        assertEquals("480×852 · 2.2 Mbps · 480p", SourceVariants.menuTitle(asset.variants.last()))
        assertFalse(SourceVariants.menuTitle(asset.variants.first()).contains("超清"))
        assertFalse(asset.variants.any { it.url.contains(".m3u8") })
        val clipped = CatalogJoiner.build(parsed.posts).clips.single()
        assertEquals(HIGH, clipped.mp4Url)
        assertEquals(listOf(HIGH, LOW), clipped.variants.map { it.url })
    }

    @Test
    fun videoInfoVariantsAndUrlSizeAreReadWithoutReplacingBest() {
        val parsed = CatalogParsers.parseJson("videos.json", VIDEO_INFO)
        val variants = parsed.posts.single().videos.single().variants
        assertEquals(listOf(HIGH, LOW), variants.map { it.url })
        assertEquals(480, variants.last().width)
        assertEquals(852, variants.last().height)
        assertEquals(LOW, SourceVariants.select(variants, QualityTier.decode("side:480"))?.url)
        assertEquals(HIGH, SourceVariants.select(variants, QualityTier.decode("nope"))?.url)
    }

    @Test
    fun storedEmptyVariantColumnStillPlaysTheSavedMp4() {
        val clip = clip(url = HIGH, width = 1080, height = 1920, bitRate = 10_368_000)
        val variants = clip.playbackVariants()
        assertEquals(1, variants.size)
        assertEquals(HIGH, clip.playbackUrl(QualityTier.HIGHEST))
        val encoded = SourceVariants.encode(listOf(
            SourceVariant(HIGH, 1080, 1920, 10_368_000, "video/mp4", ""),
            SourceVariant(LOW, 480, 852, 2_176_000, "video/mp4", ""),
        ))
        val restored = SourceVariants.decode(encoded)
        assertEquals(listOf(HIGH, LOW), restored.map { it.url })
        assertEquals(emptyList<SourceVariant>(), SourceVariants.decode(""))
        assertEquals(emptyList<SourceVariant>(), SourceVariants.decode("{"))
    }

    @Test
    fun qualitySwitchKeepsPositionAndPauseAndDoesNotChangeUrl() {
        val variants = SourceVariants.normalize(
            listOf(
                SourceVariant(LOW, 480, 852, 2_176_000, "video/mp4", ""),
                SourceVariant(HIGH, 1080, 1920, 10_368_000, "video/mp4", ""),
            ),
            HIGH,
            1080,
            1920,
            10_368_000,
        )
        val paused = PlaybackPlan.switchQuality(variants, QualityTier.decode("side:480"), 4_200L, true)
        assertEquals(LOW, paused?.url)
        assertEquals(4_200L, paused?.seekMs)
        assertEquals(true, paused?.stayPaused)
        val playing = PlaybackPlan.switchQuality(variants, QualityTier.HIGHEST, 4_200L, false)
        assertEquals(HIGH, playing?.url)
        assertEquals(false, playing?.stayPaused)
        assertNull(PlaybackPlan.switchQuality(emptyList(), QualityTier.HIGHEST, 0L, false))
    }

    @Test
    fun seekMapsTheBarOntoTheRealDuration() {
        assertEquals(0L, SeekMath.positionMs(0, 1_000, 13_258))
        assertEquals(13_258L, SeekMath.positionMs(1_000, 1_000, 13_258))
        assertEquals(6_629L, SeekMath.positionMs(500, 1_000, 13_258))
        assertEquals(3_600_000L, SeekMath.positionMs(1_000, 1_000, 3_600_000))
        assertEquals(13_258, SeekMath.barMax(13_258))
        assertEquals(1_000, SeekMath.barMax(0))
        assertEquals(6_629, SeekMath.progressFor(6_629, 13_258, 13_258))
        assertEquals(13_258L, SeekMath.positionMs(SeekMath.progressFor(13_258, 13_258, 13_258), 13_258, 13_258))
    }

    @Test
    fun playlistJumpResolvesAnyRowAndMissingCovers() {
        assertEquals(0, PlaylistNavigation.coerceIndex(0, 4))
        assertEquals(0, PlaylistNavigation.coerceIndex(10, -3))
        assertEquals(9, PlaylistNavigation.coerceIndex(10, 40))
        val clips = List(800) { index ->
            clip(
                key = "p#$index",
                caption = if (index == 3) "" else "文案 $index",
                thumb = if (index == 2) "" else "https://pbs.twimg.com/$index.jpg",
                url = if (index == 4) "" else "https://video.twimg.com/$index.mp4",
                duration = if (index == 4) "" else "0:0$index".take(4),
            )
        }
        val rows = PlaylistNavigation.entries(clips, 790)
        assertEquals(800, rows.size)
        assertEquals(1, rows.count { it.current })
        assertEquals(790, rows.first { it.current }.index)
        assertEquals("（无文案）", rows[3].caption)
        assertEquals("", rows[2].thumbnailUrl)
        assertFalse(rows[4].playable)
        assertTrue(rows[4].durationLabel.contains("暂无直链"))
        assertEquals(4, PlaylistNavigation.coerceIndex(rows.size, rows[4].index))
    }

    private fun clip(
        key: String = "100#7_1",
        caption: String = "文案",
        thumb: String = "https://pbs.twimg.com/a.jpg",
        url: String = HIGH,
        duration: String = "0:13",
        width: Int = 0,
        height: Int = 0,
        bitRate: Int = 0,
    ) = ClipEntity(
        catalogId = "bundled:test",
        itemKey = key,
        postId = "100",
        mediaKey = "7_1",
        account = "Anaimiya",
        postUrl = "https://x.com/Anaimiya/status/100",
        caption = caption,
        createdAtShanghai = "2026-02-01 12:00:00",
        createdAtEpochMs = 0L,
        possiblySensitive = false,
        mediaType = "video",
        durationMs = 13_000L,
        durationLabel = duration,
        width = width,
        height = height,
        previewImageUrl = thumb,
        mp4Url = url,
        bitRate = bitRate,
        sortIndex = 0,
    )

    private companion object {
        const val HIGH = "https://video.twimg.com/amplify_video/1/vid/avc1/1080x1920/abc.mp4"
        const val LOW = "https://video.twimg.com/amplify_video/1/vid/avc1/480x852/def.mp4"
        val ONLY_BEST = """
            {
              "posts": [
                {
                  "account": "Anaimiya",
                  "id": "100",
                  "url": "https://x.com/Anaimiya/status/100",
                  "videos": [
                    {
                      "media_key": "7_1",
                      "media_type": "video",
                      "width": 1080,
                      "height": 1920,
                      "best_mp4_url": "$HIGH",
                      "best_mp4_bit_rate": 10368000
                    }
                  ]
                }
              ]
            }
        """.trimIndent()
        val WITH_VARIANTS = """
            {
              "posts": [
                {
                  "account": "Anaimiya",
                  "id": "100",
                  "url": "https://x.com/Anaimiya/status/100",
                  "videos": [
                    {
                      "media_key": "7_1",
                      "media_type": "video",
                      "width": 1080,
                      "height": 1920,
                      "best_mp4_url": "$HIGH",
                      "best_mp4_bit_rate": 10368000,
                      "variants": [
                        {
                          "content_type": "application/x-mpegURL",
                          "url": "https://video.twimg.com/amplify_video/1/pl/playlist.m3u8"
                        },
                        {
                          "bit_rate": 2176000,
                          "content_type": "video/mp4",
                          "url": "$LOW",
                          "label": "480p"
                        },
                        {
                          "bit_rate": 10368000,
                          "content_type": "video/mp4",
                          "url": "$HIGH"
                        }
                      ]
                    }
                  ]
                }
              ]
            }
        """.trimIndent()
        val VIDEO_INFO = """
            {
              "posts": [
                {
                  "account": "Anaimiya",
                  "id": "100",
                  "videos": [
                    {
                      "media_key": "7_1",
                      "best_mp4_url": "$HIGH",
                      "video_info": {
                        "variants": [
                          {"bitrate": 2176000, "content_type": "video/mp4", "url": "$LOW", "resolution": "480x852"},
                          {"bitrate": 10368000, "content_type": "video/mp4", "url": "$HIGH", "resolution": "1080x1920"}
                        ]
                      }
                    }
                  ]
                }
              ]
            }
        """.trimIndent()
    }
}

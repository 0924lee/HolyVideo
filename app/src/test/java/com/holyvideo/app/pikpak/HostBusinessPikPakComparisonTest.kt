package com.holyvideo.app.pikpak

import com.holyvideo.app.business.HostBusinessNative
import com.holyvideo.app.catalog.QualityTier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HostBusinessPikPakComparisonTest {
    @Test
    fun catalogDocumentAndQualitiesMatchLegacy() {
        assertTrue("native unavailable: ${HostBusinessNative.lastError}", HostBusinessNative.isAvailable())
        val videos = listOf(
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
                    PikPakVariantDraft("media-1080", "1080P", 1920, 1080, bitRate = 2_000_000),
                ),
            ),
            PikPakNode(id = "no-hash", name = "skip", folder = false),
            PikPakNode(id = "", name = "empty", folder = false, hash = "HASH"),
            PikPakNode(
                id = "file-2",
                name = "plain.mp4",
                folder = false,
                hash = "H2",
                durationSec = 5,
                width = 640,
                height = 360,
            ),
        )
        listOf("片子", "", "  ").forEach { title ->
            listOf("folder-1", "").forEach { folder ->
                listOf("路径", "").forEach { path ->
                    assertEquals(
                        PikPakCatalog.documentLegacy(title, "user-sub", folder, path, videos),
                        PikPakCatalog.document(title, "user-sub", folder, path, videos),
                    )
                }
            }
        }

        val drafts = listOf(
            PikPakVariantDraft(null, "原文件", 1280, 720, original = true),
            PikPakVariantDraft("m720", "720P", 1280, 720, bitRate = 1_000_000),
            PikPakVariantDraft("m720", "", 1920, 1080, bitRate = 1_500_000),
            PikPakVariantDraft(" ", "坏", 0, 0),
            PikPakVariantDraft(null, "", 0, 0),
            PikPakVariantDraft("m1080", "1080P", 1920, 1080, bitRate = 3_000_000, original = true),
            PikPakVariantDraft("m1080", "1080P", 1920, 1080, bitRate = 2_000_000),
        )
        assertEquals(PikPakQualities.fromDraftsLegacy(drafts), PikPakQualities.fromDrafts(drafts))
        val options = PikPakQualities.fromDrafts(drafts)
        val tiers = listOf(
            QualityTier.HIGHEST,
            QualityTier(QualityTier.SIDE, 1080),
            QualityTier(QualityTier.SIDE, 720),
            QualityTier(QualityTier.SIDE, 100),
            QualityTier(QualityTier.RATE, 1_200_000),
            QualityTier(QualityTier.RATE, 10),
            QualityTier("bogus", 5),
        )
        tiers.forEach { tier ->
            assertEquals(PikPakQualities.selectLegacy(options, tier), PikPakQualities.select(options, tier))
            val started = listOf(
                null,
                PikPakPlayback.streamUrl("gcid", "file", "m720"),
                PikPakPlayback.streamUrl("gcid", "file", "m1080"),
                PikPakPlayback.streamUrl("gcid", "file", null),
                "holyvideo-pp://bad",
                "https://cdn.example/a.mp4",
            )
            started.forEach { url ->
                assertEquals(
                    PikPakQualities.shownLegacy(options, tier, url),
                    PikPakQualities.shown(options, tier, url),
                )
            }
        }
        options.forEach { option ->
            assertEquals(PikPakQualities.compactLegacy(option), PikPakQualities.compact(option))
            assertEquals(PikPakQualities.playingLabelLegacy(option), PikPakQualities.playingLabel(option))
        }
        listOf("原文件 1080P", "原文件 720p", "原文件", "1080P", " 原文件 1080P ", "", "原文件 12345P").forEach { label ->
            assertEquals(
                PikPakQualities.stripOriginalResolutionLegacy(label),
                PikPakQualities.stripOriginalResolution(label),
            )
        }
        assertEquals(
            PikPakQualities.asVariantsLegacy("gcid", "file", options),
            PikPakQualities.asVariants("gcid", "file", options),
        )
        val emptyTier = PikPakQualities.select(emptyList(), QualityTier.HIGHEST)
        assertEquals(null, emptyTier)
    }
}

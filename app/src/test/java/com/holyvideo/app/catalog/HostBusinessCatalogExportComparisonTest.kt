package com.holyvideo.app.catalog

import com.holyvideo.app.data.CatalogEntity
import com.holyvideo.app.data.ClipEntity
import com.holyvideo.app.pikpak.PikPakPlayback
import com.holyvideo.app.pikpak.PikPakRef
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HostBusinessCatalogExportComparisonTest {
    @Test
    fun postsOfDocumentAndEntryNameMatchLegacy() {
        val catalog = catalog()
        val clips = clips()
        assertEquals(CatalogExport.postsOfLegacy(clips), CatalogExport.postsOf(clips))
        val posts = CatalogExport.postsOf(clips)
        assertEquals(CatalogExport.documentLegacy(catalog, posts), CatalogExport.document(catalog, posts))
        assertEquals(
            CatalogExport.documentLegacy(catalog.copy(sourcePlatform = "", customName = "  自定义 "), posts),
            CatalogExport.document(catalog.copy(sourcePlatform = "", customName = "  自定义 "), posts),
        )
        assertEquals(
            CatalogExport.documentLegacy(catalog.copy(sourcePlatform = "x", sourceAccounts = "a\nb"), posts),
            CatalogExport.document(catalog.copy(sourcePlatform = "x", sourceAccounts = "a\nb"), posts),
        )
        val legacyUsed = linkedSetOf<String>()
        val nativeUsed = linkedSetOf<String>()
        val inputs = listOf(
            "片名/第 1 集" to "demo.json",
            "片名/第 1 集" to "demo.json",
            "" to "a.b.json",
            "***" to "",
        )
        inputs.forEach { (title, file) ->
            assertEquals(
                CatalogExport.entryNameLegacy(title, file, legacyUsed),
                CatalogExport.entryName(title, file, nativeUsed),
            )
            assertEquals(legacyUsed, nativeUsed)
        }
    }

    @Test
    fun zipContainsSameEntriesAsLegacy() {
        val listed = listOf(
            ListedCatalog(catalog(), clips()),
            ListedCatalog(catalog(id = "second", name = "重复名"), clips().take(2)),
        )
        val entries = unzip(CatalogExport.zip(listed))
        val legacyEntries = unzip(CatalogExport.zipLegacy(listed))
        assertEquals(legacyEntries, entries)
        assertTrue(entries.isNotEmpty())
        val empty = runCatching { CatalogExport.zip(emptyList()) }
        val legacyEmpty = runCatching { CatalogExport.zipLegacy(emptyList()) }
        assertEquals(legacyEmpty.exceptionOrNull()?.javaClass, empty.exceptionOrNull()?.javaClass)
        assertEquals(legacyEmpty.exceptionOrNull()?.message, empty.exceptionOrNull()?.message)
    }

    private fun unzip(bytes: ByteArray): List<Pair<String, String>> {
        val out = mutableListOf<Pair<String, String>>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                out += entry.name to zip.readBytes().toString(Charsets.UTF_8)
                zip.closeEntry()
            }
        }
        return out
    }

    private fun catalog(id: String = "cat-1", name: String = "演示目录") = CatalogEntity(
        id = id,
        name = name,
        sourceKind = "imported",
        fileName = "demo.json",
        storedPath = "/data/private/demo.json",
        importedAt = 100L,
        clipCount = 4,
        playableCount = 3,
        customName = "自定义标题",
        sourcePlatform = "x",
        sourceAccounts = "@Demo",
        refreshedAt = 200L,
        coverUrl = "https://cdn/cover.jpg",
        listOrder = 1,
    )

    private fun clips(): List<ClipEntity> {
        val generic = SourceVariant(
            url = "https://cdn.example/a.mp4",
            width = 1280,
            height = 720,
            bitRate = 1_500_000,
            contentType = "video/mp4",
            label = "720p",
        )
        val pikh = PikPakRef(gcid = "gcid-1", fileId = "file-1", mediaId = "hd-1", folderId = "folder-1")
        val pikVariant = SourceVariant(
            url = PikPakPlayback.streamUrl("gcid-1", "file-1", "hd-1"),
            width = 1920,
            height = 1080,
            bitRate = 3_000_000,
            label = "1080p",
        )
        return listOf(
            ClipEntity(
                catalogId = "cat-1",
                itemKey = "p1#m1",
                postId = "p1",
                mediaKey = "m1",
                account = "Demo",
                postUrl = "https://x.com/Demo/status/p1",
                caption = "示例 | 说明",
                createdAtShanghai = "2026-01-02 03:04:05",
                createdAtEpochMs = 200L,
                possiblySensitive = true,
                mediaType = "video",
                durationMs = 12_000L,
                durationLabel = "00:12",
                width = 1280,
                height = 720,
                previewImageUrl = "https://cdn.example/p.jpg",
                mp4Url = "https://cdn.example/a.mp4",
                bitRate = 1_500_000,
                sortIndex = 1,
                variantsJson = SourceVariants.encodeLegacy(listOf(generic)),
            ),
            ClipEntity(
                catalogId = "cat-1",
                itemKey = "p1#m0",
                postId = "p1",
                mediaKey = "m0",
                account = "",
                postUrl = "",
                caption = "",
                createdAtShanghai = "2026-01-02 03:04:05",
                createdAtEpochMs = 200L,
                possiblySensitive = false,
                mediaType = "",
                durationMs = 0L,
                durationLabel = "",
                width = 640,
                height = 360,
                previewImageUrl = "",
                mp4Url = "https://cdn.example/b.mp4",
                bitRate = 500_000,
                sortIndex = 0,
            ),
            ClipEntity(
                catalogId = "cat-1",
                itemKey = "tg#t",
                postId = "tg-post",
                mediaKey = "-1001234567890:42",
                account = "@demo",
                postUrl = "https://t.me/demo/42",
                caption = "telegram",
                createdAtShanghai = "2026-01-03 00:00:00",
                createdAtEpochMs = 300L,
                possiblySensitive = false,
                mediaType = "telegram",
                durationMs = 5_000L,
                durationLabel = "00:05",
                width = 1080,
                height = 1920,
                previewImageUrl = "",
                mp4Url = "",
                bitRate = 0,
                sortIndex = 0,
            ),
            ClipEntity(
                catalogId = "cat-1",
                itemKey = "pp#p",
                postId = "pp-post",
                mediaKey = pikh.mediaKey(),
                account = "account-1",
                postUrl = "",
                caption = "pikpak",
                createdAtShanghai = "2026-01-04 00:00:00",
                createdAtEpochMs = 400L,
                possiblySensitive = false,
                mediaType = "pikpak",
                durationMs = 30_000L,
                durationLabel = "00:30",
                width = 1920,
                height = 1080,
                previewImageUrl = "https://cdn/pik.jpg",
                mp4Url = "",
                bitRate = 3_000_000,
                sortIndex = 0,
                variantsJson = SourceVariants.encodeLegacy(listOf(pikVariant)),
            ),
        )
    }
}

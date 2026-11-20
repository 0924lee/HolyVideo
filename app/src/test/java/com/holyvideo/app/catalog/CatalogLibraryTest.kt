package com.holyvideo.app.catalog

import com.holyvideo.app.data.CatalogEntity
import com.holyvideo.app.data.ClipEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.zip.ZipInputStream

class CatalogLibraryTest {
    @Test
    fun renameChangesTheTitleAndLeavesTheCatalogIdentity() {
        val original = catalog(
            id = "bundled:naimi",
            name = "奶咪",
            sourceKind = "bundled",
            fileName = "naimi.json",
            storedPath = "",
        )
        assertEquals("奶咪", original.displayTitle())
        assertEquals("", original.customName)

        val renamed = CatalogNames.apply(original, "  我的奶咪  ")
        assertEquals("我的奶咪", renamed.displayTitle())
        assertEquals("我的奶咪", renamed.customName)
        assertEquals(original.id, renamed.id)
        assertEquals(original.name, renamed.name)
        assertEquals(original.fileName, renamed.fileName)
        assertEquals(original.storedPath, renamed.storedPath)
        assertEquals(original.sourceKind, renamed.sourceKind)
        assertEquals(original.importedAt, renamed.importedAt)

        val blank = CatalogNames.apply(renamed, "   ")
        assertEquals("", blank.customName)
        assertEquals("奶咪", blank.displayTitle())
        assertEquals(original.id, blank.id)
        assertEquals(original.fileName, blank.fileName)

        val sameAsDefault = CatalogNames.apply(renamed, "奶咪")
        assertEquals("", sameAsDefault.customName)
        assertEquals("奶咪", sameAsDefault.displayTitle())
    }

    @Test
    fun overlongRenameIsRejectedWithoutChangingTheRow() {
        val original = catalog(id = "imported:qiquwai1", name = "qiquwai1", fileName = "qiquwai1.json")
        val error = runCatching { CatalogNames.apply(original, "名".repeat(CatalogNames.MAX + 1)) }
        assertTrue(error.exceptionOrNull() is IllegalArgumentException)
        assertEquals("", original.customName)
        assertEquals("qiquwai1", original.name)
        assertEquals("imported:qiquwai1", original.id)
    }

    @Test
    fun exportWritesEveryListedCatalogWithTheCustomNameAndNoSecrets() {
        val custom = catalog(
            id = "bundled:naimi",
            name = "奶咪",
            sourceKind = "bundled",
            fileName = "naimi.json",
            storedPath = "auth_token=secret; ct0=hidden; holyvideo_x_cookies",
            customName = "我的奶咪",
        )
        val plain = catalog(
            id = "imported:geekerwan",
            name = "极客湾",
            fileName = "geekerwan.json",
            storedPath = "/data/imports/geekerwan.json",
        )
        val bytes = CatalogExport.zip(
            listOf(
                ListedCatalog(
                    custom,
                    listOf(
                        clip(custom.id, "https://video.twimg.com/naimi.mp4", "普通标题"),
                        clip(custom.id, "https://video.twimg.com/naimi-2.mp4", "第二条", postId = "200", sortIndex = 1),
                    ),
                ),
                ListedCatalog(
                    plain,
                    listOf(clip(plain.id, "https://video.twimg.com/geek.mp4", "极客湾原片", postId = "9", mediaKey = "9")),
                ),
            ),
        )
        val entries = unzip(bytes)
        assertEquals(setOf("我的奶咪.json", "极客湾.json"), entries.keys)

        val text = entries.values.joinToString("\n")
        assertFalse(text.contains("auth_token"))
        assertFalse(text.contains("ct0="))
        assertFalse(text.contains("holyvideo_x_cookies"))
        assertFalse(text.contains(custom.storedPath))
        assertFalse(text.contains(plain.storedPath))

        val renamedJson = entries.getValue("我的奶咪.json")
        assertTrue(renamedJson.contains("\"name\":\"我的奶咪\""))
        val renamed = CatalogParsers.parseJson("我的奶咪.json", renamedJson)
        assertEquals("我的奶咪", renamed.suggestedName)
        assertEquals(2, renamed.posts.size)
        assertEquals("https://video.twimg.com/naimi.mp4", renamed.posts[0].videos.single().mp4Url)
        assertEquals("https://video.twimg.com/naimi-2.mp4", renamed.posts[1].videos.single().mp4Url)
        assertTrue(renamed.posts.all { it.videos.single().variants.single().url == it.videos.single().mp4Url })

        val originalJson = entries.getValue("极客湾.json")
        assertTrue(originalJson.contains("\"name\":\"极客湾\""))
        val original = CatalogParsers.parseJson("极客湾.json", originalJson)
        assertEquals("极客湾", original.suggestedName)
        assertEquals("https://video.twimg.com/geek.mp4", original.posts.single().videos.single().mp4Url)
    }

    @Test
    fun exportOfAnEmptyListFailsCleanly() {
        val error = runCatching { CatalogExport.zip(emptyList()) }
        assertEquals("还没有可导出的目录。", error.exceptionOrNull()?.message)
    }

    private fun catalog(
        id: String,
        name: String,
        fileName: String,
        sourceKind: String = "imported",
        storedPath: String = "",
        customName: String = "",
    ) = CatalogEntity(
        id = id,
        name = name,
        sourceKind = sourceKind,
        fileName = fileName,
        storedPath = storedPath,
        importedAt = 1L,
        clipCount = 1,
        playableCount = 1,
        customName = customName,
    )

    private fun clip(
        catalogId: String,
        url: String,
        caption: String,
        postId: String = "100",
        mediaKey: String = postId,
        sortIndex: Int = 0,
    ) = ClipEntity(
        catalogId = catalogId,
        itemKey = "$postId:$mediaKey",
        postId = postId,
        mediaKey = mediaKey,
        account = "example",
        postUrl = "https://x.com/example/status/$postId",
        caption = caption,
        createdAtShanghai = "2026-01-01 00:00",
        createdAtEpochMs = 1_000L - sortIndex,
        possiblySensitive = false,
        mediaType = "video",
        durationMs = 1_000L,
        durationLabel = "0:01",
        width = 1280,
        height = 720,
        previewImageUrl = "",
        mp4Url = url,
        bitRate = 1_000_000,
        sortIndex = sortIndex,
        variantsJson = SourceVariants.encode(
            listOf(SourceVariant(url = url, width = 1280, height = 720, bitRate = 1_000_000, contentType = "video/mp4")),
        ),
    )

    private fun unzip(bytes: ByteArray): Map<String, String> {
        val out = linkedMapOf<String, String>()
        ZipInputStream(bytes.inputStream()).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                out[entry.name] = zip.readBytes().toString(Charsets.UTF_8)
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }
        return out
    }
}

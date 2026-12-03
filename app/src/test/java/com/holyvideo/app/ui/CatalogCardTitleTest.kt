package com.holyvideo.app.ui

import com.holyvideo.app.ui.compose.catalogCardTitle
import com.holyvideo.app.ui.compose.pikpakFolderDisplayName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class CatalogCardTitleTest {
    @Test
    fun pikpakPathTitleShowsOnlyTheSelectedFolder() {
        assertEquals("Selected", catalogCardTitle("pikpak", "Shared/Selected", ""))
        assertEquals("Selected", catalogCardTitle("pikpak", "Pack/Shared/Selected", ""))
        assertEquals("Selected", pikpakFolderDisplayName("Pack/Shared/Selected/"))
        assertEquals("Selected", pikpakFolderDisplayName("Pack//Selected"))
        assertEquals("Selected", catalogCardTitle("pikpak", "  Selected  ", ""))
        assertEquals("网盘根目录", catalogCardTitle("pikpak", "网盘根目录", ""))
    }

    @Test
    fun customNameIsShownAsWritten() {
        assertEquals("我的目录", catalogCardTitle("pikpak", "Shared/Selected", "我的目录"))
        assertEquals("我的目录", catalogCardTitle("pikpak", "Shared/Selected", "  我的目录  "))
        assertEquals("自定/名字", catalogCardTitle("pikpak", "Shared/Selected", "自定/名字"))
        assertEquals("Selected", catalogCardTitle("pikpak", "Shared/Selected", "   "))
    }

    @Test
    fun otherSourcesKeepSlashesInTheTitle() {
        assertEquals("Shared/Selected", catalogCardTitle("x", "Shared/Selected", ""))
        assertEquals("频道/子目录", catalogCardTitle("telegram", "频道/子目录", ""))
        assertEquals("A/B", catalogCardTitle("", "A/B", ""))
        assertEquals("我的目录", catalogCardTitle("x", "Shared/Selected", "我的目录"))
        assertEquals("Shared/Selected", catalogCardTitle("unsupported", "Shared/Selected", ""))
    }

    @Test
    fun cardTitleIsOneLineWithEllipsisAndTheSourceLineStays() {
        val screen = source("LibraryScreen.kt")
        val title = screen.substringAfter("item.cardTitle()").substringBefore("\n                            Text(")
        assertTrue(title, title.contains("maxLines = 1"))
        assertTrue(title, title.contains("TextOverflow.Ellipsis"))
        assertFalse(title, title.contains("maxLines = 2"))
        val sourceLine = screen.substringAfter("CatalogSource.label(").substringBefore("item.fileName")
        assertTrue(sourceLine, sourceLine.contains("maxLines = 2"))
        assertTrue(sourceLine, sourceLine.contains("TextOverflow.Ellipsis"))
        val fileLine = screen.substringAfter("item.fileName").substringBefore("FlowRow(")
        assertTrue(fileLine, fileLine.contains("maxLines = 1"))
        assertTrue(fileLine, fileLine.contains("TextOverflow.Ellipsis"))
        val model = source("PikPakCollectViewModel.kt")
        assertTrue(model.contains("val title = pikpakImportTitle(state.path)"))
        assertTrue(model.contains("ImportFile(\"\$title.json\""))
    }

    private fun source(name: String): String {
        val root = File(repoRoot(), "app/src/main/java")
        val found = root.walkTopDown().firstOrNull { it.isFile && it.name == name }
        return found?.readText() ?: error("$name not found")
    }

    private fun repoRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(6) {
            val current = dir ?: return@repeat
            if (File(current, "settings.gradle.kts").isFile && File(current, "app").isDirectory) return current
            dir = current.parentFile
        }
        error("repo root not found")
    }
}

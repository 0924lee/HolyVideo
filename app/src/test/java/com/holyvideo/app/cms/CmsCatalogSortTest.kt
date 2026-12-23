package com.holyvideo.app.cms

import com.holyvideo.app.plugin.PluginSort
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CmsCatalogSortTest {
    @Test
    fun selectedSortUsesRequestedOrDefaultKey() {
        val sorts = listOf(
            PluginSort("latest", "最新", false),
            PluginSort("hot", "最热", true),
            PluginSort("new", "新作", false),
        )
        assertEquals("hot", CmsSortChoice.selected(sorts, "")?.key)
        assertEquals("hot", CmsSortChoice.selected(sorts, "removed")?.key)
        assertEquals("new", CmsSortChoice.selected(sorts, "new")?.key)
        assertEquals(1, CmsSortChoice.index(sorts, ""))
        assertEquals(2, CmsSortChoice.index(sorts, "new"))
        assertEquals(0, CmsSortChoice.index(emptyList(), "hot"))

        val noDefault = listOf(PluginSort("a", "甲", false), PluginSort("b", "乙", false))
        assertEquals("a", CmsSortChoice.selected(noDefault, "")?.key)
        assertEquals("b", CmsSortChoice.selected(noDefault, "b")?.key)
    }

    @Test
    fun listKindsUseCatalogSortsAndPassSelectedKey() {
        val browse = source("app/src/main/java/com/holyvideo/app/ui/compose/CmsBrowseScreens.kt")
        assertTrue(browse.contains("\"channel\" -> document.channel(id)?.sorts.orEmpty()"))
        assertTrue(browse.contains("\"tag\", \"author\", \"topic\" -> document.catalogSorts"))
        assertTrue(browse.contains("\"tag\" -> plugins.tagVideosFlow(catalogId, id, page, force, sortKey)"))
        assertTrue(browse.contains("\"topic\" -> plugins.topicVideosFlow(catalogId, id, page, force, sortKey)"))
        assertTrue(browse.contains("\"author\" -> plugins.authorVideosFlow(catalogId, id, page, force, sortKey)"))
        assertTrue(browse.contains("CmsSortChoice.selected(sorts, sortKey)"))
        assertTrue(browse.contains("CmsSortChoice.index(sorts, sortKey)"))
        assertTrue(browse.contains("onSort = { index -> sortKey = sorts.getOrNull(index)?.key.orEmpty() }"))
        assertTrue(browse.contains("if (sorts.size > 1)"))
        assertFalse(browse.contains("authorSorts"))

        val repository = source("app/src/main/java/com/holyvideo/app/plugin/PluginRepository.kt")
        assertTrue(repository.contains("cacheQuery(query, order)"))
        assertTrue(repository.contains("cacheQuery(tag, sort)"))
        assertTrue(repository.contains("cacheQuery(author, sort)"))
        assertTrue(repository.contains("cacheQuery(topic, sort)"))
        assertTrue(repository.contains("val tail = if (sort.isBlank()) \"\" else \",\\\"sort\\\":\${jsonQuote(sort)}\""))
    }

    private fun source(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(6) {
            val current = dir ?: return@repeat
            val found = File(current, relative)
            if (found.isFile) return found.readText()
            dir = current.parentFile
        }
        error("$relative not found")
    }
}

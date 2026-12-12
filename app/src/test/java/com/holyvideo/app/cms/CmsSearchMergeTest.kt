package com.holyvideo.app.cms

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CmsSearchMergeTest {
    @Test
    fun appendDropsDuplicateStableIds() {
        val first = listOf(item("1", "A"), item("2", "B"))
        val second = listOf(item("2", "B-again"), item("3", "C"), item("1", "A-dup"))
        val merged = CmsSearchMerge.append(first, second)
        assertEquals(listOf("1", "2", "3"), merged.map { it.vodId })
        assertEquals("B", merged[1].name)
    }

    @Test
    fun appendKeepsBlankIdRows() {
        val first = listOf(item("", "Solo"))
        val second = listOf(item("", "Other"), item("9", "Nine"))
        val merged = CmsSearchMerge.append(first, second)
        assertEquals(3, merged.size)
        assertEquals("Nine", merged.last().name)
    }

    @Test
    fun gridKeysAreUniqueEvenWithDuplicateIds() {
        val rows = listOf(item("1", "A"), item("1", "A-dup"), item("", "Blank"), item("", "Blank2"))
        val keys = rows.mapIndexed { index, item -> CmsSearchMerge.gridKey(item, index) }
        assertEquals(keys.size, keys.toSet().size)
        assertTrue(keys[0].startsWith("1#"))
        assertTrue(keys[1].startsWith("1#"))
        assertEquals("Blank#2", keys[2])
        assertEquals("Blank2#3", keys[3])
        val blankBoth = listOf(item("", ""), item("", ""))
        val blankKeys = blankBoth.mapIndexed { index, item -> CmsSearchMerge.gridKey(item, index) }
        assertEquals(listOf("row-0", "row-1"), blankKeys)
    }

    private fun item(id: String, name: String) = CmsItem(
        vodId = id,
        name = name,
        pic = "",
        blurb = "",
        typeName = "",
        year = "",
        area = "",
        remarks = "",
    )
}

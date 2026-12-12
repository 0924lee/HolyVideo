package com.holyvideo.app.cms

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CmsSearchHistoryTest {
    @Test
    fun rememberMovesExistingWordToFront() {
        val next = CmsSearchHistory.remember(listOf("丝袜", "你好"), "你好")
        assertEquals(listOf("你好", "丝袜"), next)
    }

    @Test
    fun rememberIsCaseInsensitiveForDuplicates() {
        val next = CmsSearchHistory.remember(listOf("Hello"), "hello")
        assertEquals(listOf("hello"), next)
    }

    @Test
    fun encodeDecodeKeepsCatalogsApart() {
        val map = mapOf(
            "site-a" to listOf("甲", "乙"),
            "site-b" to listOf("丙"),
        )
        val round = CmsSearchHistory.decodeMap(CmsSearchHistory.encodeMap(map))
        assertEquals(listOf("甲", "乙"), CmsSearchHistory.wordsFor(round, "site-a"))
        assertEquals(listOf("丙"), CmsSearchHistory.wordsFor(round, "site-b"))
        assertTrue(CmsSearchHistory.wordsFor(round, "site-c").isEmpty())
    }

    @Test
    fun putClearsWhenWordsEmpty() {
        val map = mapOf("site-a" to listOf("甲"), "site-b" to listOf("乙"))
        val cleared = CmsSearchHistory.put(map, "site-a", emptyList())
        assertTrue(!cleared.containsKey("site-a"))
        assertEquals(listOf("乙"), cleared["site-b"])
    }

    @Test
    fun hotWindowWrapsAndPages() {
        val titles = (1..20).map { "t$it" }
        assertEquals((1..8).map { "t$it" }, CmsSearchHistory.hotWindow(titles, 0))
        assertEquals((9..16).map { "t$it" }, CmsSearchHistory.hotWindow(titles, 8))
        assertEquals(listOf("t17", "t18", "t19", "t20", "t1", "t2", "t3", "t4"), CmsSearchHistory.hotWindow(titles, 16))
    }

    @Test
    fun hotWindowShowsAllWhenFewerThanPage() {
        val titles = listOf("a", "b", "c")
        assertEquals(listOf("a", "b", "c"), CmsSearchHistory.hotWindow(titles, 0))
        assertEquals(listOf("b", "c", "a"), CmsSearchHistory.hotWindow(titles, 1))
    }
}

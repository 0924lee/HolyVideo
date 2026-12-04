package com.holyvideo.app.shell

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CmsPanesTest {
    @Test
    fun stageShowsThenDropsWithoutTouchingNavigation() {
        val staged = CmsPanes.stage(emptyList(), "authors")
        assertFalse(staged.single().visible)
        assertTrue(staged.single().animate)
        val shown = CmsPanes.show(staged, "authors")
        assertTrue(shown.single().visible)
        val covered = CmsPanes.stage(shown, "works")
        assertEquals(listOf("authors", "works"), covered.map { it.key })
        assertFalse(covered.last().visible)
        val dropped = CmsPanes.drop(CmsPanes.show(covered, "works"), setOf("authors"))
        assertEquals("works", dropped.single().key)
        assertFalse(CmsPanes.dismissAll(dropped).single().visible)
        assertEquals(shown, CmsPanes.stage(shown, "authors"))
    }

    @Test
    fun listRouteStaysUnderADetailAndFramesKeepOrder() {
        val source = ShellNavigation.openCms("catalog")
        assertNull(cmsListRoute(source))
        val authors = ShellNavigation.openCmsList(source, "authors", "", "作者")
        val route = cmsListRoute(authors)
        assertEquals("catalog\u0001authors\u0001\u0001作者", route)
        val detail = ShellNavigation.openCmsDetail(authors, "7", "示例", "https://cdn.example/a.jpg")
        assertEquals(route, cmsListRoute(detail))
        assertEquals(ShellPage.CmsList, cmsListPlace(detail).page)
        assertEquals("7", cmsListPlace(detail).cmsVodId)
        assertEquals(ShellPage.CmsSource, cmsHomePlace(detail).page)
        assertEquals("", cmsHomePlace(detail).cmsListKind)
        assertNull(cmsListRoute(ShellNavigation.openCmsDetail(source, "8", "另一则", "https://cdn.example/b.jpg")))
        val next = ShellNavigation.openCmsDetail(detail, "9", "下一则", "https://cdn.example/c.jpg")
        val frames = cmsDetailFrames(next)
        assertEquals(listOf("7", "9"), frames.map { it.second.cmsVodId })
        assertTrue(frames[0].second.cmsBack.isEmpty())
        assertEquals("7", frames[1].second.cmsBack.single().vodId)
        assertTrue(frames[0].first != frames[1].first)
        val back = ShellNavigation.back(ShellNavigation.openCmsList(authors, "author", "route", "某人"))
        assertEquals(ShellPage.CmsSource, back?.page)
        assertEquals("", back?.cmsListKind)
    }
}

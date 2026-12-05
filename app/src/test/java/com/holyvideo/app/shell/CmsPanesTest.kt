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

    @Test
    fun leavingTheSourceHomeKeepsTheCatalogUntilTheExitFinishes() {
        val source = ShellNavigation.openCms("catalog")
        val root = ShellNavigation.back(source)
        assertEquals(ShellPage.Root, root?.page)
        assertEquals("", root?.cmsCatalogId)
        val held = cmsSourceLayerPlace(open = false, current = root!!, held = source)
        assertEquals(source, held)
        assertEquals("catalog", cmsHomePlace(held).cmsCatalogId)
        assertEquals(ShellPage.CmsSource, cmsHomePlace(held).page)
        val listed = ShellNavigation.openCmsList(source, "latest", "", "最近上新")
        assertEquals(listed, cmsSourceLayerPlace(open = true, current = listed, held = source))
        assertEquals("catalog", cmsHomePlace(cmsSourceLayerPlace(open = true, current = listed, held = source)).cmsCatalogId)
        assertFalse(cmsSourceCanLoad("", catalogPresent = false))
        assertFalse(cmsSourceCanLoad("", catalogPresent = true))
        assertFalse(cmsSourceCanLoad("catalog", catalogPresent = false))
        assertTrue(cmsSourceCanLoad("catalog", catalogPresent = true))
        val shell = text("app/src/main/java/com/holyvideo/app/ui/compose/AppShell.kt")
        val browse = text("app/src/main/java/com/holyvideo/app/ui/compose/CmsBrowseScreens.kt")
        assertTrue(shell.contains("cmsSourceLayerPlace"))
        assertTrue(shell.contains("if (cmsSourceOpen) heldCms = place"))
        assertTrue(browse.contains("cmsSourceCanLoad(catalogId, catalogReady)"))
        assertTrue(browse.contains("categoriesFlow"))
    }

    private fun text(relative: String): String {
        var dir: java.io.File? = java.io.File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(6) {
            val current = dir ?: return@repeat
            val found = java.io.File(current, relative)
            if (found.isFile) return found.readText()
            dir = current.parentFile
        }
        error("$relative not found")
    }
}

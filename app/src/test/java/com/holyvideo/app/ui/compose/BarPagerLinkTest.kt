package com.holyvideo.app.ui.compose

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class BarPagerLinkTest {
    @Test
    fun pagerPositionMapsOntoTheCatalogCellsAndClamps() {
        assertEquals(1f, CatalogBarLinkMath.barIndex(0f), 0.0001f)
        assertEquals(1.35f, CatalogBarLinkMath.barIndex(0.35f), 0.0001f)
        assertEquals(2f, CatalogBarLinkMath.barIndex(1f), 0.0001f)
        assertEquals(1f, CatalogBarLinkMath.barIndex(-0.4f), 0.0001f)
        assertEquals(2f, CatalogBarLinkMath.barIndex(1.4f), 0.0001f)
    }

    @Test
    fun trackingHandsThePillOffWithoutAnotherTarget() {
        val link = CatalogBarLink()
        link.track(0.4f)
        assertTrue(link.tracking)
        assertEquals(1.4f, link.index, 0.0001f)
        link.rest()
        assertFalse(link.tracking)
        assertTrue(link.takeHandoff())
        assertFalse(link.takeHandoff())
    }

    @Test
    fun aBarPressAbandonsThePageLink() {
        val link = CatalogBarLink()
        link.track(0.2f)
        link.abandon()
        assertFalse(link.tracking)
        assertFalse(link.takeHandoff())
    }

    @Test
    fun miniAndWideCapsulesShareThePageLink() {
        val bar = file("app/src/main/java/com/holyvideo/app/ui/compose/MainTabBar.kt")
        val tabs = bar.substring(bar.indexOf("private fun FloatingTabs"), bar.indexOf("private fun PlainCapsule"))
        assertTrue(tabs.contains("barFace(mini)"))
        assertTrue(tabs.contains("HolyLiquidCapsule("))
        assertTrue(tabs.contains("link = link"))
        assertTrue(tabs.contains("PlainCapsule("))
        assertTrue(tabs.contains("plainLink"))
        assertTrue(tabs.contains("tracked"))
        val liquid = file("app/src/main/java/com/holyvideo/app/ui/compose/liquid/HolyLiquidBar.kt")
        assertTrue(liquid.contains("dampedDrag.placeValue(index)"))
        assertTrue(liquid.contains("linkState.value?.abandon()"))
        assertTrue(liquid.contains("follow.dragging"))
        assertTrue(liquid.contains("takeHandoff()"))
        val pager = file("app/src/main/java/com/holyvideo/app/ui/compose/AppShell.kt")
        assertTrue(pager.contains("catalogBar?.track(pagerPosition)"))
        assertTrue(pager.contains("pager.currentPage + pager.currentPageOffsetFraction"))
    }

    private fun file(path: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(6) {
            val current = dir ?: return@repeat
            if (File(current, "settings.gradle.kts").isFile) return File(current, path).readText()
            dir = current.parentFile
        }
        error("repo root not found")
    }
}

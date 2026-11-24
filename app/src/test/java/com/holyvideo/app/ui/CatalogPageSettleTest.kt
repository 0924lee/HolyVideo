package com.holyvideo.app.ui

import com.holyvideo.app.ui.compose.CatalogDragAxis
import com.holyvideo.app.ui.compose.CatalogPageFlingVelocityDp
import com.holyvideo.app.ui.compose.catalogDragAxis
import com.holyvideo.app.ui.compose.catalogPageTarget
import com.holyvideo.app.ui.compose.catalogScrollSign
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.File

class CatalogPageSettleTest {
    @Test
    fun flingThresholdMatchesTheKernelSuPager() {
        assertEquals(400f, CatalogPageFlingVelocityDp, 0f)
    }

    @Test
    fun shortFastFlickAdvancesExactlyOnePage() {
        val minimum = 1200f
        assertEquals(1, catalogPageTarget(0.08f, minimum + 1f, minimum, pageCount = 3))
        assertEquals(1, catalogPageTarget(0.08f, 20_000f, minimum, pageCount = 3))
        assertEquals(0, catalogPageTarget(0.92f, -(minimum + 1f), minimum, pageCount = 3))
        assertEquals(1, catalogPageTarget(1.92f, -20_000f, minimum, pageCount = 3))
    }

    @Test
    fun slowDragUsesTheHalfwayThreshold() {
        val minimum = 1200f
        assertEquals(0, catalogPageTarget(0.49f, minimum, minimum, pageCount = 2))
        assertEquals(1, catalogPageTarget(0.5f, 0f, minimum, pageCount = 2))
        assertEquals(1, catalogPageTarget(0.62f, minimum - 1f, minimum, pageCount = 2))
        assertEquals(0, catalogPageTarget(0.2f, -minimum, minimum, pageCount = 2))
    }

    @Test
    fun directionLockAndEdgesStayPut() {
        val slop = 24f
        assertEquals(CatalogDragAxis.Waiting, catalogDragAxis(20f, 8f, slop))
        assertEquals(CatalogDragAxis.Page, catalogDragAxis(40f, 12f, slop))
        assertEquals(CatalogDragAxis.Leave, catalogDragAxis(18f, 40f, slop))
        assertEquals(CatalogDragAxis.Leave, catalogDragAxis(36f, 40f, slop))
        assertEquals(0, catalogPageTarget(-0.2f, -4_000f, 1_200f, pageCount = 2))
        assertEquals(1, catalogPageTarget(1.1f, 4_000f, 1_200f, pageCount = 2))
        assertEquals(0, catalogPageTarget(0f, 0f, 1_200f, pageCount = 0))
    }

    @Test
    fun scrollSignFollowsLayoutDirection() {
        assertEquals(-1f, catalogScrollSign(rightToLeft = false, reverseLayout = false), 0f)
        assertEquals(1f, catalogScrollSign(rightToLeft = true, reverseLayout = false), 0f)
        assertEquals(1f, catalogScrollSign(rightToLeft = false, reverseLayout = true), 0f)
        assertEquals(-1f, catalogScrollSign(rightToLeft = true, reverseLayout = true), 0f)
    }

    @Test
    fun pageSwipeStaysOffTheBottomBar() {
        val root = repoRoot()
        val bar = File(root, "app/src/main/java/com/holyvideo/app/ui/compose/MainTabBar.kt").readText()
        val shell = File(root, "app/src/main/java/com/holyvideo/app/ui/compose/AppShell.kt").readText()
        assertFalse(bar.contains("catalogPageSwipe"))
        assertEquals(true, shell.contains("rightToLeft = LocalLayoutDirection.current == LayoutDirection.Rtl"))
        assertEquals(true, shell.contains("place.page == ShellPage.Root && place.tab != MainTab.Play"))
    }

    private fun repoRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(6) {
            val current = dir ?: return@repeat
            if (File(current, "settings.gradle.kts").isFile && File(current, "app").isDirectory) return current
            dir = current.parentFile
        }
        error("repo root not found from ${System.getProperty("user.dir")}")
    }
}

package com.holyvideo.app.leepark

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryPerfMotionFixTest {
    private fun source(path: String): String {
        val candidates = listOf(File(path), File("..", path))
        val file = candidates.firstOrNull { it.isFile } ?: error("Source file not found: $path")
        return file.readText()
    }

    @Test
    fun historyPageWrapsRootInColumnAndPreventsSwipeIconOverlap() {
        val history = source("app/src/main/java/com/hentaipark/hentai_park/HistoryPage.kt")
        val extra = source("app/src/main/java/com/holyvideo/app/leepark/miuix3/Extra.kt")
        assertTrue(history.contains("Column(Modifier.fillMaxSize()) {"))
        assertTrue(history.contains("ListItemDefaults.colors(containerColor = rowBg)"))
        assertTrue(history.contains("Crossfade("))
        assertTrue(history.contains("AnimatedContent("))
        assertTrue(history.contains("AnimatedVisibility("))
        assertTrue(extra.contains("kotlin.math.abs(animatedOffset) > 0.5f"))
        assertTrue(extra.contains("animateFloatAsState("))
    }

    @Test
    fun discoverLoadingPathRemovesCoverSpinnersAndUsesPageAdmission() {
        val onlineDetail = source("app/src/main/java/com/hentaipark/hentai_park/OnlineDetail.kt")
        val discoverPage = source("app/src/main/java/com/hentaipark/hentai_park/DiscoverPage.kt")
        val shelves = source("app/src/main/java/com/hentaipark/hentai_park/HomeShelves.kt")

        assertTrue(onlineDetail.contains("if (!cover) CircularProgressIndicator(Modifier.size(24.dp))"))
        assertTrue(discoverPage.contains("snapshotFlow {"))
        assertTrue(discoverPage.contains("visibleSiteKeys"))
        assertTrue(discoverPage.contains("decodeTargets"))
        assertTrue(shelves.contains("discoverImageHandleGate"))
        assertFalse(shelves.contains("snapshotFlow"))
        assertTrue(shelves.contains("DiscoverShelfPhase.Ready"))
    }

    @Test
    fun leeparkRoutesDialogsAndControlsProvideMotionRespectingAnimatorScale() {
        val offline = source("app/src/main/java/com/hentaipark/hentai_park/OfflineLibrary.kt")
        val overlays = source("app/src/main/java/com/holyvideo/app/leepark/miuix3/Overlays.kt")
        val rootNav = source("app/src/main/java/com/hentaipark/hentai_park/RootNavigation.kt")
        val controls = source("app/src/main/java/com/hentaipark/hentai_park/ParkControls.kt")
        val kit = source("app/src/main/java/com/hentaipark/hentai_park/ParkKit.kt")

        assertTrue(offline.contains("label = \"parkOverlayRoute\""))
        assertTrue(offline.contains("label = \"historyTransition\""))
        assertTrue(offline.contains("initialState == \"discover\" || targetState == \"discover\""))
        assertTrue(overlays.contains("dialogAlpha.animateTo(1f"))
        assertTrue(overlays.contains("dialogScale.animateTo(1f"))
        assertTrue(rootNav.contains("railShift.animateTo(0f, pacedCatalogSpring())"))
        assertTrue(controls.contains("label = \"parkTabIndicator\""))
        assertTrue(controls.contains("label = \"parkSearchBorder\""))
        assertTrue(kit.contains("label = \"menuChipIcon\""))
        assertTrue(kit.contains("label = \"filterChipPad\""))
    }
}

package com.holyvideo.app.ui.compose

import androidx.compose.ui.unit.dp
import com.holyvideo.app.catalog.PlayerChrome
import com.holyvideo.app.cms.CmsSourceGrid
import com.holyvideo.app.cms.CmsTransportMetrics
import com.holyvideo.app.shell.DockedBarSpec
import com.holyvideo.app.ui.PlaylistSheetMetrics
import java.io.File
import kotlin.math.min
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 手机竖屏宽度档和字号档的布局回归。
 * 数字跟 FloatingBarSpec、catalogCoverSide 一样，直接断言公式，不另起一套尺寸。
 */
class PortraitLayoutTest {
    @Test
    fun coverUsesTheCardAfterThePageGutter() {
        listOf(320, 360, 400, 411, 480).forEach { window ->
            val card = catalogCardWidth(window.dp)
            assertEquals((window - HolyPageGutterDp * 2).toFloat(), card.value, 0.01f)
            val side = catalogCoverSide(card)
            assertTrue("window $window side ${side.value}", side.value >= 0f)
            assertTrue("window $window side stays inside the card", side.value < card.value)
            val floor = min(168f, card.value * 0.58f)
            assertTrue(
                "window $window text ${card.value - side.value} floor $floor",
                card.value - side.value + 0.05f >= floor,
            )
        }
        val library = text("app/src/main/java/com/holyvideo/app/ui/compose/LibraryScreen.kt")
        assertTrue(library.contains("catalogCoverSide(cardWidth.toDp())"))
        assertTrue(library.contains("catalogPlayFits("))
        assertTrue(library.contains("maxOf(textPlaceable.height, side)"))
        assertTrue(library.contains("topStart = 0.dp"))
        assertTrue(library.contains("topEnd = 16.dp"))
        assertTrue(library.contains("bottomEnd = 16.dp"))
        assertTrue(library.contains("bottomStart = 0.dp"))
        assertFalse(library.contains("Modifier.size(side)"))
        assertFalse(library.contains("requiredSize"))
        assertFalse(library.contains(".fillMaxHeight()"))
    }

    @Test
    fun sourceGridDropsToOneColumnOnlyOnTheNarrowPhone() {
        assertEquals(1, columnsFor(320))
        assertEquals(2, columnsFor(360))
        assertEquals(2, columnsFor(400))
        assertEquals(2, columnsFor(411))
        assertEquals(2, columnsFor(480))
        val browse = text("app/src/main/java/com/holyvideo/app/ui/compose/CmsBrowseScreens.kt")
        assertTrue(browse.contains("GridCells.Adaptive(CmsSourceGrid.MIN_CELL_DP.dp)"))
        assertFalse(browse.contains("GridCells.Fixed(2)"))
        assertFalse(browse.contains("heightIn(max = 280.dp)"))
    }

    @Test
    fun transportButtonsKeepAFortyEightDpTargetAndShrinkTheGap() {
        assertEquals(PlayerChrome.MIN_BUTTON_DP, CmsTransportMetrics.BUTTON_DP)
        assertEquals(48, CmsTransportMetrics.BUTTON_DP)
        // 竖屏底栏左右各 12dp，行宽是窗口减去 24。
        assertEquals(CmsTransportMetrics.WIDE_GAP_DP, CmsTransportMetrics.gapDp(320 - 24))
        assertEquals(CmsTransportMetrics.WIDE_GAP_DP, CmsTransportMetrics.gapDp(360 - 24))
        assertEquals(CmsTransportMetrics.WIDE_GAP_DP, CmsTransportMetrics.gapDp(411 - 24))
        assertEquals(CmsTransportMetrics.NARROW_GAP_DP, CmsTransportMetrics.gapDp(260))
        val wide = CmsTransportMetrics.BUTTON_DP * CmsTransportMetrics.BUTTONS +
            CmsTransportMetrics.WIDE_GAP_DP * CmsTransportMetrics.BUTTONS +
            CmsTransportMetrics.EPISODE_FLOOR_DP
        assertTrue(CmsTransportMetrics.gapDp(wide) == CmsTransportMetrics.WIDE_GAP_DP)
        assertTrue(CmsTransportMetrics.gapDp(wide - 1) == CmsTransportMetrics.NARROW_GAP_DP)
    }

    @Test
    fun sheetsCapByTheWindowAndKeepTheConfirmRow() {
        assertEquals(0, PortraitSheet.maxHeightDp(0))
        assertEquals(460, PortraitSheet.maxHeightDp(640))
        assertTrue(PortraitSheet.maxHeightDp(480) < 480)
        assertTrue(PortraitSheet.maxHeightDp(400) <= 400)
        assertEquals(144, PortraitSheet.capDp(availableDp = 200, chromeDp = 144))
        assertEquals(160, PortraitSheet.capDp(availableDp = 160, chromeDp = 200))
        assertTrue(PortraitSheet.capDp(640) < 640)
        assertTrue(PortraitSheet.capDp(640) >= PortraitSheet.PROMPT_CHROME_DP)
        listOf(320, 360, 411, 480, 640).forEach { height ->
            val body = PortraitSheet.capDp(height)
            assertTrue("height $height cap $body", body in 1..height)
        }
        assertEquals(200, PortraitSheet.developerCapDp(200))
        assertEquals(288, PortraitSheet.developerCapDp(400))
        assertEquals(640, PortraitSheet.developerCapDp(1000))
        val prompt = text("app/src/main/java/com/holyvideo/app/ui/compose/PromptDialog.kt")
        assertFalse(prompt.contains("420.dp"))
        assertTrue(prompt.contains("PortraitSheet.capDp"))
        assertTrue(prompt.contains("statusBarsPadding()"))
        assertTrue(prompt.contains("navigationBarsPadding()"))
        assertTrue(prompt.contains("imePadding()"))
        assertTrue(prompt.contains("weight(1f, fill = false)"))
    }

    @Test
    fun playlistUsesAFractionAndClearsTheNavigationBar() {
        assertEquals(820, PlaylistSheetMetrics.sheetHeightPx(1000))
        assertEquals(1, PlaylistSheetMetrics.sheetHeightPx(0))
        assertEquals(24 * 3 + 48, PlaylistSheetMetrics.listBottomPaddingPx(3f, 48))
        assertEquals(72, PlaylistSheetMetrics.listBottomPaddingPx(3f, 0))
        val sheet = text("app/src/main/java/com/holyvideo/app/ui/PlaylistSheet.kt")
        assertTrue(sheet.contains("PlaylistSheetMetrics.sheetHeightPx"))
        assertTrue(sheet.contains("WindowInsetsCompat.Type.navigationBars()"))
        assertFalse(sheet.contains("heightPixels * 0.82"))
        val item = text("app/src/main/res/layout/item_playlist.xml")
        assertTrue(item.contains("72dp"))
        assertTrue(item.contains("96dp"))
        assertTrue(item.contains("layout_weight"))
        assertFalse(item.contains("px\""))
    }

    @Test
    fun liftedCardStaysInsideTheGutterAtPhoneWidths() {
        listOf(320, 360, 400, 411, 480).forEach { window ->
            val card = CmsSourceGrid.contentWidthDp(window, HolyPageGutterDp).toFloat()
            val overflow = CatalogDragMath.liftSideOverflowDp(card)
            assertTrue("window $window overflow $overflow", overflow < HolyPageGutterDp)
        }
        val reorder = text("app/src/main/java/com/holyvideo/app/ui/compose/CatalogReorder.kt")
        assertTrue(reorder.contains("CatalogDragMath.LIFT"))
        assertTrue(reorder.contains(".fillMaxWidth()"))
    }

    @Test
    fun themeChoicesAndSettingsRowsStayReadableWhenTypeGrows() {
        val theme = text("app/src/main/java/com/holyvideo/app/ui/compose/ThemeScreen.kt")
        val choices = theme.substringAfter("ThemeChoice.entries").substringBefore("CatalogGlassCard")
        assertTrue(choices.contains("maxLines = 2"))
        listOf(320, 360, 411).forEach { window ->
            val segment = themeSegmentDp(window)
            assertTrue("window $window segment $segment", segment >= 72f)
        }
        val layout = text("app/src/main/java/com/holyvideo/app/ui/compose/HolyLayout.kt")
        val toggle = layout.substringAfter("internal fun ToggleRow").substringBefore("internal fun ChoiceBlock")
        assertTrue(toggle.contains("Modifier.weight(1f)"))
        assertTrue(toggle.substringBefore("HolySwitch").contains("maxLines = 2"))
        val chips = text("app/src/main/java/com/holyvideo/app/ui/compose/CmsBrowseScreens.kt")
            .substringAfter("private fun CmsChips")
        assertTrue(chips.contains("horizontalScroll"))
        assertTrue(chips.contains("heightIn(min = 48.dp)"))
        assertEquals(11, DockedBarSpec.labelDp(1.5f))
        assertEquals(16, DockedBarSpec.labelDp(1.6f))
    }

    private fun columnsFor(windowDp: Int): Int {
        return CmsSourceGrid.columns(CmsSourceGrid.contentWidthDp(windowDp, HolyPageGutterDp))
    }

    /** 三段等分，扣掉页面沟槽和两段 8dp 间距。 */
    private fun themeSegmentDp(windowDp: Int): Float {
        val content = CmsSourceGrid.contentWidthDp(windowDp, HolyPageGutterDp)
        return (content - 8 * 2) / 3f
    }

    private fun text(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(8) {
            val current = dir ?: return@repeat
            val found = File(current, relative)
            if (found.isFile) return found.readText()
            dir = current.parentFile
        }
        error("$relative not found from ${System.getProperty("user.dir")}")
    }
}

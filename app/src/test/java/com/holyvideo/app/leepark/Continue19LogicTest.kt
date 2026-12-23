package com.holyvideo.app.leepark

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class Continue19LogicTest {
    @Test
    fun headerGlassBackgroundNeverParticipatesInLayoutMeasurement() {
        val controls = source("app/src/main/java/com/hentaipark/hentai_park/ParkControls.kt")
        // 旧实现把 (顶栏 + 状态栏) 的高度作为 Box 子项测量并 offset，导致每次布局都把状态栏高度累加进顶栏，
        // 真实设备上顶栏无限增高把发现/收藏/下载主体顶出屏幕；必须只绘制且向父布局报告 0 高度。
        assertFalse(controls.contains("height(with(density) { (heightPx + statusBarPx).toDp() })"))
        assertFalse(controls.contains(".offset(y = with(density) { (-statusBarPx).toDp() })"))
        assertTrue(controls.contains("internal val LocalParkStatusBarInsetPx"))
        assertTrue(controls.contains("val backgroundHeightPx = heightPx + statusBarPx"))
        assertTrue(controls.contains("layout(width, 0)"))
        assertTrue(controls.contains("placeable?.place(0, -statusBarPx)"))
        assertTrue(controls.contains("Constraints.fixed(width, bgHeight)"))
        assertTrue(controls.contains("Modifier.catalogPageGlass(backdrop)"))
        assertTrue(controls.contains("Modifier.background(card)"))

        // 第 18 轮玻璃顶栏仍保留在发现/收藏/下载根页，不因本次修复被撤回。
        val discover = source("app/src/main/java/com/hentaipark/hentai_park/DiscoverPage.kt")
        assertTrue(discover.contains("GlassTopAppBar("))
        assertTrue(discover.contains("CatalogGlassPanel("))
        assertTrue(discover.contains("PersistentGlassBottomSheet(") || discover.contains("HomeScopeSheet("))
        val library = source("app/src/main/java/com/hentaipark/hentai_park/LibraryFilters.kt")
        val header = library.substring(library.indexOf("internal fun LibraryHeader("), library.indexOf("internal fun LibraryScopeChoices("))
        assertTrue(header.contains("ParkHeaderGlass {"))
        assertTrue(header.contains("ParkSearchInput("))
    }

    @Test
    fun rootNavigationDragStateStartsInactiveAndKeepsNormalTransitionFallback() {
        val nav = source("app/src/main/java/com/hentaipark/hentai_park/RootNavigation.kt")
        assertTrue(nav.contains("val dragFraction = remember { mutableFloatStateOf(Float.NaN) }"))
        assertTrue(nav.contains("if (!fraction.isNaN())"))
        assertTrue(nav.contains("parkDragTranslation(selected, fraction, dragTabWidth.floatValue)"))
        assertTrue(nav.contains("parkDragAlpha(selected, fraction) * pageAlpha.value"))
        assertTrue(nav.contains("else {\n                                pageShift.value\n                            }"))
        assertTrue(nav.contains("else {\n                                pageAlpha.value\n                            }"))
        assertFalse(nav.contains("dragFraction = remember { mutableFloatStateOf(0f) }"))
        val bar = source("app/src/main/java/com/hentaipark/hentai_park/ParkRootBar.kt")
        assertTrue(bar.contains("onDragFractionState.value?.invoke(Float.NaN, tabWidthPx)"))
        assertTrue(bar.contains("onDragFractionState.value?.invoke(fraction, tabWidthPx)"))
    }

    @Test
    fun round18AndTextFieldCenteringFixesRemainPresent() {
        val overlays = source("app/src/main/java/com/holyvideo/app/leepark/miuix3/Overlays.kt")
        assertTrue(overlays.contains("GlassBottomSheet("))
        assertTrue(overlays.contains("onDismissFinished = onDismissFinished"))
        val inputs = source("app/src/main/java/com/holyvideo/app/leepark/miuix3/Inputs.kt")
        assertTrue(inputs.contains("lerp(16f, 22f, labelProgress).dp"))
        assertTrue(inputs.contains("padding(vertical = verticalPad)"))
        assertTrue(inputs.contains("contentAlignment = Alignment.CenterStart"))
        assertTrue(inputs.contains("(floated || label == null)"))
        val controls = source("app/src/main/java/com/hentaipark/hentai_park/ParkControls.kt")
        assertTrue(controls.contains("Row(Modifier.fillMaxWidth().heightIn(min = 46.dp).padding(start = 16.dp, end = 4.dp)"))
        val bar = source("app/src/main/java/com/hentaipark/hentai_park/ParkRootBar.kt")
        assertTrue(bar.contains("internal fun ParkRootSideRail("))
    }

    private fun find(relative: String): File? {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(6) {
            val current = dir ?: return null
            val found = File(current, relative)
            if (found.isFile) return found
            dir = current.parentFile
        }
        return null
    }

    private fun source(relative: String): String =
        find(relative)?.readText() ?: error("$relative not found")
}

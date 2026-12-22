package com.holyvideo.app.leepark

import com.hentaipark.hentai_park.parkDragAlpha
import com.hentaipark.hentai_park.parkDragTranslation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class Continue18LogicTest {
    @Test
    fun dialogsUseHostCardAndGlassBottomSheetWithoutPlatformDimDelay() {
        val overlays = source("app/src/main/java/com/holyvideo/app/leepark/miuix3/Overlays.kt")
        assertTrue(overlays.contains("GlassBottomSheet("))
        assertTrue(overlays.contains("GlassBottomSheetDefaults.material()"))
        assertTrue(overlays.contains("GlassBottomSheetDefaults.stroke()"))
        assertTrue(overlays.contains("insideMargin = DpSize(16.dp, 0.dp)"))
        assertTrue(overlays.contains("containerColor = plate"))
        assertTrue(overlays.contains("onDismissFinished = onDismissFinished"))
        assertTrue(overlays.contains("CatalogWashTone.plate("))
        // 底部面板改为主窗口根 overlay 的 GlassBottomSheet，不再创建带平台 dim 的 Dialog 窗口。
        assertFalse(overlays.contains("ParkGlassSheetDialog"))
        assertFalse(overlays.contains("setDimAmount"))
        assertFalse(overlays.contains("FLAG_DIM_BEHIND"))
        assertFalse(overlays.contains("ColorDrawable"))
        assertFalse(overlays.contains("DialogWindowProvider"))

        // 中心弹层直接宿主 Card Dialog，关闭即释放窗口与遮罩。
        val alert = overlays.substring(overlays.indexOf("fun AlertDialog("), overlays.indexOf("// ---------- ModalBottomSheet"))
        assertTrue(alert.contains("Dialog("))
        assertTrue(alert.contains("decorFitsSystemWindows = false"))
        assertTrue(alert.contains("MiuixCard("))
        assertTrue(alert.contains("MiuixCardDefaults.defaultColors("))
        assertTrue(alert.contains("PortraitSheet.capDp("))
        assertTrue(alert.contains("LocalContentColor provides colors.primary"))
        assertTrue(alert.contains("LocalContentColor provides colors.onSurface"))

        val theme = source("app/src/main/java/com/holyvideo/app/leepark/miuix3/Theme.kt")
        assertTrue(theme.contains("Box(Modifier.fillMaxSize())"))
        assertTrue(theme.contains("content()"))
        assertTrue(theme.contains("ParkDialogHostRenderer(dialogHost)"))
        assertTrue(theme.indexOf("content()") < theme.indexOf("ParkDialogHostRenderer(dialogHost)"))

        val extra = source("app/src/main/java/com/holyvideo/app/leepark/miuix3/Extra.kt")
        val datePicker = extra.substring(extra.indexOf("fun DatePickerDialog("))
        assertTrue(datePicker.contains("decorFitsSystemWindows = false"))
        assertTrue(datePicker.contains("MiuixCard("))
        assertTrue(datePicker.contains("MiuixCardDefaults.defaultColors("))
        assertTrue(datePicker.contains("LocalContentColor provides colors.primary"))

        val backups = source("app/src/main/java/com/hentaipark/hentai_park/Backups.kt")
        assertTrue(backups.contains("decorFitsSystemWindows = false"))
        assertTrue(backups.contains("top.yukonga.miuix.kmp.basic.Card("))
        assertTrue(backups.contains("top.yukonga.miuix.kmp.basic.CardDefaults.defaultColors()"))

        val reader = source("app/src/main/java/com/hentaipark/hentai_park/ReaderChrome.kt")
        assertTrue(reader.contains("decorFitsSystemWindows = false"))
        assertTrue(reader.contains("top.yukonga.miuix.kmp.basic.Card("))
        assertTrue(reader.contains("top.yukonga.miuix.kmp.basic.CardDefaults.defaultColors()"))
    }

    @Test
    fun hostControlsUseMiuixInputsPillChipsAndHostProgress() {
        val inputs = source("app/src/main/java/com/holyvideo/app/leepark/miuix3/Inputs.kt")
        assertTrue(inputs.contains("MiuixCheckbox("))
        assertTrue(inputs.contains("MiuixRadioButton("))
        assertTrue(inputs.contains("MiuixSlider("))
        assertTrue(inputs.contains("colors.secondaryContainer"))
        assertTrue(inputs.contains("val shape: Shape = CircleShape"))
        assertTrue(inputs.contains("MaterialTheme.typography.labelMedium"))
        assertFalse(inputs.contains("RoundedCornerShape(8.dp)"))

        val surfaces = source("app/src/main/java/com/holyvideo/app/leepark/miuix3/Surfaces.kt")
        assertTrue(surfaces.contains("InfiniteProgressIndicator("))
        assertTrue(surfaces.contains("ProgressIndicatorDefaults.progressIndicatorColors("))
        assertTrue(surfaces.contains("val shape = RoundedCornerShape(24.dp)"))
        assertTrue(surfaces.contains(".widthIn(min = 200.dp, max = 288.dp)"))
        assertTrue(surfaces.contains(".heightIn(max = 416.dp)"))
        assertTrue(surfaces.contains("clickable(enabled = enabled, role = Role.Button, onClick = onClick)"))
        assertTrue(surfaces.contains("LocalContentColor provides colors.onSurface"))

        val controls = source("app/src/main/java/com/hentaipark/hentai_park/ParkControls.kt")
        assertTrue(controls.contains("internal fun ParkHeaderGlass("))
        assertTrue(controls.contains("catalogPageGlass(backdrop)"))
        assertTrue(controls.contains("WindowInsetsCompat.Type.statusBars()"))
        // 第 19 轮修复后玻璃背景只绘制并上报 0 高度，不再用 height/offset 撑大顶栏布局。
        assertTrue(controls.contains("layout(width, 0)"))
        assertTrue(controls.contains("placeable?.place(0, -statusBarPx)"))
        assertTrue(controls.contains("shape = CircleShape"))
        assertTrue(controls.contains("color = colors.secondaryContainer"))

        val search = source("app/src/main/java/com/hentaipark/hentai_park/SearchField.kt")
        assertTrue(search.contains("MaterialTheme.typography.bodyLarge"))

        val kit = source("app/src/main/java/com/hentaipark/hentai_park/ParkKit.kt")
        assertTrue(kit.contains("if (active) colors.secondaryContainer else colors.surfaceContainer"))
        assertTrue(kit.contains("MaterialTheme.typography.bodyMedium"))

        val home = source("app/src/main/java/com/hentaipark/hentai_park/DomainNavigation.kt")
        val homeBar = home.substring(home.indexOf("internal fun HomeBar("), home.indexOf("internal fun DomainLinks("))
        assertTrue(homeBar.contains("ParkHeaderGlass {"))
        assertTrue(homeBar.contains("onSubscriptions"))
        assertTrue(homeBar.contains("onRankings"))
        assertTrue(homeBar.contains("onSearch"))
        assertTrue(homeBar.contains("onTavern"))

        val library = source("app/src/main/java/com/hentaipark/hentai_park/LibraryFilters.kt")
        val header = library.substring(library.indexOf("internal fun LibraryHeader("), library.indexOf("internal fun LibraryScopeChoices("))
        assertTrue(header.contains("ParkHeaderGlass {"))
        assertTrue(header.contains("ParkSearchInput("))
        assertTrue(header.contains("PageTranslationAction("))
        assertTrue(header.contains("IconToggleButton("))
    }

    @Test
    fun rootSideRailAndDragFollowReplaceMaterialNavigationRail() {
        val nav = source("app/src/main/java/com/hentaipark/hentai_park/RootNavigation.kt")
        assertTrue(nav.contains("ParkRootSideRail("))
        assertFalse(nav.contains("NavigationRail("))
        assertFalse(nav.contains("NavigationRailItem("))
        assertTrue(nav.contains("onDragFraction = { fraction, widthPx ->"))
        assertTrue(nav.contains("parkDragTranslation(selected, fraction, dragTabWidth.floatValue)"))
        assertTrue(nav.contains("parkDragAlpha(selected, fraction) * pageAlpha.value"))
        val layer = nav.indexOf(".graphicsLayer {")
        val status = nav.indexOf(".then(if (selected == 3) Modifier else Modifier.statusBarsPadding())")
        assertTrue("layer=$layer status=$status", layer in 0 until status)
        assertTrue(nav.contains("if (!dragFraction.floatValue.isNaN())"))

        val bar = source("app/src/main/java/com/hentaipark/hentai_park/ParkRootBar.kt")
        assertTrue(bar.contains("internal fun ParkRootSideRail("))
        assertTrue(bar.contains("GlassDefaults.style(dark)"))
        assertTrue(bar.contains("RoundedCornerShape(36.dp)"))
        assertTrue(bar.contains("onDragFraction: ((fraction: Float, tabWidthPx: Float) -> Unit)? = null"))
        assertTrue(bar.contains("onDragFractionState.value?.invoke(fraction, tabWidthPx)"))
        assertTrue(bar.contains("onDragFractionState.value?.invoke(Float.NaN, tabWidthPx)"))
        assertTrue(bar.contains("ParkTabFace("))
    }

    @Test
    fun textFieldsUseSymmetricVerticalPaddingForCenteredText() {
        val inputs = source("app/src/main/java/com/holyvideo/app/leepark/miuix3/Inputs.kt")
        val field = inputs.substring(inputs.indexOf("fun OutlinedTextField("), inputs.indexOf("fun TextField("))
        // 第 18 轮曾用 18/8 上下不对称 padding，导致带标签输入框文字及占位偏下；必须为上下对称 padding + 中心对齐。
        assertFalse(field.contains("top = 18.dp"))
        assertFalse(field.contains("bottom = 8.dp, top"))
        assertTrue(field.contains("lerp(16f, 22f, labelProgress).dp"))
        assertTrue(field.contains("padding(vertical = verticalPad)"))
        assertTrue(field.contains("contentAlignment = Alignment.CenterStart"))
        assertTrue(field.contains("(floated || label == null)"))

        val controls = source("app/src/main/java/com/hentaipark/hentai_park/ParkControls.kt")
        assertTrue(controls.contains("Row(Modifier.fillMaxWidth().heightIn(min = 46.dp).padding(start = 16.dp, end = 4.dp)"))
        assertTrue(controls.contains("verticalAlignment = Alignment.CenterVertically, content = content)"))
        assertTrue(controls.contains("padding(vertical = 10.dp)"))

        val search = source("app/src/main/java/com/hentaipark/hentai_park/SearchField.kt")
        assertTrue(search.contains("contentAlignment = Alignment.CenterStart"))
        assertTrue(search.contains("padding(vertical = 8.dp)"))
    }

    @Test
    fun dragFollowKeepsContinuousOffsetAcrossPageBoundary() {
        assertEquals(0f, parkDragTranslation(0, 0f, 100f), 0.001f)
        assertEquals(-50f, parkDragTranslation(0, 0.5f, 100f), 0.001f)
        // 跨过半格选中相邻 tab 后，页面从另一侧连续进入，位置数值连续。
        assertEquals(50f, parkDragTranslation(1, 0.5f, 100f), 0.001f)
        assertEquals(0f, parkDragTranslation(1, 1f, 100f), 0.001f)
        assertEquals(25f, parkDragTranslation(2, 1.75f, 100f), 0.001f)
        assertEquals(1f, parkDragAlpha(0, 0f), 0.001f)
        assertEquals(0.825f, parkDragAlpha(0, 0.5f), 0.001f)
        assertEquals(0.65f, parkDragAlpha(0, 2f), 0.001f)
        assertEquals(0.825f, parkDragAlpha(2, 1.5f), 0.001f)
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

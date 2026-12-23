package com.holyvideo.app.leepark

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
class Continue22UiAuditLogicTest {
    private val nonVisualComposableHelpers = setOf(
        "ChapterTranslation.kt", "ComicImport.kt", "CoverMotion.kt", "CoverPicture.kt",
        "DownloadQueue.kt", "FileExports.kt", "ParkGlass.kt", "WorkCardInfo.kt",
    )

    @Test
    fun allLeeParkComposablesStayOnHostCompatibilityLayer() {
        val root = File(repoRoot(), "app/src/main/java/com/hentaipark/hentai_park")
        val files = root.listFiles { file -> file.isFile && file.name.endsWith(".kt") }.orEmpty().toList()
        assertTrue("missing LeePark sources", files.size > 80)
        var composableFiles = 0
        for (file in files) {
            val source = file.readText()
            assertFalse("${file.name} imports Material3 directly", source.contains("import androidx.compose.material3"))
            assertFalse("${file.name} imports Material2 directly", source.contains("import androidx.compose.material."))
            if ("@Composable" in source) {
                composableFiles++
                if (file.name !in nonVisualComposableHelpers) {
                    assertTrue("${file.name} must use host miuix3 wrapper", source.contains("com.holyvideo.app.leepark.miuix3"))
                }
            }
        }
        assertTrue("expected broad host compatibility usage, found $composableFiles", composableFiles >= 95)

        val surfaces = source("app/src/main/java/com/holyvideo/app/leepark/miuix3/Surfaces.kt")
        assertTrue(surfaces.contains("GroupedSurface.card(MiuixTheme.colorScheme)"))
        assertTrue(surfaces.contains("containerColor: Color = GroupedSurface.card(MiuixTheme.colorScheme)"))
        assertTrue(surfaces.contains("widthIn(min = 200.dp, max = 288.dp)"))
        assertTrue(surfaces.contains("heightIn(max = 416.dp)"))
        val overlays = source("app/src/main/java/com/holyvideo/app/leepark/miuix3/Overlays.kt")
        for (file in listOf("DiscoveryFilters.kt", "DomainNavigation.kt", "AuthorPlaylistPages.kt")) {
            val sheet = source("app/src/main/java/com/hentaipark/hentai_park/$file")
            assertFalse("$file bottom sheet must use host plate color instead of overriding containerColor",
                Regex("ModalBottomSheet\\([^)]*containerColor", RegexOption.DOT_MATCHES_ALL).containsMatchIn(sheet))
        }
        assertTrue(overlays.contains("GlassBottomSheetDefaults.material()"))
        assertTrue(overlays.contains("GlassBottomSheetDefaults.stroke()"))
        assertTrue(overlays.contains("PortraitSheet.capDp("))
        assertTrue(overlays.contains("MiuixCardDefaults.defaultColors("))
        val inputs = source("app/src/main/java/com/holyvideo/app/leepark/miuix3/Inputs.kt")
        for (marker in listOf("MiuixCheckbox(", "MiuixRadioButton(", "MiuixSlider(", "HolySwitch(")) {
            assertTrue("inputs missing host control $marker", inputs.contains(marker))
        }
        val components = source("app/src/main/java/com/holyvideo/app/leepark/miuix3/Components.kt")
        assertTrue(components.contains("MiuixButtonDefaults."))
        assertTrue(components.contains("MiuixButton("))
        val theme = source("app/src/main/java/com/holyvideo/app/leepark/miuix3/Theme.kt")
        assertTrue(theme.contains("MiuixTheme.textStyles"))
    }

    @Test
    fun settingsSurfaceCopyMatchesHostRowsAndInsets() {
        val group = source("app/src/main/java/com/hentaipark/hentai_park/SettingsGroup.kt")
        assertTrue(group.contains("CatalogGlassCard"))
        assertTrue(group.contains("HolySwitch("))
        assertTrue(group.contains("padding(horizontal = 16.dp, vertical = 10.dp)"))
        assertTrue(group.contains("heightIn(min = 56.dp)"))
        assertTrue(group.contains("padding(horizontal = 16.dp, vertical = 12.dp)"))
        assertTrue(group.contains("Modifier.size(24.dp)"))
        assertTrue(group.contains("MaterialTheme.typography.bodyLarge"))
        assertTrue(group.contains("MaterialTheme.typography.bodySmall"))
        assertFalse("boxed 36dp setting icon must be gone", group.contains("size(36.dp)"))
        assertFalse("slider value pill must be gone", group.contains("MaterialTheme.shapes.small"))
        assertFalse(group.contains("ListItem("))

        val page = source("app/src/main/java/com/hentaipark/hentai_park/SettingsPage.kt")
        assertTrue(page.contains("WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)"))
        assertFalse(page.contains("WindowInsetsSides.Horizontal"))
        assertFalse(page.contains("widthIn(max = 760.dp)"))
        assertTrue(page.contains("CatalogGlassHeader("))
        assertTrue(page.contains("onSurfaceVariant"))
        val sheetNavInsets = Regex("navigationBarsPadding\\(\\)").findAll(page).count()
        assertTrue("settings bottom sheets need navigation bar inset, found $sheetNavInsets", sheetNavInsets >= 3)

        val controls = source("app/src/main/java/com/hentaipark/hentai_park/ParkControls.kt")
        val title = controls.substring(controls.indexOf("internal fun RowScope.ParkBarTitle("), controls.indexOf("internal fun ParkBackButton("))
        assertFalse("LeePark title must use host sans title style", title.contains("FontFamily.Serif"))
        assertFalse("LeePark title must not force extra bold", title.contains("FontWeight.SemiBold"))
        assertTrue(title.contains("MaterialTheme.typography.titleLarge"))

        // 旧版 Hentai-Park 的衬线标题不属于宿主视觉；除小说阅读器字体选项与系统 Typeface 映射外不得残留。
        val serifAllowed = setOf("NovelReader.kt", "SelectableArticleText.kt")
        val leeParkRoot = java.io.File(repoRoot(), "app/src/main/java/com/hentaipark/hentai_park")
        leeParkRoot.listFiles { f -> f.isFile && f.name.endsWith(".kt") }.orEmpty().forEach { file ->
            if (file.name !in serifAllowed) {
                assertFalse("${file.name} still uses legacy serif UI font", file.readText().contains("FontFamily.Serif"))
            }
        }

        val library = source("app/src/main/java/com/hentaipark/hentai_park/OfflineLibrary.kt")
        assertFalse(library.contains("widthIn(max = 760.dp)"))

        val titleTests = source("app/src/test/java/com/holyvideo/app/leepark/Continue22UiAuditHostTest.kt")
        assertTrue(titleTests.contains("ToggleRow(") && titleTests.contains("SettingsSwitch("))
    }

    @Test
    fun rootGlassBarsAndPullRefreshKeepHostMotion() {
        val nav = source("app/src/main/java/com/hentaipark/hentai_park/RootNavigation.kt")
        assertTrue(nav.contains("CatalogGlassHeader("))
        assertTrue(nav.contains("ParkRootSideRail("))
        assertTrue(nav.contains("ParkRootBar("))
        val bar = source("app/src/main/java/com/hentaipark/hentai_park/ParkRootBar.kt")
        assertTrue(bar.contains("GroupedSurface.card(colors)"))
        assertTrue(bar.contains("ParkLiquidCapsule("))
        assertTrue(bar.contains("MiuixTheme.colorScheme"))
        val controls = source("app/src/main/java/com/hentaipark/hentai_park/ParkControls.kt")
        assertTrue(controls.contains("layout(width, 0)"))
        assertTrue(controls.contains("placeable?.place(0, -statusBarPx)"))
        assertTrue(controls.contains("catalogPageGlass(backdrop)"))
        val overlays = source("app/src/main/java/com/holyvideo/app/leepark/miuix3/Overlays.kt")
        assertTrue(overlays.contains("translationY = pull"))
        assertTrue(overlays.contains("presence.animateTo(0f"))
        assertTrue(overlays.contains("indicatorPresent = false"))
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

    private fun source(relative: String): String =
        File(repoRoot(), relative).takeIf(File::isFile)?.readText() ?: error("$relative not found")
}

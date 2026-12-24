package com.holyvideo.app.leepark

import android.os.Looper
import android.view.View
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.TextUnit
import com.holyvideo.app.leepark.miuix3.HostMaterialTheme
import com.holyvideo.app.leepark.miuix3.MaterialTheme
import com.holyvideo.app.ui.HostActivity
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowChoreographer
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * 2026-12-24 站内文字层级回归：
 * 详情/播放标题不再又大又粗又占多行，正文/次级信息与宿主字号协调。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class, qualifiers = "w360dp-h800dp-xxhdpi")
class Round20261224TypographyTest {
    @Before
    fun resetChoreographer() {
        ShadowChoreographer.setPaused(false)
    }

    @Test
    fun hostTypographyMappingKeepsHierarchyCompactAndConsistent() {
        val activity = Robolectric.buildActivity(HostActivity::class.java).setup().get()
        val page = ComposeView(activity)
        activity.setContentView(page)
        var titleLarge = TextUnit.Unspecified
        var titleMedium = TextUnit.Unspecified
        var titleSmall = TextUnit.Unspecified
        var headlineMedium = TextUnit.Unspecified
        var headlineSmall = TextUnit.Unspecified
        var bodyLarge = TextUnit.Unspecified
        var bodyMedium = TextUnit.Unspecified
        var bodySmall = TextUnit.Unspecified
        page.setContent {
            HostMaterialTheme {
                val type = MaterialTheme.typography
                SideEffect {
                    titleLarge = type.titleLarge.fontSize
                    titleMedium = type.titleMedium.fontSize
                    titleSmall = type.titleSmall.fontSize
                    headlineMedium = type.headlineMedium.fontSize
                    headlineSmall = type.headlineSmall.fontSize
                    bodyLarge = type.bodyLarge.fontSize
                    bodyMedium = type.bodyMedium.fontSize
                    bodySmall = type.bodySmall.fontSize
                }
            }
        }
        val ws = View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY)
        val hs = View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY)
        repeat(3) {
            page.measure(ws, hs)
            page.layout(0, 0, 1080, 2400)
            shadowOf(Looper.getMainLooper()).idleFor(16, TimeUnit.MILLISECONDS)
        }
        shadowOf(Looper.getMainLooper()).idle()

        assertTrue("titleLarge should stay at host top-bar step (${titleLarge.value})", titleLarge.value <= 24f && titleLarge.value >= 20f)
        assertTrue("titleMedium should be compact (${titleMedium.value})", titleMedium.value <= 20f && titleMedium.value >= 18f)
        assertTrue("titleSmall should be smaller than titleMedium (${titleSmall.value})", titleSmall.value in 14f..18f)
        assertTrue("headlineMedium must not map to 24sp (${headlineMedium.value})", headlineMedium.value <= 20f)
        assertTrue("headlineSmall must not map to 24sp (${headlineSmall.value})", headlineSmall.value <= 18f)
        assertTrue("bodyLarge should stay readable (${bodyLarge.value})", bodyLarge.value in 14f..16f)
        assertTrue("bodyMedium should match host body2 (${bodyMedium.value})", bodyMedium.value in 13f..14f)
        assertTrue("bodySmall should match host footnote (${bodySmall.value})", bodySmall.value in 11f..13f)
        assertTrue(titleLarge.value > titleMedium.value)
        assertTrue(titleMedium.value > bodyMedium.value)
        assertTrue(bodyLarge.value > bodySmall.value)
    }

    @Test
    fun detailAndPlayerTitlesAreReducedAndBodyUsesHostSecondaryStep() {
        val root = repoRoot()
        fun src(path: String) = File(root, path).readText()
        val theme = src("app/src/main/java/com/holyvideo/app/leepark/miuix3/Theme.kt")
        assertTrue(theme.contains("headlineLarge = styles.title2"))
        assertTrue(theme.contains("headlineMedium = styles.title3"))
        assertTrue(theme.contains("headlineSmall = styles.title4"))
        assertFalse(theme.contains("headlineSmall = styles.title2"))

        val overview = src("app/src/main/java/com/hentaipark/hentai_park/DetailOverview.kt")
        assertTrue(overview.contains("MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium)"))
        assertTrue(overview.contains("maxLines = 3"))
        assertFalse(overview.contains("lineHeight=1.3.em"))
        assertFalse(overview.contains("heading.copy(fontWeight=FontWeight.SemiBold)"))

        val reader = src("app/src/main/java/com/hentaipark/hentai_park/VideoReader.kt")
        assertTrue(reader.contains("MaterialTheme.typography.titleMedium.copy("))
        assertTrue(reader.contains("FontWeight.Medium"))
        assertTrue(reader.contains("maxLines = 3"))
        assertFalse(reader.contains("MaterialTheme.typography.titleLarge.copy("))

        val detail = src("app/src/main/java/com/hentaipark/hentai_park/OnlineDetail.kt")
        assertTrue(detail.contains("RemoteText(description, translating, prefs, MaterialTheme.typography.bodyMedium"))

        val live = src("app/src/main/java/com/hentaipark/hentai_park/LivePlayer.kt")
        assertTrue(live.contains("MaterialTheme.typography.titleMedium.copy("))
        assertTrue(live.contains("FontWeight.Medium"))
        assertTrue(live.contains("maxLines = 3"))
        assertFalse(live.contains("MaterialTheme.typography.titleLarge.copy("))

        // 其它站内页面标题整体降一级，顶栏 ParkBarTitle 仍保持宿主同阶 titleLarge。
        val pages = listOf(
            "AuthorPlaylistPages.kt", "DiscoveryFilters.kt", "OfflineLibrary.kt", "SettingsPage.kt",
            "RankingWorkInfo.kt", "CategoryManager.kt", "RuntimeLogPage.kt", "GameResources.kt",
            "DictionaryManager.kt", "TavernSourceDetail.kt", "ComicLayouts.kt", "ReaderChrome.kt",
        )
        for (name in pages) {
            val text = src("app/src/main/java/com/hentaipark/hentai_park/$name")
            assertFalse("$name still uses oversized titleLarge", text.contains("MaterialTheme.typography.titleLarge"))
        }
        val controls = src("app/src/main/java/com/hentaipark/hentai_park/ParkControls.kt")
        assertTrue(controls.contains("MaterialTheme.typography.titleLarge"))
    }

    private fun repoRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(6) {
            val current = dir ?: error("root not found")
            if (File(current, "settings.gradle.kts").isFile) return current
            dir = current.parentFile
        }
        error("repo root not found")
    }
}

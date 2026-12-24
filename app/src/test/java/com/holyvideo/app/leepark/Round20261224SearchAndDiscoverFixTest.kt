package com.holyvideo.app.leepark

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View.MeasureSpec
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.hentaipark.hentai_park.LocalParkPreferences
import com.hentaipark.hentai_park.LocalRemoteTranslator
import com.hentaipark.hentai_park.ReaderPreferences
import com.hentaipark.hentai_park.SearchGlassIcon
import com.hentaipark.hentai_park.SiteSearchCapsule
import com.hentaipark.hentai_park.SiteSearchSortBar
import com.hentaipark.hentai_park.SiteSearchTopBar
import com.hentaipark.hentai_park.SmartFacetGlassCard
import com.hentaipark.hentai_park.summarizeSearchRows
import com.holyvideo.app.R
import com.holyvideo.app.ui.compose.CatalogWashTone
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.darkColorScheme
import top.yukonga.miuix.kmp.theme.lightColorScheme
import java.io.File
import java.io.FileOutputStream

/**
 * 2026-12-24 站内搜索白条遮挡修复与发现页单调准入/流畅度回归测试。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [31], application = Application::class, qualifiers = "port-xxhdpi")
class Round20261224SearchAndDiscoverFixTest {
    private fun source(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(6) {
            val current = dir ?: error("root not found")
            val file = File(current, relative)
            if (file.isFile) return file.readText()
            dir = current.parentFile
        }
        error("$relative not found")
    }

    @Test
    fun sourceGuardsPreventWhiteBarAndDiscoverHandleThrashing() {
        val searchPage = source("app/src/main/java/com/hentaipark/hentai_park/SiteSearchPage.kt")
        val topStart = searchPage.indexOf("fun SiteSearchTopBar(")
        val topEnd = searchPage.indexOf("fun SearchGlassIcon(", topStart)
        val topBar = searchPage.substring(topStart, topEnd)
        assertTrue(topBar.contains("clipToBounds()"))
        assertTrue(topBar.contains("defaultWindowInsetsPadding = false"))
        assertTrue(topBar.contains("progressiveBlur = false"))
        assertTrue(topBar.contains("bandOverhang = 0.dp"))
        assertTrue(topBar.contains("textureBlur("))
        assertTrue(topBar.contains("fill = buttonFill"))

        val sortStart = searchPage.indexOf("fun SiteSearchSortBar(")
        val sortEnd = searchPage.indexOf("fun SmartFacetGlassCard(", sortStart)
        val sortBar = searchPage.substring(sortStart, sortEnd)
        assertTrue(sortBar.contains("Box(Modifier.weight(1f).clipToBounds())"))
        assertTrue(sortBar.contains(".height(36.dp)"))
        assertFalse("sort tabs must not use DstIn fade mask that obscures visible labels", sortBar.contains("BlendMode.DstIn"))
        assertTrue(sortBar.contains("horizontalScroll(rememberScrollState())"))
        assertTrue(sortBar.contains("softWrap = false"))
        assertFalse("fading edge box must not use unconstrained fillMaxHeight", sortBar.contains("Brush.horizontalGradient(\n                            listOf(Color.Transparent, colors.surfaceContainer"))

        val discovery = source("app/src/main/java/com/hentaipark/hentai_park/Discovery.kt")
        assertTrue(discovery.contains("if (keyword.isBlank()) return@SiteSearchCapsule"))
        assertTrue(discovery.contains("val effectiveSearchHeaderHeightDp = if (searchHeaderHeightPx > 0) searchHeaderHeightDp else 148.dp"))
        assertTrue(discovery.contains("padding(top = if (searchShell) effectiveSearchHeaderHeightDp + 10.dp else 0.dp)"))
        assertTrue(discovery.contains("LocalCatalogLightweightPanels provides searchShell"))

        val catalogGlass = source("app/src/main/java/com/holyvideo/app/ui/compose/CatalogGlass.kt")
        assertTrue(catalogGlass.contains("LocalCatalogLightweightPanels"))

        val shelves = source("app/src/main/java/com/hentaipark/hentai_park/HomeShelves.kt")
        assertTrue(shelves.contains("buildDiscoverPreparedShelves"))
        assertTrue(shelves.contains("var feedAdmitted by remember(session)"))
        assertTrue(shelves.contains("var imageAdmitted by remember(session)"))
        assertTrue(shelves.contains("Semaphore(4)"))
        assertFalse("HomeShelf must not use AnimatedContent double-subtree size transform", shelves.contains("label = \"discoverShelfPhase\""))
        assertTrue(shelves.contains("readyAlpha"))
        assertTrue(shelves.contains("alphaValue < 0.999f"))
        assertTrue(shelves.contains("animateAppear = false"))
        assertFalse("DiscoverWorkTile must not keep per-tile animateFloatAsState GPU layer", shelves.contains("label = \"discoverTileScale\""))

        val discoverPage = source("app/src/main/java/com/hentaipark/hentai_park/DiscoverPage.kt")
        assertTrue(discoverPage.contains("distinctUntilChanged"))
        assertTrue(discoverPage.contains("buildDiscoverPreparedShelves("))
        assertTrue(discoverPage.contains("LocalCatalogLightweightPanels provides true"))

        val rootBar = source("app/src/main/java/com/hentaipark/hentai_park/ParkRootBar.kt")
        val tabsStart = rootBar.indexOf(".layerBackdrop(tabsBackdrop)")
        val tabsEnd = rootBar.indexOf(".height(face.pill)", tabsStart)
        assertFalse("tabsBackdrop must not run a second drawBackdrop(pageBackdrop)", rootBar.substring(tabsStart, tabsEnd).contains("drawBackdrop("))
    }

    @Test
    fun siteSearchSortBarAndTopBarStayCompactWithoutFullscreenWhiteStrip() {
        val searchPage = source("app/src/main/java/com/hentaipark/hentai_park/SiteSearchPage.kt")
        val topBarStart = searchPage.indexOf("fun SiteSearchTopBar(")
        val topBarEnd = searchPage.indexOf("fun SearchGlassIcon(", topBarStart)
        val topBar = searchPage.substring(topBarStart, topBarEnd)
        assertTrue(topBar.contains("GlassTopAppBar("))
        assertTrue(topBar.contains("defaultWindowInsetsPadding = false"))

        var headerHeight = 0
        var sortBarHeight = 0
        org.robolectric.shadows.ShadowChoreographer.setPaused(false)
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        val view = ComposeView(activity)
        activity.setContentView(view)
        val sampleRows = listOf(
            JSONObject().put("id", "PTS-558").put("title", "PTS-558 测试作品").put("quality", "4K").put("duration", "1:02:03").put("editions", JSONArray(listOf("中文字幕"))),
            JSONObject().put("id", "PTS-558-b").put("title", "PTS-558 另一版本").put("workCode", "PTS-558").put("quality", "1080P").put("duration", "1:02:05").put("editions", JSONArray(listOf("中文字幕"))),
        )
        val summary = summarizeSearchRows(sampleRows, emptySet())
        val unsafe = sun.misc.Unsafe::class.java.getDeclaredField("theUnsafe").apply { isAccessible = true }.get(null) as sun.misc.Unsafe
        val prefs = unsafe.allocateInstance(ReaderPreferences::class.java) as ReaderPreferences
        val labels = android.util.LruCache<String, String>(64).apply {
            for (text in listOf("返回", "清空", "搜索", "过滤", "内容翻译", "高级筛选", "在MissAV中搜索")) {
                put(text, text)
            }
        }
        ReaderPreferences::class.java.getDeclaredField("labels").apply {
            isAccessible = true
            set(prefs, labels)
        }
        ReaderPreferences::class.java.getDeclaredField("incognito\$delegate").apply {
            isAccessible = true
            set(prefs, androidx.compose.runtime.mutableStateOf(false))
        }
        val outDir = File("build/search-previews").apply { mkdirs() }
        for (dark in listOf(false, true)) {
            val host = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
            val compose = ComposeView(host)
            host.setContentView(compose)
            var headerHeight = 0
            var sortBarHeight = 0
            val density = host.resources.displayMetrics.density
            compose.setContent {
                MiuixTheme(colors = if (dark) darkColorScheme() else lightColorScheme()) {
                    CompositionLocalProvider(
                        LocalParkPreferences provides prefs,
                        LocalRemoteTranslator provides { _, text, _ -> text },
                    ) {
                        val scrollBehavior = MiuixScrollBehavior()
                        var input by remember { mutableStateOf(TextFieldValue("丝袜")) }
                        Box(
                            Modifier
                                .fillMaxSize()
                                .background(Brush.verticalGradient(CatalogWashTone.gradient(dark))),
                        ) {
                            SiteSearchTopBar(
                                prefs = prefs,
                                siteName = "MissAV",
                                contentScrolled = false,
                                scrollBehavior = scrollBehavior,
                                backdrop = null,
                                modifier = Modifier
                                    .align(Alignment.TopCenter)
                                    .fillMaxWidth()
                                    .onSizeChanged { headerHeight = it.height },
                                onBack = {},
                                actions = {
                                    top.yukonga.miuix.kmp.basic.Surface(
                                        shape = androidx.compose.foundation.shape.CircleShape,
                                        color = MiuixTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.78f),
                                    ) {
                                        top.yukonga.miuix.kmp.basic.Text(
                                            "登录",
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                            style = MiuixTheme.textStyles.footnote1,
                                            maxLines = 1,
                                        )
                                    }
                                    SearchGlassIcon(false, {}, R.drawable.translate_action, "内容翻译")
                                    SearchGlassIcon(true, {}, R.drawable.tune, "高级筛选", dot = true)
                                },
                                bottomContent = {
                                    SiteSearchCapsule(input, { input = it }, "在MissAV中搜索", {})
                                    SiteSearchSortBar(
                                        tabs = listOf("最近更新", "最新上市", "今日热门", "本周热门"),
                                        selectedIndex = 0,
                                        onSelect = {},
                                        filterCount = 1,
                                        onFilter = {},
                                        modifier = Modifier.onSizeChanged { sortBarHeight = it.height },
                                    )
                                },
                            )
                        }
                    }
                }
            }
            val width = 1080
            val height = 1920
            repeat(3) {
                org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(16, java.util.concurrent.TimeUnit.MILLISECONDS)
                compose.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
                compose.layout(0, 0, width, height)
            }
            assertTrue("sort bar exploded (dark=$dark): ${sortBarHeight / density}dp", sortBarHeight > 0 && sortBarHeight / density <= 60f)
            assertTrue("search header exploded (dark=$dark): ${headerHeight / density}dp", headerHeight > 0 && headerHeight / density <= 240f)

            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            compose.draw(Canvas(bitmap))
            val name = if (dark) "site-search-dark.png" else "site-search-light.png"
            FileOutputStream(File(outDir, name)).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            host.finish()
        }
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
    }
}

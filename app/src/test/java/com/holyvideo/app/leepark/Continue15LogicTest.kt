package com.holyvideo.app.leepark

import androidx.compose.ui.layout.ContentScale
import com.Leepark.Lee_park.LeeParkThemeSnapshot
import com.hentaipark.hentai_park.googleSingleFallbackUrl
import com.hentaipark.hentai_park.parseGoogleSingleFallback
import com.hentaipark.hentai_park.parkCoverContentScale
import com.holyvideo.app.leepark.ParkAppearance
import com.holyvideo.app.shell.Appearance
import com.holyvideo.app.shell.ThemeChoice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class Continue15LogicTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun parkAppearanceReadsEveryFieldWrittenByHostSnapshot() {
        val file = folder.newFile("leepark_theme")
        LeeParkThemeSnapshot.write(
            file,
            Appearance(
                choice = ThemeChoice.Dark,
                monet = false,
                blur = true,
                floatingBar = false,
                liquidGlass = true,
                customBackground = true,
                backgroundOpacity = 42,
            ),
            sdk = 34,
        )
        val parsed = ParkAppearance.parse(file.readText())
        assertEquals("dark", parsed.theme)
        assertEquals(false, parsed.monet)
        assertEquals(true, parsed.blur)
        assertEquals(true, parsed.glass)
        assertEquals(false, parsed.floatingBar)
        assertEquals(true, parsed.customBackground)
        assertEquals(42, parsed.backgroundOpacity)
        assertEquals(Appearance.ACCENT.toInt(), parsed.accent)
        // 旧纯文本格式继续兼容。
        assertEquals("light", ParkAppearance.parse("light").theme)
        assertEquals(true, ParkAppearance.parse("system").floatingBar)
    }

    @Test
    fun googleSingleFallbackParsesResponsesAndBuildsEncodedRequests() {
        assertEquals(
            "你好世界",
            parseGoogleSingleFallback("""[ [ ["你好","en"], ["世界","en"] ], null, "en"]"""),
        )
        assertEquals("Hi!", parseGoogleSingleFallback(")]}'\n[ [ [\"Hi!\",\"en\"], [null,null] ] ]"))
        assertNull(parseGoogleSingleFallback("[]"))
        assertNull(parseGoogleSingleFallback("<html>error</html>"))
        val url = googleSingleFallbackUrl("translate.googleapis.com", "Hello 世界", "zh-CN")!!
        assertTrue(url.startsWith("https://translate.googleapis.com/translate_a/single?"))
        assertTrue(url.contains("tl=zh-CN"))
        assertTrue(url.contains("q=Hello+%E4%B8%96%E7%95%8C"))
        assertNull(googleSingleFallbackUrl("example.com", "x", "zh-CN"))
        assertNull(googleSingleFallbackUrl("translate.google.com", " ", "zh-CN"))
    }

    @Test
    fun coversUseCropForGridAndCards() {
        assertEquals(ContentScale.Crop, parkCoverContentScale)
    }
}

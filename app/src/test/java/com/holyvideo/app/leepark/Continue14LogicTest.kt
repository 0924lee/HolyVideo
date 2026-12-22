package com.holyvideo.app.leepark

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextRange
import com.hentaipark.hentai_park.ComicOptions
import com.hentaipark.hentai_park.novelPage
import com.hentaipark.hentai_park.safeOffset
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])

class Continue14LogicTest {
    @Test
    fun safeOffsetNeverSplitsSurrogatePairs() {
        val text = "a\uD83D\uDE00b"
        assertEquals(0, text.safeOffset(0))
        assertEquals(1, text.safeOffset(1))
        assertEquals(1, text.safeOffset(2))
        assertEquals(3, text.safeOffset(3))
        assertEquals(4, text.safeOffset(4))
        assertEquals(4, text.safeOffset(99))
        assertEquals(0, text.safeOffset(-5))
    }

    @Test
    fun novelPageKeepsSliceAndAppliesParagraphIndentAndHighlight() {
        val text = "第一段\n\n第二段"
        val page = novelPage(
            text = text,
            start = 0,
            end = text.length,
            indent = true,
            gap = 8f,
            highlights = listOf(0..1),
            highlightColor = Color.Yellow,
        )
        assertEquals(text, page.text)
        assertTrue(page.paragraphStyles.isNotEmpty())
        assertTrue(page.spanStyles.any { it.item.background == Color.Yellow })
        val slice = novelPage(text, 5, 8, indent = false, gap = 2f)
        assertEquals("第二段", slice.text)
    }

    @Test
    fun comicTapToPageRespectsLayoutAndInvertSettings() {
        val defaults = ComicOptions(JSONObject(), { _, _ -> })
        assertEquals(-1, defaults.tapDirection(0.1f, 0.5f, 1))
        assertEquals(1, defaults.tapDirection(0.9f, 0.5f, 1))
        // RTL mode flips horizontal input.
        assertEquals(1, defaults.tapDirection(0.1f, 0.5f, 2))
        assertEquals(-1, defaults.tapDirection(0.9f, 0.5f, 2))

        defaults.preview("tapToPage", false)
        assertEquals(0, defaults.tapDirection(0.1f, 0.5f, 1))

        val threeZone = ComicOptions(JSONObject("{\"readerTapLayout\":2}"), { _, _ -> })
        assertEquals(0, threeZone.tapDirection(0.5f, 0.5f, 1))
        assertEquals(-1, threeZone.tapDirection(0.1f, 0.1f, 1))
        assertEquals(1, threeZone.tapDirection(0.9f, 0.9f, 1))
    }
}

package com.holyvideo.app.xcollect

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class XCollectCopyTest {
    @Test
    fun everyLineStopsAtAPhraseAndFitsANarrowPhone() {
        val blocks = listOf(
            XCollectCopy.intro,
            XCollectCopy.cookieHelp,
            XCollectCopy.rememberDetail,
            XCollectCopy.includeDetail,
            XCollectCopy.limitHelp,
            XCollectCopy.notes,
            XCollectCopy.saved,
        )
        for (block in blocks) {
            for (line in XCollectCopy.lines(block)) {
                assertTrue(line, XCollectCopy.widthUnits(line) <= 16.0)
                assertFalse(line, line.endsWith("接"))
            }
        }
        listOf(
            XCollectCopy.cookieHint,
            XCollectCopy.tokenHint,
            XCollectCopy.ct0Hint,
            XCollectCopy.limitHint,
            XCollectCopy.remember,
            XCollectCopy.skipReplies,
            XCollectCopy.includeRetweets,
            XCollectCopy.limitLabel,
        ).forEach { line ->
            assertFalse(line.contains("\n"))
            assertTrue(line, XCollectCopy.widthUnits(line) <= 12.0)
        }
    }

    @Test
    fun theShortenedLabelsKeepTheOriginalMeaning() {
        val all = listOf(
            XCollectCopy.intro,
            XCollectCopy.cookieHelp,
            XCollectCopy.remember,
            XCollectCopy.rememberDetail,
            XCollectCopy.includeRetweets,
            XCollectCopy.includeDetail,
            XCollectCopy.limitLabel,
            XCollectCopy.limitHelp,
            XCollectCopy.notes,
            XCollectCopy.saved,
        ).joinToString("\n")
        assertTrue(all.contains("不下载视频"))
        assertTrue(all.contains("不会读取浏览器"))
        assertTrue(all.contains("写进目录"))
        assertTrue(all.contains("不用再贴"))
        assertTrue(all.contains("cookies.txt"))
        assertTrue(all.contains("JSON"))
        assertTrue(all.contains("记住登录状态"))
        assertTrue(all.contains("加密存在这台手机"))
        assertTrue(all.contains("包含转帖"))
        assertTrue(all.contains("默认不要"))
        assertTrue(all.contains("留空"))
        assertTrue(all.contains("接口停止"))
        assertTrue(all.contains("3200"))
        assertTrue(all.contains("403"))
        assertTrue(all.contains("原帖链接可以长期打开"))
        assertFalse(XCollectCopy.limitHint.contains("直到"))
    }
}

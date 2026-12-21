package com.holyvideo.app.xcollect

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class XCollectCopyTest {
    @Test
    fun theFormKeepsShortLabelsAndHidesTheLongNotes() {
        listOf(
            XCollectCopy.helpButton,
            XCollectCopy.cookieHint,
            XCollectCopy.tokenHint,
            XCollectCopy.ct0Hint,
            XCollectCopy.remember,
            XCollectCopy.skipReplies,
            XCollectCopy.includeRetweets,
            XCollectCopy.keepForeignVideos,
            XCollectCopy.limitHint,
            XCollectCopy.handleHint,
            XCollectCopy.saved,
        ).forEach { line ->
            assertFalse(line.contains("\n"))
            assertTrue(line, XCollectCopy.widthUnits(line) <= 12.0)
        }
        val visible = listOf(
            XCollectCopy.cookieHint,
            XCollectCopy.remember,
            XCollectCopy.includeRetweets,
            XCollectCopy.keepForeignVideos,
            XCollectCopy.limitHint,
            XCollectCopy.saved,
        ).joinToString("\n")
        assertFalse(visible.contains("不下载视频"))
        assertFalse(visible.contains("3200"))
        assertFalse(visible.contains("cookies.txt"))
        assertFalse(visible.contains("接口停止"))
    }

    @Test
    fun cookiePlaceholderFollowsTheSavedLoginAndNeverUsesTheSavedSecret() {
        assertEquals("已登录", XCollectCopy.cookieLabel("", savedLogin = true))
        assertEquals(XCollectCopy.cookieHint, XCollectCopy.cookieLabel("", savedLogin = false))
        assertEquals(XCollectCopy.cookieHint, XCollectCopy.cookieLabel("pasted", savedLogin = true))
    }

    @Test
    fun openedHelpKeepsTheFullExplanation() {
        val help = XCollectCopy.help
        assertFalse(help.contains("…"))
        assertFalse(help.contains("..."))
        assertTrue(help.contains("不下载视频"))
        assertTrue(help.contains("不会读取浏览器"))
        assertTrue(help.contains("写进目录"))
        assertTrue(help.contains("不用再贴"))
        assertTrue(help.contains("cookies.txt"))
        assertTrue(help.contains("JSON"))
        assertTrue(help.contains("auth_token"))
        assertTrue(help.contains("ct0"))
        assertTrue(help.contains("加密存在这台手机"))
        assertTrue(help.contains("包含转帖默认不要"))
        assertTrue(help.contains("保留他人来源视频默认不要"))
        assertFalse(help.contains("不会回头读取"))
        assertTrue(help.contains("只贴别人视频链接"))
        assertTrue(help.contains("纯链接转发"))
        assertTrue(help.contains("经典转帖"))
        assertTrue(help.contains("引用里的视频"))
        assertTrue(help.contains("帖子时间线"))
        assertTrue(help.contains("回查"))
        assertTrue(help.contains("被链接原帖里的视频"))
        assertTrue(help.contains("默认两者都关闭时只读媒体页"))
        assertTrue(help.contains("不读取帖子时间线"))
        assertTrue(help.contains("直到接口停止"))
        assertTrue(help.contains("3200"))
        assertTrue(help.contains("403"))
        assertTrue(help.contains("原帖链接可以长期打开"))
        assertTrue(help.contains("主页链接"))
        assertTrue(help.contains("https://x.com/用户名"))
        assertFalse(help.contains("…"))
        assertTrue(help.length > 80)
    }
}

package com.holyvideo.app.plugin

import com.holyvideo.app.cms.CmsListCopy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginSiteSignalDisplayTest {
    private fun leaks(text: String): Boolean =
        text.contains("SRC_SITE_VERIFY", ignoreCase = true) || text.contains("SRC_COOKIE_REQUIRED", ignoreCase = true)

    @Test
    fun foregroundVerifyFailuresShowNoInternalPrefix() {
        val stillBlocked = PluginSiteSignals.VERIFY_PREFIX + " 验证后站点仍在拦截，请稍后再试。"
        val verifyFailed = PluginSiteSignals.VERIFY_PREFIX + " 需要先完成站点的人机验证才能加载。"
        assertEquals("验证后站点仍在拦截，请稍后再试。", PluginSiteSignals.displayText(stillBlocked))
        assertEquals("需要先完成站点的人机验证才能加载。", PluginSiteSignals.displayText(verifyFailed))
        assertFalse(leaks(CmsListCopy.shown(searching = false, failure = PluginSiteSignals.displayText(stillBlocked))))
        assertFalse(leaks(CmsListCopy.shown(searching = true, failure = PluginSiteSignals.displayText(verifyFailed))))
    }

    @Test
    fun backgroundAndScriptSignalsShowNoInternalPrefix() {
        assertEquals("后台加载遇到站点验证。", PluginSiteSignals.displayText(PluginSiteSignals.VERIFY_PREFIX + " 后台加载遇到站点验证。"))
        assertEquals("请完成验证", PluginSiteSignals.displayText("SRC_SITE_VERIFY: 请完成验证"))
        assertEquals("需要登录 Cookie", PluginSiteSignals.displayText("SRC_COOKIE_REQUIRED: 需要登录 Cookie"))
        assertEquals("请完成验证", PluginSiteSignals.displayText("脚本：SRC_SITE_VERIFY: 请完成验证"))
        assertEquals("这个源需要先完成站点验证。", PluginSiteSignals.displayText("SRC_SITE_VERIFY:"))
        assertEquals("这个源需要站点 Cookie。", PluginSiteSignals.displayText("src_cookie_required: "))
        assertFalse(leaks(PluginSiteSignals.displayText("失败：SRC_COOKIE_REQUIRED: need cookie")))
        assertEquals("失败：need cookie", PluginSiteSignals.displayText("失败：SRC_COOKIE_REQUIRED: need cookie"))
    }

    @Test
    fun ordinaryMessagesAreUnchanged() {
        for (text in listOf("", "加载失败", "详情加载失败", "播不了这一集。可以换线路或重试。", "连接超时。")) {
            assertEquals(text, PluginSiteSignals.displayText(text))
        }
    }

    @Test
    fun rawMessagesStillCarryTheMarkerForTheVerifyCheck() {
        // The stored error keeps the prefix, which is what the "去验证" button check parses.
        val raw = PluginSiteSignals.VERIFY_PREFIX + " 验证后站点仍在拦截，请稍后再试。"
        assertEquals(PluginSiteSignalKind.SiteVerify, PluginSiteSignals.parse(raw)?.kind)
        assertTrue(raw.startsWith(PluginSiteSignals.VERIFY_PREFIX))
    }
}

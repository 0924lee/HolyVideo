package com.holyvideo.app.plugin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginSiteSignalTest {
    @Test
    fun parsesCookieAndVerifyPrefixes() {
        val cookie = PluginSiteSignals.parse("SRC_COOKIE_REQUIRED: 需要登录 Cookie")!!
        assertEquals(PluginSiteSignalKind.CookieRequired, cookie.kind)
        assertEquals("需要登录 Cookie", cookie.reason)
        val verify = PluginSiteSignals.parse("脚本：SRC_SITE_VERIFY: 请完成验证")!!
        assertEquals(PluginSiteSignalKind.SiteVerify, verify.kind)
        assertEquals("请完成验证", verify.reason)
        assertNull(PluginSiteSignals.parse("普通错误"))
        assertEquals("请完成验证", PluginSiteSignals.stripForDisplay("SRC_SITE_VERIFY: 请完成验证"))
    }

    @Test
    fun explainKeepsSitePrefixes() {
        val explained = QuickJsNative.explain("Error: SRC_COOKIE_REQUIRED: need cookie")
        assertTrue(explained.contains("SRC_COOKIE_REQUIRED"))
        assertTrue(explained.contains("need cookie"))
        assertTrue(!explained.startsWith("脚本：SRC_COOKIE"))
    }
}

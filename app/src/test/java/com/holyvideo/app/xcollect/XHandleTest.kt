package com.holyvideo.app.xcollect

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class XHandleTest {
    @Test
    fun plainNamesAndProfileLinksBecomeTheSameScreenName() {
        assertEquals("vodimtenigranku", XHandles.normalize("vodimtenigranku"))
        assertEquals("vodimtenigranku", XHandles.normalize("@vodimtenigranku"))
        assertEquals("vodimtenigranku", XHandles.normalize("  @vodimtenigranku  "))
        assertEquals("vodimtenigranku", XCollector.normalizeHandle("https://x.com/vodimtenigranku"))
        assertEquals("vodimtenigranku", XHandles.normalize("https://x.com/vodimtenigranku/"))
        assertEquals("vodimtenigranku", XHandles.normalize("https://www.x.com/vodimtenigranku?s=21&t=abc#top"))
        assertEquals("vodimtenigranku", XHandles.normalize("http://twitter.com/vodimtenigranku"))
        assertEquals("vodimtenigranku", XHandles.normalize("https://www.twitter.com/vodimtenigranku/"))
        assertEquals("vodimtenigranku", XHandles.normalize("https://mobile.twitter.com/vodimtenigranku/"))
        assertEquals("vodimtenigranku", XHandles.normalize("https://mobile.x.com/vodimtenigranku"))
        assertEquals("vodimtenigranku", XHandles.normalize("x.com/vodimtenigranku"))
        assertEquals("VodimTenigranku", XHandles.normalize("HTTPS://X.com/VodimTenigranku"))
    }

    @Test
    fun numericScreenNamesStayScreenNamesAndLongIdsStayInTheIdField() {
        assertEquals("44196397", XHandles.normalize("44196397"))
        assertEquals("44196397", XHandles.normalize("https://x.com/44196397"))
        assertEquals("123456789012345", XHandles.normalize("123456789012345"))
        assertRejected("用户名不符合") { XHandles.normalize("1234567890123456") }
        assertEquals("", XHandles.userId("  "))
        assertEquals("123456789012345678", XHandles.userId("123456789012345678"))
        assertRejected("用户 id 必须是数字") { XHandles.userId("44196397a") }
        assertRejected("用户 id 必须是数字") { XHandles.userId("https://x.com/i/user/44196397") }
    }

    @Test
    fun reservedRoutesStatusLinksAndSpoofedHostsAreRejected() {
        assertRejected("功能页") { XHandles.normalize("https://x.com/home") }
        assertRejected("功能页") { XHandles.normalize("https://x.com/search?q=vodimtenigranku") }
        assertRejected("功能页") { XHandles.normalize("https://twitter.com/explore/") }
        assertRejected("不是博主主页") { XHandles.normalize("https://x.com/vodimtenigranku/status/123456") }
        assertRejected("不是博主主页") { XHandles.normalize("https://x.com/i/status/123456") }
        assertRejected("不是博主主页") { XHandles.normalize("https://twitter.com/vodimtenigranku/media") }
        assertRejected("不是 X 主页链接") { XHandles.normalize("https://x.com.evil.com/vodimtenigranku") }
        assertRejected("不是 X 主页链接") { XHandles.normalize("https://notx.com/vodimtenigranku") }
        assertRejected("不是 X 主页链接") { XHandles.normalize("https://twitter.com.attacker.net/vodimtenigranku") }
        assertRejected("不是 X 主页链接") { XHandles.normalize("https://x.com@evil.com/vodimtenigranku") }
        assertRejected("不是 X 主页链接") { XHandles.normalize("https://evil.example/x.com/vodimtenigranku") }
        assertRejected("不是 X 主页链接") { XHandles.normalize("https://user:secret@x.com/vodimtenigranku") }
        assertRejected("不是 X 主页链接") { XHandles.normalize("https://x.com:8443/vodimtenigranku") }
        assertRejected("用户名不符合") { XHandles.normalize("https://x.com/this_name_is_too_long") }
        assertRejected("用户名不符合") { XHandles.normalize("@") }
        assertRejected("用户名不符合") { XHandles.normalize("not a name") }
        assertRejected("请填写") { XHandles.normalize("   ") }
        val status = rejection("https://x.com/vodimtenigranku/status/99")
        assertFalse(status.contains("vodimtenigranku"))
    }

    private fun assertRejected(snippet: String, call: () -> Unit) {
        val message = try {
            call()
            throw AssertionError("accepted")
        } catch (error: XCollectException) {
            error.message.orEmpty()
        }
        assertTrue(message, message.contains(snippet))
    }

    private fun rejection(raw: String): String {
        return try {
            XHandles.normalize(raw)
            throw AssertionError("accepted")
        } catch (error: XCollectException) {
            error.message.orEmpty()
        }
    }
}

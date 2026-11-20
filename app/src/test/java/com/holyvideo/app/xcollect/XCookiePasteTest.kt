package com.holyvideo.app.xcollect

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class XCookiePasteTest {
    private val now = Instant.parse("2026-11-20T00:00:00Z")
    private val saved = XSession("saved-token", "saved-ct0")

    @Test
    fun headerKeepsOnlyTheTwoLoginCookies() {
        val parsed = XCookiePaste.parse(
            "guest_id=guest-secret; auth_token=token%2Dvalue; ct0=\"ct0-value\"; personalization_id=other",
            now,
        )
        assertEquals("token-value", parsed.session.authToken)
        assertEquals("ct0-value", parsed.session.ct0)
        assertNull(parsed.expiresAtMillis)
        assertEquals("auth_token=token-value; ct0=ct0-value", parsed.session.cookieHeader())
        assertFalse(parsed.session.cookieHeader().contains("guest-secret"))
    }

    @Test
    fun netscapeAndJsonIgnoreExtrasAndHonorRealExpiry() {
        val netscape = """
            # Netscape HTTP Cookie File
            #HttpOnly_.x.com	TRUE	/	TRUE	0	guest_id	guest-secret
            .x.com	TRUE	/	TRUE	1893456000	auth_token	token-value
            .x.com	TRUE	/	TRUE	2000000000	ct0	ct0-value
        """.trimIndent()
        val fromFile = XCookiePaste.parse(netscape, now)
        assertEquals("token-value", fromFile.session.authToken)
        assertEquals("ct0-value", fromFile.session.ct0)
        assertEquals(1893456000L * 1000L, fromFile.expiresAtMillis)
        assertFalse(fromFile.session.cookieHeader().contains("guest-secret"))

        val asArray = XCookiePaste.parse(
            """[{"name":"guest_id","value":"guest-secret"},{"name":"auth_token","value":"token-value","expirationDate":1893456000},{"name":"ct0","value":"ct0-value"}]""",
            now,
        )
        assertEquals("token-value", asArray.session.authToken)
        assertEquals(1893456000L * 1000L, asArray.expiresAtMillis)
        val asMap = XCookiePaste.parse(
            """{"auth_token":"token-value","ct0":"ct0-value","guest_id":"guest-secret"}""",
            now,
        )
        assertEquals("ct0-value", asMap.session.ct0)
        assertNull(asMap.expiresAtMillis)
        assertFalse(asMap.session.cookieHeader().contains("guest-secret"))
    }

    @Test
    fun missingOrExpiredCookiesDoNotStartAndDoNotEchoValues() {
        val missingToken = errorOf("ct0=ct0-value; guest_id=guest-secret")
        assertTrue(missingToken.contains("auth_token"))
        assertFalse(missingToken.contains("ct0-value"))
        assertFalse(missingToken.contains("guest-secret"))
        val missingCt0 = errorOf("auth_token=token-value")
        assertTrue(missingCt0.contains("ct0"))
        assertFalse(missingCt0.contains("token-value"))
        val expired = errorOf(".x.com\tTRUE\t/\tTRUE\t1\tauth_token\ttoken-value\n.x.com\tTRUE\t/\tTRUE\t0\tct0\tct0-value")
        assertTrue(expired.contains("过期"))
        assertFalse(expired.contains("token-value"))
        val broken = errorOf("{")
        assertTrue(broken.contains("JSON"))
        assertFalse(broken.contains("{"))
    }

    @Test
    fun savedLoginIsReusedUntilANewPasteOrAuthFailure() {
        val reused = XCookiePaste.choose("", "", "", saved, remember = true, now = now)
        assertEquals(saved, reused.session)
        assertFalse(reused.save)
        val pasted = XCookiePaste.choose(
            "auth_token=token-value; ct0=ct0-value",
            "",
            "",
            saved,
            remember = true,
            now = now,
        )
        assertEquals("token-value", pasted.session.authToken)
        assertTrue(pasted.save)
        assertNull(pasted.expiresAtMillis)
        val notRemembered = XCookiePaste.choose(
            "",
            "token-value",
            "ct0-value",
            saved,
            remember = false,
            now = now,
        )
        assertEquals("token-value", notRemembered.session.authToken)
        assertFalse(notRemembered.save)
        val blobInFallback = XCookiePaste.choose(
            "",
            "auth_token=token-value; ct0=ct0-value; guest_id=guest-secret",
            "",
            null,
            remember = true,
            now = now,
        )
        assertEquals("ct0-value", blobInFallback.session.ct0)
        assertFalse(blobInFallback.session.cookieHeader().contains("guest-secret"))
        try {
            XCookiePaste.choose("", "", "", null, remember = true, now = now)
            throw AssertionError("empty login was accepted")
        } catch (error: XCollectException) {
            assertFalse(error.invalidatesLogin)
            assertTrue(error.message.orEmpty().contains("cookie"))
        }
        try {
            XCookiePaste.choose("", "only-token", "", saved, remember = true, now = now)
            throw AssertionError("half a login was accepted")
        } catch (error: XCollectException) {
            assertFalse(error.message.orEmpty().contains("only-token"))
        }
        assertTrue(null.loginStillValid(now))
        assertTrue(0L.loginStillValid(now))
        assertTrue((now.toEpochMilli() + 1000L).loginStillValid(now))
        assertFalse(now.toEpochMilli().loginStillValid(now))
        val dead = XCollectException("登录已失效。请再贴一次新的 cookie。", invalidatesLogin = true)
        val limited = XCollectException("X 限流了。已拿到的帖子会保存。过一会儿可以再生成一次。")
        assertTrue(dead.invalidatesLogin)
        assertFalse(limited.invalidatesLogin)
    }

    private fun errorOf(text: String): String = try {
        XCookiePaste.parse(text, now)
        throw AssertionError("bad cookie was accepted")
    } catch (error: XCollectException) {
        error.message.orEmpty()
    }
}

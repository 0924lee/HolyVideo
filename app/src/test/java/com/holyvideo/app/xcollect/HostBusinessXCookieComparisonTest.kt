package com.holyvideo.app.xcollect

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Test

class HostBusinessXCookieComparisonTest {
    private val now = Instant.parse("2026-11-20T00:00:00Z")
    private val saved = XSession("saved-token", "saved-ct0")

    @Test
    fun parseAndChooseMatchLegacyForEveryInputShape() {
        val inputs = listOf(
            "guest_id=guest-secret; auth_token=token%2Dvalue; ct0=\"ct0-value\"; personalization_id=other",
            "Cookie: auth_token=t; ct0=c",
            "cookie: auth_token=t; ct0=c",
            "# Netscape HTTP Cookie File\n#HttpOnly_.x.com\tTRUE\t/\tTRUE\t0\tguest_id\tg\n.x.com\tTRUE\t/\tTRUE\t1893456000\tauth_token\ttoken-value\n.x.com\tTRUE\t/\tTRUE\t2000000000\tct0\tct0-value",
            """[{"name":"guest_id","value":"g"},{"name":"auth_token","value":"t","expirationDate":1893456000},{"name":"ct0","value":"c"}]""",
            """{"auth_token":"t","ct0":"c","guest_id":"g"}""",
            """{"cookies":{"auth_token":"t","ct0":"c"}}""",
            "auth_token=t",
            "ct0=c",
            ".x.com\tTRUE\t/\tTRUE\t1\tauth_token\tt\n.x.com\tTRUE\t/\tTRUE\t0\tct0\tc",
            "{",
            "",
            "auth_token=bad;value; ct0=c",
        )
        inputs.forEach { text ->
            assertEquals("parse($text)", outcome { XCookiePaste.parseLegacy(text, now) }, outcome { XCookiePaste.parse(text, now) })
        }
        val chooses = listOf(
            Triple("", "", ""),
            Triple("auth_token=t; ct0=c", "", ""),
            Triple("", "auth_token=t; ct0=c", ""),
            Triple("", "t", "c"),
            Triple("", "auth_token=t; ct0=c", ""),
            Triple("", "only", ""),
            Triple("", "", "only"),
        )
        chooses.forEach { (paste, token, csrf) ->
            listOf(true, false).forEach { remember ->
                listOf(null, saved).forEach { session ->
                    val legacy = outcome { XCookiePaste.chooseLegacy(paste, token, csrf, session, remember, now) }
                    val native = outcome { XCookiePaste.choose(paste, token, csrf, session, remember, now) }
                    assertEquals("choose($paste,$token,$csrf,$remember,$session)", legacy, native)
                }
            }
        }
    }

    private fun outcome(block: () -> Any?): String = try {
        "OK:" + block()
    } catch (error: XCollectException) {
        "ERR:" + error.message + ":" + error.invalidatesLogin
    } catch (error: Throwable) {
        "ERR:" + error.javaClass.name + ":" + error.message
    }
}

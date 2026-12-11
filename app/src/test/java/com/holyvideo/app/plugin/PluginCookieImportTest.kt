package com.holyvideo.app.plugin

import org.junit.Assert.assertFalse

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginCookieImportTest {
    @Test
    fun parsesHeaderJsonAndNetscape() {
        val header = PluginCookieImportParser.parse("a=1; b=2")
        assertEquals(2, header.count)
        assertEquals("1", header.cookies["a"])
        val json = PluginCookieImportParser.parse("""[{"name":"sid","value":"abc","domain":".example.com"}]""")
        assertEquals("abc", json.cookies["sid"])
        assertEquals("example.com", json.hostHint)
        val netscape = PluginCookieImportParser.parse(
            "# Netscape HTTP Cookie File\n" +
                ".example.com\tTRUE\t/\tFALSE\t0\tfoo\tbar\n",
        )
        assertEquals("bar", netscape.cookies["foo"])
        assertEquals("example.com", netscape.hostHint)
    }

    @Test
    fun redactedSummaryNeverShowsValues() {
        val jar = PluginCookieJar("demo")
        jar.replaceHost("example.com", mapOf("sid" to "secret-value-should-not-appear"))
        val summary = jar.redactedSummary()
        assertTrue(summary.contains("sid"))
        assertTrue(!summary.contains("secret-value-should-not-appear"))
    }
    @Test
    fun ephemeralChallengeCookiesAreFiltered() {
        assertTrue(PluginCookieJar.isEphemeralChallengeCookie("cf_chl_rc_i"))
        assertTrue(PluginCookieJar.isEphemeralChallengeCookie("__cf_chl_tk"))
        assertFalse(PluginCookieJar.isEphemeralChallengeCookie("cf_clearance"))
        assertFalse(PluginCookieJar.isEphemeralChallengeCookie("session"))
    }

}

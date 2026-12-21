package com.holyvideo.app.leepark

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Continue2LogicTest {
    @Test
    fun paginatesByMeasuredLinesWithinPages() {
        val fixed4: (String) -> List<Int> = { text -> (4..text.length step 4).toList() + if (text.length % 4 != 0 && text.length < 4) listOf(text.length) else if (text.length > 4 && text.length % 4 != 0) listOf(text.length) else emptyList() }
        val twoPerPage = NovelPagination.paginate("abcdefghij", 2, fixed4)
        assertEquals(listOf("abcdefgh", "ij"), twoPerPage)
        val onePerPage = NovelPagination.paginate("abcdefghij", 1, fixed4)
        assertEquals(listOf("abcd", "efgh", "ij"), onePerPage)
        assertEquals(listOf(""), NovelPagination.paginate("", 2, fixed4))
        assertEquals(listOf("abc"), NovelPagination.paginate("abc", 2, fixed4))
    }

    @Test
    fun keepsParagraphBreaksAcrossPages() {
        val oneLineEach: (String) -> List<Int> = { text -> listOf(text.length) }
        assertEquals(listOf("a\nb"), NovelPagination.paginate("a\nb", 2, oneLineEach))
        assertEquals(listOf("a", "b"), NovelPagination.paginate("a\nb", 1, oneLineEach))
        assertEquals(listOf("a\n", "b"), NovelPagination.paginate("a\n\nb", 2, oneLineEach))
        // 行数不足一页时保留所有换行
        assertEquals(listOf("a\n\nb"), NovelPagination.paginate("a\n\nb", 5, oneLineEach))
    }

    @Test
    fun parsesWebMediaStateAndBuildsRestoreScript() {
        val quoted = JSONObject.quote("{\"position\":42.5,\"paused\":true}")
        assertEquals(42.5 to true, WebVideoState.parseMediaState(quoted))
        val plain = "{\"position\":3,\"paused\":false}"
        assertEquals(3.0 to false, WebVideoState.parseMediaState(plain))
        assertNull(WebVideoState.parseMediaState(JSONObject.quote("{\"position\":0,\"paused\":true,\"missing\":true}")))
        assertNull(WebVideoState.parseMediaState("null"))
        val restorePaused = WebVideoState.restoreScript(42.5, paused = true)
        assertTrue(restorePaused.contains("42.500"))
        assertTrue(restorePaused.contains("media.pause()"))
        val restorePlay = WebVideoState.restoreScript(12.25, paused = false)
        assertTrue(restorePlay.contains("12.250"))
        assertTrue(restorePlay.contains("media.play()"))
        assertTrue(WebVideoState.PAUSE_ON_HIDDEN_SCRIPT.contains("visibilitychange"))
        assertTrue(WebVideoState.READ_STATE_SCRIPT.contains("currentTime"))
    }

    @Test
    fun validatesGameSavesAgainstSourceGameAndOrigin() {
        val localStorage = JSONObject().put("coins", "12").put("slot", "abc")
        val save = GameSaveLogic.buildSave("parkgame", "game-1", "https://game.example.org", localStorage)
        GameSaveLogic.validate(save, "parkgame", "game-1") { it == "https://game.example.org" }
        val wrongSource = runCatching { GameSaveLogic.validate(save, "other", "game-1") { true } }
        assertTrue(wrongSource.isFailure)
        val wrongGame = runCatching { GameSaveLogic.validate(save, "parkgame", "game-2") { true } }
        assertTrue(wrongGame.isFailure)
        val disallowedOrigin = runCatching { GameSaveLogic.validate(save, "parkgame", "game-1") { false } }
        assertTrue(disallowedOrigin.isFailure)
        val badOrigin = save.put("origin", "https://game.example.org/path")
        assertTrue(runCatching { GameSaveLogic.validate(badOrigin, "parkgame", "game-1") { true } }.isFailure)
        val badValues = save.put("origin", "https://game.example.org")
            .put("localStorage", JSONObject().put("n", 1))
        assertTrue(runCatching { GameSaveLogic.validate(badValues, "parkgame", "game-1") { true } }.isFailure)
        assertEquals("https://a.example.org", GameSaveLogic.normalizedOrigin("https://A.Example.org:443/x"))
        assertNull(GameSaveLogic.normalizedOrigin("http://a.example.org/"))
        assertNull(GameSaveLogic.normalizedOrigin("https://a.example.org:8443/"))
        val snapshot = GameSaveLogic.parseSnapshot(JSONObject.quote("{\"origin\":\"https://game.example.org\",\"localStorage\":{\"coins\":\"3\"}}"))
        assertNotNull(snapshot)
        assertEquals("3", snapshot!!.getJSONObject("localStorage").getString("coins"))
        assertTrue(GameSaveLogic.applyScript("https://game.example.org", "{\"a\":\"1\"}", "{\"a\":\"2\"}").contains("localStorage.clear"))
    }

    @Test
    fun checksSiteDocumentLoginDomainsAndChallenges() {
        assertTrue(SiteDocumentLogic.isLoginChallenge(403, mapOf("cf-mitigated" to "challenge")))
        assertTrue(SiteDocumentLogic.isLoginChallenge(503, mapOf("CF-MITIGATED" to "Challenge")))
        assertTrue(!SiteDocumentLogic.isLoginChallenge(403, mapOf("cf-mitigated" to "none")))
        assertTrue(!SiteDocumentLogic.isLoginChallenge(200, mapOf("cf-mitigated" to "challenge")))
        assertTrue(SiteDocumentLogic.allowedWithLoginDomains("https://sub.example.com/login", listOf("example.com")))
        assertTrue(SiteDocumentLogic.allowedWithLoginDomains("https://a.example.org/auth", listOf("*.example.org")))
        assertTrue(!SiteDocumentLogic.allowedWithLoginDomains("https://a.b.example.org/auth", listOf("*.example.org")))
        assertTrue(!SiteDocumentLogic.allowedWithLoginDomains("http://sub.example.com/login", listOf("example.com")))
        assertTrue(!SiteDocumentLogic.allowedWithLoginDomains("https://user@sub.example.com/", listOf("example.com")))
        assertTrue(!SiteDocumentLogic.allowedWithLoginDomains("https://localhost/", listOf("localhost")))
        assertTrue(!SiteDocumentLogic.allowedWithLoginDomains("https://sub.example.com:8443/", listOf("example.com")))
        assertTrue(SiteDocumentLogic.challengeAllowedSubresource("https://challenges.cloudflare.com/cdn-cgi/challenge-platform/x", login = false))
        assertTrue(SiteDocumentLogic.challengeAllowedSubresource("https://challenges.cloudflare.com/x", login = true))
        assertTrue(SiteDocumentLogic.challengeAllowedSubresource("https://www.google.com/recaptcha/api.js", login = true))
        assertTrue(!SiteDocumentLogic.challengeAllowedSubresource("https://www.google.com/recaptcha/api.js", login = false))
        assertTrue(!SiteDocumentLogic.challengeAllowedSubresource("http://www.google.com/recaptcha/api.js", login = true))
        assertTrue(SiteDocumentLogic.hashProfile("demo").length == 20)
        assertTrue(SiteDocumentLogic.hashProfile("demo") != SiteDocumentLogic.hashProfile("other"))
    }

    @Test
    fun parsesLoginStorageValuesFromWebViewResults() {
        val keys = listOf("token", "refresh", "empty")
        val script = SiteDocumentLogic.loginStorageScript("https://example.com", keys)
        assertTrue(script.contains("localStorage.getItem"))
        assertTrue(script.contains("example.com"))
        val plain = SiteDocumentLogic.parseLoginStorage("[\"abc\",null,\"\"]", keys)
        assertEquals(mapOf("token" to "abc"), plain)
        val wrapped = SiteDocumentLogic.parseLoginStorage(JSONObject.quote("[\"x\",\"y\",\"z\"]"), keys)
        assertEquals(mapOf("token" to "x", "refresh" to "y", "empty" to "z"), wrapped)
        assertTrue(SiteDocumentLogic.parseLoginStorage("null", keys).isEmpty())
        assertTrue(SiteDocumentLogic.parseLoginStorage("not-json", keys).isEmpty())
        assertEquals(listOf("a=1", "b=2"), SiteDocumentLogic.parseCookiePairs("a=1; b=2; bad; =x"))
        assertTrue(SiteDocumentLogic.parseCookiePairs(null).isEmpty())
    }
}

package com.holyvideo.app.youtube

import com.holyvideo.app.catalog.CatalogParsers
import com.holyvideo.app.catalog.CatalogRefresh
import com.holyvideo.app.catalog.RefreshKind
import com.holyvideo.app.data.ClipEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.MessageDigest

class YoutubePlaybackRequestTest {
    @Test
    fun completedLoginIsSentOnTheWebPlayerRequest() {
        val call = YoutubePlaybackRequest.rewrite(
            url = "https://youtubei.googleapis.com/youtubei/v1/player?prettyPrint=false",
            method = "POST",
            body = """{"context":{"client":{"clientName":"VISIONOS","hl":"zh","gl":"JP","visitorData":"anon"}},"videoId":"jNQXAC9IVRw"}""",
            cookie = "VISITOR_INFO1_LIVE=abc; LOGIN_INFO=1; SAPISID=abc; auth_token=secret; ct0=secret",
            visitorData = "visitor-from-webview",
            playerPoToken = "pot-from-webview",
            webClientVersion = "2.20261119.01.00",
            nowEpochSeconds = 1_700_000_000L,
            signatureTimestamp = "20774",
        )
        assertNotNull(call)
        val ready = call!!
        assertEquals(YoutubePlaybackRequest.WEB_PLAYER_URL, ready.url)
        assertTrue(ready.body.contains("WEB"))
        assertTrue(ready.body.contains("visitor-from-webview"))
        assertTrue(ready.body.contains("pot-from-webview"))
        assertTrue(ready.cookie.contains("LOGIN_INFO=1"))
        assertFalse(ready.cookie.contains("auth_token"))
        assertFalse(ready.cookie.contains("ct0"))
        assertTrue(ready.userAgent.contains("Chrome/131"))
        assertTrue(ready.body.contains("browserName\":\"Chrome"))
        assertTrue(ready.body.contains("UNKNOWN_FORM_FACTOR"))
        assertTrue(ready.body.contains("\"signatureTimestamp\":20774"))
        assertEquals("1", ready.clientName)
        assertEquals("2.20261119.01.00", ready.clientVersion)
        assertEquals(
            "https://rr.googlevideo.com/videoplayback?id=1&pot=stream-token",
            YoutubePlaybackRequest.withStreamingToken("https://rr.googlevideo.com/videoplayback?id=1", "stream-token"),
        )
        val digest = sha1Hex("1700000000 abc https://www.youtube.com")
        assertEquals("SAPISIDHASH 1700000000_$digest", ready.authorization)
        assertNotEquals(
            YoutubeChallenge.STILL_BLOCKED,
            YoutubeVerifyFlow.statusAfterSessionHandoff(sessionAttached = false, stillRequiresConfirmation = true),
        )
    }

    @Test
    fun completedLoginWithoutThisVideosTokenIsNotStillRequiresConfirmation() {
        val otherPage = "https://www.youtube.com/watch?v=aaaaaaaaaaa"
        val target = "jNQXAC9IVRw"
        assertEquals("https://www.youtube.com/watch?v=$target", YoutubeHandoff.watchToOpen(otherPage, target))
        assertNull(YoutubeHandoff.watchToOpen("https://www.youtube.com/watch?v=$target", target))
        assertEquals("visitor-from-page", YoutubeHandoff.visitorFromPage("\"visitor-from-page\""))
        assertEquals("", YoutubeHandoff.visitorFromPage("null"))
        val ready = YoutubeHandoff.canExtract("LOGIN_INFO=1", "visitor-from-page", target, "pot-from-page")
        val omitted = YoutubeHandoff.canExtract("LOGIN_INFO=1", null, target, null)
        assertTrue(ready)
        assertFalse(omitted)
        val status = YoutubeVerifyFlow.statusAfterAttempt(
            afterConfirmation = true,
            error = YoutubeException("需要验证", needsVerification = true),
            sessionAttached = omitted,
        )
        assertNotEquals(YoutubeChallenge.STILL_BLOCKED, status)
        assertTrue(status.contains("网页令牌"))
        assertTrue(status.contains("开始"))
        val kept = CatalogRefresh.writeFor(
            listOf(clip("old")),
            listOf(clip("new")),
            complete = false,
            kind = RefreshKind.Cancelled,
        )
        assertNull(kept.clips)
    }

    @Test
    fun tokenScriptStartsInsideThePageAndAMissIsNotConfirmation() {
        val html = "<html><head><title></title><script>\nfunction obtainPoToken(){}\n</script></head><body></body></html>"
        val started = YoutubeHandoff.withStartCall(html, "HolyVideoPoToken")
        val functionAt = started.indexOf("function obtainPoToken(){}")
        val callAt = started.indexOf("HolyVideoPoToken.downloadAndRunBotguard()</script>")
        assertTrue(functionAt >= 0 && callAt > functionAt)
        assertFalse(started.contains("downloadAndRunBotguard()</script><script>"))
        val script = YoutubeHandoff.statusAfterMint(YoutubeHandoff.MintOutcome.ScriptDidNotRun)
        val challenge = YoutubeHandoff.statusAfterMint(YoutubeHandoff.MintOutcome.ChallengeFailed)
        assertNotEquals(YoutubeChallenge.STILL_BLOCKED, script)
        assertNotEquals(YoutubeChallenge.STILL_BLOCKED, challenge)
        assertTrue(script.contains("脚本"))
        assertTrue(challenge.contains("网页令牌"))
        assertFalse(YoutubeHandoff.canExtract("LOGIN_INFO=1", "visitor", "jNQXAC9IVRw", null))
        assertTrue(YoutubeHandoff.canExtract("LOGIN_INFO=1", "visitor", "jNQXAC9IVRw", "pot"))
        val page = YoutubeHandoff.pageContext(
            """"{\"visitor\":\"visitor-from-page\",\"version\":\"2.20261119.01.00\",\"sts\":20774}"""",
        )
        assertEquals("visitor-from-page", page.visitor)
        assertEquals("2.20261119.01.00", page.clientVersion)
        assertEquals("20774", page.signatureTimestamp)
        val bot = """Got error LOGIN_REQUIRED: "Sign in to confirm you're not a bot""""
        val other = """Got error UNPLAYABLE: "Video unavailable""""
        assertTrue(YoutubeChallenge.isBotConfirmation("ContentNotAvailableException", bot))
        assertFalse(YoutubeChallenge.needsUserVerification(Exception("missing poToken")))
        assertFalse(YoutubeChallenge.isBotConfirmation("ContentNotAvailableException", other))
        val mintedThenRefused = YoutubeVerifyFlow.statusAfterAttempt(
            afterConfirmation = true,
            error = YoutubeException(YoutubeChallenge.PLAYER_REFUSED),
            sessionAttached = true,
        )
        assertEquals(YoutubeChallenge.PLAYER_REFUSED, mintedThenRefused)
        assertNotEquals(YoutubeChallenge.STILL_BLOCKED, mintedThenRefused)
        assertFalse(mintedThenRefused.contains("UNPLAYABLE"))
        val mintedThenBot = YoutubeVerifyFlow.statusAfterAttempt(
            afterConfirmation = true,
            error = YoutubeException("需要验证", needsVerification = true),
            sessionAttached = true,
        )
        assertNotEquals("已取消。", mintedThenBot)
        assertTrue(mintedThenBot.contains("播放请求"))
        assertFalse(mintedThenBot.contains("已取消"))
    }

    @Test
    fun aSavedLoginWithoutAPlayerTokenKeepsTheExtractorClient() {
        assertNull(
            YoutubePlaybackRequest.rewrite(
                url = "https://youtubei.googleapis.com/youtubei/v1/player?prettyPrint=false",
                method = "POST",
                body = """{"context":{"client":{"clientName":"VISIONOS","visitorData":"anon"}},"videoId":"jNQXAC9IVRw"}""",
                cookie = "LOGIN_INFO=1; SAPISID=abc",
                visitorData = null,
                playerPoToken = null,
                webClientVersion = "2.20260805.01.00",
                nowEpochSeconds = 1_700_000_000L,
            ),
        )
    }

    @Test
    fun pageReloadIsOneFallbackThenAChineseExplanation() {
        val english = """Got error UNPLAYABLE: "The page needs to be reloaded.""""
        assertEquals(
            YoutubePlaybackRequest.ReloadRecovery.UseOriginalOnce,
            YoutubePlaybackRequest.reloadRecovery(english, alreadyUsedOriginal = false),
        )
        assertEquals(
            YoutubePlaybackRequest.ReloadRecovery.Keep,
            YoutubePlaybackRequest.reloadRecovery(english, alreadyUsedOriginal = true),
        )
        assertEquals(
            YoutubePlaybackRequest.ReloadRecovery.Keep,
            YoutubePlaybackRequest.reloadRecovery("This video is a paid video", alreadyUsedOriginal = false),
        )
        val status = YoutubeVerifyFlow.statusAfterAttempt(
            afterConfirmation = true,
            error = YoutubeException(english, needsVerification = true, needsPageReload = true),
        )
        assertEquals(YoutubeChallenge.PAGE_RELOAD, status)
        assertFalse(status.contains("UNPLAYABLE"))
        assertFalse(status.contains("needs to be reloaded"))
        assertTrue(YoutubeLinks.normalizeInput("https://youtu.be/jNQXAC9IVRw?si=abc").startsWith("https://"))
        assertEquals(
            "https://www.youtube.com/watch?v=jNQXAC9IVRw",
            YoutubeLinks.normalizeInput("https://www.youtube.com/watch?v=jNQXAC9IVRw"),
        )
    }

    @Test
    fun aVisitorCookieAloneDoesNotReplaceTheAnonymousPlayerCall() {
        assertNull(
            YoutubePlaybackRequest.rewrite(
                url = "https://youtubei.googleapis.com/youtubei/v1/player?prettyPrint=false",
                method = "POST",
                body = """{"context":{"client":{"clientName":"VISIONOS"}},"videoId":"jNQXAC9IVRw"}""",
                cookie = "VISITOR_INFO1_LIVE=abc",
                visitorData = null,
                playerPoToken = null,
                webClientVersion = "2.20260805.01.00",
                nowEpochSeconds = 1_700_000_000L,
            ),
        )
    }

    @Test
    fun confirmationWithoutASessionIsNotReportedAsStillBlocked() {
        val status = YoutubeVerifyFlow.statusAfterAttempt(
            afterConfirmation = true,
            error = YoutubeException("需要验证", needsVerification = true),
            sessionAttached = false,
        )
        assertNotEquals("验证之后 YouTube 仍然要求确认。没有反复重试，也没有绕过年龄、地区、付费或 DRM。", status)
        assertNotEquals(YoutubeChallenge.STILL_BLOCKED, status)
        assertTrue(status.contains("开始"))
        val kept = CatalogRefresh.writeFor(
            listOf(clip("old")),
            listOf(clip("new")),
            complete = false,
            kind = RefreshKind.Cancelled,
        )
        assertNull(kept.clips)
    }

    @Test
    fun mergedYoutubeCookiesDropXNames() {
        val merged = YoutubeChallenge.mergeCookieHeaders(
            listOf(
                "VISITOR_INFO1_LIVE=abc; auth_token=secret",
                "LOGIN_INFO=1; ct0=secret",
            ),
        )
        assertEquals("VISITOR_INFO1_LIVE=abc; LOGIN_INFO=1", merged)
        assertTrue(YoutubeChallenge.hasYoutubeLogin(merged))
        assertFalse(YoutubeChallenge.hasYoutubeLogin("VISITOR_INFO1_LIVE=abc"))
    }

    @Test
    fun importedChannelItemResolvesByVideoIdAndEmptyStreamsAreNotTheEnglishCatchAll() {
        val parsed = CatalogParsers.parseJson(
            "videos.json",
            """{"meta":{"name":"videos","source":"youtube","account":"https://www.youtube.com/@8KClarity"},"posts":[{"account":"8K Clarity","id":"sk-CCMrgysw","url":"https://www.youtube.com/watch?v=sk-CCMrgysw","caption":"Colors Beyond Imagination | 8K HDR Dolby Vision Demo (60FPS)","videos":[{"media_type":"youtube","media_key":"sk-CCMrgysw","duration_ms":577000}]}]}""",
        )
        val item = parsed.posts.single()
        assertEquals("sk-CCMrgysw", item.postId)
        assertEquals("youtube", item.videos.single().mediaType)
        assertEquals("", item.videos.single().mp4Url)
        assertEquals("https://www.youtube.com/watch?v=sk-CCMrgysw", item.postUrl)
        YoutubeSession.clear()
        YoutubeSession.beginConfirmedSession("LOGIN_INFO=1")
        YoutubeSession.commit(null, YoutubeMint("visitor-from-page", "stream-token", "", ""))
        assertTrue(YoutubeHandoff.playbackNeedsMint(YoutubeSession.visitorData(), item.postId, YoutubeSession.playerPot(item.postId)))
        val english = """Could not get any stream. See error variable to get further details."""
        val missing = YoutubePlaybackFailure.classify(english, hasPlayerToken = false)
        assertEquals(YoutubeChallenge.NEEDS_VIDEO_TOKEN, missing?.message)
        assertEquals(true, missing?.needsVerification)
        assertFalse(missing?.message.orEmpty().contains("Could not get any stream"))
        assertFalse(missing?.message.orEmpty().contains("error variable"))
        assertNotEquals(YoutubeChallenge.STILL_BLOCKED, missing?.message)
        YoutubeSession.commit(null, YoutubeMint("visitor-from-page", "stream-token", item.postId, "player-token"))
        assertFalse(YoutubeHandoff.playbackNeedsMint(YoutubeSession.visitorData(), item.postId, YoutubeSession.playerPot(item.postId)))
        val refused = YoutubePlaybackFailure.classify(english, hasPlayerToken = true)
        assertEquals(YoutubeChallenge.NO_PLAYABLE_STREAM, refused?.message)
        assertEquals(false, refused?.needsVerification)
        assertNotEquals(YoutubeChallenge.STILL_BLOCKED, refused?.message)
        val kept = CatalogRefresh.writeFor(
            listOf(clip("old")),
            listOf(clip("new")),
            complete = false,
            kind = RefreshKind.Failed,
        )
        assertNull(kept.clips)
        YoutubeSession.clear()
    }

    private fun sha1Hex(value: String): String {
        val digest = MessageDigest.getInstance("SHA-1").digest(value.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }
    }

    private fun clip(id: String) = ClipEntity(
        catalogId = "c",
        itemKey = "$id#m",
        postId = id,
        mediaKey = "m",
        account = "",
        postUrl = "",
        caption = "",
        createdAtShanghai = "",
        createdAtEpochMs = 0L,
        possiblySensitive = false,
        mediaType = "youtube",
        durationMs = 0L,
        durationLabel = "",
        width = 0,
        height = 0,
        previewImageUrl = "",
        mp4Url = "",
        bitRate = 0,
        sortIndex = 0,
    )
}

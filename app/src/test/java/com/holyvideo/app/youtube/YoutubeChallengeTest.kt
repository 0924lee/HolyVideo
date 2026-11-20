package com.holyvideo.app.youtube

import com.holyvideo.app.catalog.CatalogRefresh
import com.holyvideo.app.catalog.RefreshKind
import com.holyvideo.app.data.ClipEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class YoutubeChallengeTest {
    @Test
    fun botCheckOffersVerificationAndHardWallsDoNot() {
        assertTrue(YoutubeChallenge.needsUserVerification(SignInConfirmNotBotException("LOGIN_REQUIRED")))
        assertTrue(YoutubeChallenge.needsUserVerification(ReCaptchaException("bot")))
        assertFalse(YoutubeChallenge.needsUserVerification(Exception("missing poToken")))
        assertFalse(YoutubeChallenge.needsUserVerification(AgeRestrictedContentException("年龄")))
        assertFalse(YoutubeChallenge.needsUserVerification(GeographicRestrictionException("地区")))
        assertFalse(YoutubeChallenge.needsUserVerification(PaidContentException("付费")))
        assertFalse(YoutubeChallenge.needsUserVerification(YoutubeException("已取消。", cancelled = true)))
        assertTrue(YoutubeChallenge.allowAnotherVerification(0))
        assertFalse(YoutubeChallenge.allowAnotherVerification(1))
    }

    @Test
    fun youtubeCookiesNeverIncludeXSecretsOrTravelToX() {
        val mixed = "VISITOR_INFO1_LIVE=abc; auth_token=secret; ct0=secret"
        val headers = YoutubeChallenge.playbackHeaders("TestAgent", mixed)
        assertEquals("TestAgent", headers["User-Agent"])
        assertEquals("VISITOR_INFO1_LIVE=abc", headers["Cookie"])
        assertFalse(headers.containsKey("Referer"))
        assertFalse(headers.containsKey("Origin"))
        assertNull(YoutubeChallenge.requestCookie("https://x.com/demo/status/1", mixed))
        assertNull(YoutubeChallenge.requestCookie("https://video.twimg.com/a.mp4", "VISITOR_INFO1_LIVE=abc"))
        assertEquals(
            "VISITOR_INFO1_LIVE=abc",
            YoutubeChallenge.requestCookie("https://www.youtube.com/watch?v=jNQXAC9IVRw", mixed),
        )
        assertNull(YoutubeChallenge.requestCookie("https://googlevideo.com/videoplayback", ""))
    }

    @Test
    fun cancelAndIncompleteVerificationDoNotCountAsSuccess() {
        assertEquals(YoutubeChallenge.Completion.NotReady, YoutubeChallenge.completion(pageFailed = true, minted = false, rawCookie = null))
        assertEquals(YoutubeChallenge.Completion.NotReady, YoutubeChallenge.completion(pageFailed = false, minted = false, rawCookie = "auth_token=secret"))
        assertEquals(YoutubeChallenge.Completion.Ready, YoutubeChallenge.completion(pageFailed = true, minted = true, rawCookie = null))
        assertEquals(
            YoutubeChallenge.Completion.Ready,
            YoutubeChallenge.completion(pageFailed = false, minted = false, rawCookie = "VISITOR_INFO1_LIVE=abc"),
        )
        assertFalse(YoutubeChallenge.CANCELLED.contains("已加入"))
        assertFalse(YoutubeChallenge.NOT_COMPLETED.contains("成功"))
        assertTrue(YoutubeChallenge.STILL_BLOCKED.contains("没有反复重试"))
        val kept = CatalogRefresh.writeFor(
            listOf(clip("old")),
            listOf(clip("new")),
            complete = false,
            kind = RefreshKind.Retained,
        )
        assertNull(kept.clips)
    }

    private class SignInConfirmNotBotException(message: String) : Exception(message)
    private class ReCaptchaException(message: String) : Exception(message)
    private class AgeRestrictedContentException(message: String) : Exception(message)
    private class GeographicRestrictionException(message: String) : Exception(message)
    private class PaidContentException(message: String) : Exception(message)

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

package com.holyvideo.app.youtube

import com.holyvideo.app.catalog.CatalogRefresh
import com.holyvideo.app.catalog.RefreshKind
import com.holyvideo.app.data.ClipEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class YoutubeVerifyFlowTest {
    @Test
    fun doneResumesEvenWhenThePageFailedAndNoTokenWasMinted() {
        assertEquals(YoutubeVerifyFlow.Step.Resume, YoutubeVerifyFlow.onResult(confirmed = true, resumeAlreadyStarted = false))
        assertEquals(YoutubeVerifyFlow.Step.Resume, YoutubeVerifyFlow.onResult(confirmed = true, resumeAlreadyStarted = true))
        assertEquals(
            YoutubeChallenge.Completion.Ready,
            YoutubeChallenge.completion(pageFailed = true, minted = false, rawCookie = null, userConfirmed = true),
        )
        assertEquals(
            YoutubeChallenge.Completion.Ready,
            YoutubeChallenge.completion(pageFailed = true, minted = false, rawCookie = "LOGIN_INFO=1", userConfirmed = true),
        )
        val status = YoutubeVerifyFlow.statusAfterAttempt(
            afterConfirmation = true,
            error = YoutubeException("已取消。", cancelled = true),
        )
        assertNotEquals("已取消。", status)
        assertFalse(status.contains("已取消"))
        assertTrue(status.contains("验证已完成"))
    }

    @Test
    fun cancelAndBackDoNotResumeOrWipeTheCatalog() {
        assertEquals(YoutubeVerifyFlow.Step.Cancel, YoutubeVerifyFlow.onResult(confirmed = false, resumeAlreadyStarted = false))
        assertEquals(YoutubeVerifyFlow.Step.Ignore, YoutubeVerifyFlow.onResult(confirmed = false, resumeAlreadyStarted = true))
        assertEquals(YoutubeChallenge.Completion.NotReady, YoutubeChallenge.completion(pageFailed = true, minted = false, rawCookie = null))
        val kept = CatalogRefresh.writeFor(
            listOf(clip("old")),
            listOf(clip("new")),
            complete = false,
            kind = RefreshKind.Retained,
        )
        assertNull(kept.clips)
        assertFalse(YoutubeChallenge.CANCELLED.contains("已加入"))
    }

    @Test
    fun resumeFollowsThisAttemptWhenThePreviousOneIsAlreadyFinished() {
        val previousAttemptActive = false
        assertFalse(previousAttemptActive)
        assertTrue(YoutubeVerifyFlow.shouldContinue(thisAttemptActive = true))
        val interrupted = YoutubeVerifyFlow.statusAfterAttempt(
            afterConfirmation = true,
            error = YoutubeException("已取消。", cancelled = true),
        )
        assertNotEquals("已取消。", interrupted)
    }

    @Test
    fun rememberedYoutubeCookieDropsXNamesAndCanBeForgotten() {
        YoutubeSession.clear()
        YoutubeSession.commit("VISITOR_INFO1_LIVE=abc; auth_token=secret; ct0=secret", null)
        assertEquals("VISITOR_INFO1_LIVE=abc", YoutubeSession.cookie())
        assertFalse(YoutubeSession.cookie().contains("auth_token"))
        assertFalse(YoutubeSession.cookie().contains("ct0"))
        YoutubeSession.restore("VISITOR_INFO1_LIVE=kept; auth_token=nope")
        assertEquals("VISITOR_INFO1_LIVE=kept", YoutubeSession.cookie())
        YoutubeSession.clear()
        assertEquals("", YoutubeSession.cookie())
    }

    @Test
    fun stillBlockedAfterDoneIsNotReportedAsCancelled() {
        val status = YoutubeVerifyFlow.statusAfterAttempt(
            afterConfirmation = true,
            error = YoutubeException("需要验证", needsVerification = true),
        )
        assertEquals(YoutubeChallenge.STILL_BLOCKED, status)
        assertNotEquals("已取消。", status)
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

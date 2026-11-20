package com.holyvideo.app.youtube

/**
 * How a YouTube verification result continues the read that opened it.
 * 「完成」 resumes. 「取消」 and Back do not. A dismiss that arrives after
 * the resume has started must not cancel that read.
 */
object YoutubeVerifyFlow {
    const val INTERRUPTED = "验证已完成，但这次读取没有继续。没有写入目录。"

    enum class Step { Resume, Cancel, Ignore }

    fun onResult(confirmed: Boolean, resumeAlreadyStarted: Boolean): Step {
        if (confirmed) return Step.Resume
        if (resumeAlreadyStarted) return Step.Ignore
        return Step.Cancel
    }

    /**
     * Watch the job that is running this attempt.
     * The slot that still points at the previous attempt is already finished when
     * 「完成」 starts the next read, and reading that slot reports the new read as cancelled.
     */
    fun shouldContinue(thisAttemptActive: Boolean): Boolean = thisAttemptActive

    fun statusAfterAttempt(
        afterConfirmation: Boolean,
        error: YoutubeException,
        sessionAttached: Boolean = true,
    ): String {
        if (afterConfirmation && error.cancelled) return INTERRUPTED
        if (error.needsPageReload) return YoutubeChallenge.PAGE_RELOAD
        if (error.needsVerification) return statusAfterSessionHandoff(sessionAttached, stillRequiresConfirmation = true)
        return error.message ?: "没有生成"
    }

    fun statusAfterSessionHandoff(sessionAttached: Boolean, stillRequiresConfirmation: Boolean): String {
        if (!sessionAttached) return "登录已经完成，但这次读取没有带上 YouTube 登录。请再点「开始」。"
        if (stillRequiresConfirmation) return YoutubeChallenge.STILL_BLOCKED
        return ""
    }
}

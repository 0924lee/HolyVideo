package com.holyvideo.app.telegram

/**
 * Decides whether a TDLib message error means the post is really absent.
 * A saved "already logged in" flag is not a live session: requests have to
 * wait until this process receives authorizationStateReady.
 */
object TelegramRead {
    const val UNREADABLE =
        "这条在当前登录里读不到。换设备需要用能看这个频道的账号登录。没有改目录。"

    fun requestsAllowed(persistedReady: Boolean, authorizationReady: Boolean): Boolean {
        return authorizationReady
    }

    fun missingMessage(code: Int, message: String): Boolean {
        if (code == 404) return true
        val text = message.uppercase()
        return text.contains("MESSAGE_NOT_FOUND") || text.contains("MESSAGE NOT FOUND")
    }

    fun sessionNotReady(code: Int, message: String): Boolean {
        if (code == 401) return true
        val text = message.uppercase()
        return text.contains("UNAUTHORIZED") || text.contains("AUTHORIZATION")
    }
}

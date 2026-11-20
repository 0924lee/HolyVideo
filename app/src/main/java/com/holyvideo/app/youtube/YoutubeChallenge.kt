package com.holyvideo.app.youtube

/**
 * Decides when the user may complete YouTube's own check, and which cookies may leave this phone.
 * Age, region, paid, and DRM walls are never offered this page.
 */
object YoutubeChallenge {
    const val CANCELLED = "已取消。目录没有改。"
    const val NOT_COMPLETED = "验证没有完成，没有继续。原来的目录还在。"
    const val STILL_BLOCKED = "网页令牌已经交给读取，但 YouTube 的播放请求仍要求确认不是机器人。没有反复重试，也没有绕过年龄、地区、付费或 DRM。可以再点「开始」再试一次。没有改目录。"
    const val PAGE_RELOAD = "YouTube 要求重新打开这个页面。可以再点「开始」完成一次确认。没有反复重试，也没有绕过年龄、地区、付费或 DRM。"
    const val PLAYER_REFUSED = "YouTube 的播放请求没有返回可读取的内容。没有改目录。可以再点「开始」再试一次。"
    const val NO_PLAYABLE_STREAM = "播放数据里没有可播放的公开地址。没有改目录。"
    const val NEEDS_VIDEO_TOKEN = "这条还没有这支视频的网页播放令牌，所以没有拿到可播放的地址。可以打开确认页完成一次。没有改目录。"

    private val xCookieNames = setOf("auth_token", "ct0")
    private val loginCookieNames = setOf(
        "login_info",
        "sapisid",
        "__secure-1papisid",
        "__secure-3papisid",
        "__secure-1psid",
        "__secure-3psid",
        "sid",
        "hsid",
        "ssid",
    )

    fun needsUserVerification(error: Throwable): Boolean {
        if (error is YoutubeException) {
            if (error.cancelled) return false
            if (error.needsVerification) return true
        }
        val name = generateSequence(error) { it.cause }.joinToString(" ") { it.javaClass.simpleName }
        val text = generateSequence(error) { it.cause }.mapNotNull { it.message }.joinToString(" ")
        if (isHardWall(name, text)) return false
        return isBotConfirmation(name, text)
    }

    /**
     * Only the official "confirm you are not a bot" answer offers the confirmation page.
     * A mention of a token, or some other LOGIN_REQUIRED reason, is a different failure.
     */
    fun isBotConfirmation(name: String, text: String): Boolean {
        if (name.contains("ReCaptcha")) return true
        if (name.contains("SignIn") && name.contains("Bot")) return true
        if (text.contains("不是机器人")) return true
        val botReason = text.contains("a bot", ignoreCase = true) ||
            text.contains("not a bot", ignoreCase = true)
        return botReason && (text.contains("LOGIN_REQUIRED", ignoreCase = true) || name.contains("SignIn"))
    }

    fun isOtherPlayerRefusal(text: String?): Boolean {
        if (text.isNullOrBlank() || isPageReload(text)) return false
        if (isBotConfirmation("", text)) return false
        return text.contains("UNPLAYABLE", ignoreCase = true) ||
            text.contains("LOGIN_REQUIRED", ignoreCase = true) ||
            text.contains("Got error", ignoreCase = true)
    }

    fun allowAnotherVerification(offers: Int): Boolean = offers < 1

    fun youtubeCookieHeader(raw: String?): String = mergeCookieHeaders(listOf(raw))

    fun mergeCookieHeaders(rawHeaders: List<String?>): String {
        val byName = linkedMapOf<String, String>()
        for (raw in rawHeaders) {
            if (raw.isNullOrBlank()) continue
            for (part in raw.split(';')) {
                val trimmed = part.trim()
                val name = trimmed.substringBefore('=').trim()
                if (name.isEmpty() || !trimmed.contains('=') || name.lowercase() in xCookieNames) continue
                byName[name] = trimmed
            }
        }
        return byName.values.joinToString("; ")
    }

    fun cookiesForSession(reader: (String) -> String?): String {
        val urls = listOf(
            "https://www.youtube.com/",
            "https://youtube.com/",
            "https://m.youtube.com/",
        )
        return mergeCookieHeaders(urls.map(reader))
    }

    fun isPageReload(text: String?): Boolean {
        if (text.isNullOrBlank()) return false
        return text.contains("UNPLAYABLE", ignoreCase = true) &&
            text.contains("needs to be reloaded", ignoreCase = true)
    }

    fun hasYoutubeLogin(cookieHeader: String): Boolean {
        val names = cookieHeader.split(';')
            .map { it.substringBefore('=').trim().lowercase() }
            .filter { it.isNotEmpty() }
            .toSet()
        return names.any { it in loginCookieNames }
    }

    fun requestCookie(url: String, youtubeCookie: String): String? {
        val cookie = youtubeCookieHeader(youtubeCookie)
        if (cookie.isBlank() || !isYoutubeHost(url)) return null
        return cookie
    }

    fun playbackHeaders(userAgent: String, youtubeCookie: String): Map<String, String> {
        val headers = linkedMapOf("User-Agent" to userAgent)
        requestCookie("https://www.youtube.com/", youtubeCookie)?.let { headers["Cookie"] = it }
        return headers
    }

    fun completion(
        pageFailed: Boolean,
        minted: Boolean,
        rawCookie: String?,
        userConfirmed: Boolean = false,
    ): Completion {
        // 「完成」 means the user finished the official page. A load error or a missing
        // token must not turn that into a cancel; the resumed read reports its own result.
        if (userConfirmed) return Completion.Ready
        if (minted || (youtubeCookieHeader(rawCookie).isNotBlank() && !pageFailed)) return Completion.Ready
        return Completion.NotReady
    }

    private fun isHardWall(name: String, text: String): Boolean {
        return name.contains("Age") ||
            name.contains("Geographic") ||
            name.contains("Paid") ||
            name.contains("Premium") ||
            name.contains("Private") ||
            text.contains("年龄") ||
            text.contains("地区") ||
            text.contains("付费") ||
            text.contains("会员") ||
            text.contains("DRM")
    }

    private fun isYoutubeHost(url: String): Boolean {
        val host = runCatching { java.net.URI(url).host.orEmpty() }.getOrDefault("").lowercase()
        if (host.isBlank()) return false
        val bare = host.removePrefix("www.")
        return bare == "youtube.com" || bare.endsWith(".youtube.com") ||
            bare == "youtu.be" || bare.endsWith(".youtu.be") ||
            bare == "googlevideo.com" || bare.endsWith(".googlevideo.com") ||
            bare == "ytimg.com" || bare.endsWith(".ytimg.com") ||
            bare.endsWith(".googleapis.com") ||
            bare == "google.com" || bare.endsWith(".google.com")
    }

    enum class Completion { Ready, NotReady }
}

object YoutubePlaybackFailure {
    data class Outcome(val message: String, val needsVerification: Boolean)

    fun classify(text: String, hasPlayerToken: Boolean): Outcome? {
        val empty = text.contains("Could not get any stream", ignoreCase = true) ||
            text.contains("Couldn't get video", ignoreCase = true) ||
            text.contains("Couldn't get audio", ignoreCase = true) ||
            text.contains("error variable", ignoreCase = true)
        if (!empty) return null
        return if (hasPlayerToken) {
            Outcome(YoutubeChallenge.NO_PLAYABLE_STREAM, false)
        } else {
            Outcome(YoutubeChallenge.NEEDS_VIDEO_TOKEN, true)
        }
    }
}

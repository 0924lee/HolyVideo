package com.holyvideo.app.youtube

/**
 * What must be true before a completed YouTube confirmation is handed to extraction.
 * A saved login cookie is not enough: the player request also needs the visitor data
 * and player token from that same confirmation, for the video that was requested.
 */
object YoutubeHandoff {
    const val TOKEN_MISSING =
        "登录已经记下，但这条视频的网页令牌没有生成，所以没有开始读取。请再点「开始」打开确认页。没有改目录。"

    const val VISITOR_JS =
        "(function(){try{if(window.ytcfg&&ytcfg.get){return ytcfg.get('VISITOR_DATA')||'';}return '';}catch(e){return '';}})()"

    fun watchToOpen(currentUrl: String?, targetVideoId: String): String? {
        if (targetVideoId.isBlank()) return null
        if (YoutubeLinks.videoIdOf(currentUrl.orEmpty()) == targetVideoId) return null
        return YoutubeLinks.watchUrl(targetVideoId)
    }

    fun visitorFromPage(raw: String?): String {
        var text = raw?.trim().orEmpty()
        if (text.equals("null", ignoreCase = true)) return ""
        if (text.length >= 2 && text.startsWith("\"") && text.endsWith("\"")) {
            text = text.substring(1, text.length - 1)
        }
        text = text.replace("\\u003d", "=").replace("\\/", "/")
        if (text.isBlank() || text.any { it.isWhitespace() || it == '"' || it == '\'' }) return ""
        if (text.length < 8) return ""
        return text
    }

    fun canExtract(cookie: String, visitor: String?, videoId: String, playerPot: String?): Boolean {
        if (!YoutubeChallenge.hasYoutubeLogin(cookie)) return false
        if (videoId.isBlank()) return true
        return !visitor.isNullOrBlank() && !playerPot.isNullOrBlank()
    }
}

package com.holyvideo.app.youtube

/**
 * What must be true before a completed YouTube confirmation is handed to extraction.
 * A saved login cookie is not enough: the player request also needs the visitor data
 * and player token from that same confirmation, for the video that was requested.
 */
object YoutubeHandoff {
    const val TOKEN_MISSING =
        "登录已经记下，但这条视频的网页令牌没有生成，所以没有开始读取。请再点「开始」打开确认页。没有改目录。"
    const val SCRIPT_DID_NOT_RUN =
        "官方的网页令牌脚本没有跑起来，所以没有开始读取。请再点「开始」打开确认页。没有改目录。"
    const val CHALLENGE_FAILED =
        "YouTube 的网页令牌这次没有生成，所以没有开始读取。请再点「开始」再试一次。没有改目录。"

    enum class MintOutcome { Ready, ScriptDidNotRun, ChallengeFailed }

    @Volatile
    var lastOutcome: MintOutcome = MintOutcome.ChallengeFailed

    fun remember(outcome: MintOutcome) {
        lastOutcome = outcome
    }

    fun statusAfterMint(outcome: MintOutcome): String = when (outcome) {
        MintOutcome.Ready -> ""
        MintOutcome.ScriptDidNotRun -> SCRIPT_DID_NOT_RUN
        MintOutcome.ChallengeFailed -> CHALLENGE_FAILED
    }

    /**
     * NewPipe starts BotGuard by inserting the call before the first closing script tag,
     * after the page functions exist. Inserting it before the opening script tag never runs.
     */
    fun withStartCall(html: String, jsInterface: String): String {
        val close = "</script>"
        val index = html.indexOf(close)
        if (index < 0) return html
        return html.replaceRange(index, index + close.length, "\n$jsInterface.downloadAndRunBotguard()$close")
    }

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

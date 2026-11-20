package com.holyvideo.app.youtube

import org.schabi.newpipe.extractor.services.youtube.PoTokenProvider
import org.schabi.newpipe.extractor.services.youtube.PoTokenResult

/**
 * YouTube session for this process. The cookie header may also be kept in YoutubeSessionStore.
 * It is never written to the X cookie store and never logged.
 */
object YoutubeSession : PoTokenProvider {
    private val lock = Any()
    private var cookie: String = ""
    private var visitorData: String? = null
    private var streamingPot: String? = null
    private var webClientVersion: String? = null
    private var signatureTimestamp: String? = null
    private val playerPots = HashMap<String, String>()

    override fun getWebClientPoToken(videoId: String): PoTokenResult? {
        if (videoId.isBlank()) return null
        synchronized(lock) {
            val visitor = visitorData ?: return null
            val streaming = streamingPot ?: return null
            val player = playerPots[videoId] ?: return null
            return PoTokenResult(visitor, player, streaming)
        }
    }

    fun commit(rawCookie: String?, mint: YoutubeMint?) {
        synchronized(lock) {
            val cleaned = YoutubeChallenge.youtubeCookieHeader(rawCookie)
            if (cleaned.isNotBlank()) cookie = cleaned
            if (mint != null && mint.visitorData.isNotBlank() && mint.streamingPot.isNotBlank()) {
                visitorData = mint.visitorData
                streamingPot = mint.streamingPot
                if (mint.playerVideoId.isNotBlank() && mint.playerPot.isNotBlank()) {
                    playerPots[mint.playerVideoId] = mint.playerPot
                }
            }
        }
    }

    fun restore(rawCookie: String?) {
        if (rawCookie.isNullOrBlank()) return
        commit(rawCookie, null)
    }

    fun restoreVisitor(value: String?) {
        if (value.isNullOrBlank()) return
        synchronized(lock) {
            if (visitorData.isNullOrBlank()) visitorData = value
        }
    }

    fun beginConfirmedSession(rawCookie: String?) {
        synchronized(lock) {
            val cleaned = YoutubeChallenge.youtubeCookieHeader(rawCookie)
            if (cleaned.isNotBlank()) cookie = cleaned
            visitorData = null
            streamingPot = null
            webClientVersion = null
            signatureTimestamp = null
            playerPots.clear()
        }
    }

    fun noteWatchPage(clientVersion: String?, signatureTimestamp: String?) {
        synchronized(lock) {
            webClientVersion = clientVersion?.takeIf { it.isNotBlank() }
            this.signatureTimestamp = signatureTimestamp?.takeIf { stamp ->
                stamp.isNotBlank() && stamp.all { it.isDigit() }
            }
        }
    }

    fun cookie(): String = synchronized(lock) { cookie }

    fun visitorData(): String? = synchronized(lock) { visitorData }

    fun streamingPot(): String? = synchronized(lock) { streamingPot }

    fun webClientVersion(): String? = synchronized(lock) { webClientVersion }

    fun signatureTimestamp(): String? = synchronized(lock) { signatureTimestamp }

    fun playerPot(videoId: String): String? = synchronized(lock) {
        if (videoId.isBlank()) null else playerPots[videoId]
    }

    fun hasLoginCookie(): Boolean = YoutubeChallenge.hasYoutubeLogin(cookie())

    fun hasAnyPlayerToken(): Boolean = synchronized(lock) { playerPots.isNotEmpty() }

    fun hasPlayerToken(videoId: String): Boolean = synchronized(lock) { playerPots.containsKey(videoId) }

    fun clear() {
        synchronized(lock) {
            cookie = ""
            visitorData = null
            streamingPot = null
            webClientVersion = null
            signatureTimestamp = null
            playerPots.clear()
        }
    }
}

data class YoutubeMint(
    val visitorData: String,
    val streamingPot: String,
    val playerVideoId: String,
    val playerPot: String,
)

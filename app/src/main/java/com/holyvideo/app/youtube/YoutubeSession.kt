package com.holyvideo.app.youtube

import org.schabi.newpipe.extractor.services.youtube.PoTokenProvider
import org.schabi.newpipe.extractor.services.youtube.PoTokenResult

/**
 * In-memory YouTube session. It is never written to the X cookie store and never logged.
 */
object YoutubeSession : PoTokenProvider {
    private val lock = Any()
    private var cookie: String = ""
    private var visitorData: String? = null
    private var streamingPot: String? = null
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

    fun cookie(): String = synchronized(lock) { cookie }

    fun hasPlayerToken(videoId: String): Boolean = synchronized(lock) { playerPots.containsKey(videoId) }
}

data class YoutubeMint(
    val visitorData: String,
    val streamingPot: String,
    val playerVideoId: String,
    val playerPot: String,
)

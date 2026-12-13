package com.holyvideo.app.cms

import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

data class CmsPlaybackSession(
    val id: String,
    val catalogId: String,
    val vodId: String,
    val title: String,
    val poster: String,
    val apiOrigin: String,
    val lines: List<CmsLine>,
    val lineIndex: Int,
    val episodeIndex: Int,
    val kind: String = "",
    val lazyPlayback: Boolean = false,
    val stream: String = "",
    val attachSite: Boolean = false,
    /**
     * Milliseconds to start at when this session was opened from local watch history
     * (home drama widget or drama space). 0 means no history start. Applied on the
     * first open regardless of the "记忆播放进度" switch; cleared on line/episode change.
     */
    val startPositionMs: Long = 0L,
)

/**
 * Process-local play list. The activity intent only carries [CmsPlaybackSession.id].
 * Nothing here is written into clips.
 */
object CmsSessions {
    private val sessions = ConcurrentHashMap<String, CmsPlaybackSession>()
    private val lineMemory = ConcurrentHashMap<String, Int>()

    fun put(session: CmsPlaybackSession): String {
        sessions[session.id] = session
        return session.id
    }

    fun create(
        catalogId: String,
        vodId: String,
        title: String,
        poster: String,
        apiOrigin: String,
        lines: List<CmsLine>,
        lineIndex: Int,
        episodeIndex: Int,
        kind: String = "",
        lazyPlayback: Boolean = false,
        stream: String = "",
        attachSite: Boolean = false,
        startPositionMs: Long = 0L,
    ): CmsPlaybackSession {
        val remembered = lineMemory[CmsProgress.lineMemory(catalogId, vodId)]
        val line = if (remembered != null && remembered in lines.indices) remembered else lineIndex
        val session = CmsPlaybackSession(
            id = UUID.randomUUID().toString(),
            catalogId = catalogId,
            vodId = vodId,
            title = title,
            poster = poster,
            apiOrigin = apiOrigin,
            lines = lines,
            lineIndex = line.coerceIn(0, (lines.size - 1).coerceAtLeast(0)),
            episodeIndex = episodeIndex.coerceAtLeast(0),
            kind = kind.trim(),
            lazyPlayback = lazyPlayback,
            stream = stream.trim(),
            attachSite = attachSite,
            startPositionMs = startPositionMs.coerceAtLeast(0L),
        )
        put(session)
        return session
    }

    fun get(id: String): CmsPlaybackSession? = sessions[id]

    fun remove(id: String) {
        sessions.remove(id)
    }

    fun rememberLine(catalogId: String, vodId: String, lineIndex: Int) {
        if (catalogId.isBlank() || vodId.isBlank() || lineIndex < 0) return
        lineMemory[CmsProgress.lineMemory(catalogId, vodId)] = lineIndex
    }

    fun rememberedLine(catalogId: String, vodId: String): Int? = lineMemory[CmsProgress.lineMemory(catalogId, vodId)]
}

package com.holyvideo.app.park

import java.util.concurrent.ConcurrentHashMap

/** Remembers how far a website work was watched, so the detail action can say 继续播放. */
internal object ParkWatch {
    private val positions = ConcurrentHashMap<String, Long>()

    fun mark(catalogId: String, workId: String, positionMs: Long) {
        if (catalogId.isBlank() || workId.isBlank() || positionMs < 0L) return
        positions["$catalogId\n$workId"] = positionMs
    }

    fun position(catalogId: String, workId: String): Long = positions["$catalogId\n$workId"] ?: 0L

    fun resumed(catalogId: String, workId: String): Boolean = position(catalogId, workId) > 5_000L
}

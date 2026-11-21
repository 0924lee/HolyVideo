package com.holyvideo.app.telegram

/**
 * Decides where TDLib's single download cursor should move.
 * A far read, including the MP4 tail the player checks for moov,
 * jumps there. A read just ahead of the active cursor waits.
 * This is not Telegram Android's range bitmap; TDLib allows one
 * downloadFile request per file, and earlier pieces stay readable.
 */
object TelegramStreamPlan {
    const val ALIGN = 128L * 1024L
    const val FORWARD_GAP = 1024L * 1024L
    const val TAIL = 1024L * 1024L

    fun alignDown(position: Long): Long {
        if (position <= 0L) return 0L
        return position - position % ALIGN
    }

    /**
     * Null means the download already running will reach [need].
     * [haveAtActive] is how many bytes are already readable from [activeOffset].
     */
    fun retarget(need: Long, fileSize: Long, activeOffset: Long, haveAtActive: Long): Long? {
        if (need < 0L) return null
        val have = haveAtActive.coerceAtLeast(0L)
        if (need < activeOffset + have) return null
        if (fileSize > TAIL && need >= fileSize - TAIL) {
            val tailStart = fileSize - TAIL
            if (activeOffset >= tailStart && activeOffset <= need) return null
            return tailStart
        }
        val availableEnd = activeOffset + have
        if (activeOffset <= need && need - availableEnd <= FORWARD_GAP) return null
        return alignDown(need)
    }

    /** A player that is no longer current must not move the download. */
    fun allowsSeek(activeFileId: Int, requestFileId: Int): Boolean {
        return activeFileId > 0 && activeFileId == requestFileId
    }
}

/** Latest tap wins. An older tap cannot start or move a download. */
class TelegramPlaybackGate {
    private var generation = 0L

    fun bump(): Long = synchronized(this) { ++generation }

    fun isCurrent(token: Long): Boolean = synchronized(this) { token == generation }
}

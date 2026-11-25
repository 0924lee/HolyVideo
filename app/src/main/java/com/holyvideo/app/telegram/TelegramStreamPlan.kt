package com.holyvideo.app.telegram

/**
 * Decides where TDLib's single download cursor should move.
 * A far read, including the MP4 moov box at the tail, jumps to that
 * byte (128KB aligned). A read just ahead of the active cursor waits.
 * This is not Telegram Android's range bitmap; TDLib allows one
 * downloadFile request per file, and earlier pieces stay readable.
 * The player thread does not call getFileDownloadedPrefixSize. updateFile
 * already reports the prefix at the cursor.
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
     * Only the bytes from [activeOffset] count. A byte behind that cursor,
     * including the video body after a tail read, is not covered.
     */
    fun retarget(need: Long, fileSize: Long, activeOffset: Long, haveAtActive: Long): Long? {
        if (need < 0L) return null
        val have = haveAtActive.coerceAtLeast(0L)
        val coveredEnd = activeOffset + have
        if (need >= activeOffset && need < coveredEnd) return null
        if (need >= activeOffset && need - coveredEnd <= FORWARD_GAP) return null
        if (fileSize > TAIL && need >= fileSize - TAIL) {
            val tailStart = fileSize - TAIL
            if (activeOffset >= tailStart && activeOffset <= need) return null
        }
        // A tail read starts at the asked byte too: the MP4 extractor jumps straight
        // to the moov box, and a cursor parked a fixed 1MB before the end would
        // download video body before reaching it.
        return alignDown(need)
    }

    /**
     * A read away from byte 0 before this player has read the header waits
     * for the head first, so TDLib's single cursor is not moved off the bytes
     * the extractor needs to start. The tail is exempt: that is where the
     * header itself points for a moov-at-end MP4.
     */
    fun headFirst(position: Long, fileSize: Long, readFromStart: Boolean, headLocal: Long, headNeed: Long): Boolean {
        if (position <= 0L || readFromStart) return false
        if (fileSize > TAIL && position >= fileSize - TAIL) return false
        return headLocal < headNeed
    }

    /** A player that is no longer current must not move the download. */
    fun allowsSeek(activeFileId: Int, requestFileId: Int): Boolean {
        return activeFileId > 0 && activeFileId == requestFileId
    }
}

/**
 * Thumbnail and neighbor reads stay off the wire while the tapped file is
 * still opening, has no readable byte at its cursor, or has not yet got its
 * 256KB head. A local path alone is not enough: the extractor needs the head.
 */
object TelegramSideLoad {
    const val WAIT_MS = 1_500L
    /** Longest a tap holds side loads for its head after the player has the url. */
    const val HEAD_HOLD_MS = 8_000L

    fun shouldWait(
        playbackFileId: Int,
        complete: Boolean,
        readableAtCursor: Long,
        opening: Boolean,
        headReady: Boolean = true,
    ): Boolean {
        if (opening) return true
        if (playbackFileId <= 0 || complete) return false
        if (!headReady) return true
        return readableAtCursor <= 0L
    }
}

/** Latest tap wins. An older tap cannot start or move a download. */
class TelegramPlaybackGate {
    private var generation = 0L

    fun bump(): Long = synchronized(this) { ++generation }

    fun isCurrent(token: Long): Boolean = synchronized(this) { token == generation }
}

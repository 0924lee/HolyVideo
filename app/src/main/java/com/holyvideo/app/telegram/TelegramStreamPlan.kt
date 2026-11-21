package com.holyvideo.app.telegram

/**
 * Decides where TDLib's single download cursor should move.
 * A far read, including the MP4 tail the player checks for moov,
 * jumps there. A read just ahead of the active cursor waits.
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
            return tailStart
        }
        return alignDown(need)
    }

    /** A player that is no longer current must not move the download. */
    fun allowsSeek(activeFileId: Int, requestFileId: Int): Boolean {
        return activeFileId > 0 && activeFileId == requestFileId
    }

    /**
     * Where to put the single cursor once the head shows that moov is at the
     * tail. Null keeps the cursor. A cursor that has already moved is left
     * to the player.
     */
    fun tailWarm(place: TelegramMoovHint.Place, fileSize: Long, cursor: Long): Long? {
        if (place != TelegramMoovHint.Place.TAIL) return null
        if (cursor != 0L) return null
        if (fileSize <= TAIL) return null
        return fileSize - TAIL
    }
}

/**
 * Reads the start of an MP4. Telegram videos often store moov after mdat.
 * Seeing that in the bytes already on disk lets the one download move to
 * the tail while the player is still opening, instead of waiting for the
 * extractor to discover it. An incomplete head stays unknown so a fast-start
 * file is not sent to the tail.
 */
object TelegramMoovHint {
    enum class Place { HEAD, TAIL, UNKNOWN }

    const val SNIFF_MAX = 256 * 1024

    fun place(prefix: ByteArray): Place {
        var offset = 0
        var sawMoov = false
        var sawMdat = false
        while (offset + 8 <= prefix.size) {
            val size32 = u32(prefix, offset)
            val type = typeAt(prefix, offset + 4)
            val header = if (size32 == 1L) 16 else 8
            if (offset + header > prefix.size) return pending(sawMoov, sawMdat)
            val atomSize = when (size32) {
                0L -> return if (type == "mdat" || sawMdat) Place.TAIL else if (type == "moov" || sawMoov) Place.HEAD else Place.UNKNOWN
                1L -> u64(prefix, offset + 8)
                else -> size32
            }
            if (atomSize < header) return Place.UNKNOWN
            if (type == "moov") sawMoov = true
            if (type == "mdat") sawMdat = true
            val decided = pending(sawMoov, sawMdat)
            if (decided != Place.UNKNOWN) return decided
            if (atomSize > Int.MAX_VALUE) return Place.UNKNOWN
            val next = offset + atomSize.toInt()
            if (next <= offset) return Place.UNKNOWN
            if (next > prefix.size) return Place.UNKNOWN
            offset = next
        }
        return pending(sawMoov, sawMdat)
    }

    private fun pending(moov: Boolean, mdat: Boolean): Place = when {
        moov -> Place.HEAD
        mdat -> Place.TAIL
        else -> Place.UNKNOWN
    }

    private fun typeAt(bytes: ByteArray, offset: Int): String {
        return String(bytes, offset, 4, Charsets.ISO_8859_1)
    }

    private fun u32(bytes: ByteArray, offset: Int): Long {
        return ((bytes[offset].toLong() and 0xffL) shl 24) or
            ((bytes[offset + 1].toLong() and 0xffL) shl 16) or
            ((bytes[offset + 2].toLong() and 0xffL) shl 8) or
            (bytes[offset + 3].toLong() and 0xffL)
    }

    private fun u64(bytes: ByteArray, offset: Int): Long {
        var value = 0L
        for (index in 0 until 8) {
            value = (value shl 8) or (bytes[offset + index].toLong() and 0xffL)
        }
        return value
    }
}

/**
 * Telegram playback start threshold. GSY 14.1.0 builds Media3 1.10.1's
 * no-arg DefaultLoadControl, whose start gate is 1000ms of media.
 * Official VideoPlayer uses 100ms for a normal video and the default
 * rebuffer gate (2000ms in this Media3) after a stall. Min and max stay
 * at 50000ms so the loader keeps filling after the picture appears.
 * X playback does not use this.
 */
object TelegramStartGate {
    const val PLAYBACK_MS = 100
    const val REBUFFER_MS = 2_000

    fun appliesTo(url: String): Boolean = TelegramPlayback.isStreamUrl(url)
}

/**
 * Thumbnail and neighbor reads stay off the wire while the tapped file
 * is still opening or has no readable byte at its cursor.
 */
object TelegramSideLoad {
    const val WAIT_MS = 1_500L

    fun shouldWait(
        playbackFileId: Int,
        complete: Boolean,
        readableAtCursor: Long,
        opening: Boolean,
    ): Boolean {
        if (opening) return true
        if (playbackFileId <= 0 || complete) return false
        return readableAtCursor <= 0L
    }
}

/** Latest tap wins. An older tap cannot start or move a download. */
class TelegramPlaybackGate {
    private var generation = 0L

    fun bump(): Long = synchronized(this) { ++generation }

    fun isCurrent(token: Long): Boolean = synchronized(this) { token == generation }
}

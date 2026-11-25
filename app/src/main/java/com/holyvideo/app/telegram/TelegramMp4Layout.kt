package com.holyvideo.app.telegram

import java.io.File
import java.io.RandomAccessFile

/**
 * Reads only the top-level MP4 box headers in a file's local head. When the
 * head shows `ftyp` then an `mdat` that runs past the local bytes, the index
 * (`moov`) comes after it, near the end of the file. The player reads that
 * index before the first frame, so a neighbor can fetch it before the swipe.
 */
object TelegramMp4Layout {
    const val TAIL_WARM_MAX = 4L * 1024L * 1024L
    private const val MAX_BOXES = 64

    /**
     * Start of the bytes after the top-level `mdat`, or null when `moov` is in
     * the head, the file is not MP4, or the head is too short to tell.
     */
    fun tailAfterMdat(read: (offset: Long, length: Int) -> ByteArray?, headLocal: Long, fileSize: Long): Long? {
        var position = 0L
        var boxes = 0
        while (position + 8 <= headLocal && boxes < MAX_BOXES) {
            val header = read(position, 16) ?: return null
            if (header.size < 8) return null
            var size = u32(header, 0)
            val type = String(header, 4, 4, Charsets.US_ASCII)
            if (boxes == 0 && type != "ftyp") return null
            if (type == "moov") return null
            if (size == 1L) {
                if (header.size < 16) return null
                size = u64(header, 8)
            } else if (size == 0L) {
                return null
            }
            if (size < 8L) return null
            val next = position + size
            if (next > headLocal) {
                return if (type == "mdat" && fileSize > 0L && next < fileSize) next else null
            }
            position = next
            boxes += 1
        }
        return null
    }

    /** Bytes to fetch from [from] to the end, or null when that is too large or already local. */
    fun tailLimit(from: Long, fileSize: Long, localAtFrom: Long, max: Long = TAIL_WARM_MAX): Long? {
        if (from <= 0L || fileSize <= 0L || from >= fileSize) return null
        val length = fileSize - from
        if (length > max) return null
        if (localAtFrom >= length) return null
        return length
    }

    fun fileReader(path: String): (Long, Int) -> ByteArray? = { offset, length ->
        runCatching {
            RandomAccessFile(File(path), "r").use { file ->
                if (offset >= file.length()) return@use null
                file.seek(offset)
                val buffer = ByteArray(length)
                val read = file.read(buffer)
                if (read <= 0) null else buffer.copyOf(read)
            }
        }.getOrNull()
    }

    private fun u32(bytes: ByteArray, at: Int): Long {
        var value = 0L
        for (i in 0 until 4) value = (value shl 8) or (bytes[at + i].toLong() and 0xFF)
        return value
    }

    private fun u64(bytes: ByteArray, at: Int): Long {
        var value = 0L
        for (i in 0 until 8) value = (value shl 8) or (bytes[at + i].toLong() and 0xFF)
        return value
    }
}

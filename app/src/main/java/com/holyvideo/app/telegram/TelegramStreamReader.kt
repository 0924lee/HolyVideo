package com.holyvideo.app.telegram

import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Paths
import java.nio.file.StandardOpenOption

/**
 * Reads whatever byte the player asked for. Missing bytes ask the download
 * to move; a hole that never arrives is an error, not a successful empty read.
 */
interface TelegramByteSupply {
    fun localBytes(position: Long): Long
    fun path(): String
    fun length(): Long
    fun complete(): Boolean
    fun onGap(position: Long)
    fun awaitBytes(position: Long, waitMs: Long): Long
}

class TelegramStreamReader(private val supply: TelegramByteSupply) {
    var position: Long = 0L
    private var channel: FileChannel? = null
    private var openPath: String = ""

    fun read(buffer: ByteArray, offset: Int, length: Int, waitMs: Long): Int {
        if (length <= 0) return 0
        val size = supply.length()
        if (size > 0L && position >= size) return -1
        var ready = supply.localBytes(position)
        if (ready <= 0L) {
            // A byte that is already on disk must not move the cursor.
            // Otherwise reading the head cancels a tail download.
            supply.onGap(position)
            ready = supply.awaitBytes(position, waitMs)
        }
        if (ready <= 0L) {
            if (size > 0L && position >= size) return -1
            throw IOException("这一条的缓冲停了。")
        }
        val path = supply.path()
        if (path.isBlank()) throw IOException("这一条还没有可播放的数据。")
        if (path != openPath) {
            channel?.close()
            channel = FileChannel.open(Paths.get(path), StandardOpenOption.READ)
            openPath = path
        }
        val current = channel ?: throw IOException("这一条还没有可播放的数据。")
        val want = minOf(length, ready.toInt())
        val bytes = ByteBuffer.wrap(buffer, offset, want)
        var total = 0
        while (bytes.hasRemaining()) {
            val n = current.read(bytes, position + total)
            if (n <= 0) break
            total += n
        }
        if (total <= 0) throw IOException("这一条的缓冲停了。")
        position += total
        return total
    }

    fun close() {
        channel?.close()
        channel = null
        openPath = ""
    }
}

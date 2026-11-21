package com.holyvideo.app.telegram

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Paths
import java.nio.file.StandardOpenOption

/**
 * Reads a TDLib file while it is still downloading from offset 0.
 * The player sees the full length when TDLib knows it, and each read
 * waits only until that byte is in the downloaded prefix.
 */
@OptIn(UnstableApi::class)
class TelegramStreamSource : BaseDataSource(false) {
    private var fileId: Int = 0
    private var uri: Uri? = null
    private var position: Long = 0
    private var bytesRemaining: Long = 0
    private var channel: FileChannel? = null
    private var openPath: String = ""
    private var opened = false

    override fun open(dataSpec: DataSpec): Long {
        transferInitializing(dataSpec)
        val id = TelegramPlayback.fileIdOfStream(dataSpec.uri?.toString().orEmpty())
            ?: throw IOException("这一条没有可播放的文件。")
        fileId = id
        uri = dataSpec.uri
        position = dataSpec.position.coerceAtLeast(0L)
        val snapshot = TelegramFiles.awaitReadable(id, 0L, OPEN_WAIT_MS)
        if (snapshot.path.isBlank() || (TelegramPlayback.readableBytes(snapshot, 0L) <= 0L && !snapshot.complete)) {
            throw IOException("这一条还没有可播放的数据。")
        }
        reopen(snapshot.path)
        val length = TelegramPlayback.knownLength(snapshot)
        bytesRemaining = when {
            dataSpec.length != C.LENGTH_UNSET.toLong() && dataSpec.length >= 0L -> dataSpec.length
            length > position -> length - position
            else -> C.LENGTH_UNSET.toLong()
        }
        transferStarted(dataSpec)
        opened = true
        return bytesRemaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (bytesRemaining == 0L) return C.RESULT_END_OF_INPUT
        val want = if (bytesRemaining == C.LENGTH_UNSET.toLong()) {
            length
        } else {
            minOf(length.toLong(), bytesRemaining).toInt()
        }
        if (want <= 0) return C.RESULT_END_OF_INPUT
        val snapshot = TelegramFiles.awaitReadable(fileId, position, READ_WAIT_MS)
        if (snapshot.path.isNotBlank() && snapshot.path != openPath) reopen(snapshot.path)
        val available = TelegramPlayback.readableBytes(snapshot, position)
        if (available <= 0L) {
            if (TelegramPlayback.isExhausted(snapshot, position)) return C.RESULT_END_OF_INPUT
            throw IOException("这一条的缓冲停了。")
        }
        val n = readAt(buffer, offset, minOf(want, available.toInt()))
        if (n <= 0) {
            if (TelegramPlayback.isExhausted(snapshot, position)) return C.RESULT_END_OF_INPUT
            throw IOException("这一条的缓冲停了。")
        }
        position += n
        if (bytesRemaining != C.LENGTH_UNSET.toLong()) bytesRemaining -= n
        bytesTransferred(n)
        return n
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        uri = null
        fileId = 0
        bytesRemaining = 0
        openPath = ""
        channel?.close()
        channel = null
        if (opened) {
            opened = false
            transferEnded()
        }
    }

    private fun reopen(path: String) {
        channel?.close()
        channel = FileChannel.open(Paths.get(path), StandardOpenOption.READ)
        openPath = path
    }

    private fun readAt(buffer: ByteArray, offset: Int, length: Int): Int {
        val current = channel ?: return -1
        val bytes = ByteBuffer.wrap(buffer, offset, length)
        var total = 0
        while (bytes.hasRemaining()) {
            val n = current.read(bytes, position + total)
            if (n < 0) break
            if (n == 0) break
            total += n
        }
        return total
    }

    class Factory : DataSource.Factory {
        override fun createDataSource(): DataSource = TelegramStreamSource()
    }

    private companion object {
        const val OPEN_WAIT_MS = 20_000L
        const val READ_WAIT_MS = 15_000L
    }
}

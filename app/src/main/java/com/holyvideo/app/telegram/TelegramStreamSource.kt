package com.holyvideo.app.telegram

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import java.io.IOException

/**
 * Serves the byte ExoPlayer asked for. TDLib keeps one download cursor per
 * file, so a miss moves that cursor; bytes already on disk stay readable.
 */
@OptIn(UnstableApi::class)
class TelegramStreamSource : BaseDataSource(false) {
    private val traceGen = TelegramTapTrace.current()
    private var fileId: Int = 0
    private var uri: Uri? = null
    private var bytesRemaining: Long = 0
    private var reader: TelegramStreamReader? = null
    private var opened = false

    override fun open(dataSpec: DataSpec): Long {
        transferInitializing(dataSpec)
        val id = TelegramPlayback.fileIdOfStream(dataSpec.uri?.toString().orEmpty())
            ?: throw IOException("这一条没有可播放的文件。")
        fileId = id
        uri = dataSpec.uri
        val supply = TelegramFileSupply(id)
        val stream = TelegramStreamReader(supply)
        stream.position = dataSpec.position.coerceAtLeast(0L)
        reader = stream
        val snapshot = TelegramFiles.peek(id)
        if (supply.localBytes(stream.position) <= 0L && !snapshot.complete) {
            supply.onGap(stream.position)
            val ready = supply.awaitBytes(stream.position, OPEN_WAIT_MS)
            if (ready <= 0L && supply.path().isBlank()) {
                throw IOException("这一条还没有可播放的数据。")
            }
        }
        val length = TelegramPlayback.knownLength(snapshot)
        bytesRemaining = when {
            dataSpec.length != C.LENGTH_UNSET.toLong() && dataSpec.length >= 0L -> dataSpec.length
            length > stream.position -> length - stream.position
            else -> C.LENGTH_UNSET.toLong()
        }
        transferStarted(dataSpec)
        opened = true
        return bytesRemaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (bytesRemaining == 0L) return C.RESULT_END_OF_INPUT
        val stream = reader ?: throw IOException("这一条还没有可播放的数据。")
        val want = if (bytesRemaining == C.LENGTH_UNSET.toLong()) {
            length
        } else {
            minOf(length.toLong(), bytesRemaining).toInt()
        }
        if (want <= 0) return C.RESULT_END_OF_INPUT
        val n = stream.read(buffer, offset, want, READ_WAIT_MS)
        if (n < 0) return C.RESULT_END_OF_INPUT
        TelegramTapTrace.mark(TelegramTapTrace.BYTE, traceGen)
        if (bytesRemaining != C.LENGTH_UNSET.toLong()) bytesRemaining -= n
        bytesTransferred(n)
        return n
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        uri = null
        fileId = 0
        bytesRemaining = 0
        reader?.close()
        reader = null
        if (opened) {
            opened = false
            transferEnded()
        }
    }

    class Factory : DataSource.Factory {
        override fun createDataSource(): DataSource = TelegramStreamSource()
    }

    private companion object {
        const val OPEN_WAIT_MS = 20_000L
        const val READ_WAIT_MS = 15_000L
    }
}

class TelegramFileSupply(private val fileId: Int) : TelegramByteSupply {
    override fun localBytes(position: Long): Long = TelegramFiles.localBytes(fileId, position)

    override fun path(): String = TelegramFiles.peek(fileId).path

    override fun length(): Long = TelegramFiles.peek(fileId).expected

    override fun complete(): Boolean = TelegramFiles.peek(fileId).complete

    override fun onGap(position: Long) {
        TelegramFiles.onGap?.invoke(fileId, position)
    }

    override fun awaitBytes(position: Long, waitMs: Long): Long = TelegramFiles.awaitLocal(fileId, position, waitMs)
}

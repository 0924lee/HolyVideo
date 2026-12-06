package com.holyvideo.app.pikpak

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import io.github.nihildigit.pikpak.PikPakStreamReader
import java.io.IOException
import java.util.concurrent.Executors
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking

/**
 * ExoPlayer reads one variant through the SDK block cache. The URL is only
 * a holyvideo-pp address. The signed CDN link stays inside the SDK.
 */
@OptIn(UnstableApi::class)
class PikPakStreamSource(private val appContext: Context) : BaseDataSource(false) {
    private var uri: Uri? = null
    private var reader: PikPakStreamReader? = null
    private var bytesRemaining: Long = 0
    private var opened = false

    override fun open(dataSpec: DataSpec): Long {
        transferInitializing(dataSpec)
        val parsed = PikPakPlayback.parse(dataSpec.uri.toString())
            ?: throw IOException("这一条没有可播放的网盘文件。")
        val (gcid, fileId, mediaId) = parsed
        val stream = try {
            runBlocking(io) {
                val openedReader = PikPakHub.get(appContext).openReader(gcid, fileId, mediaId)
                val position = dataSpec.position.coerceAtLeast(0L)
                if (position > 0L) openedReader.seekTo(position)
                openedReader
            }
        } catch (error: kotlinx.coroutines.CancellationException) {
            throw IOException("已取消")
        } catch (error: Exception) {
            throw IOException(PikPakErrors.userMessage(error))
        }
        reader = stream
        uri = dataSpec.uri
        val size = stream.size
        val position = dataSpec.position.coerceAtLeast(0L)
        bytesRemaining = when {
            dataSpec.length != C.LENGTH_UNSET.toLong() && dataSpec.length >= 0L -> dataSpec.length
            size > position -> size - position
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
        val n = try {
            runBlocking(io) { stream.read(buffer, offset, want) }
        } catch (error: Exception) {
            throw IOException(PikPakErrors.userMessage(error))
        }
        if (n < 0) return C.RESULT_END_OF_INPUT
        if (bytesRemaining != C.LENGTH_UNSET.toLong()) bytesRemaining -= n
        bytesTransferred(n)
        return n
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        uri = null
        bytesRemaining = 0
        reader?.close()
        reader = null
        if (opened) {
            opened = false
            transferEnded()
        }
    }

    class Factory(private val appContext: Context) : DataSource.Factory {
        override fun createDataSource(): DataSource = PikPakStreamSource(appContext)
    }

    companion object {
        @Volatile
        var appContext: Context? = null

        // Warm + foreground open/read can overlap; two threads serialized the SDK IO.
        private val io = Executors.newFixedThreadPool(4) { runnable ->
            Thread(runnable, "holyvideo-pikpak-read").apply { isDaemon = true }
        }.asCoroutineDispatcher()
    }
}

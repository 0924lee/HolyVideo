package com.holyvideo.app.pikpak

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.extractor.DefaultExtractorsFactory
import io.github.nihildigit.pikpak.ReadEndReason
import io.github.nihildigit.pikpak.ReadTicket
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking

/**
 * Media3 Range source backed by one PikPakSession. Every open() creates a
 * ReadTicket under the session's shared TransferDemand, so ExoPlayer's head,
 * trailing-index and post-seek reads share priority and buffer budget.
 */
@OptIn(UnstableApi::class)
class PikPakStreamSource(private val appContext: Context) : BaseDataSource(false) {
    private var uri: Uri? = null
    private var ticket: ReadTicket? = null
    private var session: PikPakSession? = null
    private var bytesRemaining: Long = 0L
    private var opened = false
    private var rangeHeld = false
    private var completed = false

    override fun open(dataSpec: DataSpec): Long {
        transferInitializing(dataSpec)
        val parsed = PikPakPlayback.parse(dataSpec.uri.toString())
            ?: throw IOException("这一条没有可播放的网盘文件")
        val (gcid, fileId, mediaId) = parsed
        val active = try {
            runBlocking {
                PikPakHub.get(appContext).sessionFor(gcid, fileId, mediaId)
            }
        } catch (error: CancellationException) {
            throw IOException("已取消")
        } catch (error: Exception) {
            throw IOException(PikPakErrors.userMessage(error))
        }
        if (!active.beginRange()) throw IOException("网盘会话已关闭")
        rangeHeld = true
        val position = dataSpec.position.coerceAtLeast(0L)
        val total = active.size
        val requestedLength = dataSpec.length
        val length = when {
            requestedLength != C.LENGTH_UNSET.toLong() && requestedLength >= 0L -> requestedLength
            total > position -> total - position
            else -> 0L
        }
        if (length <= 0L || position >= total) {
            active.endRange()
            rangeHeld = false
            return 0L
        }
        val endExclusive = when {
            requestedLength != C.LENGTH_UNSET.toLong() && requestedLength >= 0L -> minOf(total, position + requestedLength)
            else -> total
        }
        // Publish the seek/reposition epoch BEFORE opening the ticket; otherwise
        // the new ticket is stamped with the old epoch and its lane is dropped.
        active.onRangeOpen(position)
        val next = try {
            active.cache.beginRead(active.demand, position, endExclusive)
        } catch (error: Exception) {
            active.endRange()
            rangeHeld = false
            throw IOException(PikPakErrors.userMessage(error))
        }
        session = active
        ticket = next
        uri = dataSpec.uri
        bytesRemaining = length
        completed = false
        transferStarted(dataSpec)
        opened = true
        return length
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (bytesRemaining == 0L) {
            completed = true
            return C.RESULT_END_OF_INPUT
        }
        val activeTicket = ticket ?: throw IOException("这一条还没有可播放的数据")
        val want = minOf(length.toLong(), bytesRemaining).toInt()
        if (want <= 0) {
            completed = true
            return C.RESULT_END_OF_INPUT
        }
        var n = 0
        while (n == 0) {
            n = try {
                runBlocking { activeTicket.readSome(buffer, offset, want) }
            } catch (error: CancellationException) {
                throw IOException("已取消")
            } catch (error: Exception) {
                throw IOException(PikPakErrors.userMessage(error))
            }
        }
        if (n < 0) {
            completed = true
            return C.RESULT_END_OF_INPUT
        }
        bytesRemaining -= n
        if (bytesRemaining == 0L) completed = true
        bytesTransferred(n)
        return n
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        val activeTicket = ticket
        ticket = null
        bytesRemaining = 0L
        if (activeTicket != null) {
            val reason = if (completed) ReadEndReason.RangeCompleted else ReadEndReason.ConsumerClosed
            runCatching { activeTicket.endRead(reason) }
        }
        val active = session
        session = null
        if (active != null && rangeHeld) {
            rangeHeld = false
            runCatching { active.endRange() }
        }
        uri = null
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

        @OptIn(UnstableApi::class)
        fun mediaSource(context: Context, url: String): MediaSource {
            val parsed = PikPakPlayback.parse(url)
            val builder = MediaItem.Builder().setUri(Uri.parse(url))
            // PikPak transcodes are MPEG-TS; originals may be MP4/MKV and are
            // left to the extractor's container sniffing.
            if (parsed?.third != null) builder.setMimeType("video/mp2t")
            return ProgressiveMediaSource.Factory(
                Factory(context),
                DefaultExtractorsFactory(),
            ).createMediaSource(builder.build())
        }
    }
}

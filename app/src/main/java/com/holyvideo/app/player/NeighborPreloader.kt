package com.holyvideo.app.player

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import tv.danmaku.ijk.media.exo2.ExoSourceManager
import java.io.InterruptedIOException
import java.util.concurrent.Executors

/**
 * Pulls the first chunk of the next HTTP clip into the same Media3 cache GSY
 * uses. Cancelling aborts this preloader's own connection from a side thread
 * and leaves bytes already stored in the cache. It does not close the player's
 * connection and does not remove cache spans.
 */
@OptIn(UnstableApi::class)
class NeighborPreloader(context: Context) {
    private val appContext = context.applicationContext
    private val closer = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "holyvideo-preload-close").apply { isDaemon = true }
    }
    private val run = PreloadRun(closer)
    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "holyvideo-preload").apply { isDaemon = true }
    }

    internal fun preload(targets: List<NeighborTarget>, headers: Map<String, String>) {
        val ticket = run.begin()
        val ordered = targets
            .filter { it.url.startsWith("http://") || it.url.startsWith("https://") }
            .distinctBy { it.url }
            .sortedByDescending { it.ahead }
        if (ordered.isEmpty()) return
        executor.execute {
            for (target in ordered) {
                if (!run.isCurrent(ticket)) return@execute
                try {
                    prefetch(target, headers, ticket)
                } catch (_: Exception) {
                    // A bad neighbor must not affect the clip that is already playing.
                }
            }
        }
    }

    /**
     * Drops the current ticket and asks the closer thread to abort the prefetch
     * connection. Returns without waiting for that connection to finish.
     */
    fun cancel() {
        run.cancel()
    }

    private fun prefetch(target: NeighborTarget, headers: Map<String, String>, ticket: Int) {
        val url = target.url
        val length = NeighborStartup.bytes(target.bitRate, target.ahead)
        playbackCacheConfig.ensureConfigured()
        val cache = try {
            ExoSourceManager.acquireCacheSingleInstance(appContext, null)
        } catch (_: Exception) {
            null
        } ?: return
        try {
            if (!run.isCurrent(ticket)) return
            val agent = headers["User-Agent"] ?: MediaHeaders.USER_AGENT
            val requestHeaders = headers.filterKeys { key ->
                !key.equals("User-Agent", ignoreCase = true) && key != "allowCrossProtocolRedirects"
            }
            val http = DefaultHttpDataSource.Factory()
                .setUserAgent(agent)
                .setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(8_000)
                .setReadTimeoutMs(8_000)
                .setDefaultRequestProperties(requestHeaders)
                .createDataSource()
            val abortable = AbortableDataSource(http)
            val abort = PreloadRun.Abortable { abortable.abort() }
            if (!run.attach(ticket, abort)) {
                runCatching { abortable.close() }
                return
            }
            val source = CacheDataSource.Factory()
                .setCache(cache)
                .setUpstreamDataSourceFactory { abortable }
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
                .createDataSource()
            try {
                if (!run.isCurrent(ticket)) return
                val spec = DataSpec.Builder()
                    .setUri(Uri.parse(url))
                .setPosition(0)
                .setLength(length)
                .build()
                CacheWriter(source, spec, null) { _, _, _ ->
                    if (!run.isCurrent(ticket)) throw InterruptedException("cancelled")
                }.cache()
            } finally {
                run.detach(abort)
                runCatching { source.close() }
            }
        } finally {
            try {
                ExoSourceManager.releaseCacheSingleInstance(appContext, null)
            } catch (_: Exception) {
                // The playback cache stays owned by the active player.
            }
        }
    }

    companion object {
        /** Floor used when the selected rung has no real bitrate. */
        internal const val NEIGHBOR_PRELOAD_BYTES = NeighborStartup.FLOOR_BYTES
    }
}

/**
 * The prefetch HTTP source. [abort] closes only this source, from whichever
 * thread asks, so a blocked read can end without closing the player.
 */
@OptIn(UnstableApi::class)
internal class AbortableDataSource(
    private val upstream: DataSource,
) : DataSource {
    private val abort = ReadAbort { upstream.close() }

    fun abort() {
        abort.abort()
    }

    override fun addTransferListener(transferListener: TransferListener) {
        upstream.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        return abort.open { upstream.open(dataSpec) }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (abort.isAborted()) throw InterruptedIOException("cancelled")
        return upstream.read(buffer, offset, length)
    }

    override fun getUri(): Uri? = upstream.uri

    override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders

    override fun close() {
        abort.abort()
    }
}

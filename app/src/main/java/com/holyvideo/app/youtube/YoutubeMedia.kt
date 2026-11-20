package com.holyvideo.app.youtube

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import tv.danmaku.ijk.media.exo2.ExoSourceManager
import com.holyvideo.app.catalog.QualityTier
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.ConcurrentHashMap

data class YoutubePiece(
    val url: String,
    val cacheKey: String,
)

data class YoutubePrepared(
    val token: String,
    val video: YoutubePiece,
    val audio: YoutubePiece?,
    val headers: Map<String, String>,
    val rungs: List<YoutubeRung>,
    val width: Int,
    val height: Int,
)

object YoutubeHeaders {
    const val USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:153.0) Gecko/20100101 Firefox/153.0"

    fun playback(): HashMap<String, String> =
        HashMap(YoutubeChallenge.playbackHeaders(USER_AGENT, YoutubeSession.cookie()))
}

object YoutubeStage {
    private val items = ConcurrentHashMap<String, YoutubePrepared>()

    fun put(prepared: YoutubePrepared) {
        items[prepared.token] = prepared
    }

    fun get(token: String): YoutubePrepared? = items[token]

    fun tokenFor(dataSource: String?): String? =
        dataSource?.takeIf { it.startsWith("holyvideo-yt://") }
}

@OptIn(UnstableApi::class)
object YoutubeMedia {
    private var appContext: Context? = null
    private var sharedCache: Cache? = null

    fun install(context: Context) {
        appContext = context.applicationContext
    }

    fun source(token: String): MediaSource? {
        val context = appContext ?: return null
        val prepared = YoutubeStage.get(token) ?: return null
        val video = progressive(context, prepared.video, prepared.headers)
        val audio = prepared.audio ?: return video
        return MergingMediaSource(true, video, progressive(context, audio, prepared.headers))
    }

    private fun progressive(context: Context, piece: YoutubePiece, headers: Map<String, String>): MediaSource {
        val upstream = DefaultHttpDataSource.Factory()
            .setUserAgent(headers["User-Agent"] ?: YoutubeHeaders.USER_AGENT)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(12_000)
            .setReadTimeoutMs(20_000)
            .setDefaultRequestProperties(headers.filterKeys { !it.equals("User-Agent", true) })
        val factory: DataSource.Factory = cacheOf(context)?.let { cache ->
            CacheDataSource.Factory()
                .setCache(cache)
                .setUpstreamDataSourceFactory(upstream)
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
                .setCacheKeyFactory { piece.cacheKey }
        } ?: upstream
        return ProgressiveMediaSource.Factory(factory)
            .createMediaSource(MediaItem.fromUri(Uri.parse(piece.url)))
    }

    private fun cacheOf(context: Context): Cache? {
        sharedCache?.let { return it }
        val acquired = runCatching {
            ExoSourceManager.acquireCacheSingleInstance(context.applicationContext, null)
        }.getOrNull()
        if (acquired != null) sharedCache = acquired
        return acquired
    }
}

class YoutubeWarm(context: Context) {
    private val appContext = context.applicationContext
    private val generation = AtomicInteger(0)
    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "holyvideo-youtube").apply { isDaemon = true }
    }

    fun cancel() {
        generation.incrementAndGet()
    }

    fun warm(videoId: String, tier: QualityTier) {
        val ticket = generation.incrementAndGet()
        executor.execute {
            if (ticket != generation.get() || videoId.isBlank()) return@execute
            val resolved = runCatching { YoutubeEngine.resolve(videoId, tier, refresh = false) }.getOrNull() ?: return@execute
            if (ticket != generation.get()) return@execute
            prefetch(resolved.videoUrl, YoutubeLadder.mediaCacheKey(videoId, resolved.pair.video.itag, resolved.pair.video.codec), ticket)
            val audio = resolved.pair.audio
            if (audio != null && resolved.audioUrl != null) {
                prefetch(resolved.audioUrl, YoutubeLadder.mediaCacheKey(videoId, audio.itag, audio.codec), ticket)
            }
        }
    }

    @OptIn(UnstableApi::class)
    private fun prefetch(url: String, key: String, ticket: Int) {
        val cache = runCatching { ExoSourceManager.acquireCacheSingleInstance(appContext, null) }.getOrNull() ?: return
        try {
            if (ticket != generation.get()) return
            val upstream = DefaultHttpDataSource.Factory()
                .setUserAgent(YoutubeHeaders.USER_AGENT)
                .setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(8_000)
                .setReadTimeoutMs(8_000)
            val source = CacheDataSource.Factory()
                .setCache(cache)
                .setUpstreamDataSourceFactory(upstream)
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
                .setCacheKeyFactory { key }
                .createDataSource()
            val spec = androidx.media3.datasource.DataSpec.Builder()
                .setUri(Uri.parse(url))
                .setPosition(0)
                .setLength(768L * 1024L)
                .build()
            androidx.media3.datasource.cache.CacheWriter(source, spec, null) { _, _, _ ->
                if (ticket != generation.get()) throw InterruptedException("cancelled")
            }.cache()
        } catch (_: Exception) {
            // A neighbor that cannot be warmed must not affect the current video.
        } finally {
            runCatching { ExoSourceManager.releaseCacheSingleInstance(appContext, null) }
        }
    }
}

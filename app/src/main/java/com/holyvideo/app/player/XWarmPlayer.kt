package com.holyvideo.app.player

import android.content.Context
import android.graphics.SurfaceTexture
import android.view.Surface
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import tv.danmaku.ijk.media.exo2.ExoSourceManager

/**
 * One extra ExoPlayer used only to prepare the next X http(s) URL into the same
 * SimpleCache GSY reads. It is never attached to the feed surface.
 *
 * Volume stays at 0, audio focus is not requested, and playWhenReady stays false,
 * so a warm item cannot play out loud off screen or in the background. The buffer
 * is capped at about 2.5s and 3MB, matching the 1.7.13 next-item window, so this
 * does not download the file. [stop] drops the in-memory buffer and leaves cache
 * bytes in place. The visible clip still goes through GSY's release-then-prepare.
 *
 * This load control belongs to this player only. GSY's player is unchanged.
 */
@OptIn(UnstableApi::class)
internal class XWarmPlayer(context: Context) : XWarmEngine {
    private val appContext = context.applicationContext
    private var player: ExoPlayer? = null
    private var texture: SurfaceTexture? = null
    private var surface: Surface? = null
    private var holdingCache = false

    override fun prepare(target: NeighborTarget): Boolean {
        if (!XWarmSession.isPublicHttp(target.url)) return false
        val current = ensurePlayer() ?: return false
        return try {
            current.volume = 0f
            current.playWhenReady = false
            current.setMediaItem(MediaItem.fromUri(target.url))
            current.prepare()
            current.volume = 0f
            current.playWhenReady = false
            true
        } catch (_: Exception) {
            stop()
            false
        }
    }

    override fun stop() {
        val current = player ?: return
        current.playWhenReady = false
        current.volume = 0f
        runCatching {
            current.stop()
            current.clearMediaItems()
        }
        current.playWhenReady = false
        current.volume = 0f
    }

    override fun release() {
        val current = player
        player = null
        current?.let {
            it.playWhenReady = false
            it.volume = 0f
            runCatching { it.clearVideoSurface() }
            runCatching { it.release() }
        }
        surface?.release()
        surface = null
        texture?.release()
        texture = null
        if (holdingCache) {
            holdingCache = false
            runCatching { ExoSourceManager.releaseCacheSingleInstance(appContext, null) }
        }
    }

    private fun ensurePlayer(): ExoPlayer? {
        player?.let { return it }
        val cache = try {
            ExoSourceManager.acquireCacheSingleInstance(appContext, null)
        } catch (_: Exception) {
            null
        } ?: return null
        holdingCache = true
        val headers = MediaHeaders.forAttempt(0)
        val upstream = DefaultHttpDataSource.Factory()
            .setUserAgent(headers["User-Agent"] ?: MediaHeaders.USER_AGENT)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(8_000)
            .setReadTimeoutMs(8_000)
            .setDefaultRequestProperties(
                headers.filterKeys { key -> !key.equals("User-Agent", ignoreCase = true) },
            )
        val cacheSource = CacheDataSource.Factory()
            .setCache(cache)
            .setUpstreamDataSourceFactory(upstream)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                NeighborStartup.PLAYER_START_MS.toInt() + 500,
                NeighborStartup.AHEAD_MS.toInt(),
                NeighborStartup.PLAYER_START_MS.toInt(),
                NeighborStartup.PLAYER_START_MS.toInt() + 500,
            )
            .setTargetBufferBytes(NeighborStartup.AHEAD_CAP_BYTES.toInt())
            .setPrioritizeTimeOverSizeThresholds(false)
            .build()
        return try {
            val created = ExoPlayer.Builder(appContext)
                .setMediaSourceFactory(DefaultMediaSourceFactory(cacheSource))
                .setLoadControl(loadControl)
                .setHandleAudioBecomingNoisy(false)
                .build()
            created.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .build(),
                /* handleAudioFocus = */ false,
            )
            created.volume = 0f
            created.playWhenReady = false
            val createdTexture = SurfaceTexture(false)
            val createdSurface = Surface(createdTexture)
            texture = createdTexture
            surface = createdSurface
            created.setVideoSurface(createdSurface)
            created.addListener(object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) {
                    PlaybackDebug.note(
                        "error",
                        "where" to "x-warm",
                        "code" to error.errorCodeName,
                    )
                }
            })
            player = created
            created
        } catch (_: Exception) {
            release()
            null
        }
    }
}

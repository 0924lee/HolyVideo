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
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultAllocator
import com.holyvideo.app.pikpak.PikPakHub
import com.holyvideo.app.pikpak.PikPakPlayback
import com.holyvideo.app.pikpak.PikPakStreamSource
import com.holyvideo.app.telegram.TelegramClient
import com.holyvideo.app.telegram.TelegramPlayback
import com.holyvideo.app.telegram.TelegramStreamSource
import tv.danmaku.ijk.media.exo2.ExoSourceManager

internal interface XPlaybackListener {
    fun onPlayingState()

    fun onReadyPaused()

    fun onBuffering()

    fun onRenderedFrame()

    fun onVideoSize(width: Int, height: Int, rotation: Int)

    fun onError()

    fun onEnded()

    fun onFocusLoss()
}

internal interface XBoundPlayback {
    val slot: Int
    val generation: Int
    fun matches(url: String?): Boolean
    fun attach(surface: Surface, listener: XPlaybackListener)
    fun detach()
    fun setSound(play: Boolean, volume: Float)
    fun pause()
    fun resume()
    fun seekTo(ms: Long)
    fun setSpeed(speed: Float)
    fun setLoop(loop: Boolean)
    fun position(): Long
    fun duration(): Long
    fun isPlaying(): Boolean
    fun isPaused(): Boolean
    fun isEnded(): Boolean
    fun isBuffering(): Boolean
    fun hasRenderedFrame(): Boolean
    fun bufferedPosition(): Long = 0L
}

/**
 * Two ExoPlayers for the X feed only. [promote] never calls [ExoPlayer.prepare]
 * or replaces the media item. Telegram does not use this class.
 */
@OptIn(UnstableApi::class)
internal class XFeedEngine(
    context: Context,
    slotCount: Int = XPlaybackDirector.SLOT_COUNT,
) : XEngine {
    private val appContext = context.applicationContext
    private val runtimes = Array(slotCount.coerceAtLeast(1)) { Runtime(it) }
    private var holdingCache = false
    private var cacheAcquired = false
    var releaseOnFocusLoss: Boolean = true
    var onPrepared: ((slot: Int, generation: Int) -> Unit)? = null
    var onFailed: ((slot: Int, generation: Int) -> Unit)? = null

    override fun prepare(slot: Int, url: String, generation: Int): Boolean {
        if (!XPlaybackDirector.isWarmMedia(url)) return false
        val runtime = runtimes.getOrNull(slot) ?: return false
        val player = ensure(slot) ?: return false
        return try {
            runtime.generation = generation
            runtime.url = url
            runtime.mediaReady = true
            runtime.visible = false
            runtime.gate.clear()
            runtime.loadControl.hold = false
            player.volume = 0f
            player.playWhenReady = false
            if (runtime.wrapper == null) player.setVideoSurface(runtime.dummySurface)
            when {
                PikPakPlayback.isStreamUrl(url) -> {
                    player.setMediaSource(PikPakStreamSource.mediaSource(appContext, url))
                }
                TelegramPlayback.isStreamUrl(url) -> {
                    player.setMediaSource(TelegramStreamSource.mediaSource(url))
                }
                else -> player.setMediaItem(MediaItem.fromUri(url))
            }
            player.prepare()
            player.volume = 0f
            player.playWhenReady = false
            true
        } catch (_: Exception) {
            stop(slot)
            false
        }
    }

    override fun promote(slot: Int, generation: Int, play: Boolean, volume: Float): Boolean {
        val runtime = runtimes.getOrNull(slot) ?: return false
        val player = runtime.player ?: return false
        val record = SlotRecord(runtime.url, runtime.generation, runtime.mediaReady)
        if (!XPromotion.allow(record, generation)) return false
        val url = runtime.url ?: return false
        val pikpak = PikPakPlayback.isStreamUrl(url)
        val telegram = TelegramPlayback.isStreamUrl(url)
        val media = player.currentMediaItem?.localConfiguration?.uri?.toString()
        if (player.playerError != null || (!pikpak && !telegram && media != url)) return false
        runtime.visible = true
        if (pikpak) {
            val hub = PikPakHub.get(appContext)
            hub.activate(url)
        } else if (telegram) {
            TelegramClient.get(appContext).warmActivate(url)
        }
        val loud = if (play && volume > 0f) volume else 0f
        player.setAudioAttributes(audioAttributes(), play && volume > 0f && releaseOnFocusLoss)
        player.volume = loud
        player.playWhenReady = play
        return true
    }

    override fun silence(slot: Int) {
        val runtime = runtimes.getOrNull(slot) ?: return
        val player = runtime.player ?: return
        val wasVisible = runtime.visible
        runtime.visible = false
        player.playWhenReady = false
        player.volume = 0f
        val url = runtime.url
        if (url != null && PikPakPlayback.isStreamUrl(url)) {
            PikPakHub.get(appContext).markPaused(url)
        } else if (wasVisible && url != null && TelegramPlayback.isStreamUrl(url)) {
            TelegramClient.get(appContext).warmPaused(url)
        }
    }

    override fun hold(slot: Int, hold: Boolean) {
        val runtime = runtimes.getOrNull(slot) ?: return
        val url = runtime.url ?: return
        // Hold is the HTTP neighbor preloader's gate. Stream-backed warm
        // players (PikPak/Telegram) buffer from their own TDLib/cache source
        // and must keep filling while prepared off screen.
        runtime.loadControl.hold = hold && XPlaybackDirector.isPublicHttp(url)
    }

    override fun stop(slot: Int) {
        val runtime = runtimes.getOrNull(slot) ?: return
        runtime.generation = -1
        runtime.url = null
        runtime.mediaReady = false
        runtime.visible = false
        runtime.gate.clear()
        runtime.loadControl.hold = false
        val player = runtime.player ?: return
        player.playWhenReady = false
        player.volume = 0f
        runCatching {
            player.stop()
            player.clearMediaItems()
            player.clearVideoSurface()
        }
        releaseWrapper(runtime)
    }

    override fun release() {
        runtimes.forEach { stop(it.id) }
        runtimes.forEach { runtime ->
            runtime.player?.release()
            runtime.player = null
            runtime.dummySurface?.release()
            runtime.dummySurface = null
            runtime.dummyTexture?.release()
            runtime.dummyTexture = null
        }
        if (holdingCache) {
            holdingCache = false
            cacheAcquired = false
            runCatching { ExoSourceManager.releaseCacheSingleInstance(appContext, null) }
        }
    }

    fun bind(slot: Int, generation: Int): XBoundPlayback = Bound(slot, generation)

    private fun ensure(slot: Int): ExoPlayer? {
        val runtime = runtimes[slot]
        runtime.player?.let { return it }
        if (!cacheAcquired) {
            playbackCacheConfig.ensureConfigured()
            val cache = try {
                ExoSourceManager.acquireCacheSingleInstance(appContext, null)
            } catch (_: Exception) {
                null
            } ?: return null
            cacheAcquired = true
            holdingCache = true
            sharedCache = cache
        }
        val cache = sharedCache ?: return null
        return try {
            val headers = MediaHeaders.forAttempt(0)
            val upstream = DefaultHttpDataSource.Factory()
                .setUserAgent(headers["User-Agent"] ?: MediaHeaders.USER_AGENT)
                .setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(8_000)
                .setReadTimeoutMs(8_000)
                .setDefaultRequestProperties(
                    headers.filterKeys { key -> !key.equals("User-Agent", ignoreCase = true) },
                )
            val source = CacheDataSource.Factory()
                .setCache(cache)
                .setUpstreamDataSourceFactory(upstream)
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
            val created = ExoPlayer.Builder(appContext)
                .setMediaSourceFactory(DefaultMediaSourceFactory(source))
                .setLoadControl(runtime.loadControl)
                .setHandleAudioBecomingNoisy(false)
                .build()
            created.setAudioAttributes(audioAttributes(), false)
            created.volume = 0f
            created.playWhenReady = false
            val texture = SurfaceTexture(false)
            val surface = Surface(texture)
            runtime.dummyTexture = texture
            runtime.dummySurface = surface
            created.setVideoSurface(surface)
            created.addListener(runtime.callbacks)
            runtime.player = created
            created
        } catch (_: Exception) {
            release()
            null
        }
    }

    private fun audioAttributes(): AudioAttributes {
        return AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()
    }

    private fun releaseWrapper(runtime: Runtime) {
        runtime.player?.clearVideoSurface()
        runtime.wrapper?.release()
        runtime.wrapper = null
    }

    private inner class Runtime(val id: Int) {
        val loadControl = GatedLoadControl()
        var player: ExoPlayer? = null
        var dummyTexture: SurfaceTexture? = null
        var dummySurface: Surface? = null
        var wrapper: Surface? = null
        var generation: Int = -1
        var url: String? = null
        var mediaReady: Boolean = false
        var visible: Boolean = false
        val gate = XUiGate()
        val callbacks = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                val generationNow = generation
                if (generationNow < 0) return
                if (playbackState == Player.STATE_READY) onPrepared?.invoke(id, generationNow)
                val currentUrl = url
                if (visible && currentUrl != null) {
                    val playWhenReady = player?.playWhenReady == true
                    if (PikPakPlayback.isStreamUrl(currentUrl)) {
                        val hub = PikPakHub.get(appContext)
                        when (playbackState) {
                            Player.STATE_BUFFERING -> hub.markWaiting(currentUrl)
                            Player.STATE_READY -> if (playWhenReady) hub.markPlaying(currentUrl) else hub.markWaiting(currentUrl)
                        }
                    } else if (TelegramPlayback.isStreamUrl(currentUrl)) {
                        val client = TelegramClient.get(appContext)
                        when (playbackState) {
                            Player.STATE_BUFFERING -> client.warmWaiting(currentUrl)
                            Player.STATE_READY -> if (playWhenReady) client.warmPlaying(currentUrl) else client.warmWaiting(currentUrl)
                        }
                    }
                }
                gate.onPlayback(phase(playbackState), player?.playWhenReady == true)
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                val currentUrl = url
                if (visible && playWhenReady && currentUrl != null) {
                    if (PikPakPlayback.isStreamUrl(currentUrl)) {
                        PikPakHub.get(appContext).markPlaying(currentUrl)
                    } else if (TelegramPlayback.isStreamUrl(currentUrl)) {
                        TelegramClient.get(appContext).warmPlaying(currentUrl)
                    }
                }
                gate.onPlayWhenReady(
                    playWhenReady,
                    phase(player?.playbackState ?: Player.STATE_IDLE),
                    reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS,
                )
            }

            override fun onRenderedFirstFrame() {
                // A warm player renders its first frame to the dummy surface
                // before promotion. Only a frame on a bound holder surface is
                // the visible handoff, otherwise the cover hides one frame early.
                if (this@Runtime.wrapper != null) gate.onRenderedFirstFrame()
            }

            @Suppress("DEPRECATION")
            override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) {
                if (videoSize.width <= 0 || videoSize.height <= 0) return
                gate.listener?.onVideoSize(videoSize.width, videoSize.height, videoSize.unappliedRotationDegrees)
            }

            override fun onPlayerError(error: PlaybackException) {
                PlaybackDebug.note("error", "where" to "x-slot", "code" to error.errorCodeName)
                val generationNow = generation
                gate.listener?.onError()
                if (generationNow >= 0) onFailed?.invoke(id, generationNow)
            }
        }
    }

    private inner class Bound(override val slot: Int, override val generation: Int) : XBoundPlayback {
        private fun runtime(): Runtime? {
            val runtime = runtimes.getOrNull(slot) ?: return null
            if (runtime.generation != generation || !runtime.mediaReady) return null
            return runtime
        }

        override fun matches(url: String?): Boolean {
            val runtime = runtime() ?: return false
            return url != null && runtime.url == url
        }

        override fun attach(surface: Surface, listener: XPlaybackListener) {
            val runtime = runtime() ?: return
            runtime.wrapper?.release()
            runtime.wrapper = surface
            val player = runtime.player
            runtime.gate.resetRendered()
            player?.setVideoSurface(surface)
            runtime.gate.attach(
                listener,
                phase(player?.playbackState ?: Player.STATE_IDLE),
                player?.playWhenReady == true,
            )
        }

        override fun detach() {
            val runtime = runtimes.getOrNull(slot) ?: return
            if (runtime.generation != generation) return
            runtime.gate.detach()
            runtime.player?.clearVideoSurface()
            runtime.wrapper?.release()
            runtime.wrapper = null
            runtime.gate.resetRendered()
            val dummy = runtime.dummySurface
            if (dummy != null && runtime.mediaReady) runtime.player?.setVideoSurface(dummy)
        }

        override fun setSound(play: Boolean, volume: Float) {
            val active = runtime() ?: return
            val player = active.player ?: return
            val loud = if (play && volume > 0f) volume else 0f
            player.volume = loud
            player.playWhenReady = play
            val url = active.url
            if (url == null) return
            when {
                PikPakPlayback.isStreamUrl(url) -> {
                    val hub = PikPakHub.get(appContext)
                    if (play) {
                        hub.activate(url)
                        if (player.playbackState == Player.STATE_READY) {
                            hub.markPlaying(url)
                        } else {
                            hub.markWaiting(url)
                        }
                    } else {
                        hub.markPaused(url)
                    }
                }
                TelegramPlayback.isStreamUrl(url) -> {
                    val client = TelegramClient.get(appContext)
                    if (play) {
                        client.warmActivate(url)
                        if (player.playbackState == Player.STATE_READY) {
                            client.warmPlaying(url)
                        } else {
                            client.warmWaiting(url)
                        }
                    } else {
                        client.warmPaused(url)
                    }
                }
            }
        }

        override fun pause() {
            setSound(play = false, volume = 0f)
        }

        override fun resume() {
            val player = runtime()?.player ?: return
            setSound(play = true, volume = if (player.volume > 0f) player.volume else 1f)
        }

        override fun seekTo(ms: Long) {
            runtime()?.player?.seekTo(ms.coerceAtLeast(0L))
        }

        override fun setSpeed(speed: Float) {
            runtime()?.player?.setPlaybackSpeed(speed)
        }

        override fun setLoop(loop: Boolean) {
            runtime()?.player?.repeatMode = if (loop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        }

        override fun position(): Long = runtime()?.player?.currentPosition ?: 0L

        override fun duration(): Long {
            val value = runtime()?.player?.duration ?: 0L
            return if (value > 0L) value else 0L
        }

        override fun isPlaying(): Boolean {
            val player = runtime()?.player ?: return false
            return player.playWhenReady && player.playbackState == Player.STATE_READY
        }

        override fun isPaused(): Boolean {
            val player = runtime()?.player ?: return false
            return !player.playWhenReady && player.playbackState == Player.STATE_READY
        }

        override fun isEnded(): Boolean = runtime()?.player?.playbackState == Player.STATE_ENDED

        override fun isBuffering(): Boolean = runtime()?.player?.playbackState == Player.STATE_BUFFERING

        override fun hasRenderedFrame(): Boolean = runtime()?.gate?.rendered == true

        override fun bufferedPosition(): Long = runtime()?.player?.bufferedPosition ?: 0L
    }

    private fun phase(playbackState: Int): XPlayPhase {
        return when (playbackState) {
            Player.STATE_BUFFERING -> XPlayPhase.BUFFERING
            Player.STATE_READY -> XPlayPhase.READY
            Player.STATE_ENDED -> XPlayPhase.ENDED
            else -> XPlayPhase.IDLE
        }
    }

    private var sharedCache: androidx.media3.datasource.cache.Cache? = null
}

@OptIn(UnstableApi::class)
private class GatedLoadControl : DefaultLoadControl(
    DefaultAllocator(true, C.DEFAULT_BUFFER_SEGMENT_SIZE),
    MIN_BUFFER_MS,
    MIN_BUFFER_MS,
    MAX_BUFFER_MS,
    MAX_BUFFER_MS,
    PLAYBACK_MS,
    PLAYBACK_MS,
    REBUFFER_MS,
    REBUFFER_MS,
    TARGET_BYTES,
    false,
    false,
    0,
    false,
) {
    @Volatile
    var hold: Boolean = false

    override fun shouldContinueLoading(parameters: LoadControl.Parameters): Boolean {
        if (hold) return false
        return super.shouldContinueLoading(parameters)
    }

    private companion object {
        const val MIN_BUFFER_MS = 1_500
        const val MAX_BUFFER_MS = 10_000
        // Pre-warmed slots should start as soon as a small first GOP is ready.
        const val PLAYBACK_MS = 250
        const val REBUFFER_MS = 800
        const val TARGET_BYTES = 16 * 1024 * 1024
    }
}

package com.holyvideo.app.cms

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.drm.DefaultDrmSessionManager
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import com.holyvideo.app.catalog.PlayerSettings

/**
 * One ExoPlayer that is not the process-wide GSY manager.
 * Referer starts empty, then the API origin, then the play-address origin.
 */
@OptIn(UnstableApi::class)
class CmsExoPlayback(
    context: Context,
    private val heads: CmsHeadReader = RustlsHeadReader(),
) {
    private val appContext = context.applicationContext
    val player: ExoPlayer = ExoPlayer.Builder(appContext).build()
    var released: Boolean = false
        private set
    private var step = CmsRefererStep.None
    private var opening = CmsPlaybackOpening(CmsRefererStep.None, "", attachOrigin = false)
    private var url = ""
    private var apiOrigin = ""
    private var startMs = 0L
    private var failed = false
    private var decrypt: CmsPlayDecrypt? = null
    private var drmManager: DefaultDrmSessionManager? = null

    fun apply(settings: PlayerSettings) {
        if (released) return
        player.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .build(),
            settings.releaseOnAudioFocusLoss,
        )
        player.repeatMode = if (settings.loop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        player.setPlaybackSpeed(settings.speed)
    }

    fun open(target: String, origin: String, positionMs: Long, decrypt: CmsPlayDecrypt? = null) {
        open(target, CmsPlaybackOpening(CmsRefererStep.None, origin, attachOrigin = false), positionMs, decrypt)
    }

    /** [opening] decides the first request. A later failure still walks the Referer ladder from there. */
    fun open(
        target: String,
        opening: CmsPlaybackOpening,
        positionMs: Long,
        decrypt: CmsPlayDecrypt? = null,
    ) {
        if (released) return
        url = target
        this.opening = opening
        apiOrigin = opening.origin
        startMs = positionMs
        step = opening.step
        failed = false
        this.decrypt = decrypt?.takeIf { it.isMp4Cenc && it.key.size == 16 }
        prepare(step, positionMs)
    }

    fun retry() {
        if (released || url.isBlank()) return
        failed = false
        step = opening.step
        prepare(step, player.currentPosition.coerceAtLeast(startMs))
    }

    fun onPlaybackError(): String? {
        if (released || failed) return "播不了这一集。可以换线路或重试。"
        val next = CmsReferer.next(step, apiOrigin, url)
        if (next == null) {
            failed = true
            return "播不了这一集。可以换线路或重试。"
        }
        step = next
        prepare(step, player.currentPosition.coerceAtLeast(0L))
        return null
    }

    fun setSpeed(speed: Float) {
        if (!released) player.setPlaybackSpeed(speed)
    }

    fun seekTo(positionMs: Long) {
        if (!released) player.seekTo(positionMs.coerceAtLeast(0L))
    }

    fun play() {
        if (!released) player.play()
    }

    fun pause() {
        if (!released) player.pause()
    }

    fun position(): Long = if (released) 0L else player.currentPosition.coerceAtLeast(0L)

    fun setMuted(muted: Boolean) {
        if (!released) player.volume = if (muted) 0f else 1f
    }

    fun videoHeight(): Int = if (released) 0 else player.videoSize.height.coerceAtLeast(0)

    fun window(): CmsPlaybackWindow {
        if (released) return CmsScrubber.playbackWindow(0L, seekable = false, live = false)
        val timeline = player.currentTimeline
        if (timeline.isEmpty) return CmsScrubber.playbackWindow(0L, seekable = false, live = false)
        val index = player.currentMediaItemIndex.coerceAtLeast(0)
        if (index >= timeline.windowCount) return CmsScrubber.playbackWindow(0L, seekable = false, live = false)
        val window = Timeline.Window()
        timeline.getWindow(index, window)
        return CmsScrubber.playbackWindow(window.durationMs, window.isSeekable, window.isLive)
    }

    fun videoHeights(): List<Int> {
        if (released) return emptyList()
        val found = ArrayList<Int>()
        for (group in player.currentTracks.groups) {
            if (group.type != C.TRACK_TYPE_VIDEO) continue
            for (index in 0 until group.length) {
                if (!group.isTrackSupported(index)) continue
                val height = group.getTrackFormat(index).height
                if (height > 0) found.add(height)
            }
        }
        return found
    }

    /** Locks the picture to the real frame height. Width stays free. */
    fun selectHeight(height: Int) {
        if (released || height <= 0) return
        player.trackSelectionParameters = CmsQualityConstraints.locked(
            player.trackSelectionParameters,
            height,
        )
    }

    /** Clears both the maximum and the minimum video size. */
    fun selectAuto() {
        if (released) return
        player.trackSelectionParameters = CmsQualityConstraints.automatic(player.trackSelectionParameters)
    }

    fun tracksSettled(): Boolean {
        if (released) return true
        val state = player.playbackState
        return state == Player.STATE_READY || state == Player.STATE_ENDED
    }

    fun release() {
        if (released) return
        released = true
        releaseDrm()
        player.release()
    }

    private fun releaseDrm() {
        val current = drmManager ?: return
        drmManager = null
        runCatching { current.release() }
    }

    private fun prepare(current: CmsRefererStep, positionMs: Long) {
        releaseDrm()
        val headers = LinkedHashMap(CmsReferer.headers(current, apiOrigin, url, opening.attachOrigin))
        fun mergeExtra(extra: Map<String, String>) {
            extra.forEach { (key, value) ->
                if (key.equals("User-Agent", true) || key.equals("Range", true) || key.equals("Host", true)) return@forEach
                if (value.isBlank()) return@forEach
                if ((key.equals("Referer", true) || key.equals("Origin", true)) && CmsHeaderPolicy.forbidden(value)) return@forEach
                headers[key] = value
            }
        }
        mergeExtra(CmsPlayHeaders.extra(url))
        mergeExtra(com.holyvideo.app.park.ParkPlayback.extraHeaders(url))
        val kind = resolveKind(url, headers)
        if (kind == CmsMediaKind.Unknown) {
            failed = true
            throw CmsError.NoPlayable("认不出这个地址。可以换线路。")
        }
        // One factory, so the playlist, every segment and the key all reuse these headers.
        // Plugin playback can read through the site's browser stack when this client is rejected.
        // The page stays blank, so a site script that navigates away never runs here.
        val browser = if (
            opening.attachOrigin &&
            opening.origin.startsWith("https://") &&
            !CmsHeaderPolicy.forbidden(opening.origin)
        ) {
            WebViewMediaFetch.forOrigin(appContext, opening.origin)
        } else {
            null
        }
        val factory = CmsHttpDataSourceFactory(headers, browser)
        val item = cmsMediaItem(url, decrypt)
        val drm = decrypt?.let { runCatching { CmsClearKey.sessionManager(it) }.getOrNull() }
        if (drm != null) {
            drm.prepare()
            drmManager = drm
        }
        val source: MediaSource = when (kind) {
            CmsMediaKind.Hls -> {
                val hls = HlsMediaSource.Factory(factory)
                if (drm != null) hls.setDrmSessionManagerProvider { drm }
                hls.createMediaSource(item)
            }
            CmsMediaKind.Progressive -> {
                val progressive = ProgressiveMediaSource.Factory(factory)
                if (drm != null) progressive.setDrmSessionManagerProvider { drm }
                progressive.createMediaSource(item)
            }
            CmsMediaKind.Unknown -> throw CmsError.NoPlayable("认不出这个地址。可以换线路。")
        }
        player.setMediaSource(source)
        player.prepare()
        if (positionMs > 0L) player.seekTo(positionMs)
        player.playWhenReady = true
    }

    private fun resolveKind(target: String, headers: Map<String, String>): CmsMediaKind {
        val direct = CmsContentSniffer.classify(target)
        if (direct != CmsMediaKind.Unknown) return direct
        val head = try {
            heads.read(target, headers)
        } catch (error: Exception) {
            throw CmsError.from(error)
        }
        return CmsContentSniffer.classify(target, head)
    }

    companion object {
        fun onCellular(context: Context): Boolean {
            val manager = context.getSystemService(ConnectivityManager::class.java) ?: return false
            val network = manager.activeNetwork ?: return false
            val caps = manager.getNetworkCapabilities(network) ?: return false
            return caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) &&
                !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
        }
    }
}

@OptIn(UnstableApi::class)
object CmsQualityConstraints {
    /** min height = max height = [height]. Width stays 0 … max. */
    fun locked(existing: TrackSelectionParameters, height: Int): TrackSelectionParameters {
        return existing.buildUpon()
            .setMaxVideoSize(Int.MAX_VALUE, height)
            .setMinVideoSize(0, height)
            .build()
    }

    /**
     * [TrackSelectionParameters.Builder.clearVideoSizeConstraints] only restores the max.
     * The minimum has to be cleared on its own.
     */
    fun automatic(existing: TrackSelectionParameters): TrackSelectionParameters {
        return existing.buildUpon()
            .clearVideoSizeConstraints()
            .setMinVideoSize(0, 0)
            .build()
    }
}

@OptIn(UnstableApi::class)
fun cmsPlayerListener(
    onReady: () -> Unit,
    onBuffering: () -> Unit,
    onPlaying: (Boolean) -> Unit,
    onError: (PlaybackException) -> Unit,
    onTimeline: () -> Unit = {},
    onEnded: () -> Unit = {},
): Player.Listener = object : Player.Listener {
    override fun onPlaybackStateChanged(playbackState: Int) {
        when (playbackState) {
            Player.STATE_BUFFERING -> onBuffering()
            Player.STATE_READY -> {
                onTimeline()
                onReady()
            }
            Player.STATE_ENDED -> onEnded()
        }
    }

    override fun onTimelineChanged(timeline: Timeline, reason: Int) {
        onTimeline()
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        onPlaying(isPlaying)
    }

    override fun onPlayerError(error: PlaybackException) {
        onError(error)
    }
}

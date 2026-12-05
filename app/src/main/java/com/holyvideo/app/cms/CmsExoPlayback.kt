package com.holyvideo.app.cms

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.ExoPlayer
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
    private var opening = CmsPlaybackOpening(CmsRefererStep.None, "", attachOrigin = false, plugin = false)
    private var url = ""
    private var apiOrigin = ""
    private var startMs = 0L
    private var failed = false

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

    fun open(target: String, origin: String, positionMs: Long) {
        open(target, CmsPlaybackOpening(CmsRefererStep.None, origin, attachOrigin = false, plugin = false), positionMs)
    }

    /** [opening] decides the first request. A later failure still walks the Referer ladder from there. */
    fun open(target: String, opening: CmsPlaybackOpening, positionMs: Long) {
        if (released) return
        url = target
        this.opening = opening
        apiOrigin = opening.origin
        startMs = positionMs
        step = opening.step
        failed = false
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
        player.release()
    }

    private fun prepare(current: CmsRefererStep, positionMs: Long) {
        val headers = CmsReferer.headers(current, apiOrigin, url, opening.attachOrigin)
        // 清单、分片、密钥共用同一个工厂和同一套头。插件源走 OkHttp
        // （Android 系统 TLS + ALPN 协商 HTTP/2），且不在 UI 线程做嗅探；
        // CMS、PikPak、Telegram、X 一律保持原有的 rustls 路径与嗅探逻辑。
        val factory: DataSource.Factory = if (opening.plugin) {
            PluginHttpDataSourceFactory(headers)
        } else {
            CmsHttpDataSourceFactory(headers)
        }
        val kind = if (opening.plugin) {
            resolvePluginKind(url)
        } else {
            resolveKind(url, headers)
        }
        if (kind == CmsMediaKind.Unknown) {
            failed = true
            throw CmsError.NoPlayable("认不出这个地址。可以换线路。")
        }
        val item = cmsMediaItem(url)
        val source: MediaSource = when (kind) {
            CmsMediaKind.Hls -> HlsMediaSource.Factory(factory).createMediaSource(item)
            CmsMediaKind.Progressive -> ProgressiveMediaSource.Factory(factory).createMediaSource(item)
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

    /**
     * 插件源不在 prepare() 里发嗅探请求。prepare() 在 UI 线程执行，一次带
     * 连接/读取超时的阻塞请求会卡住主线程；而且额外一次探测同样可能被 CDN
     * 拒绝。地址能从后缀判断就直接判断，判断不出时按 HLS 处理，由
     * HlsMediaSource 在播放器线程用同一条取流通道拉清单。
     */
    private fun resolvePluginKind(target: String): CmsMediaKind {
        val direct = CmsContentSniffer.classify(target)
        if (direct != CmsMediaKind.Unknown) return direct
        Log.w(PLUGIN_WIRE_TAG, "播放地址没有扩展名，按 HLS 处理: ${Uri.parse(target).host}")
        return CmsMediaKind.Hls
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
): Player.Listener = object : Player.Listener {
    override fun onPlaybackStateChanged(playbackState: Int) {
        when (playbackState) {
            Player.STATE_BUFFERING -> onBuffering()
            Player.STATE_READY -> {
                onTimeline()
                onReady()
            }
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

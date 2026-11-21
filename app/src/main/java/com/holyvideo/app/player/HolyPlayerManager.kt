package com.holyvideo.app.player

import android.content.Context
import android.os.Message
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.video.VideoRendererEventListener
import com.holyvideo.app.telegram.TelegramStartGate
import com.holyvideo.app.telegram.TelegramTapTrace
import com.shuyu.gsyvideoplayer.cache.ICacheManager
import com.shuyu.gsyvideoplayer.model.GSYModel
import com.shuyu.gsyvideoplayer.model.VideoOptionModel
import tv.danmaku.ijk.media.exo2.Exo2PlayerManager
import tv.danmaku.ijk.media.exo2.IjkExo2MediaPlayer
import java.util.ArrayList

/**
 * GSY builds a new ExoPlayer in prepare and, unless a LoadControl is already
 * set, uses Media3's no-arg control: 1000ms before the first frame is allowed.
 * Telegram streams set the official non-story start gate here, and a renderer
 * factory that records the real onRenderedFirstFrame. X leaves both unset.
 */
@OptIn(UnstableApi::class)
class HolyPlayerManager : Exo2PlayerManager() {
    private var traceGen = 0L

    override fun initVideoPlayer(
        context: Context,
        message: Message,
        optionModelList: List<VideoOptionModel>,
        cacheManager: ICacheManager,
    ) {
        super.initVideoPlayer(context, message, optionModelList, cacheManager)
        val url = (message.obj as? GSYModel)?.url.orEmpty()
        if (!TelegramStartGate.appliesTo(url)) return
        val player = mediaPlayer as? IjkExo2MediaPlayer ?: return
        traceGen = TelegramTapTrace.current()
        player.setLoadControl(telegramLoadControl())
        player.setRendererFactory(TelegramFrameRenderers(context.applicationContext, traceGen))
    }

    private fun telegramLoadControl(): DefaultLoadControl {
        return DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                DefaultLoadControl.DEFAULT_MIN_BUFFER_MS,
                DefaultLoadControl.DEFAULT_MAX_BUFFER_MS,
                TelegramStartGate.PLAYBACK_MS,
                TelegramStartGate.REBUFFER_MS,
            )
            .build()
    }
}

@OptIn(UnstableApi::class)
private class TelegramFrameRenderers(
    context: Context,
    private val generation: Long,
) : DefaultRenderersFactory(context) {
    init {
        setExtensionRendererMode(EXTENSION_RENDERER_MODE_PREFER)
    }

    override fun buildVideoRenderers(
        context: Context,
        extensionRendererMode: Int,
        mediaCodecSelector: MediaCodecSelector,
        enableDecoderFallback: Boolean,
        eventHandler: android.os.Handler,
        eventListener: VideoRendererEventListener,
        allowedVideoJoiningTimeMs: Long,
        out: ArrayList<Renderer>,
    ) {
        val events = object : VideoRendererEventListener by eventListener {
            override fun onVideoEnabled(counters: androidx.media3.exoplayer.DecoderCounters) {
                eventListener.onVideoEnabled(counters)
                TelegramTapTrace.mark(TelegramTapTrace.DECODE, generation)
            }

            override fun onRenderedFirstFrame(output: Any, renderTimeMs: Long) {
                eventListener.onRenderedFirstFrame(output, renderTimeMs)
                TelegramTapTrace.mark(TelegramTapTrace.FRAME, generation)
            }
        }
        super.buildVideoRenderers(
            context,
            extensionRendererMode,
            mediaCodecSelector,
            enableDecoderFallback,
            eventHandler,
            events,
            allowedVideoJoiningTimeMs,
            out,
        )
    }
}

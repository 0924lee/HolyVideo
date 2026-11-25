package com.holyvideo.app.player

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSink
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.extractor.DefaultExtractorsFactory
import com.holyvideo.app.pikpak.PikPakPlayback
import com.holyvideo.app.pikpak.PikPakStreamSource
import com.holyvideo.app.telegram.TelegramPlayback
import com.holyvideo.app.telegram.TelegramStreamSource
import tv.danmaku.ijk.media.exo2.ExoMediaSourceInterceptListener
import java.io.File

object MediaHeaders {
    const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.6778.200 Mobile Safari/537.36"

    fun forAttempt(attempt: Int): HashMap<String, String> {
        val headers = linkedMapOf("User-Agent" to USER_AGENT)
        if (attempt == 0) {
            headers["Referer"] = "https://x.com/"
            headers["Origin"] = "https://x.com"
        }
        return HashMap(headers)
    }
}

@OptIn(UnstableApi::class)
object TwimgHttpFactory : ExoMediaSourceInterceptListener {
    override fun getMediaSource(
        dataSource: String?,
        preview: Boolean,
        cacheEnable: Boolean,
        isLooping: Boolean,
        cacheDir: File?,
    ): MediaSource? {
        val url = dataSource ?: return null
        val item = MediaItem.fromUri(Uri.parse(url))
        if (PikPakPlayback.isStreamUrl(url)) {
            val context = PikPakStreamSource.appContext ?: return null
            return ProgressiveMediaSource.Factory(PikPakStreamSource.Factory(context), DefaultExtractorsFactory())
                .createMediaSource(item)
        }
        if (!TelegramPlayback.isStreamUrl(url)) return null
        return ProgressiveMediaSource.Factory(TelegramStreamSource.Factory(), DefaultExtractorsFactory())
            .createMediaSource(item)
    }

    override fun getHttpDataSourceFactory(
        userAgent: String?,
        listener: TransferListener?,
        connectTimeoutMillis: Int,
        readTimeoutMillis: Int,
        mapHeadData: MutableMap<String, String>?,
        allowCrossProtocolRedirects: Boolean,
    ): DataSource.Factory {
        val source = mapHeadData.orEmpty()
        val agent = source["User-Agent"] ?: userAgent ?: MediaHeaders.USER_AGENT
        val requestHeaders = source.filterKeys { key ->
            !key.equals("User-Agent", ignoreCase = true) && key != "allowCrossProtocolRedirects"
        }
        return DefaultHttpDataSource.Factory()
            .setUserAgent(agent)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(connectTimeoutMillis.coerceAtLeast(12_000))
            .setReadTimeoutMs(readTimeoutMillis.coerceAtLeast(20_000))
            .setDefaultRequestProperties(requestHeaders)
            .apply {
                if (listener != null) setTransferListener(listener)
            }
    }

    override fun cacheWriteDataSinkFactory(cachePath: String?, url: String?): DataSink.Factory? = null
}

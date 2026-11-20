package com.holyvideo.app.player

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSink
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.source.MediaSource
import com.holyvideo.app.youtube.YoutubeMedia
import com.holyvideo.app.youtube.YoutubeStage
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
        val token = YoutubeStage.tokenFor(dataSource) ?: return null
        return YoutubeMedia.source(token)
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

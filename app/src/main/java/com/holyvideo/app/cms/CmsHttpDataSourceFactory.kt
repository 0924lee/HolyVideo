package com.holyvideo.app.cms

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.DataSource
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

@OptIn(UnstableApi::class)
class CmsHttpDataSourceFactory(
    private val headers: Map<String, String>,
) : DataSource.Factory {
    override fun createDataSource(): DataSource {
        val safe = CmsHeaderPolicy.sanitize(headers)
        return DefaultHttpDataSource.Factory()
            .setUserAgent(CmsHeaderPolicy.USER_AGENT)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(12_000)
            .setReadTimeoutMs(20_000)
            .setDefaultRequestProperties(safe)
            .createDataSource()
    }
}

fun interface CmsHeadReader {
    fun read(url: String, headers: Map<String, String>): ByteArray
}

class OkHttpHeadReader(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .followRedirects(true)
        .followSslRedirects(true)
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .callTimeout(8, TimeUnit.SECONDS)
        .build(),
) : CmsHeadReader {
    override fun read(url: String, headers: Map<String, String>): ByteArray {
        val safe = CmsHeaderPolicy.sanitize(headers)
        val builder = Request.Builder().url(url).header("Range", "bytes=0-511")
        builder.header("User-Agent", CmsHeaderPolicy.USER_AGENT)
        safe.forEach { (key, value) -> builder.header(key, value) }
        client.newCall(builder.build()).execute().use { response ->
            if (response.code !in 200..299 && response.code != 206) throw CmsError.Http(response.code)
            val stream = response.body?.byteStream() ?: return ByteArray(0)
            val buffer = ByteArray(512)
            val read = stream.use { it.read(buffer) }
            if (read <= 0) return ByteArray(0)
            return buffer.copyOf(read)
        }
    }
}

@OptIn(UnstableApi::class)
fun cmsMediaItem(url: String): MediaItem = MediaItem.fromUri(Uri.parse(url))

package com.holyvideo.app.plugin

import android.content.Context
import coil3.ImageLoader
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okio.Buffer
import okio.Path.Companion.toOkioPath

object PluginCoverImages {
    @Volatile private var loader: ImageLoader? = null

    fun loader(context: Context): ImageLoader {
        loader?.let { return it }
        return synchronized(this) {
            loader ?: ImageLoader.Builder(context.applicationContext)
                .components { add(PluginCoverFetcher.Factory()) }
                .diskCache {
                    val directory = File(context.applicationContext.cacheDir, "plugin-covers").toOkioPath()
                    coil3.disk.DiskCache.Builder()
                        .directory(directory)
                        .maxSizeBytes(64L * 1024 * 1024)
                        .build()
                }
                .build()
                .also { loader = it }
        }
    }
}

private class PluginCoverFetcher(
    private val model: PluginCoverModel,
    private val options: Options,
) : Fetcher {
    override suspend fun fetch(): SourceFetchResult? {
        if (!PluginCover.allowed(model.url)) return null
        val key = PluginCover.cacheKey(model.catalogId, model.url, model.generation)
        val bytes = PluginCoverFlight.share(key) {
            withContext(Dispatchers.IO) {
                val response = PluginCoverBridge.wire.exchange(
                    PluginHttpRequest(model.url, "GET", emptyMap(), ByteArray(0), PluginHost.DEFAULT_TIMEOUT),
                )
                if (!response.ok || response.body.isEmpty()) return@withContext null
                val spec = PluginCoverBridge.spec(model.catalogId)
                PluginCover.reveal(response.body, spec)
            }
        } ?: return null
        return SourceFetchResult(
            source = ImageSource(Buffer().write(bytes), options.fileSystem),
            mimeType = null,
            dataSource = DataSource.NETWORK,
        )
    }

    class Factory : Fetcher.Factory<PluginCoverModel> {
        override fun create(data: PluginCoverModel, options: Options, imageLoader: ImageLoader): Fetcher {
            return PluginCoverFetcher(data, options)
        }
    }
}

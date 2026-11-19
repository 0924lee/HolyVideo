package com.holyvideo.app.player

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import tv.danmaku.ijk.media.exo2.ExoSourceManager
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * Pulls the first chunk of the next clip into the same Media3 cache GSY uses,
 * so the following swipe can start without downloading the whole file.
 */
@OptIn(UnstableApi::class)
class NeighborPreloader(context: Context) {
    private val appContext = context.applicationContext
    private val generation = AtomicInteger(0)
    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "holyvideo-preload").apply { isDaemon = true }
    }

    fun preload(urls: List<String>, headers: Map<String, String>) {
        val ticket = generation.incrementAndGet()
        val targets = urls.filter { it.startsWith("http://") || it.startsWith("https://") }.distinct()
        if (targets.isEmpty()) return
        executor.execute {
            for (url in targets) {
                if (ticket != generation.get()) return@execute
                try {
                    prefetch(url, headers, ticket)
                } catch (_: Exception) {
                    // A bad neighbor must not affect the clip that is already playing.
                }
            }
        }
    }

    private fun prefetch(url: String, headers: Map<String, String>, ticket: Int) {
        val cache = try {
            ExoSourceManager.acquireCacheSingleInstance(appContext, null)
        } catch (_: Exception) {
            null
        } ?: return
        try {
            if (ticket != generation.get()) return
            val agent = headers["User-Agent"] ?: MediaHeaders.USER_AGENT
            val requestHeaders = headers.filterKeys { key ->
                !key.equals("User-Agent", ignoreCase = true) && key != "allowCrossProtocolRedirects"
            }
            val upstream = DefaultHttpDataSource.Factory()
                .setUserAgent(agent)
                .setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(8_000)
                .setReadTimeoutMs(8_000)
                .setDefaultRequestProperties(requestHeaders)
            val source = CacheDataSource.Factory()
                .setCache(cache)
                .setUpstreamDataSourceFactory(upstream)
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
                .createDataSource()
            val spec = DataSpec.Builder()
                .setUri(Uri.parse(url))
                .setPosition(0)
                .setLength(PRELOAD_BYTES)
                .build()
            CacheWriter(source, spec, null) { _, _, _ ->
                if (ticket != generation.get()) throw InterruptedException("cancelled")
            }.cache()
        } finally {
            try {
                ExoSourceManager.releaseCacheSingleInstance(appContext, null)
            } catch (_: Exception) {
                // The playback cache stays owned by the active player.
            }
        }
    }

    companion object {
        private const val PRELOAD_BYTES = 768L * 1024L
    }
}

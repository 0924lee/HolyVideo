package com.holyvideo.app.player

import android.content.Context
import com.shuyu.gsyvideoplayer.cache.CacheFactory
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import tv.danmaku.ijk.media.exo2.ExoPlayerCacheManager
import tv.danmaku.ijk.media.exo2.ExoSourceManager
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Holds the DataStore cache-limit read until it is applied to ExoSourceManager.
 *
 * `ExoSourceManager.setCacheMaxSize` throws once any cache exists, so every first cache path
 * waits for the value and applies it under one lock. The DataStore read itself is not on the
 * main thread; if a player reaches the cache before it finishes, that player's loader waits.
 */
internal class PlaybackCacheConfig(
    private val applySize: (Long) -> Unit = { ExoSourceManager.setCacheMaxSize(it) },
) {
    private val loaded = CompletableDeferred<Long>()
    private val lock = Any()
    private val configured = AtomicBoolean(false)

    fun provide(bytes: Long) {
        loaded.complete(bytes)
        runCatching {
            synchronized(lock) {
                if (configured.compareAndSet(false, true)) {
                    runCatching { applySize(bytes) }
                }
            }
        }
    }

    fun ensureConfigured() {
        if (configured.get()) return
        val bytes = runBlocking { loaded.await() }
        synchronized(lock) {
            if (configured.compareAndSet(false, true)) {
                // If a cache was created through an unwrapped path, match the old startup
                // behaviour: ignore setCacheMaxSize's IllegalStateException and keep playing.
                runCatching { applySize(bytes) }
            }
        }
    }
}

internal val playbackCacheConfig = PlaybackCacheConfig()

/**
 * GSY cache manager entry point. Cache creation happens from doCacheLogic/cachePreview/clearCache,
 * so waiting here guarantees the configured limit is applied before ExoSourceManager builds the
 * first SimpleCache, not merely at some point during Application.onCreate.
 */
internal class SafeExoPlayerCacheManager : ExoPlayerCacheManager() {
    override fun doCacheLogic(
        context: Context,
        player: tv.danmaku.ijk.media.player.IMediaPlayer,
        url: String,
        headers: Map<String, String>,
        cacheDir: File?,
    ) {
        playbackCacheConfig.ensureConfigured()
        super.doCacheLogic(context, player, url, headers, cacheDir)
    }

    override fun clearCache(context: Context, cacheDir: File?, url: String?) {
        playbackCacheConfig.ensureConfigured()
        super.clearCache(context, cacheDir, url)
    }

    override fun cachePreview(context: Context, cacheDir: File?, url: String?): Boolean {
        playbackCacheConfig.ensureConfigured()
        return super.cachePreview(context, cacheDir, url)
    }
}

internal fun installSafeExoCacheManager() {
    CacheFactory.setCacheManager(SafeExoPlayerCacheManager::class.java)
}

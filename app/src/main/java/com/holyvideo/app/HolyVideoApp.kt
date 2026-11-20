package com.holyvideo.app

import android.app.Application
import com.shuyu.gsyvideoplayer.cache.CacheFactory
import com.shuyu.gsyvideoplayer.player.PlayerFactory
import com.shuyu.gsyvideoplayer.utils.Debuger
import com.shuyu.gsyvideoplayer.utils.GSYVideoType
import com.holyvideo.app.catalog.PlayerSettings
import com.holyvideo.app.data.LibraryRepository
import com.holyvideo.app.data.SettingsStore
import com.holyvideo.app.player.NeighborPreloader
import com.holyvideo.app.player.TwimgHttpFactory
import com.holyvideo.app.youtube.YoutubeEngine
import com.holyvideo.app.youtube.YoutubeMedia
import com.holyvideo.app.youtube.YoutubeSession
import com.holyvideo.app.youtube.YoutubeSessionStore
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import tv.danmaku.ijk.media.exo2.Exo2PlayerManager
import tv.danmaku.ijk.media.exo2.ExoPlayerCacheManager
import tv.danmaku.ijk.media.exo2.ExoSourceManager

class HolyVideoApp : Application() {
    lateinit var settings: SettingsStore
        private set
    lateinit var repository: LibraryRepository
        private set
    lateinit var preloader: NeighborPreloader
        private set

    override fun onCreate() {
        super.onCreate()
        Debuger.disable()
        PlayerFactory.setPlayManager(Exo2PlayerManager::class.java)
        CacheFactory.setCacheManager(ExoPlayerCacheManager::class.java)
        GSYVideoType.setShowType(GSYVideoType.SCREEN_TYPE_FULL)
        GSYVideoType.setRenderType(GSYVideoType.TEXTURE)
        settings = SettingsStore(this)
        try {
            ExoSourceManager.setCacheMaxSize(savedCacheBytes())
        } catch (_: Exception) {
            // Cache was already created in this process.
        }
        ExoSourceManager.setHttpConnectTimeout(12_000)
        ExoSourceManager.setHttpReadTimeout(20_000)
        ExoSourceManager.setExoMediaSourceInterceptListener(TwimgHttpFactory)
        YoutubeMedia.install(this)
        runCatching {
            val store = YoutubeSessionStore(this)
            YoutubeSession.restore(store.load())
            YoutubeSession.restoreVisitor(store.loadVisitor())
        }
        try {
            YoutubeEngine.ensure()
        } catch (_: Exception) {
            // Playback reports a failed read instead of crashing the process.
        }
        repository = LibraryRepository(this, settings)
        preloader = NeighborPreloader(this)
        repository.start()
    }

    private fun savedCacheBytes(): Long {
        val mb = try {
            runBlocking {
                withTimeoutOrNull(1_500) { settings.cacheLimitMb() } ?: PlayerSettings.DEFAULT_CACHE_MB
            }
        } catch (_: Exception) {
            PlayerSettings.DEFAULT_CACHE_MB
        }
        return mb.toLong() * 1024L * 1024L
    }
}

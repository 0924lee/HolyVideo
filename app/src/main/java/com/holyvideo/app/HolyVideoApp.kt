package com.holyvideo.app

import android.app.Application
import android.content.Context
import com.shuyu.gsyvideoplayer.cache.CacheFactory
import com.shuyu.gsyvideoplayer.player.PlayerFactory
import com.shuyu.gsyvideoplayer.utils.Debuger
import com.shuyu.gsyvideoplayer.utils.GSYVideoType
import com.holyvideo.app.catalog.PlayerSettings
import com.holyvideo.app.challenge.ChallengeCenter
import com.holyvideo.app.data.LibraryRepository
import com.holyvideo.app.data.SettingsStore
import com.holyvideo.app.shell.stored
import com.holyvideo.app.pikpak.PikPakStreamSource
import com.holyvideo.app.player.NeighborPreloader
import com.Leepark.Lee_park.LeeParkThemeSnapshot
import com.Leepark.Lee_park.NativeCrashLog
import com.holyvideo.app.park.ParkWebWindow
import com.holyvideo.app.player.PlaybackDebug
import com.holyvideo.app.player.TwimgHttpFactory
import com.holyvideo.app.telegram.TelegramClient
import com.holyvideo.app.cms.CmsDiskRangeCache
import com.holyvideo.app.plugin.PluginCoverBridge
import com.holyvideo.app.plugin.RustlsPluginWire
import java.io.File
import kotlinx.coroutines.runBlocking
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

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        // ContentProvider 在 onCreate 之前启动。WebView 目录必须赶在那之前分开。
        if (isLeeParkProcess(currentProcessName())) isolateLeeParkWebViewDirectory()
    }

    override fun onCreate() {
        super.onCreate()
        // :leepark 也会跑到这里。只留崩溃日志，主进程的库、预取、播放器和 WebView 都不能起来。
        if (isLeeParkProcess(currentProcessName())) {
            com.hentaipark.hentai_park.installParkProcess(this)
            return
        }
        NativeCrashLog.install(this)
        ParkWebWindow.install(this)
        PikPakStreamSource.appContext = this
        PlaybackDebug.install(File(filesDir, "debug-log"))
        CmsDiskRangeCache.init(this)
        Debuger.disable()
        PlayerFactory.setPlayManager(Exo2PlayerManager::class.java)
        CacheFactory.setCacheManager(ExoPlayerCacheManager::class.java)
        GSYVideoType.setShowType(GSYVideoType.SCREEN_TYPE_FULL)
        GSYVideoType.setRenderType(GSYVideoType.TEXTURE)
        settings = SettingsStore(this)
        try {
            runBlocking {
                LeeParkThemeSnapshot.write(this@HolyVideoApp, settings.readAppearance())
            }
        } catch (_: Exception) {
            // 主题快照写失败不挡启动；:leepark 读不到时仍用自身 settings。
        }
        try {
            ExoSourceManager.setCacheMaxSize(savedCacheBytes())
        } catch (_: Exception) {
            // Cache was already created in this process.
        }
        ExoSourceManager.setHttpConnectTimeout(12_000)
        ExoSourceManager.setHttpReadTimeout(20_000)
        ExoSourceManager.setExoMediaSourceInterceptListener(TwimgHttpFactory)
        repository = LibraryRepository(this, settings, pluginChallenges = ChallengeCenter.install(this))
        PluginCoverBridge.bind(RustlsPluginWire(), repository.plugins::coverSpec, nextOrigin = repository.plugins::siteOrigin)
        preloader = NeighborPreloader(this)
        repository.start()
        TelegramClient.get(this).prewarm()
    }

    private fun savedCacheBytes(): Long {
        val mb = try {
            runBlocking { settings.cacheLimitMb() }
        } catch (_: Exception) {
            PlayerSettings.DEFAULT_CACHE_MB
        }
        return PlayerSettings.cacheBytes(mb)
    }
}

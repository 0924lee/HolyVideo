package com.holyvideo.app

import android.app.Application
import android.content.Context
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
import com.holyvideo.app.player.installSafeExoCacheManager
import com.holyvideo.app.player.playbackCacheConfig
import com.Leepark.Lee_park.NativeCrashLog
import com.holyvideo.app.park.ParkWebWindow
import com.holyvideo.app.player.PlaybackDebug
import com.holyvideo.app.player.TwimgHttpFactory
import com.holyvideo.app.telegram.TelegramClient
import com.holyvideo.app.cms.CmsDiskRangeCache
import com.holyvideo.app.plugin.PluginCoverBridge
import com.holyvideo.app.plugin.RustlsPluginWire
import java.io.File
import java.util.concurrent.CountDownLatch
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import tv.danmaku.ijk.media.exo2.Exo2PlayerManager
import tv.danmaku.ijk.media.exo2.ExoSourceManager

class HolyVideoApp : Application() {
    lateinit var settings: SettingsStore
        private set
    lateinit var repository: LibraryRepository
        private set
    lateinit var preloader: NeighborPreloader
        private set

    private val startupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val themeSnapshotReady = CountDownLatch(1)

    /** LeePark must see the same theme snapshot as the startup DataStore value before reading it. */
    internal fun awaitStartupThemeSnapshot() {
        themeSnapshotReady.await()
    }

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
        com.hentaipark.hentai_park.installLoopbackProxyBypass()
        ParkWebWindow.install(this)
        PikPakStreamSource.appContext = this
        PlaybackDebug.install(File(filesDir, "debug-log"))
        CmsDiskRangeCache.init(this)
        Debuger.disable()
        PlayerFactory.setPlayManager(Exo2PlayerManager::class.java)
        installSafeExoCacheManager()
        GSYVideoType.setShowType(GSYVideoType.SCREEN_TYPE_FULL)
        GSYVideoType.setRenderType(GSYVideoType.TEXTURE)
        settings = SettingsStore(this)
        val startupRevision = settings.appearanceRevision()
        startupScope.launch {
            try {
                val startup = try {
                    settings.readStartup()
                } catch (_: Exception) {
                    null
                }
                if (startup != null) {
                    try {
                        settings.writeStartupThemeSnapshot(startup.appearance, startupRevision)
                    } catch (_: Exception) {
                        // 主题快照写失败不挡启动；:leepark 读不到时仍用自身 settings。
                    }
                    playbackCacheConfig.provide(PlayerSettings.cacheBytes(startup.cacheLimitMb))
                } else {
                    playbackCacheConfig.provide(PlayerSettings.cacheBytes(PlayerSettings.DEFAULT_CACHE_MB))
                }
            } finally {
                themeSnapshotReady.countDown()
            }
        }
        startupScope.launch(Dispatchers.Default) {
            runCatching { com.holyvideo.app.ui.compose.prewarmEmptyLibraryGlyph(this@HolyVideoApp) }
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

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        @Suppress("DEPRECATION")
        when {
            level >= android.content.ComponentCallbacks2.TRIM_MEMORY_MODERATE ||
                level == android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
                level == android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL -> {
                com.hentaipark.hentai_park.DecodedCovers.clearAll()
                runCatching { coil3.SingletonImageLoader.get(this).memoryCache?.clear() }
            }
            level >= android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN ||
                level == android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE -> {
                com.hentaipark.hentai_park.DecodedCovers.trimAll(0.5f)
            }
        }
    }
}

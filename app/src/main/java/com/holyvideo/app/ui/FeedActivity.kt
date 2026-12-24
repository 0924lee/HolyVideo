package com.holyvideo.app.ui

import android.app.Dialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.Choreographer
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.appcompat.app.AppCompatActivity
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import coil3.SingletonImageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.shuyu.gsyvideoplayer.GSYVideoManager
import com.holyvideo.app.HolyVideoApp
import com.holyvideo.app.cms.CmsDiskRangeCache
import com.holyvideo.app.cms.CmsMediaHeadCache
import com.holyvideo.app.cms.CmsRangeCache
import com.holyvideo.app.R
import com.holyvideo.app.catalog.DocumentSave
import com.holyvideo.app.catalog.LandscapeBars
import com.holyvideo.app.catalog.LandscapeStatusBars
import com.holyvideo.app.catalog.PlayerChrome
import com.holyvideo.app.catalog.PlayerSettings
import com.holyvideo.app.data.CatalogBackgroundStore
import com.holyvideo.app.data.LatestWrite
import com.holyvideo.app.data.SettingLatch
import com.holyvideo.app.shell.Appearance
import com.holyvideo.app.shell.BarTone
import com.holyvideo.app.shell.MainTab
import com.holyvideo.app.shell.ShellFrameLog
import com.holyvideo.app.shell.ShellMotion
import com.holyvideo.app.shell.ShellNavigation
import com.holyvideo.app.shell.ShellSlideDriver
import com.holyvideo.app.shell.ShellPage
import com.holyvideo.app.shell.ShellPlace
import com.holyvideo.app.shell.packCmsFrames
import com.holyvideo.app.shell.unpackCmsFrames
import com.holyvideo.app.shell.ShellSlidePlan
import com.holyvideo.app.shell.TabPlayback
import com.holyvideo.app.shell.stored
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.holyvideo.app.ui.compose.AppShell
import com.holyvideo.app.ui.compose.CatalogWashPaint
import com.holyvideo.app.ui.compose.UpdateSheetHost
import com.holyvideo.app.ui.compose.SourceImportSheetHost
import com.holyvideo.app.ui.SourceImportUi
import com.holyvideo.app.update.UpdateCheck
import com.holyvideo.app.update.UpdateCoordinator
import com.holyvideo.app.ui.compose.CatalogBackdropSlot
import com.holyvideo.app.ui.compose.CatalogBarLink
import com.holyvideo.app.ui.compose.SharedTabBar
import com.holyvideo.app.catalog.QualityTier
import com.holyvideo.app.ui.compose.ScreenLog
import com.holyvideo.app.data.ClipEntity
import com.holyvideo.app.data.playbackSelection
import com.holyvideo.app.data.playbackUrl
import com.holyvideo.app.player.DebugExportInfo
import com.holyvideo.app.player.FeedWarmPlan
import com.holyvideo.app.player.HttpNeighborPrefetch
import com.holyvideo.app.player.MediaHeaders
import com.holyvideo.app.player.NeighborTarget
import com.holyvideo.app.player.PlaybackDebug
import com.holyvideo.app.player.XClaim
import com.holyvideo.app.player.XFeedEngine
import com.holyvideo.app.player.XOffer
import com.holyvideo.app.player.XPlaybackDirector
import com.holyvideo.app.pikpak.PikPakHub
import com.holyvideo.app.pikpak.PikPakLinks
import com.holyvideo.app.pikpak.PikPakPlayback
import com.holyvideo.app.pikpak.PikPakQualities
import com.holyvideo.app.pikpak.PikPakRef
import com.holyvideo.app.pikpak.PikPakWarm
import com.holyvideo.app.pikpak.PikPakWarmTier
import com.holyvideo.app.telegram.TelegramClient
import com.holyvideo.app.telegram.TelegramException
import com.holyvideo.app.telegram.TelegramPlayback
import com.holyvideo.app.telegram.TelegramQualities
import com.holyvideo.app.telegram.TelegramTapTrace
import com.holyvideo.app.telegram.TelegramThumbPlan
import java.io.File
import kotlin.jvm.JvmName
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.holyvideo.app.data.playbackVariants
import com.holyvideo.app.databinding.ActivityFeedBinding

class FeedActivity : AppCompatActivity() {
    private lateinit var binding: ActivityFeedBinding
    private val updates by lazy { UpdateCoordinator(applicationContext) }
    private val autoUpdateCheck = Runnable {
        if (!isFinishing) updates.checkAutomatically()
    }
    private val catalogBackdrop = CatalogBackdropSlot()
    private val catalogBarLink = CatalogBarLink()
    private val model: FeedViewModel by viewModels()
    private val libraryModel: LibraryViewModel by viewModels()
    private val xCollectModel: XCollectViewModel by viewModels()
    private val telegramCollectModel: TelegramCollectViewModel by viewModels()
    private val shellPlace = mutableStateOf(ShellPlace())
    private var place: ShellPlace
        get() = shellPlace.value
        set(value) {
            shellPlace.value = value
        }
    private val appearanceState = mutableStateOf(Appearance())
    private var hostLanguage by mutableStateOf("")
    private var catalogBackground by mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null)
    private var backgroundPainted = false
    private var catalogMix by mutableFloatStateOf(0f)
    private var mixReady = false
    private val appearanceLatch = SettingLatch(Appearance::mergeEdit)
    private val appearanceSink = LatestWrite<Appearance> { value ->
        try {
            (application as HolyVideoApp).settings.writeAppearance(value)
        } catch (_: Exception) {
            PlaybackDebug.note("settings-write", "kind" to "theme", "result" to "fail")
        }
    }
    private val shellExtraBottom = mutableIntStateOf(0)
    /** Last non-zero catalog bar height. Kept while a slide overlay hides the bar. */
    private var lastCatalogBarHeightPx = 0
    private var tabPaused = false
    /** 首页被盖住（例如进入 LeePark）后停掉的预取，回到前台再恢复。 */
    private var backgroundIoHeld = false
    /**
     * 播放器和解码器已经卸掉。回到资源页先不重建，等真正回到播放页再按进度拉起来。
     * 人之前按过暂停就按暂停重建，避免切页被当成重新自动播放。
     */
    private var playersReleased = false
    /** 邻条预取被停掉后，回到播放页要再铺一次。 */
    private var neighborsNeedWarm = false
    /** 当前正在播的 Telegram 条目。暂停时只停邻条下载，回来再铺回去。 */
    @Volatile
    private var telegramCurrentKey = ""
    private var playlistWarmJob: Job? = null
    private var telegramPreload: Job? = null
    private var keyboardOpen = false
    private var barHeightPx = 0
    private var systemBottom = 0
    private var userPaused = false
    @get:JvmName("landscapeValue")
    @set:JvmName("updateLandscapeValue")
    private var landscape by mutableStateOf(false)
    private var scrubbing = false
    @get:JvmName("chromeVisibleValue")
    @set:JvmName("updateChromeVisibleValue")
    private var chromeVisible by mutableStateOf(true)
    private var menuOpen = 0
    private var openDialog: Dialog? = null
    private val chromeHandler = Handler(Looper.getMainLooper())
    private val hideChrome = Runnable { setChromeVisible(false) }
    private var landscapeBars: LandscapeStatusBars? = null
    private var appliedKey = ""
    private var appliedTier = QualityTier.HIGHEST
    private var restoreSeekMs = -1L
    private var restorePaused = false
    private var restoreIndex = -1
    private var shownPlayer = PlayerSettings()
    private var playerApplied = false
    private val preloaderLazy = lazy { (application as HolyVideoApp).preloader }
    private val preloader by preloaderLazy
    private val xEngineLazy = lazy { XFeedEngine(applicationContext, WARM_PLAYER_SLOTS) }
    private val xEngine by xEngineLazy
    private val xPlaybackLazy = lazy { XPlaybackDirector(xEngine, slotCount = WARM_PLAYER_SLOTS) }
    private val xPlayback by xPlaybackLazy
    private var warmCurrentHttp = false
    private val httpNeighbors by lazy {
        HttpNeighborPrefetch(
            start = { targets ->
                xPlayback.holdWarm(false)
                val ahead = targets.firstOrNull { it.ahead && XPlaybackDirector.isPublicHttp(it.url) }
                val offer = if (ahead == null) XOffer.SKIP else xPlayback.offer(warmCurrentHttp, ahead.url)
                val rest = if (offer == XOffer.SKIP || ahead == null) {
                    targets
                } else {
                    targets.filterNot { it.ahead && it.url == ahead.url }
                }
                when (offer) {
                    XOffer.PREPARE -> PlaybackDebug.note("x-prepare", "url" to ahead?.url.orEmpty())
                    XOffer.ALREADY -> PlaybackDebug.note("x-prepare", "url" to ahead?.url.orEmpty(), "kept" to "true")
                    XOffer.SKIP -> if (ahead != null && warmCurrentHttp && xPlayback.enabled) {
                        PlaybackDebug.note("x-bytes", "url" to ahead.url)
                    }
                }
                PlaybackDebug.note("prefetch-start", "count" to rest.size.toString())
                if (rest.isNotEmpty()) preloader.preload(rest, MediaHeaders.forAttempt(0))
            },
            cancelFetch = {
                preloader.cancel()
                xPlayback.holdWarm(true)
                PlaybackDebug.note("prefetch-cancel")
            },
        )
    }
    private var telegramJob: Job? = null
    private val telegramPreloadJobs = LinkedHashMap<String, Job>()
    private val telegramPreloadDone = HashSet<String>()
    @Volatile
    private var telegramWarmGeneration: Int = 0
    private var telegramBooted = false
    private var pikpakJob: Job? = null
    private var pikpakBooted = false
    private var pikpakWarmKey: String = ""
    private var pikpakCoverKey: String = ""
    private var feedDirection: Int = 1
    private var lastSelectedPosition: Int = -1
    private var pendingSettledPlay: Int = -1
    private var resolvingKey: String? = null
    private val pikpakFallbackTried = mutableSetOf<String>()
    private var warmKey: String = ""

    private val adapter by lazy {
        FeedAdapter(
            onOpen = ::openPost,
            onRematch = ::rematch,
            onToggleMute = { onMuteClicked() },
            onUserPaused = { userPaused = it },
            onScrubbing = { active ->
                scrubbing = active
                updatePagerInput()
                scheduleAutoHide()
            },
            onOpenPlaylist = { showPlaylist() },
            onOpenQuality = { showQuality() },
            onToggleOrientation = { lockOrientation(!landscape) },
            onChromeNudged = { touchChrome() },
            onToggleChrome = { setChromeVisible(!chromeVisible) },
        )
    }

    private val backToPortrait = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            lockOrientation(false)
        }
    }

    private val shellBack = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            val next = ShellNavigation.back(place) ?: return
            showPlace(next, resumePlayback = next.tab == MainTab.Play)
        }
    }

    private val backgroundPicker = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@registerForActivityResult
        if (!CatalogBackgroundStore.save(this, uri)) {
            Toast.makeText(this, com.holyvideo.app.ui.compose.hostText(this, "没能保存这张图片"), Toast.LENGTH_SHORT).show()
            return@registerForActivityResult
        }
        val shown = appearanceState.value
        val next = appearanceLatch.edit(
            shown,
            shown.copy(customBackground = true, backgroundOpacity = 100).normalized(),
        )
        appearanceState.value = next
        syncCatalogBackground(next.customBackground, force = true)
        warmCatalogShell()
        lifecycleScope.launch { appearanceSink.submit(next) }
    }
    private val importPicker = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (!uris.isNullOrEmpty()) model.import(uris)
    }
    private val libraryPicker = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (!uris.isNullOrEmpty()) libraryModel.import(uris, playJson = false)
        else libraryModel.importPickerDismissed()
    }
    private var pendingGenerated: String? = null
    private val saveGenerated = registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val text = pendingGenerated
        pendingGenerated = null
        if (uri == null || text == null) return@registerForActivityResult
        contentResolver.openOutputStream(uri)?.use { stream -> stream.write(text.toByteArray(Charsets.UTF_8)) }
        Toast.makeText(this, com.holyvideo.app.ui.compose.hostText(this, "已导出"), Toast.LENGTH_SHORT).show()
    }
    private val exportAll = registerForActivityResult(ActivityResultContracts.CreateDocument(DocumentSave.PLAYLIST_MIME)) { uri ->
        if (uri != null) libraryModel.exportAll(uri)
    }
    private var pendingDebugLog: String? = null
    private val saveDebugLog = registerForActivityResult(
        ActivityResultContracts.CreateDocument(DocumentSave.DEBUG_LOG_MIME),
    ) { uri ->
        val text = pendingDebugLog
        pendingDebugLog = null
        if (uri == null || text == null) return@registerForActivityResult
        Thread({
            try {
                val stream = contentResolver.openOutputStream(uri) ?: error("写不了这个位置")
                stream.use { it.write(text.toByteArray(Charsets.UTF_8)) }
                val documentId = try {
                    android.provider.DocumentsContract.getDocumentId(uri)
                } catch (_: Exception) {
                    uri.lastPathSegment ?: uri.toString()
                }
                val message = DocumentSave.savedMessage(documentId)
                runOnUiThread {
                    if (!isFinishing) Toast.makeText(this, com.holyvideo.app.ui.compose.hostText(this, message), Toast.LENGTH_LONG).show()
                }
            } catch (error: Exception) {
                runOnUiThread {
                    if (!isFinishing) Toast.makeText(this, error.message?.let { com.holyvideo.app.ui.compose.hostText(this, it) } ?: com.holyvideo.app.ui.compose.hostText(this, "保存失败"), Toast.LENGTH_LONG).show()
                }
            }
        }, "holyvideo-debug-export").apply { isDaemon = true }.start()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        val splashScreen = installSplashScreen()
        val splashHoldUntil = SystemClock.uptimeMillis() + SPLASH_HOLD_MS
        splashScreen.setKeepOnScreenCondition { SystemClock.uptimeMillis() < splashHoldUntil }
        super.onCreate(savedInstanceState)
        hostLanguage = com.holyvideo.app.leepark.ParkLanguage.selected(this)
        // Default enableEdgeToEdge draws light/dark nav scrims. On CMS source pages the
        // tab bar is hidden, so that scrim showed as a bottom strip over the wash.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT,
            ),
            navigationBarStyle = SystemBarStyle.auto(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT,
            ),
        )
        binding = ActivityFeedBinding.inflate(layoutInflater)
        setContentView(binding.root)
        landscapeBars = LandscapeStatusBars(binding.root)
        binding.root.clipChildren = false
        binding.root.clipToPadding = false
        adapter.onTelegram = { clip, seek, paused -> resolveTelegram(clip, seek, paused, strict = false) }
        adapter.onTelegramFull = { clip, seek, paused -> resolveTelegram(clip, seek, paused, strict = true) }
        adapter.onPikPak = { clip, seek, paused -> resolvePikPak(clip, seek, paused) }
        adapter.previewOf = { key ->
            if (PikPakRef.parse(key) != null) {
                PikPakHub.get(this).cachedThumbnail(key)
            } else {
                TelegramClient.get(this).cachedPreview(key)
            }
        }
        adapter.requestPreview = { key, onReady ->
            if (PikPakRef.parse(key) != null) {
                lifecycleScope.launch {
                    val path = runCatching {
                        PikPakHub.get(this@FeedActivity).refreshThumbnail(key)
                    }.getOrDefault("")
                    if (!isFinishing && path.isNotBlank()) runOnUiThread { onReady(path) }
                }
            } else {
                TelegramClient.get(this).requestPreview(key) { path ->
                    if (!isFinishing) {
                        prefetchTelegramCover(path, 360)
                        runOnUiThread { onReady(path) }
                    }
                }
            }
        }
        adapter.telegramQualities = { key -> TelegramClient.get(this).qualities(key) }
        adapter.pikpakQualities = { key -> pikpakOptions(key) }
        adapter.onClipEnded = { clip ->
            val clips = model.ui.value.clips
            val index = clips.indexOfFirst { it.itemKey == clip.itemKey && it.catalogId == clip.catalogId }
            val next = index + 1
            if (index >= 0 && next < clips.size) {
                binding.pager.setCurrentItem(next, true)
            }
        }
        xEngine.onPrepared = { slot, generation -> xPlayback.onPrepared(slot, generation) }
        xEngine.onFailed = { slot, generation -> xPlayback.onFailed(slot, generation) }
        adapter.xFeed = xEngine
        adapter.onXReleased = { slot ->
            PlaybackDebug.note("slot-release", "slot" to slot.toString())
            xPlayback.onSlotStopped(slot)
        }
        adapter.onXFallback = { slot, reason ->
            PlaybackDebug.note("slot-fallback", "reason" to reason, "slot" to slot.toString())
            xPlayback.onSlotStopped(slot)
        }
        adapter.onHttpPlaying = { itemKey ->
            if (!isFinishing) {
                xPlayback.holdWarm(false)
                PlaybackDebug.note(
                    "playing-state",
                    "clip" to itemKey,
                    "meaning" to "playback-state-not-a-rendered-frame",
                )
                httpNeighbors.onEffectivePlaying(itemKey)
            }
        }
        adapter.onHttpFailed = { itemKey ->
            if (!isFinishing) {
                PlaybackDebug.note("error", "where" to "x-playback", "clip" to itemKey)
                httpNeighbors.onFailed(itemKey)
            }
        }
        adapter.onHttpStalled = { itemKey ->
            if (!isFinishing) {
                PlaybackDebug.note("buffering", "clip" to itemKey)
                httpNeighbors.onPlaybackStalled(itemKey)
            }
        }
        adapter.onWarmPlaying = { clip, url ->
            if (!isFinishing) {
                PlaybackDebug.note("pp-playing", "clip" to clip.itemKey)
                if (TelegramPlayback.isStreamUrl(url)) {
                    TelegramClient.get(this).warmActivate(url)
                } else {
                    PikPakHub.get(this).markPlaying(url)
                }
            }
        }
        adapter.onWarmFailed = { clip, failedUrl ->
            if (!isFinishing) {
                val telegram = TelegramPlayback.isStreamUrl(failedUrl)
                PlaybackDebug.note(
                    "error",
                    "where" to if (telegram) "tg-playback" else "pp-playback",
                    "clip" to clip.itemKey,
                )
                if (telegram) {
                    binding.root.post {
                        if (isFinishing || model.ui.value.clips.getOrNull(binding.pager.currentItem)?.itemKey != clip.itemKey) {
                            return@post
                        }
                        resolveTelegram(clip, 0L, false, strict = false)
                    }
                } else {
                    val fallback = pikpakFallbackUrl(clip, adapter.qualityTier)
                    val attemptKey = "${clip.itemKey}|$failedUrl"
                    if (fallback != null && failedUrl != fallback &&
                        pikpakFallbackTried.add(attemptKey) && pikpakFallbackTried.size <= 64
                    ) {
                        PlaybackDebug.note("pp-fallback", "clip" to clip.itemKey, "track" to "warm")
                        binding.pager.post {
                            if (isFinishing || !stillPikPak(clip)) return@post
                            val holder = visibleHolders().firstOrNull { it.boundClip()?.itemKey == clip.itemKey }
                            PikPakHub.get(this).activate(fallback)
                            holder?.playFile(fallback, 0L, false)
                        }
                    }
                }
            }
        }
        adapter.onWarmStalled = { clip, url ->
            if (!isFinishing) {
                PlaybackDebug.note("buffering", "clip" to clip.itemKey)
                httpNeighbors.onPlaybackStalled(clip.itemKey)
                if (TelegramPlayback.isStreamUrl(url)) {
                    TelegramClient.get(this).warmWaiting(url)
                } else {
                    PikPakHub.get(this).markWaiting(url)
                }
            }
        }
        adapter.onWarmProgress = { url, positionMs, bufferedMs, durationMs ->
            if (!isFinishing) {
                if (TelegramPlayback.isStreamUrl(url)) {
                    TelegramClient.get(this).reportWarmBuffer(url, positionMs, bufferedMs, durationMs)
                } else {
                    PikPakHub.get(this).reportBuffer(url, positionMs, bufferedMs, durationMs)
                }
                val currentKey = model.ui.value.clips.getOrNull(binding.pager.currentItem)?.itemKey
                if (currentKey != null && model.ui.value.player.prefetch) {
                    val ahead = (bufferedMs - positionMs).coerceAtLeast(0L)
                    if (ahead < 2_000L) {
                        httpNeighbors.onPlaybackStalled(currentKey)
                    } else if (ahead >= 5_000L) {
                        httpNeighbors.onEffectivePlaying(currentKey)
                    }
                }
            }
        }
        onBackPressedDispatcher.addCallback(this, backToPortrait)
        onBackPressedDispatcher.addCallback(this, shellBack)
        if (savedInstanceState != null) {
            savedInstanceState.getString(STATE_TAB)?.let { name ->
                val tab = MainTab.entries.firstOrNull { it.name == name } ?: MainTab.Play
                val page = ShellPage.entries.firstOrNull { it.name == savedInstanceState.getString(STATE_PAGE) } ?: ShellPage.Root
                place = ShellPlace(
                    tab = tab,
                    page = page,
                    cmsCatalogId = savedInstanceState.getString(STATE_CMS_CATALOG).orEmpty(),
                    cmsVodId = savedInstanceState.getString(STATE_CMS_VOD).orEmpty(),
                    cmsTitle = savedInstanceState.getString(STATE_CMS_TITLE).orEmpty(),
                    cmsPic = savedInstanceState.getString(STATE_CMS_PIC).orEmpty(),
                    cmsBack = unpackCmsFrames(savedInstanceState.getString(STATE_CMS_BACK).orEmpty()),
                    cmsStream = savedInstanceState.getString(STATE_CMS_STREAM).orEmpty(),
                    cmsListKind = savedInstanceState.getString(STATE_CMS_LIST_KIND).orEmpty(),
                    cmsListId = savedInstanceState.getString(STATE_CMS_LIST_ID).orEmpty(),
                    cmsListTitle = savedInstanceState.getString(STATE_CMS_LIST_TITLE).orEmpty(),
                )
            }
            tabPaused = savedInstanceState.getBoolean(STATE_TAB_PAUSED)
        }
        shellBack.isEnabled = ShellNavigation.back(place) != null
        if (savedInstanceState != null) {
            userPaused = savedInstanceState.getBoolean(STATE_PAUSED)
            restorePaused = userPaused
            restoreSeekMs = savedInstanceState.getLong(STATE_POSITION, -1L)
            restoreIndex = savedInstanceState.getInt(STATE_INDEX, -1)
            landscape = savedInstanceState.getBoolean(STATE_LANDSCAPE)
        }
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { _, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout(),
            )
            val cutout = insets.getInsets(WindowInsetsCompat.Type.displayCutout())
            val immersive = LandscapeBars.immersive(landscape, importPlayerVisible())
            val top = if (immersive) cutout.top else bars.top
            val bottom = if (immersive) cutout.bottom else bars.bottom
            val start = if (immersive) cutout.left else bars.left
            val end = if (immersive) cutout.right else bars.right
            binding.topBar.updatePadding(top = top + dp(8), left = start + dp(12), right = end + dp(8))
            adapter.topInset = top
            systemBottom = bottom
            adapter.startInset = start
            adapter.endInset = end
            landscapeBars?.onStatusTop(insets.getInsets(WindowInsetsCompat.Type.statusBars()).top)
            applyPlaybackInset()
            insets
        }
        syncLandscapeBars()
        binding.pager.orientation = ViewPager2.ORIENTATION_VERTICAL
        binding.pager.offscreenPageLimit = 1
        binding.pager.adapter = adapter
        binding.pager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                if (lastSelectedPosition >= 0 && position != lastSelectedPosition) {
                    feedDirection = if (position > lastSelectedPosition) 1 else -1
                }
                lastSelectedPosition = position
                if (place.tab != MainTab.Play) {
                    renderCounter(position)
                    model.saveIndex(position)
                    return
                }
                userPaused = false
                touchChrome()
                renderCounter(position)
                model.saveIndex(position)
                prioritizePikPakSelection(position)
                prioritizeTelegramSelection(position)
                if (binding.pager.scrollState == ViewPager2.SCROLL_STATE_IDLE) {
                    pendingSettledPlay = -1
                    binding.pager.post { playPosition(position) }
                } else {
                    pendingSettledPlay = position
                }
            }

            override fun onPageScrollStateChanged(state: Int) {
                if (state == ViewPager2.SCROLL_STATE_IDLE && place.tab == MainTab.Play) {
                    val target = pendingSettledPlay
                    pendingSettledPlay = -1
                    binding.pager.post { playPosition(if (target >= 0) target else binding.pager.currentItem) }
                }
            }
        })
        binding.catalogButton.setOnClickListener {
            touchChrome()
            showCatalogs()
        }
        binding.accountButton.setOnClickListener {
            touchChrome()
            showAccounts()
        }
        binding.chromeToggle.setOnClickListener { setChromeVisible(!chromeVisible) }
        binding.emptyAction.setOnClickListener {
            if (model.ui.value.account.isNotBlank()) model.setAccount("") else launchImport()
        }
        if (landscape) setLandscape(true) else updatePagerInput()
        applyTopChipWidths()
        applyTopChrome()
        scheduleAutoHide()
        binding.pageShell.setBackgroundColor(0)
        binding.playBar.setBackgroundColor(0)
        binding.playBar.isClickable = false
        binding.playBar.isFocusable = false
        binding.pageShell.setContent { catalogContent() }
        binding.playBar.setContent { barContent() }
        bindUpdateSheet()
        bindSourceImportSheet()
        binding.root.postDelayed(autoUpdateCheck, SPLASH_HOLD_MS)
        syncShellVisibility()
        binding.pageShell.post { warmCatalogShell() }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    model.ui.collect { state -> render(state) }
                }
                launch {
                    model.toasts.collect { message ->
                        Toast.makeText(this@FeedActivity, com.holyvideo.app.ui.compose.hostText(this@FeedActivity, message), Toast.LENGTH_LONG).show()
                    }
                }
                launch {
                    libraryModel.toasts.collect { message ->
                        Toast.makeText(this@FeedActivity, com.holyvideo.app.ui.compose.hostText(this@FeedActivity, message), Toast.LENGTH_LONG).show()
                    }
                }
                launch {
                    libraryModel.playCatalog.collect { onPlayCatalog() }
                }
                launch {
                    libraryModel.shellRequest.collect { next ->
                        showPlace(next, resumePlayback = false)
                    }
                }
                launch {
                    (application as HolyVideoApp).settings.appearance.collect { incoming ->
                        val (shown, persist) = appearanceLatch.offer(incoming)
                        appearanceState.value = shown
                        appearanceApplied = true
                        syncCatalogBackground(shown.customBackground)
                        if (persist) {
                            PlaybackDebug.note("settings-load", "kind" to "theme", "result" to "merge")
                            appearanceSink.submit(shown)
                        }
                        warmCatalogShell()
                        PlaybackDebug.note(
                            "theme",
                            "mode" to shown.choice.stored,
                            "monet" to shown.monet.toString(),
                            "blur" to shown.blur.toString(),
                            "float" to shown.floatingBar.toString(),
                            "glass" to shown.liquidGlass.toString(),
                        )
                    }
                }
            }
        }
        consumeImportLink(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        consumeImportLink(intent)
    }

    private fun consumeImportLink(incoming: Intent?) {
        if (incoming?.action != Intent.ACTION_VIEW) return
        val data = incoming.data ?: return
        if (!data.scheme.equals("hghubx", ignoreCase = true)) return
        // Deep links carry hghubx://import?url=… which routes to Fetch; the URL
        // preview path downloads then re-routes. Text preview used to drop Fetch.
        // 一键导入默认落在资源页，加载、确认、失败全过程都在资源页上显示。
        if (place.tab != MainTab.Resources || place.page != ShellPage.Root) {
            showPlace(ShellPlace(MainTab.Resources), resumePlayback = false)
        }
        libraryModel.previewSubscriptionUrl(data.toString())
        incoming.data = null
    }

    private fun render(state: FeedUi) {
        bootTelegram(state.clips)
        bootPikPak(state.clips)
        binding.loading.visibility = if (state.loading && state.clips.isEmpty()) View.VISIBLE else View.GONE
        binding.empty.visibility = if (!state.loading && state.clips.isEmpty()) View.VISIBLE else View.GONE
        binding.emptyText.text = com.holyvideo.app.ui.compose.hostText(this, state.emptyHint)
        binding.emptyAction.text = com.holyvideo.app.ui.compose.hostText(this, if (state.account.isNotBlank()) "清除筛选" else "导入文件")
        binding.catalogButton.text = state.title.ifBlank { "HolyVideo" }
        binding.accountButton.text = state.accountLabel
        adapter.muted = state.muted
        applyPlayerChrome(state)
        val tierChanged = state.qualityTier != appliedTier
        appliedTier = state.qualityTier
        adapter.qualityTier = state.qualityTier
        GSYVideoManager.instance().setNeedMute(state.muted)
        val signature = state.clipSignature
        val listChanged = signature != adapter.signature
        val keep = binding.pager.currentItem
        if (listChanged) adapter.submit(state.clips, signature)
        if (!state.playerReady) {
            val pending = binding.pager.currentItem
            val pendingClip = state.clips.getOrNull(pending)
            if (pendingClip != null && place.tab == MainTab.Play) {
                warmAround(pending, pendingClip, state.player.prefetch)
            }
            renderCounter(pending)
            return
        }
        if (state.selectionKey != appliedKey && state.clips.isNotEmpty()) {
            appliedKey = state.selectionKey
            val restored = restoreIndex
            restoreIndex = -1
            val index = (if (restored >= 0) restored else state.anchorIndex).coerceIn(0, state.clips.lastIndex)
            binding.pager.setCurrentItem(index, false)
            binding.pager.post { playPosition(index) }
        } else if (listChanged) {
            val index = feedPagerIndex(keep, state.clips.size)
            if (index == null) {
                // 资源卡删光后 lastIndex 为 -1，不能再 coerceIn(0, -1)。
                appliedKey = ""
                visibleHolders().forEach { runCatching { it.idle() } }
                runCatching { GSYVideoManager.releaseAllVideos() }
                if (xPlaybackLazy.isInitialized()) runCatching { xPlayback.release() }
            } else {
                binding.pager.setCurrentItem(index, false)
                binding.pager.post { playPosition(index) }
            }
        } else {
            visibleHolders().forEach { it.renderMute(state.muted) }
            if (tierChanged) {
                val position = binding.pager.currentItem
                val clip = state.clips.getOrNull(position)
                val holder = visibleHolders().firstOrNull { it.bindingAdapterPosition == position }
                val httpClip = clip?.takeIf { it.mp4Url.startsWith("http") }
                if (httpClip != null) {
                    warmCurrentHttp = true
                    httpNeighbors.retarget(
                        clipKey = httpClip.itemKey,
                        playbackUrl = httpClip.playbackUrl(state.qualityTier),
                        neighbors = neighborTargets(state.clips, position, state.qualityTier),
                        prefetch = state.player.prefetch,
                    )
                }
                val replayed = holder?.applyTier() ?: false
                if (httpClip != null && !replayed && holder?.playingHttpItemKey() == httpClip.itemKey) {
                    httpNeighbors.onEffectivePlaying(httpClip.itemKey)
                }
            }
        }
        renderCounter(binding.pager.currentItem)
    }

    private fun renderCounter(position: Int) {
        val total = adapter.itemCount
        binding.counter.text = if (total == 0) "" else "${position + 1} / $total"
    }

    private fun playPosition(position: Int) {
        if (place.tab != MainTab.Play) return
        if (!model.ui.value.playerReady) return
        if (position !in 0 until adapter.itemCount) return
        val state = model.ui.value
        val clip = state.clips.getOrNull(position) ?: return
        val muted = state.muted
        GSYVideoManager.instance().setNeedMute(muted)
        val holders = visibleHolders()
        val current = holders.firstOrNull { it.bindingAdapterPosition == position }
        if (current == null) {
            binding.pager.postDelayed({
                if (!isFinishing && binding.pager.currentItem == position) {
                    val retryHolders = visibleHolders()
                    if (retryHolders.any { it.bindingAdapterPosition == position }) {
                        playPosition(position)
                    }
                }
            }, 48)
            return
        }
        val keepTelegram = clip.mediaType == "telegram" && TelegramPlayback.keepCurrentPlayback(
            sameClip = current.boundClip()?.itemKey == clip.itemKey,
            playerStarted = current.isActiveItem(clip.itemKey),
            resolving = resolvingKey == clip.itemKey,
            restoreSeek = restoreSeekMs >= 0L,
        )
        if (keepTelegram) {
            warmAround(position, clip, state.player.prefetch)
            return
        }
        val keepPikPak = clip.mediaType == "pikpak" && com.holyvideo.app.pikpak.PikPakPlayback.keep(
            sameClip = current.boundClip()?.itemKey == clip.itemKey,
            playerStarted = current.isActiveItem(clip.itemKey),
            resolving = resolvingKey == clip.itemKey,
            restoreSeek = restoreSeekMs >= 0L,
        )
        if (keepPikPak) {
            warmAround(position, clip, state.player.prefetch)
            return
        }
        if (clip.mediaType != "telegram") telegramJob?.cancel()
        if (clip.mediaType != "pikpak") pikpakJob?.cancel()
        if (clip.mediaType == "telegram") {
            TelegramClient.get(this).bumpPlayback()
            telegramJob?.cancel()
            telegramJob = null
        }
        if (clip.mp4Url.startsWith("http") && current.isActiveItem(clip.itemKey) && restoreSeekMs < 0L) {
            warmAround(position, clip, state.player.prefetch)
            current.renderMute(muted)
            current.updatePresentation()
            playersReleased = false
            return
        }
        playersReleased = false
        val seek = restoreSeekMs
        val paused = seek >= 0L && (userPaused || restorePaused)
        if (seek >= 0L) {
            restoreSeekMs = -1L
            restorePaused = false
            if (paused) userPaused = true
        }
        xPlayback.silenceAll()
        holders.filter { it.bindingAdapterPosition != position }.forEach { holder ->
            holder.boundClip()?.let { leaving ->
                model.notePosition(leaving.catalogId, leaving.itemKey, holder.playbackPosition())
            }
            holder.idle()
        }
        val http = clip.mp4Url.startsWith("http")
        val pikpak = clip.mediaType == "pikpak"
        val pikpakUrl = if (pikpak) pikpakWarmUrl(clip, adapter.qualityTier) else null
        val telegram = clip.mediaType == "telegram" && !http
        val telegramUrl = if (telegram) telegramWarmUrl(clip, adapter.qualityTier) else null
        val warmMedia = http || pikpakUrl != null || telegramUrl != null
        warmCurrentHttp = http
        val playbackUrl = when {
            http -> clip.playbackUrl(adapter.qualityTier)
            pikpakUrl != null -> pikpakUrl
            telegramUrl != null -> telegramUrl
            else -> ""
        }
        val resume = if (seek >= 0L) seek else model.resumeMs(clip)
        val stayPaused = if (seek >= 0L) paused else !state.player.autoplay
        var promoted = false
        if (warmMedia && xPlayback.enabled && !state.player.confirmMobileData) {
            val hub = if (pikpak) PikPakHub.get(this) else null
            if (pikpak && pikpakUrl != null) {
                hub?.activate(pikpakUrl)
                if (xPlayback.slotFor(pikpakUrl) < 0) {
                    val offer = xPlayback.offerUrl(pikpakUrl)
                    PlaybackDebug.note(
                        "pp-prepare-current",
                        "clip" to clip.itemKey,
                        "offer" to offer.name,
                    )
                }
            }
            if (telegramUrl != null) {
                if (xPlayback.slotFor(telegramUrl) < 0) {
                    val offer = xPlayback.offerUrl(telegramUrl)
                    PlaybackDebug.note(
                        "tg-prepare-current",
                        "clip" to clip.itemKey,
                        "offer" to offer.name,
                    )
                }
            }
            val keepUrls = warmKeepUrls(state.clips, position, adapter.qualityTier)
            when (val claim = xPlayback.claim(
                playbackUrl,
                play = !stayPaused,
                volume = if (muted || stayPaused) 0f else 1f,
                keepUrls = keepUrls,
            )) {
                is XClaim.Promote -> {
                    GSYVideoManager.releaseAllVideos()
                    promoted = current.adoptPromoted(
                        slot = claim.slot,
                        generation = claim.generation,
                        url = playbackUrl,
                        mutedNow = muted,
                        seekMs = resume,
                        stayPaused = stayPaused,
                    )
                    if (promoted) {
                        if (telegramUrl != null) {
                            resolvingKey = null
                            TelegramTapTrace.begin()
                            TelegramTapTrace.mark("ready")
                            TelegramTapTrace.mark("message")
                            TelegramTapTrace.mark("request")
                            TelegramTapTrace.mark("byte")
                            TelegramTapTrace.detail("path", "warm")
                            traceStart(telegramUrl)
                        }
                        PlaybackDebug.note(
                            "slot-promotion",
                            "clip" to clip.itemKey,
                            "quality" to adapter.qualityTier.encode(),
                            "url" to playbackUrl,
                            "reprepare" to "false",
                            "ready" to claim.ready.toString(),
                            "kind" to when {
                                pikpak -> "pikpak"
                                telegram -> "telegram"
                                else -> "x"
                            },
                        )
                    } else {
                        xPlayback.onSlotStopped(claim.slot)
                        PlaybackDebug.note(
                            "slot-fallback",
                            "reason" to "attach",
                            "clip" to clip.itemKey,
                            "url" to playbackUrl,
                        )
                    }
                }
                is XClaim.Fallback -> PlaybackDebug.note(
                    "slot-fallback",
                    "reason" to claim.reason,
                    "clip" to clip.itemKey,
                    "url" to playbackUrl,
                    "kind" to when {
                        pikpak -> "pikpak"
                        telegram -> "telegram"
                        else -> "x"
                    },
                )
            }
        } else if (warmMedia && xPlayback.enabled) {
            xPlayback.stopAll()
            PlaybackDebug.note("slot-fallback", "reason" to "mobile-confirm", "clip" to clip.itemKey)
        } else if (!warmMedia) {
            xPlayback.stopAll()
            PlaybackDebug.note("slot-release", "reason" to "not-x")
        }
        if (!promoted) {
            if (!warmMedia) {
                PlaybackDebug.note("telegram-swipe", "clip" to clip.itemKey)
                PlaybackDebug.note(
                    "surface",
                    "action" to "cleared",
                    "reason" to "release-before-prepare",
                    "clip" to clip.itemKey,
                )
            }
            PlaybackDebug.note(
                "prepare",
                "clip" to clip.itemKey,
                "kind" to when {
                    pikpak -> "pikpak-gsy"
                    http -> "x"
                    else -> clip.mediaType
                },
                "quality" to adapter.qualityTier.encode(),
            )
            GSYVideoManager.releaseAllVideos()
            if (pikpakUrl != null) PikPakHub.get(this).activate(pikpakUrl)
            if (resume > 0L || stayPaused) {
                current.play(muted, seekMs = resume.coerceAtLeast(0L), stayPaused = stayPaused)
            } else {
                current.play(muted)
            }
        }
        warmAround(position, clip, state.player.prefetch)
        // Warm the previous/next slots in both directions. Byte prefetch covers
        // farther neighbors while these three players stay ready to promote.
        val warmEngineEnabled = warmMedia && xPlayback.enabled && state.player.prefetch &&
            (!http || state.player.xWarm)
        if (warmEngineEnabled) {
            val tier = adapter.qualityTier
            listOf(1, -1).forEach { offset ->
                val neighbor = state.clips.getOrNull(position + offset) ?: return@forEach
                val url = warmUrlFor(neighbor, tier) ?: return@forEach
                if (url == playbackUrl) return@forEach
                val isPikPak = neighbor.mediaType == "pikpak"
                val isTelegram = neighbor.mediaType == "telegram"
                when (val offer = xPlayback.offerUrl(url)) {
                    XOffer.PREPARE -> PlaybackDebug.note(
                        when {
                            isPikPak -> "pp-prepare-neighbor"
                            isTelegram -> "tg-prepare-neighbor"
                            else -> "x-prepare-early"
                        },
                        "url" to url,
                    )
                    XOffer.ALREADY -> PlaybackDebug.note(
                        when {
                            isPikPak -> "pp-prepare-neighbor"
                            isTelegram -> "tg-prepare-neighbor"
                            else -> "x-prepare-early"
                        },
                        "url" to url,
                        "kept" to "true",
                    )
                    XOffer.SKIP -> Unit
                }
            }
        }
    }

    private fun warmAround(position: Int, clip: ClipEntity, prefetch: Boolean) {
        warmTelegram(position, clip, prefetch)
        warmPikPak(position, clip, prefetch)
        val http = clip.mp4Url.startsWith("http")
        httpNeighbors.prepare(
            clipKey = clip.itemKey,
            httpClip = http,
            playbackUrl = if (http) clip.playbackUrl(adapter.qualityTier) else "",
            neighbors = neighborTargets(model.ui.value.clips, position, adapter.qualityTier),
            prefetch = prefetch,
        )
    }

    private fun neighborTargets(clips: List<ClipEntity>, position: Int, tier: QualityTier): List<NeighborTarget> {
        val dir = if (feedDirection >= 0) 1 else -1
        return FeedWarmPlan.neighborhood(position, clips.size, dir, radius = 2).mapNotNull { index ->
            val clip = clips.getOrNull(index) ?: return@mapNotNull null
            neighborTarget(clip, tier, ahead = (index - position) * dir > 0)
        }
    }

    private fun neighborTarget(clip: ClipEntity, tier: QualityTier, ahead: Boolean): NeighborTarget {
        val selected = clip.playbackSelection(tier)
        val url = clip.playbackUrl(tier)
        val rate = if (selected != null && selected.url == url) selected.bitRate else 0
        return NeighborTarget(url, rate, ahead)
    }

    private fun cancelTelegramPreloads() {
        telegramWarmGeneration++
        telegramPreload?.cancel()
        telegramPreload = null
        val jobs = synchronized(telegramPreloadJobs) {
            val copy = telegramPreloadJobs.values.toList()
            telegramPreloadJobs.clear()
            telegramPreloadDone.clear()
            copy
        }
        jobs.forEach { runCatching { it.cancel() } }
    }

    private fun prefetchTelegramCover(path: String, size: Int) {
        if (path.isBlank()) return
        val file = when {
            path.startsWith("/") -> File(path)
            path.startsWith("file://") -> File(path.removePrefix("file://"))
            else -> null
        } ?: return
        val key = TelegramThumbPlan.coilKey(file)
        lifecycleScope.launch(Dispatchers.IO) {
            runCatching {
                SingletonImageLoader.get(applicationContext).execute(
                    ImageRequest.Builder(applicationContext)
                        .data(file)
                        .size(size)
                        .memoryCacheKey(key)
                        .diskCachePolicy(CachePolicy.DISABLED)
                        .build(),
                )
            }
        }
    }

    private fun telegramWarmUrl(clip: ClipEntity, tier: QualityTier): String? {
        if (clip.mediaType != "telegram" || clip.mp4Url.startsWith("http")) return null
        val chosen = TelegramQualities.select(TelegramClient.get(this).qualities(clip.mediaKey), tier) ?: return null
        if (chosen.fileId <= 0) return null
        return TelegramPlayback.streamUrl(chosen.fileId)
    }

    private fun telegramNeighborKeys(clips: List<ClipEntity>, position: Int): List<String> {
        val currentKey = clips.getOrNull(position)
            ?.takeIf { it.mediaType == "telegram" && !it.mp4Url.startsWith("http") }
            ?.mediaKey
        val dir = if (feedDirection >= 0) 1 else -1
        return FeedWarmPlan.neighborhood(position, clips.size, dir, radius = 2)
            .mapNotNull { index ->
                val clip = clips.getOrNull(index) ?: return@mapNotNull null
                clip.takeIf {
                    it.mediaType == "telegram" && !it.mp4Url.startsWith("http") && it.mediaKey.isNotBlank()
                }?.mediaKey
            }
            .filter { it != currentKey }
            .distinct()
            .take(2)
    }

    private fun telegramWindow(position: Int, clips: List<ClipEntity>, prefetch: Boolean): List<String?> {
        val current = clips.getOrNull(position)
            ?.takeIf { it.mediaType == "telegram" && !it.mp4Url.startsWith("http") && it.mediaKey.isNotBlank() }
            ?.mediaKey
        if (!prefetch) return listOf(current, null, null, null)
        val dir = if (feedDirection >= 0) 1 else -1
        val found = FeedWarmPlan.neighborhood(position, clips.size, dir, radius = 3)
            .mapNotNull { index ->
                val clip = clips.getOrNull(index) ?: return@mapNotNull null
                if (clip.mediaType != "telegram" || clip.mp4Url.startsWith("http") || clip.mediaKey.isBlank()) {
                    return@mapNotNull null
                }
                index to clip.mediaKey
            }
            .distinctBy { it.second }
        val forward = found.filter { (it.first - position) * dir > 0 }.map { it.second }
        val backward = found.filter { (it.first - position) * dir < 0 }.map { it.second }
        val next = forward.firstOrNull() ?: backward.firstOrNull()
        val previous = backward.firstOrNull()?.takeIf { it != next } ?: forward.drop(1).firstOrNull()
        val ahead = (forward.drop(1) + backward).firstOrNull { it != next && it != previous }
        return listOf(current, next, previous, ahead)
    }

    private fun offerTelegramWarmSlot(key: String, url: String) {
        if (url.isBlank()) return
        runOnUiThread {
            if (isFinishing || place.tab != MainTab.Play) return@runOnUiThread
            val state = model.ui.value
            if (!xPlayback.enabled || state.player.confirmMobileData || !state.player.prefetch) return@runOnUiThread
            val nowPosition = binding.pager.currentItem
            if (key !in telegramNeighborKeys(state.clips, nowPosition)) return@runOnUiThread
            when (val offer = xPlayback.offerUrl(url)) {
                XOffer.PREPARE -> PlaybackDebug.note("tg-prepare-neighbor", "url" to url, "key" to key)
                XOffer.ALREADY -> PlaybackDebug.note("tg-prepare-neighbor", "url" to url, "key" to key, "kept" to "true")
                XOffer.SKIP -> Unit
            }
        }
    }

    private fun warmTelegram(position: Int, clip: ClipEntity, prefetch: Boolean) {
        val client = TelegramClient.get(this)
        val clips = model.ui.value.clips
        val window = telegramWindow(position, clips, prefetch)
        val currentKey = window[0]?.takeIf { it.isNotBlank() }
        val next = window[1]?.takeIf { it.isNotBlank() }
        val previous = window[2]?.takeIf { it.isNotBlank() }
        val ahead = window[3]?.takeIf { it.isNotBlank() }
        val tier = model.ui.value.qualityTier
        val signature = listOf(
            tier.encode(),
            currentKey.orEmpty(),
            next.orEmpty(),
            previous.orEmpty(),
            ahead.orEmpty(),
            feedDirection.toString(),
            prefetch.toString(),
        ).joinToString("|")
        val tierKey = tier.encode()
        val desired = if (prefetch) {
            listOfNotNull(next, previous, ahead).distinct().filter { it != currentKey }
        } else {
            emptyList()
        }
        if (signature == warmKey) return
        warmKey = signature
        telegramCurrentKey = currentKey.orEmpty()
        if (currentKey == null && next == null && previous == null && ahead == null) {
            cancelTelegramPreloads()
            client.setPlaybackWindow(null, null, null, null)
            client.pinPreviews(emptyList())
            return
        }
        client.setPlaybackWindow(currentKey, next, previous, ahead)
        reconcileTelegramPreloads(client, desired, tier)
        val qualityKeys = listOfNotNull(currentKey, next, previous, ahead).distinct()
        val snapshotClips = clips.toList()
        val keyToClip = qualityKeys.mapNotNull { key ->
            snapshotClips.firstOrNull { it.mediaKey == key }?.let { key to it }
        }.toMap()
        client.ensureQualities(qualityKeys) { key ->
            if (keyToClip[key] == null) return@ensureQualities
            val chosen = TelegramQualities.select(client.qualities(key), tier) ?: return@ensureQualities
            client.noteMediaFile(key, chosen.fileId)
            if (key != currentKey) offerTelegramWarmSlot(key, TelegramPlayback.streamUrl(chosen.fileId))
        }
        val coverKeys = if (prefetch) listOfNotNull(currentKey, next, previous) else listOfNotNull(currentKey)
        client.pinPreviews(coverKeys)
        coverKeys.forEach { key ->
            client.requestPreview(key) { path -> prefetchTelegramCover(path, 360) }
        }
    }

    private fun reconcileTelegramPreloads(client: TelegramClient, desired: List<String>, tier: QualityTier) {
        val tierKey = tier.encode()
        val desiredIds = desired.map { "$it|$tierKey" }.toSet()
        synchronized(telegramPreloadJobs) {
            val iterator = telegramPreloadJobs.entries.iterator()
            while (iterator.hasNext()) {
                val entry = iterator.next()
                if (entry.key !in desiredIds) {
                    entry.value.cancel()
                    iterator.remove()
                }
            }
        }
        desired.forEach { key ->
            val id = "$key|$tierKey"
            val activeOrDone = synchronized(telegramPreloadJobs) {
                id in telegramPreloadDone || telegramPreloadJobs[id]?.isActive == true
            }
            if (!activeOrDone) {
                val job = lifecycleScope.launch {
                    val result = runCatching {
                        client.preload(key, tier) { url -> offerTelegramWarmSlot(key, url) }
                    }
                    if (result.isSuccess) {
                        synchronized(telegramPreloadJobs) {
                            if (telegramPreloadDone.size >= 256) telegramPreloadDone.clear()
                            telegramPreloadDone += id
                        }
                    }
                }
                synchronized(telegramPreloadJobs) { telegramPreloadJobs[id] = job }
                job.invokeOnCompletion {
                    synchronized(telegramPreloadJobs) {
                        if (telegramPreloadJobs[id] === job) telegramPreloadJobs.remove(id)
                    }
                }
            }
        }
    }

    private fun warmPikPak(position: Int, clip: ClipEntity, prefetch: Boolean, force: Boolean = false) {
        val hub = PikPakHub.get(this)
        if (!prefetch) {
            if (pikpakWarmKey.isNotEmpty()) {
                pikpakWarmKey = ""
                pikpakCoverKey = ""
                hub.cancelWarm()
            }
            return
        }
        val clips = model.ui.value.clips
        val tier = model.ui.value.qualityTier
        val dir = if (feedDirection >= 0) 1 else -1
        fun warmFor(item: ClipEntity?, wantedTier: PikPakWarmTier, ahead: Boolean? = null): PikPakWarm? {
            if (item == null || item.mediaType != "pikpak") return null
            val ref = PikPakRef.parse(item.mediaKey) ?: return null
            val media = PikPakQualities.select(pikpakOptions(item.mediaKey), tier)?.mediaId ?: ref.mediaId
            return PikPakWarm(ref, media, tier = wantedTier, ahead = ahead)
        }
        val currentClip = clips.getOrNull(position)
        val current = warmFor(currentClip, PikPakWarmTier.FULL)
        val items = ArrayList<PikPakWarm>()
        val seen = HashSet<String>()
        current?.let { seen += it.ref.mediaKey() }
        for (index in FeedWarmPlan.neighborhood(position, clips.size, dir, radius = 4)) {
            val item = clips.getOrNull(index) ?: continue
            val distance = FeedWarmPlan.radius(index - position)
            val wanted = when (distance) {
                1 -> PikPakWarmTier.FULL
                2 -> PikPakWarmTier.NEAR
                else -> PikPakWarmTier.FAR
            }
            val warm = warmFor(item, wanted, ahead = (index - position) * dir > 0) ?: continue
            if (!seen.add(warm.ref.mediaKey())) continue
            if (items.size < 9) items += warm
        }
        // Dual-track: warm the fast-start transcode head beside the selected
        // variant so an error/unready primary can fall back without a cold fetch.
        fun fallbackFor(item: ClipEntity?, wanted: PikPakWarmTier): PikPakWarm? {
            if (item == null || item.mediaType != "pikpak") return null
            val ref = PikPakRef.parse(item.mediaKey) ?: return null
            val media = pikpakFallbackMedia(item, tier) ?: return null
            if (media == (PikPakQualities.select(pikpakOptions(item.mediaKey), tier)?.mediaId ?: ref.mediaId)) {
                return null
            }
            return PikPakWarm(ref, media, tier = wanted, ahead = null)
        }
        listOfNotNull(
            fallbackFor(currentClip, PikPakWarmTier.NEAR),
            fallbackFor(clips.getOrNull(position + dir), PikPakWarmTier.FAR),
            fallbackFor(clips.getOrNull(position - dir), PikPakWarmTier.FAR),
        ).forEach { fallback ->
            if (seen.add(fallback.ref.mediaKey() + "|" + fallback.mediaId.orEmpty())) items += fallback
        }
        val key = buildString {
            append(tier.encode()).append('|').append(current?.ref?.mediaKey().orEmpty()).append('|').append(feedDirection)
            items.forEach {
                append('|').append(it.ref.mediaKey()).append(':').append(it.mediaId.orEmpty())
                    .append(':').append(it.tier.name)
            }
        }
        if (key == pikpakWarmKey && !force) return
        pikpakWarmKey = key
        hub.warmWindow(current, items)
        val coverKey = buildString {
            append(position).append('|')
            for (offset in -2..2) {
                val item = clips.getOrNull(position + offset)
                append(item?.itemKey.orEmpty()).append(':').append(item?.mediaKey.orEmpty()).append(';')
            }
        }
        if (coverKey != pikpakCoverKey) {
            pikpakCoverKey = coverKey
            val snapshot = clips.toList()
            lifecycleScope.launch {
                for (offset in listOf(0, 1, -1, 2, -2)) {
                    val item = snapshot.getOrNull(position + offset) ?: continue
                    if (item.mediaType != "pikpak" || item.mediaKey.isBlank()) continue
                    val link = if (item.previewImageUrl.isNotBlank() && !PikPakLinks.expired(item.previewImageUrl)) {
                        item.previewImageUrl
                    } else {
                        runCatching { hub.refreshThumbnail(item.mediaKey) }.getOrDefault("")
                    }
                    if (link.isNotBlank()) {
                        runCatching {
                            SingletonImageLoader.get(applicationContext).execute(
                                ImageRequest.Builder(applicationContext).data(link).build(),
                            )
                        }
                    }
                }
            }
        }
    }

    private fun pikpakFallbackMedia(clip: ClipEntity, tier: QualityTier): String? {
        val ref = PikPakRef.parse(clip.mediaKey) ?: return null
        val selected = PikPakQualities.select(pikpakOptions(clip.mediaKey), tier)?.mediaId ?: ref.mediaId
        val options = pikpakOptions(clip.mediaKey)
            .filter { !it.original && !it.mediaId.isNullOrBlank() && it.mediaId != selected }
        if (options.isEmpty()) return null
        val chosen = options.firstOrNull { it.shortSide in 650..800 }
            ?: options.firstOrNull { it.shortSide in 430..560 }
            ?: options.minByOrNull { it.shortSide.takeIf { side -> side > 0 } ?: Int.MAX_VALUE }
        return chosen?.mediaId
    }

    private fun pikpakFallbackUrl(clip: ClipEntity, tier: QualityTier): String? {
        if (clip.mediaType != "pikpak") return null
        val ref = PikPakRef.parse(clip.mediaKey) ?: return null
        val media = pikpakFallbackMedia(clip, tier) ?: return null
        return PikPakPlayback.streamUrl(ref.gcid, ref.fileId, media)
    }

    private fun pikpakWarmUrl(clip: ClipEntity, tier: QualityTier): String? {
        if (clip.mediaType != "pikpak") return null
        val ref = PikPakRef.parse(clip.mediaKey) ?: return null
        val media = PikPakQualities.select(pikpakOptions(clip.mediaKey), tier)?.mediaId ?: ref.mediaId
        return PikPakPlayback.streamUrl(ref.gcid, ref.fileId, media)
    }

    private fun warmUrlFor(clip: ClipEntity?, tier: QualityTier): String? {
        if (clip == null) return null
        if (clip.mediaType == "pikpak") return pikpakWarmUrl(clip, tier)
        if (clip.mediaType == "telegram" && !clip.mp4Url.startsWith("http")) {
            return telegramWarmUrl(clip, tier)
        }
        if (clip.mp4Url.startsWith("http")) {
            return clip.playbackUrl(tier).takeIf { XPlaybackDirector.isWarmMedia(it) }
        }
        return null
    }

    private fun warmKeepUrls(clips: List<ClipEntity>, position: Int, tier: QualityTier): Set<String> {
        return listOfNotNull(
            warmUrlFor(clips.getOrNull(position - 1), tier),
            warmUrlFor(clips.getOrNull(position + 1), tier),
        ).toSet()
    }

    private fun prioritizeTelegramSelection(position: Int) {
        val clip = model.ui.value.clips.getOrNull(position) ?: return
        if (clip.mediaType != "telegram" || clip.mp4Url.startsWith("http")) return
        val chosen = TelegramQualities.select(
            TelegramClient.get(this).qualities(clip.mediaKey),
            model.ui.value.qualityTier,
        ) ?: return
        if (chosen.fileId <= 0) return
        TelegramClient.get(this).prioritizeSelection(clip.mediaKey, chosen.fileId)
    }

    private fun prioritizePikPakSelection(position: Int) {
        val clip = model.ui.value.clips.getOrNull(position) ?: return
        if (clip.mediaType != "pikpak") return
        val ref = PikPakRef.parse(clip.mediaKey) ?: return
        val media = PikPakQualities.select(pikpakOptions(clip.mediaKey), model.ui.value.qualityTier)?.mediaId ?: ref.mediaId
        PikPakHub.get(this).prioritize(ref.gcid, ref.fileId, media)
    }

    private fun pikpakOptions(mediaKey: String): List<com.holyvideo.app.pikpak.PikPakQuality> {
        val ref = com.holyvideo.app.pikpak.PikPakRef.parse(mediaKey) ?: return emptyList()
        val live = com.holyvideo.app.pikpak.PikPakHub.get(this).cachedQualities(ref.fileId)
        if (live.isNotEmpty()) return live
        val clip = model.ui.value.clips.firstOrNull { it.mediaKey == mediaKey } ?: return emptyList()
        return com.holyvideo.app.pikpak.PikPakQualities.fromDrafts(storedPikPakDrafts(clip))
    }

    private fun storedPikPakDrafts(clip: ClipEntity): List<com.holyvideo.app.pikpak.PikPakVariantDraft> {
        return clip.playbackVariants().map { variant ->
            val media = com.holyvideo.app.pikpak.PikPakPlayback.parse(variant.url)?.third
            com.holyvideo.app.pikpak.PikPakVariantDraft(
                mediaId = media,
                label = variant.label.ifBlank { if (media == null) "原文件" else "" },
                width = variant.width,
                height = variant.height,
                bitRate = variant.bitRate,
                original = media == null,
            )
        }
    }

    private fun resolvePikPak(clip: ClipEntity, seekMs: Long, stayPaused: Boolean) {
        val ref = com.holyvideo.app.pikpak.PikPakRef.parse(clip.mediaKey)
        val holder = visibleHolders().firstOrNull { it.boundClip()?.itemKey == clip.itemKey }
        if (ref == null) {
            holder?.showReadFailure("这一条没有网盘文件编号。")
            return
        }
        resolvingKey = clip.itemKey
        pikpakJob?.cancel()
        val hub = com.holyvideo.app.pikpak.PikPakHub.get(this)
        val tier = model.ui.value.qualityTier
        val stored = com.holyvideo.app.pikpak.PikPakQualities.select(pikpakOptions(clip.mediaKey), tier)
        val firstMedia = stored?.mediaId ?: ref.mediaId
        val firstUrl = com.holyvideo.app.pikpak.PikPakPlayback.streamUrl(ref.gcid, ref.fileId, firstMedia)
        val ready = hub.account().isNotBlank()
        if (ready) {
            hub.activate(firstUrl)
            holder?.playFile(firstUrl, seekMs.coerceAtLeast(0L), stayPaused)
        } else {
            holder?.showBufferNote("正在连接网盘")
        }
        pikpakJob = lifecycleScope.launch {
            try {
                if (!ready) {
                    runCatching { hub.restore() }
                    if (hub.account().isBlank()) {
                        if (stillPikPak(clip)) {
                            visibleHolders().firstOrNull { it.boundClip()?.itemKey == clip.itemKey }
                                ?.showReadFailure("请先登录网盘。")
                        }
                        return@launch
                    }
                    if (!stillPikPak(clip)) return@launch
                    hub.activate(firstUrl)
                    visibleHolders().firstOrNull { it.boundClip()?.itemKey == clip.itemKey }
                        ?.playFile(firstUrl, seekMs.coerceAtLeast(0L), stayPaused)
                    warmPikPak(binding.pager.currentItem, clip, model.ui.value.player.prefetch, force = true)
                }
                // The player keeps the variant it was handed. A refreshed list only
                // relabels it; another pick applies on a quality change or the next open.
                runCatching { hub.loadQualities(ref.fileId, ref.gcid) }
                if (!stillPikPak(clip)) return@launch
                visibleHolders().firstOrNull { it.boundClip()?.itemKey == clip.itemKey }?.refreshQuality()
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (error: Exception) {
                if (stillPikPak(clip) && !ready) {
                    visibleHolders().firstOrNull { it.boundClip()?.itemKey == clip.itemKey }
                        ?.showReadFailure(com.holyvideo.app.pikpak.PikPakErrors.userMessage(error))
                }
            } finally {
                if (resolvingKey == clip.itemKey) resolvingKey = null
            }
        }
    }

    private fun stillPikPak(clip: ClipEntity): Boolean {
        return model.ui.value.clips.getOrNull(binding.pager.currentItem)?.itemKey == clip.itemKey
    }

    private fun resolveTelegram(clip: ClipEntity, seekMs: Long, stayPaused: Boolean, strict: Boolean) {
        resolvingKey = clip.itemKey
        val client = TelegramClient.get(this)
        val generation = client.bumpPlayback()
        telegramJob?.cancel()
        TelegramTapTrace.takeReport("left")?.let { PlaybackDebug.note("tg-trace", *it.toTypedArray()) }
        TelegramTapTrace.begin()
        val holder = visibleHolders().firstOrNull { it.boundClip()?.itemKey == clip.itemKey }
        val promoted = if (strict) null else client.promoteIfReady(clip.mediaKey, model.ui.value.qualityTier)
        if (promoted != null) {
            client.releaseAllSideLoads()
            TelegramTapTrace.mark("ready")
            TelegramTapTrace.mark("message")
            TelegramTapTrace.mark("request")
            TelegramTapTrace.mark("byte")
            TelegramTapTrace.detail("path", "warm")
            traceStart(promoted)
            holder?.showTapTrace()
            PlaybackDebug.note("telegram-prepare", "clip" to clip.itemKey)
            holder?.playFile(promoted, TelegramPlayback.seekAfterBuffer(seekMs), stayPaused)
            return
        }
        client.holdSideLoads(generation)
        TelegramTapTrace.detail("path", "cold")
        telegramJob = lifecycleScope.launch {
            try {
                holder?.showBufferNote(TelegramPlayback.bufferLabel(0, 0, strict))
                try {
                    val url = client.playWhenReady(
                        mediaKey = clip.mediaKey,
                        tier = model.ui.value.qualityTier,
                        strict = strict,
                        onProgress = { line ->
                            if (holder?.boundClip()?.itemKey == clip.itemKey) holder.showBufferNote(line)
                        },
                        shouldContinue = {
                            !isFinishing && model.ui.value.clips.getOrNull(binding.pager.currentItem)?.itemKey == clip.itemKey
                        },
                        generation = generation,
                    )
                    val current = model.ui.value.clips.getOrNull(binding.pager.currentItem)
                    if (current?.itemKey != clip.itemKey) return@launch
                    PlaybackDebug.note("telegram-prepare", "clip" to clip.itemKey)
                    traceStart(url)
                    holder?.playFile(url, TelegramPlayback.seekAfterBuffer(seekMs), stayPaused)
                    holder?.showTapTrace()
                    client.awaitPlaybackHead(generation)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: TelegramException) {
                    if (resolvingKey == clip.itemKey) resolvingKey = null
                    if (error.message == "已取消。") return@launch
                    PlaybackDebug.note("error", "where" to "telegram", "clip" to clip.itemKey)
                    if (holder?.boundClip()?.itemKey == clip.itemKey) {
                        holder.showReadFailure(error.message ?: "没有播出来。")
                    }
                } catch (_: Exception) {
                    if (resolvingKey == clip.itemKey) resolvingKey = null
                    PlaybackDebug.note("error", "where" to "telegram", "clip" to clip.itemKey)
                    if (holder?.boundClip()?.itemKey == clip.itemKey) {
                        holder.showReadFailure("没有播出来。没有改目录。")
                    }
                }
            } finally {
                client.releaseSideLoads(generation)
            }
        }
    }

    private fun traceStart(url: String) {
        TelegramPlayback.fileIdOfStream(url)?.let { TelegramTapTrace.bind(it) }
        TelegramTapTrace.mark("play")
    }

    private fun visibleHolders(): List<FeedAdapter.Holder> {
        val recycler = binding.pager.getChildAt(0) as? RecyclerView ?: return emptyList()
        return buildList {
            for (index in 0 until recycler.childCount) {
                val holder = recycler.getChildViewHolder(recycler.getChildAt(index))
                if (holder is FeedAdapter.Holder) add(holder)
            }
        }
    }

    private fun showPlaylist() {
        val clips = model.ui.value.clips
        if (clips.isEmpty()) return
        beginMenu()
        val client = TelegramClient.get(this)
        openDialog = PlaylistSheet.show(
            activity = this,
            clips = clips,
            currentIndex = binding.pager.currentItem,
            onJump = ::jumpTo,
            onDismiss = {
                playlistWarmJob?.cancel()
                playlistWarmJob = null
                client.focusPreviews(emptyList(), emptyList())
                endMenu()
            },
            requestPreview = { key, onReady ->
                client.requestPreview(key) { path ->
                    if (!isFinishing) {
                        prefetchTelegramCover(path, 360)
                        runOnUiThread { onReady(path) }
                    }
                }
            },
            onPreviewFocus = { visible, nearby ->
                client.focusPreviews(visible, nearby)
                val keys = (visible + nearby).distinct()
                keys.forEach { key ->
                    client.cachedPreview(key)?.let { path -> prefetchTelegramCover(path, 360) }
                }
                playlistWarmJob?.cancel()
                playlistWarmJob = lifecycleScope.launch {
                    repeat(3) { attempt ->
                        if (isFinishing) return@launch
                        if (attempt > 0) {
                            delay(120)
                            keys.forEach { key ->
                                client.cachedPreview(key)?.let { path -> prefetchTelegramCover(path, 360) }
                            }
                        }
                    }
                }
            },
        )
    }

    private fun selectTab(tab: MainTab) {
        val next = ShellNavigation.switchTab(place, tab) ?: return
        showPlace(next, resumePlayback = next.tab == MainTab.Play)
    }

    private fun showPlace(next: ShellPlace, resumePlayback: Boolean) {
        val previous = place.tab
        val leavingPlay = previous == MainTab.Play && next.tab != MainTab.Play
        val returningPlay = resumePlayback && previous != MainTab.Play && next.tab == MainTab.Play
        place = next
        syncLandscapeBars()
        shellBack.isEnabled = ShellNavigation.back(place) != null
        if (leavingPlay) quietForTab()
        val slide = previous != next.tab && (previous == MainTab.Play || next.tab == MainTab.Play)
        applyPlaybackInset(slideOverlay = slide)
        if (leavingPlay || returningPlay) {
            val generation = ++tabMotionGeneration
            // The first callback only reserves the following vsync. pause/resume
            // stays off the frame that draws the first shell step.
            Choreographer.getInstance().postFrameCallback {
                if (generation != tabMotionGeneration || isFinishing) return@postFrameCallback
                Choreographer.getInstance().postFrameCallback {
                    if (generation != tabMotionGeneration || isFinishing) return@postFrameCallback
                    if (leavingPlay && place.tab != MainTab.Play) pauseForTab()
                    if (returningPlay && place.tab == MainTab.Play) resumeFromTab()
                }
            }
        }
        PlaybackDebug.note("tab", "tab" to next.tab.name, "page" to next.page.name, "slide" to slide.toString())
    }

    /** Stops audio on the same frame as the slide. Surface and prefetch work wait for [pauseForTab]. */
    private fun quietForTab() {
        if (TabPlayback.pauseForTab(userPaused)) tabPaused = true
        GSYVideoManager.instance().setNeedMute(true)
        xPlayback.silenceAll()
    }

    private fun onPlayCatalog() {
        userPaused = false
        tabPaused = false
        showPlace(ShellPlace(MainTab.Play), resumePlayback = false)
        binding.pager.post { startRequestedPlayback() }
        PlaybackDebug.note("tab", "tab" to "Play", "reason" to "catalog")
    }

    private fun startRequestedPlayback() {
        if (place.tab != MainTab.Play) return
        val position = binding.pager.currentItem
        val clip = model.ui.value.clips.getOrNull(position)
        val holder = visibleHolders().firstOrNull { it.bindingAdapterPosition == position }
        if (clip != null && holder?.isActiveItem(clip.itemKey) == true) resumeActivePlayback() else playPosition(position)
    }

    private fun pauseForTab() {
        if (TabPlayback.pauseForTab(userPaused)) tabPaused = true
        xPlayback.quiesce()
        GSYVideoManager.onPause()
        httpNeighbors.onHostStop()
        PlaybackDebug.note("tab", "action" to "pause")
    }

    private fun resumeFromTab() {
        if (playersReleased) {
            tabPaused = false
            restartReleasedPlayback()
            PlaybackDebug.note("tab", "action" to "resume", "players" to "recreate")
            return
        }
        if (!TabPlayback.shouldResume(userPaused, tabPaused)) {
            tabPaused = false
            restoreNeighborWarm()
            return
        }
        resumeActivePlayback()
        restoreNeighborWarm()
        PlaybackDebug.note("tab", "action" to "resume")
    }

    /**
     * 解码器已经放掉。回到播放页时按记下的进度重新准备。
     * 人手动暂停过就停在暂停，只是把播放器重新建出来，方便再点一下继续。
     */
    private fun restartReleasedPlayback() {
        if (!playersReleased || place.tab != MainTab.Play) return
        if (!model.ui.value.playerReady) {
            binding.pager.postDelayed({
                if (!isFinishing && playersReleased && place.tab == MainTab.Play) restartReleasedPlayback()
            }, 48)
            return
        }
        val position = binding.pager.currentItem
        val clip = model.ui.value.clips.getOrNull(position) ?: return
        if (restoreSeekMs < 0L) {
            restoreSeekMs = model.resumeMs(clip).coerceAtLeast(0L)
            restorePaused = userPaused
        }
        backgroundIoHeld = false
        playPosition(position)
    }

    private fun resumeActivePlayback() {
        tabPaused = false
        userPaused = false
        GSYVideoManager.instance().setNeedMute(model.ui.value.muted)
        GSYVideoManager.onResume()
        xPlayback.restoreVisible(play = true, volume = if (model.ui.value.muted) 0f else 1f)
        httpNeighbors.onHostStart()
        val position = binding.pager.currentItem
        val clip = model.ui.value.clips.getOrNull(position)
        if (clip != null && model.ui.value.player.prefetch && visibleHolders().any {
                it.bindingAdapterPosition == position && it.isActiveItem(clip.itemKey)
            }
        ) {
            httpNeighbors.onEffectivePlaying(clip.itemKey)
        }
    }

    private fun clearPlaybackCache() {
        // 内存窗口立即清空；磁盘清理与 CmsDiskRangeCache 的索引等待/删文件必须离主线程执行。
        runCatching {
            CmsMediaHeadCache.clear()
            CmsRangeCache.clear()
        }
        val app = applicationContext
        lifecycleScope.launch {
            val cleared = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                val ok = try {
                    GSYVideoManager.instance().clearAllDefaultCache(app)
                    true
                } catch (_: Exception) {
                    false
                }
                runCatching { CmsDiskRangeCache.clearAll() }
                ok
            }
            Toast.makeText(
                this@FeedActivity,
                com.holyvideo.app.ui.compose.hostText(this@FeedActivity, if (cleared) "已清除播放缓存" else "没能清除缓存"),
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    private fun bindUpdateSheet() {
        binding.updateHost.setViewTreeLifecycleOwner(this)
        binding.updateHost.setViewTreeSavedStateRegistryOwner(this)
        binding.updateHost.setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
        lifecycleScope.launch {
            updates.state.collect { state ->
                if (state.showSheet) binding.updateHost.visibility = View.VISIBLE
            }
        }
        binding.updateHost.setContent {
            val state by updates.state.collectAsState()
            val appearance by appearanceState
            com.holyvideo.app.ui.compose.HostLocalization(hostLanguage) {
                UpdateSheetHost(
                    state = state,
                    appearance = appearance,
                    wash = CatalogWashPaint(
                        image = catalogBackground,
                        photo = appearance.backgroundOpacity / 100f,
                    ),
                    onLater = updates::dismiss,
                    onAction = { updates.onAction(this@FeedActivity) },
                    onHostOpen = { open ->
                        binding.updateHost.visibility = if (open) View.VISIBLE else View.GONE
                    },
                )
            }
        }
    }

    /**
     * Source import sheet on its own full-screen host above [playBar]
     * (translationZ 9 > bar 1). Inside pageShell it was covered by the bar,
     * and off screen while the play tab kept the shell off screen.
     */
    private fun bindSourceImportSheet() {
        val host = binding.sourceImportHost
        host.setViewTreeLifecycleOwner(this)
        host.setViewTreeSavedStateRegistryOwner(this)
        host.setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
        host.translationZ = 9f
        lifecycleScope.launch {
            libraryModel.sourceImport.collect { state ->
                if (state !is SourceImportUi.Hidden) host.visibility = View.VISIBLE
            }
        }
        host.setContent {
            val appearance by appearanceState
            com.holyvideo.app.ui.compose.HostLocalization(hostLanguage) {
                SourceImportSheetHost(
                    library = libraryModel,
                    appearance = appearance,
                    wash = CatalogWashPaint(
                        image = catalogBackground,
                        photo = appearance.backgroundOpacity / 100f,
                    ),
                    onHostOpen = { open ->
                        host.visibility = if (open) View.VISIBLE else View.GONE
                    },
                )
            }
        }
    }

    @androidx.compose.runtime.Composable
    private fun catalogContent() {
        val updateState by updates.state.collectAsState()
        val currentPlace by shellPlace
        val appearance by appearanceState
        val feed by model.ui.collectAsState()
        AppShell(
            place = currentPlace,
            appearance = appearance,
            player = feed.player,
            muted = feed.muted,
            library = libraryModel,
            landscape = landscape,
            chromeVisible = chromeVisible,
            extraBottomPx = shellExtraBottom.intValue,
            onTab = ::selectTab,
            onOpenTheme = { showPlace(ShellNavigation.openTheme(), resumePlayback = false) },
            onBackTheme = { showPlace(ShellPlace(MainTab.Settings), resumePlayback = false) },
            onOpenAbout = { showPlace(ShellNavigation.openAbout(), resumePlayback = false) },
            onBackAbout = { showPlace(ShellPlace(MainTab.Settings), resumePlayback = false) },
            onAppearance = { value ->
                val shown = appearanceState.value
                val next = appearanceLatch.edit(shown, value.normalized())
                appearanceState.value = next
                syncCatalogBackground(next.customBackground)
                warmCatalogShell()
                lifecycleScope.launch { appearanceSink.submit(next) }
            },
            onSettings = { next -> model.updatePlayer { next } },
            onMuted = { muted ->
                model.setMuted(muted)
                GSYVideoManager.instance().setNeedMute(muted)
                visibleHolders().forEach { holder -> holder.renderMute(muted) }
            },
            onClearCache = { clearPlaybackCache() },
            onExportDebug = ::exportDebugLog,
            updateSummary = updateState.summary,
            updateEnabled = updateState.check != UpdateCheck.Checking,
            onCheckUpdate = updates::checkFromSettings,
            xCollect = xCollectModel,
            telegramCollect = telegramCollectModel,
            onOpenImport = { showPlace(ShellNavigation.openImport(), resumePlayback = false) },
            onBackImport = { showPlace(ShellPlace(MainTab.Resources), resumePlayback = false) },
            onPickFile = { libraryPicker.launch(launchImportTypes()) },
            onExportGenerated = { name, text ->
                pendingGenerated = text
                saveGenerated.launch(name)
            },
            onExportAll = { exportAll.launch(DocumentSave.PLAYLIST_NAME) },
            slot = catalogBackdrop,
            onKeyboard = ::onKeyboard,
            catalogBackground = catalogBackground,
            catalogBar = catalogBarLink,
            onPickBackground = {
                backgroundPicker.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                )
            },
            language = hostLanguage,
            onLanguage = { tag ->
                com.holyvideo.app.leepark.ParkLanguage.write(this, tag)
                hostLanguage = tag
                val effective = com.holyvideo.app.leepark.ParkLanguage.effectiveTag(this, tag)
                java.util.Locale.setDefault(java.util.Locale.forLanguageTag(effective))
            },
        )
    }

    private fun syncCatalogBackground(custom: Boolean, force: Boolean = false) {
        if (!force && custom == backgroundPainted && !backgroundPending && (!custom || catalogBackground != null)) return
        backgroundPainted = custom
        val generation = ++backgroundGeneration
        backgroundJob?.cancel()
        if (!custom) {
            backgroundPending = false
            catalogBackground = null
            return
        }
        backgroundPending = true
        shellWarmToken = null
        backgroundJob = lifecycleScope.launch(Dispatchers.IO) {
            val bitmap = CatalogBackgroundStore.load(this@FeedActivity)
            withContext(Dispatchers.Main.immediate) {
                if (generation != backgroundGeneration || isFinishing) return@withContext
                catalogBackground = bitmap
                backgroundPending = false
                binding.pageShell.post { warmCatalogShell() }
            }
        }
    }

    @androidx.compose.runtime.Composable
    private fun barContent() {
        val currentPlace by shellPlace
        val appearance by appearanceState
        val mix = if (!mixReady && currentPlace.tab != MainTab.Play) 1f else catalogMix
        com.holyvideo.app.ui.compose.HostLocalization(hostLanguage) {
            SharedTabBar(
                place = currentPlace,
                appearance = appearance,
                landscape = landscape,
                chromeVisible = chromeVisible,
                slot = catalogBackdrop,
                catalogMix = mix,
                onTab = ::selectTab,
                onBarHeight = { height ->
                    if (height != barHeightPx) {
                        barHeightPx = height
                        applyPlaybackInset()
                    }
                },
                onKeyboard = ::onKeyboard,
                catalogBar = catalogBarLink,
            )
        }
    }

    private fun onKeyboard(open: Boolean) {
        if (open == keyboardOpen) return
        keyboardOpen = open
        applyPlaybackInset()
    }

    private var shellWarmToken: String? = null
    private var appearanceApplied = false
    private var backgroundPending = false
    private var backgroundGeneration = 0
    private var backgroundJob: Job? = null
    private var warmGeneration = 0
    private var tabMotionGeneration = 0

    private fun shellFrames(): ShellFrameLog? {
        val debug = (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
        if (!debug) return null
        return ShellFrameLog(java.io.File(cacheDir, ShellFrameLog.FILE_NAME))
    }

    private val shellSlide: ShellSlideDriver by lazy {
        ShellSlideDriver(
            shell = binding.pageShell,
            root = binding.root,
            durationScale = {
                runCatching {
                    Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE)
                }.getOrDefault(1f)
            },
            stillExiting = { place.tab == MainTab.Play },
            widthPx = { shellWidth() },
            onFrame = { onShellFrame() },
            frameLog = shellFrames(),
        )
    }

    private fun shellWidth(): Int {
        val shell = binding.pageShell
        return if (shell.width > 0) shell.width else binding.root.width
    }

    private fun applyShellPlan(plan: ShellSlidePlan) {
        shellSlide.apply(plan)
    }

    /**
     * The shell moves by [android.view.View.setTranslationX]. The resident bar
     * advances its sample while that move is in progress. The custom picture is
     * already inside the wash, so this does not take a new sample of the shell.
     * A resting frame does neither.
     *
     * [translationX] defaults to the view. Warm-up passes synthetic positions
     * while the view itself stays fully off-screen.
     */
    private fun onShellFrame(translationX: Float = binding.pageShell.translationX) {
        val shell = binding.pageShell
        val next = BarTone.mix(translationX, shellWidth().toFloat())
        val changed = !mixReady || next != catalogMix
        mixReady = true
        if (next != catalogMix) catalogMix = next
        val redraw = BarTone.shouldRedraw(shellSlide.sliding, changed)
        catalogBackdrop.advanceSample(redraw)
        if (!redraw) return
        binding.playBar.invalidate()
        val appearance = appearanceState.value
        if (appearance.blur || appearance.liquidGlass) {
            shell.invalidate()
        }
    }

    private fun syncShellVisibility(slideOverlay: Boolean = false) {
        val pages = place.tab != MainTab.Play
        val showBar = ShellNavigation.showBar(place, landscape, chromeVisible, keyboardOpen)
        binding.playBar.visibility = if (showBar) View.VISIBLE else View.GONE
        binding.pageShell.translationZ = 0f
        binding.playBar.translationZ = 1f
        binding.updateHost.translationZ = 8f
        shellSlide.sync(onCatalog = pages, slide = slideOverlay)
    }

    /**
     * The catalog shell used to be GONE until the first leave, so that gesture
     * paid for the first composition and the first backdrop draw. Keep it
     * [View.VISIBLE] but fully off-screen, draw a few frames, and sample the
     * glass path at synthetic translations. Park only after the saved
     * appearance and custom background are already in this composition.
     * This does not pause the player and does not delay the gesture.
     */
    private fun warmCatalogShell() {
        if (place.tab != MainTab.Play) return
        if (!appearanceApplied || backgroundPending) return
        val shell = binding.pageShell
        val width = shellWidth()
        if (width <= 0) {
            shell.post { warmCatalogShell() }
            return
        }
        val travel = ShellMotion.travelPx(width)
        if (shellSlide.sliding) return
        if (shell.visibility == View.VISIBLE && shell.translationX < travel - 1f) return
        val appearance = appearanceState.value
        val token = listOf(
            appearance.choice.stored,
            appearance.monet,
            appearance.blur,
            appearance.floatingBar,
            appearance.liquidGlass,
            appearance.customBackground,
            appearance.backgroundOpacity,
            catalogBackground != null,
        ).joinToString(":")
        if (token == shellWarmToken && shell.visibility != View.VISIBLE) return
        val generation = ++warmGeneration
        shell.translationX = travel
        shell.visibility = View.VISIBLE
        PlaybackDebug.note("shell-warm", "reason" to "offscreen-first-draw")
        val samples = floatArrayOf(travel, travel * 0.67f, travel * 0.33f, 0f)
        var step = 0
        val observer = shell.viewTreeObserver
        observer.addOnPreDrawListener(object : android.view.ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                if (generation != warmGeneration || place.tab != MainTab.Play || !shellSlide.warmParkAllowed()) {
                    if (observer.isAlive) observer.removeOnPreDrawListener(this)
                    return true
                }
                if (step < samples.size) {
                    onShellFrame(samples[step])
                    step += 1
                    onShellFrame(travel)
                    return true
                }
                if (observer.isAlive) observer.removeOnPreDrawListener(this)
                shell.post {
                    if (generation != warmGeneration || place.tab != MainTab.Play) return@post
                    if (!shellSlide.warmParkAllowed()) return@post
                    onShellFrame(travel)
                    shellWarmToken = token
                    applyShellPlan(ShellMotion.park(shellWidth()))
                }
                return true
            }
        })
    }

    private fun applyPlaybackInset(slideOverlay: Boolean = false) {
        syncShellVisibility(slideOverlay)
        val visible = ShellNavigation.showBar(place, landscape, chromeVisible, keyboardOpen)
        val cover = ShellNavigation.barCoversPlayback(place, visible)
        adapter.bottomInset = ShellNavigation.playbackBottomInset(systemBottom, barHeightPx, cover)
        if (barHeightPx > 0 && place.tab != MainTab.Play) {
            lastCatalogBarHeightPx = barHeightPx
        }
        val measuredExtra = ShellNavigation.pageExtraBottomPx(systemBottom, barHeightPx, visible)
        val heldExtra = ShellNavigation.pageExtraBottomPx(systemBottom, lastCatalogBarHeightPx, true)
        shellExtraBottom.intValue = ShellNavigation.rootPagerExtraBottomPx(
            place = place,
            barVisible = visible,
            measuredPx = measuredExtra,
            heldPx = heldExtra,
        )
        visibleHolders().forEach { it.layoutChrome() }
    }

    private fun bootPikPak(clips: List<ClipEntity>) {
        if (pikpakBooted || clips.none { it.mediaType == "pikpak" }) return
        pikpakBooted = true
        lifecycleScope.launch {
            runCatching { com.holyvideo.app.pikpak.PikPakHub.get(this@FeedActivity).restore() }
        }
    }

    private fun bootTelegram(clips: List<ClipEntity>) {
        if (telegramBooted || clips.none { it.mediaType == "telegram" }) return
        telegramBooted = true
        lifecycleScope.launch {
            runCatching { TelegramClient.get(this@FeedActivity).start() }
        }
    }

    private fun showQuality() {
        val clip = model.ui.value.clips.getOrNull(binding.pager.currentItem) ?: return
        if (clip.mediaType == "pikpak") {
            beginMenu()
            lifecycleScope.launch {
                val ref = com.holyvideo.app.pikpak.PikPakRef.parse(clip.mediaKey)
                val options = if (ref == null) {
                    emptyList()
                } else {
                    runCatching {
                        com.holyvideo.app.pikpak.PikPakHub.get(this@FeedActivity).loadQualities(ref.fileId, ref.gcid)
                    }.getOrElse { pikpakOptions(clip.mediaKey) }
                }
                if (isFinishing) return@launch
                visibleHolders().forEach { it.refreshQuality() }
                val variants = if (ref == null) {
                    emptyList()
                } else {
                    com.holyvideo.app.pikpak.PikPakQualities.asVariants(ref.gcid, ref.fileId, options)
                }
                openDialog = QualitySheet.show(
                    activity = this@FeedActivity,
                    variants = variants,
                    tier = model.ui.value.qualityTier,
                    landscape = landscape,
                    topInsetPx = adapter.topInset,
                    bottomInsetPx = adapter.bottomInset,
                    startInsetPx = adapter.startInset,
                    endInsetPx = adapter.endInset,
                    onPick = { model.setQualityTier(it) },
                    onDismiss = ::endMenu,
                    pikpak = true,
                    anchorOnScreen = qualityAnchor(),
                )
            }
            return
        }
        if (clip.mediaType == "telegram" && !clip.mp4Url.startsWith("http")) {
            beginMenu()
            lifecycleScope.launch {
                val started = System.nanoTime()
                val loaded = runCatching {
                    TelegramClient.get(this@FeedActivity).loadQualities(clip.mediaKey)
                }
                val elapsed = (System.nanoTime() - started) / 1_000_000
                val options = loaded.getOrElse { error ->
                    ScreenLog.fail("quality", error.javaClass.simpleName, elapsed)
                    TelegramClient.get(this@FeedActivity).qualities(clip.mediaKey)
                }
                if (loaded.isSuccess) ScreenLog.timed("quality", "telegram-load", elapsed)
                if (isFinishing) return@launch
                visibleHolders().forEach { it.refreshQuality() }
                openDialog = QualitySheet.show(
                    activity = this@FeedActivity,
                    variants = com.holyvideo.app.telegram.TelegramQualities.asVariants(options),
                    tier = model.ui.value.qualityTier,
                    landscape = landscape,
                    topInsetPx = adapter.topInset,
                    bottomInsetPx = adapter.bottomInset,
                    startInsetPx = adapter.startInset,
                    endInsetPx = adapter.endInset,
                    onPick = { model.setQualityTier(it) },
                    onDismiss = ::endMenu,
                    telegram = true,
                    anchorOnScreen = qualityAnchor(),
                )
            }
            return
        }
        beginMenu()
        openDialog = QualitySheet.show(
            activity = this,
            variants = clip.playbackVariants(),
            tier = model.ui.value.qualityTier,
            landscape = landscape,
            topInsetPx = adapter.topInset,
            bottomInsetPx = adapter.bottomInset,
            startInsetPx = adapter.startInset,
            endInsetPx = adapter.endInset,
            onPick = { model.setQualityTier(it) },
            onDismiss = ::endMenu,
            anchorOnScreen = qualityAnchor(),
        )
    }

    private fun qualityAnchor(): android.graphics.Rect? {
        val index = binding.pager.currentItem
        val holder = visibleHolders().firstOrNull { it.bindingAdapterPosition == index }
            ?: visibleHolders().firstOrNull()
        return holder?.qualityButtonOnScreen()
    }

    private fun beginMenu() {
        menuOpen += 1
        scheduleAutoHide()
    }

    private fun endMenu() {
        openDialog = null
        menuOpen = (menuOpen - 1).coerceAtLeast(0)
        scheduleAutoHide()
    }

    private fun jumpTo(index: Int) {
        val count = adapter.itemCount
        if (count <= 0) return
        val target = PlaylistNavigation.coerceIndex(count, index)
        userPaused = false
        val same = binding.pager.currentItem == target
        if (!same) {
            binding.pager.setCurrentItem(target, false)
            model.saveIndex(target)
        }
        renderCounter(target)
        binding.pager.post {
            if (same) {
                visibleHolders().firstOrNull { it.bindingAdapterPosition == target }?.playFromUser()
                    ?: playPosition(target)
            } else {
                playPosition(target)
            }
        }
    }

    private fun showCatalogs() {
        lifecycleScope.launch {
            val choices = model.catalogChoices()
            showSheet("选择目录", choices) { id -> model.setCatalog(id) }
        }
    }

    private fun showAccounts() {
        val state = model.ui.value
        val rows = listOf("" to "全部账号") + state.accounts.map { it to "@$it" }
        showSheet("筛选账号", rows) { account -> model.setAccount(account) }
    }

    private fun showSheet(title: String, rows: List<Pair<String, String>>, onPick: (String) -> Unit) {
        val dialog = BottomSheetDialog(this)
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(28))
            setBackgroundColor(getColor(R.color.ink))
        }
        column.addView(TextView(this).apply {
            text = title
            setTextColor(getColor(R.color.paper))
            textSize = 18f
            setPadding(0, 0, 0, dp(12))
        })
        rows.forEach { (id, label) ->
            column.addView(TextView(this).apply {
                text = label
                setTextColor(getColor(R.color.paper))
                textSize = 16f
                setPadding(0, dp(14), 0, dp(14))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
                setOnClickListener {
                    onPick(id)
                    dialog.dismiss()
                }
            })
        }
        dialog.setContentView(column)
        dialog.show()
    }

    private fun launchImport() {
        importPicker.launch(launchImportTypes())
    }

    private fun launchImportTypes() = arrayOf(
        "application/json",
        "text/csv",
        "text/comma-separated-values",
        "text/markdown",
        "text/plain",
        "application/octet-stream",
        "*/*",
    )

    private fun openPost(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, com.holyvideo.app.ui.compose.hostText(this, "没有可打开链接的应用"), Toast.LENGTH_SHORT).show()
        }
    }

    private fun rematch(clip: ClipEntity) {
        lifecycleScope.launch {
            val count = (application as HolyVideoApp).repository.rematchPost(clip.catalogId, clip.postId)
            val message = if (count > 0) "匹配到 $count 条直链" else "还是没有直链"
            Toast.makeText(this@FeedActivity, com.holyvideo.app.ui.compose.hostText(this@FeedActivity, message), Toast.LENGTH_SHORT).show()
            model.refresh()
        }
    }

    private fun onMuteClicked() {
        val next = !model.ui.value.muted
        model.toggleMute()
        GSYVideoManager.instance().setNeedMute(next)
        visibleHolders().forEach { it.renderMute(next) }
    }

    private fun lockOrientation(enabled: Boolean) {
        if (model.ui.value.player.followSensor) {
            model.updatePlayer { it.copy(followSensor = false) }
            Toast.makeText(this, com.holyvideo.app.ui.compose.hostText(this, "已改回手动控制方向"), Toast.LENGTH_SHORT).show()
        }
        setLandscape(enabled)
    }

    private fun setLandscape(enabled: Boolean) {
        val entering = enabled && !landscape
        landscape = enabled
        backToPortrait.isEnabled = enabled
        adapter.screenLandscape = enabled
        applyRequestedOrientation()
        applyOrientationUi()
        if (entering && PlayerChrome.showChromeOnEnterLandscape()) {
            setChromeVisible(true)
        } else {
            scheduleAutoHide()
        }
    }

    private fun applyRequestedOrientation() {
        requestedOrientation = when {
            model.ui.value.player.followSensor -> ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
            landscape -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            else -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
    }

    private fun applyPlayerChrome(state: FeedUi) {
        val player = state.player
        val prefetchWas = shownPlayer.prefetch
        val warmWas = shownPlayer.xWarm
        adapter.playbackSpeed = player.speed
        adapter.loopPlayback = player.loop
        adapter.autoNextPlayback = player.autoNext
        adapter.longPressBoost = player.longPressSpeed
        adapter.scaleMode = player.scale
        adapter.releaseOnAudioFocusLoss = player.releaseOnAudioFocusLoss
        adapter.confirmMobileData = player.confirmMobileData
        if (player.keepScreenOn) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        val changed = !playerApplied || shownPlayer != player
        val prefetchChanged = playerApplied && prefetchWas != player.prefetch
        val warmChanged = playerApplied && warmWas != player.xWarm
        shownPlayer = player
        playerApplied = true
        xEngine.releaseOnFocusLoss = player.releaseOnAudioFocusLoss
        val warmTurnedOff = warmChanged && !player.xWarm
        xPlayback.setEnabled(player.xWarm)
        PlaybackDebug.log.enabled = player.debugLog
        adapter.showDebugTrace = player.debugLog
        if (!changed) return
        applyRequestedOrientation()
        visibleHolders().forEach {
            it.applyPlayerSettings()
            it.showTapTrace()
        }
        scheduleAutoHide()
        if (prefetchChanged) syncHttpPrefetch(state, player.prefetch)
        if (warmTurnedOff) {
            val position = binding.pager.currentItem
            visibleHolders().firstOrNull { it.bindingAdapterPosition == position }?.idle()
            playPosition(position)
        } else if (warmChanged) {
            syncXWarm(state)
        }
    }

    private fun syncXWarm(state: FeedUi) {
        val position = binding.pager.currentItem
        val clip = state.clips.getOrNull(position) ?: return
        val http = clip.mp4Url.startsWith("http")
        warmCurrentHttp = http
        val holder = visibleHolders().firstOrNull { it.bindingAdapterPosition == position }
        val stillPlaying = http && holder?.playingHttpItemKey() == clip.itemKey
        if (state.player.prefetch && stillPlaying) httpNeighbors.refresh()
    }

    private fun syncHttpPrefetch(state: FeedUi, enabled: Boolean) {
        val position = binding.pager.currentItem
        val clip = state.clips.getOrNull(position) ?: return
        val http = clip.mp4Url.startsWith("http")
        warmCurrentHttp = http
        val holder = visibleHolders().firstOrNull { it.bindingAdapterPosition == position }
        httpNeighbors.onPrefetchToggled(
            enabled = enabled,
            clipKey = clip.itemKey,
            httpClip = http,
            playbackUrl = if (http) clip.playbackUrl(state.qualityTier) else "",
            neighbors = neighborTargets(state.clips, position, state.qualityTier),
            stillPlaying = http && holder?.playingHttpItemKey() == clip.itemKey,
        )
        if (!enabled) xPlayback.cancelWarm()
        warmAround(position, clip, enabled)
    }

    private fun applyOrientationUi() {
        updatePagerInput()
        applyTopChipWidths()
        applyTopChrome()
        visibleHolders().forEach { it.updatePresentation() }
        syncLandscapeBars()
        applyPlaybackInset()
    }

    private fun importPlayerVisible(): Boolean {
        return place.tab == MainTab.Play && place.page == ShellPage.Root
    }

    private fun syncLandscapeBars() {
        landscapeBars?.sync(landscape, importPlayerVisible())
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        landscapeBars?.onTopDown(ev, dp(48))
        return super.dispatchTouchEvent(ev)
    }

    private fun applyTopChipWidths() {
        binding.catalogButton.maxWidth = dp(if (landscape) 120 else 160)
        binding.accountButton.maxWidth = dp(if (landscape) 96 else 120)
    }

    private fun touchChrome() {
        if (!chromeVisible) return
        scheduleAutoHide()
    }

    private fun scheduleAutoHide() {
        chromeHandler.removeCallbacks(hideChrome)
        val delay = PlayerChrome.autoHideDelayMs(
            landscape = landscape,
            chromeVisible = chromeVisible,
            scrubbing = scrubbing,
            menuOpen = menuOpen > 0,
            hideAfterMs = model.ui.value.player.landscapeHideMs,
        )
        if (delay != null) chromeHandler.postDelayed(hideChrome, delay)
    }

    private fun applyTopChrome() {
        FeedTopBar.apply(binding.topBar, landscape, chromeVisible)
        binding.chromeLabel.text = com.holyvideo.app.ui.compose.hostText(this, if (chromeVisible) "隐藏" else "显示")
        binding.chromeToggle.contentDescription = com.holyvideo.app.ui.compose.hostText(this, if (chromeVisible) "隐藏界面" else "显示界面")
        if (landscape) {
            binding.topBar.gravity = Gravity.CENTER_VERTICAL or if (chromeVisible) Gravity.START else Gravity.END
        }
    }

    private fun setChromeVisible(visible: Boolean) {
        chromeVisible = visible
        adapter.chromeVisible = visible
        applyTopChrome()
        visibleHolders().forEach { it.layoutChrome() }
        applyPlaybackInset()
        scheduleAutoHide()
    }

    private fun updatePagerInput() {
        binding.pager.isUserInputEnabled = !landscape && !scrubbing
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        openDialog?.let { dialog ->
            if (dialog.isShowing) dialog.dismiss() else endMenu()
        }
        val now = newConfig.orientation == Configuration.ORIENTATION_LANDSCAPE
        val entering = now && !landscape
        if (now != landscape) {
            landscape = now
            backToPortrait.isEnabled = now
            adapter.screenLandscape = now
        }
        applyOrientationUi()
        if (entering && PlayerChrome.showChromeOnEnterLandscape()) {
            setChromeVisible(true)
        } else {
            scheduleAutoHide()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        val holder = visibleHolders().firstOrNull { it.bindingAdapterPosition == binding.pager.currentItem }
        outState.putLong(STATE_POSITION, holder?.playbackPosition() ?: 0L)
        outState.putBoolean(STATE_PAUSED, userPaused)
        outState.putBoolean(STATE_LANDSCAPE, landscape)
        outState.putInt(STATE_INDEX, binding.pager.currentItem)
        outState.putString(STATE_TAB, place.tab.name)
        outState.putString(STATE_PAGE, place.page.name)
        outState.putString(STATE_CMS_CATALOG, place.cmsCatalogId)
        outState.putString(STATE_CMS_VOD, place.cmsVodId)
        outState.putString(STATE_CMS_TITLE, place.cmsTitle)
        outState.putString(STATE_CMS_PIC, place.cmsPic)
        outState.putString(STATE_CMS_BACK, packCmsFrames(place.cmsBack))
        outState.putString(STATE_CMS_STREAM, place.cmsStream)
        outState.putString(STATE_CMS_LIST_KIND, place.cmsListKind)
        outState.putString(STATE_CMS_LIST_ID, place.cmsListId)
        outState.putString(STATE_CMS_LIST_TITLE, place.cmsListTitle)
        outState.putBoolean(STATE_TAB_PAUSED, tabPaused)
        super.onSaveInstanceState(outState)
    }

    override fun onStart() {
        super.onStart()
        PlaybackDebug.note("lifecycle", "state" to "start")
        // 暂停期间先别恢复预取，等 onResume 确认首页又在前台。
        if (place.tab == MainTab.Play && !backgroundIoHeld) httpNeighbors.onHostStart()
    }

    override fun onResume() {
        super.onResume()
        if (place.tab != MainTab.Play) {
            backgroundIoHeld = false
            pauseForTab()
            model.refresh()
            return
        }
        if (playersReleased) {
            backgroundIoHeld = false
            if (tabPaused) resumeFromTab() else restartReleasedPlayback()
            model.refresh()
            return
        }
        if (tabPaused) {
            backgroundIoHeld = false
            resumeFromTab()
            model.refresh()
            return
        }
        releaseBackgroundIo()
        if (!userPaused) {
            GSYVideoManager.onResume()
            xPlayback.restoreVisible(play = true, volume = if (model.ui.value.muted) 0f else 1f)
        }
        val position = binding.pager.currentItem
        val clip = model.ui.value.clips.getOrNull(position)
        if (clip != null && clip.mediaType == "pikpak" && !userPaused) {
            pikpakWarmUrl(clip, adapter.qualityTier)?.let { PikPakHub.get(this).activate(it) }
        }
        if (clip != null && model.ui.value.player.prefetch && visibleHolders().any {
                it.bindingAdapterPosition == position && it.isActiveItem(clip.itemKey)
            }
        ) {
            httpNeighbors.onEffectivePlaying(clip.itemKey)
        }
        model.refresh()
    }

    override fun onPause() {
        rememberCurrentPosition()
        super.onPause()
        xPlayback.quiesce()
        GSYVideoManager.onPause()
        holdBackgroundIo()
    }

    /**
     * 进入 LeePark 时首页会先 onPause。这里只停新的邻条预取、Telegram 邻条下载和 PikPak 预热。
     * 播放器和解码器要等 [releasePlayersForBackground] 才真正放掉。
     */
    private fun holdBackgroundIo() {
        if (backgroundIoHeld) return
        backgroundIoHeld = true
        neighborsNeedWarm = true
        httpNeighbors.onHostStop()
        telegramPreload?.cancel()
        cancelTelegramPreloads()
        if (telegramCurrentKey.isNotEmpty()) {
            TelegramClient.get(this).setPlaybackWindow(telegramCurrentKey, null, null, null)
            warmKey = ""
        }
        if (pikpakWarmKey.isNotEmpty()) {
            pikpakWarmKey = ""
            runCatching { PikPakHub.get(this).cancelWarm() }
        }
        if (pikpakBooted) runCatching { PikPakHub.get(this).pauseActive() }
    }

    /** 回到播放页时恢复邻条预取。人不在播放页就保持停住，等切回播放再铺。 */
    private fun releaseBackgroundIo() {
        if (!backgroundIoHeld) return
        backgroundIoHeld = false
        if (place.tab != MainTab.Play || tabPaused) return
        httpNeighbors.onHostStart()
        restoreNeighborWarm()
    }

    private fun restoreNeighborWarm() {
        if (!neighborsNeedWarm) return
        if (place.tab != MainTab.Play || tabPaused) return
        neighborsNeedWarm = false
        val state = model.ui.value
        val position = binding.pager.currentItem
        val clip = state.clips.getOrNull(position) ?: return
        warmKey = ""
        pikpakWarmKey = ""
        warmTelegram(position, clip, state.player.prefetch)
        warmPikPak(position, clip, state.player.prefetch)
        val http = clip.mp4Url.startsWith("http")
        httpNeighbors.prepare(
            clipKey = clip.itemKey,
            httpClip = http,
            playbackUrl = if (http) clip.playbackUrl(adapter.qualityTier) else "",
            neighbors = neighborTargets(state.clips, position, adapter.qualityTier),
            prefetch = state.player.prefetch,
        )
        if (state.player.prefetch) httpNeighbors.onEffectivePlaying(clip.itemKey)
    }

    override fun onStop() {
        PlaybackDebug.note("lifecycle", "state" to "stop")
        PlaybackDebug.log.flush()
        releasePlayersForBackground()
        super.onStop()
    }

    /**
     * 首页进后台（打开「网站」或被别的页面盖住）时放掉主进程的播放器。
     * GSY、Media3 解码器、邻条预取和正在下的当前条都停。不杀进程。
     * 回到资源页不会自动开播；回到播放页由 [restartReleasedPlayback] 按进度重建。
     */
    internal fun releasePlayersForBackground() {
        if (playersReleased || !::binding.isInitialized) return
        rememberCurrentPosition()
        val hadPikpakWarm = pikpakWarmKey.isNotEmpty()
        holdBackgroundIo()
        telegramJob?.cancel()
        telegramJob = null
        pikpakJob?.cancel()
        pikpakJob = null
        if (preloaderLazy.isInitialized()) preloader.cancel()
        visibleHolders().forEach { runCatching { it.idle() } }
        when {
            xPlaybackLazy.isInitialized() -> runCatching { xPlayback.release() }
            xEngineLazy.isInitialized() -> runCatching { xEngine.release() }
        }
        runCatching { GSYVideoManager.releaseAllVideos() }
        if (telegramCurrentKey.isNotEmpty()) {
            runCatching { TelegramClient.get(this).setPlaybackWindow(null, null, null, null) }
            telegramCurrentKey = ""
            warmKey = ""
        }
        if (hadPikpakWarm) {
            pikpakWarmKey = ""
            runCatching { PikPakHub.get(this).cancelWarm() }
        }
        runCatching { PikPakHub.get(this).deactivateAll() }
        cancelTelegramPreloads()
        playersReleased = true
        PlaybackDebug.note("players", "action" to "release", "reason" to "background")
    }

    private fun rememberCurrentPosition() {
        val holder = visibleHolders().firstOrNull { it.bindingAdapterPosition == binding.pager.currentItem } ?: return
        val clip = holder.boundClip() ?: return
        model.notePosition(clip.catalogId, clip.itemKey, holder.playbackPosition())
    }

    override fun onDestroy() {
        landscapeBars?.dispose()
        if (::binding.isInitialized) binding.root.removeCallbacks(autoUpdateCheck)
        chromeHandler.removeCallbacks(hideChrome)
        PlaybackDebug.note("lifecycle", "state" to "destroy")
        httpNeighbors.onExit()
        PlaybackDebug.note("slot-release", "reason" to "destroy")
        PlaybackDebug.log.flush()
        if (xPlaybackLazy.isInitialized()) runCatching { xPlayback.release() }
        if (pikpakBooted) runCatching { PikPakHub.get(this).deactivateAll() }
        GSYVideoManager.releaseAllVideos()
        super.onDestroy()
    }

    @Suppress("DEPRECATION")
    private fun exportDebugLog() {
        val info = packageManager.getPackageInfo(packageName, 0)
        val code = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
        val exportInfo = DebugExportInfo(
            versionName = info.versionName ?: "unknown",
            versionCode = code,
            manufacturer = Build.MANUFACTURER,
            model = Build.MODEL,
            androidRelease = Build.VERSION.RELEASE,
        )
        Thread({
            try {
                val text = PlaybackDebug.log.export(exportInfo)
                runOnUiThread {
                    if (isFinishing) return@runOnUiThread
                    pendingDebugLog = text
                    saveDebugLog.launch(DocumentSave.DEBUG_LOG_NAME)
                }
            } catch (_: Exception) {
                runOnUiThread {
                    if (!isFinishing) Toast.makeText(this, com.holyvideo.app.ui.compose.hostText(this, "暂时导不出调试日志"), Toast.LENGTH_SHORT).show()
                }
            }
        }, "holyvideo-debug-export").apply { isDaemon = true }.start()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    companion object {
        private const val WARM_PLAYER_SLOTS = 3
        private const val SPLASH_HOLD_MS = 1_000L
        private const val STATE_POSITION = "playback_position"
        private const val STATE_PAUSED = "playback_paused"
        private const val STATE_LANDSCAPE = "playback_landscape"
        private const val STATE_INDEX = "playback_index"
        private const val STATE_TAB = "feed.tab"
        private const val STATE_PAGE = "feed.page"
        private const val STATE_CMS_CATALOG = "feed.cmsCatalog"
        private const val STATE_CMS_VOD = "feed.cmsVod"
        private const val STATE_CMS_TITLE = "feed.cmsTitle"
        private const val STATE_CMS_PIC = "feed.cmsPic"
        private const val STATE_CMS_BACK = "feed.cmsBack"
        private const val STATE_CMS_STREAM = "feed.cmsStream"
        private const val STATE_CMS_LIST_KIND = "feed.cmsListKind"
        private const val STATE_CMS_LIST_ID = "feed.cmsListId"
        private const val STATE_CMS_LIST_TITLE = "feed.cmsListTitle"
        private const val STATE_TAB_PAUSED = "feed.tabPaused"
    }
}

internal object FeedTopBar {
    fun apply(bar: android.widget.LinearLayout, landscape: Boolean, chromeVisible: Boolean) {
        val shown = PlayerChrome.topBarShown(landscape)
        bar.visibility = if (shown) android.view.View.VISIBLE else android.view.View.GONE
        val chips = if (shown && chromeVisible) android.view.View.VISIBLE else android.view.View.GONE
        bar.findViewById<android.view.View>(com.holyvideo.app.R.id.catalogButton).visibility = chips
        bar.findViewById<android.view.View>(com.holyvideo.app.R.id.accountButton).visibility = chips
        bar.findViewById<android.view.View>(com.holyvideo.app.R.id.counter).visibility = chips
        bar.findViewById<android.view.View>(com.holyvideo.app.R.id.chromeToggle).visibility =
            if (shown) android.view.View.VISIBLE else android.view.View.GONE
    }
}

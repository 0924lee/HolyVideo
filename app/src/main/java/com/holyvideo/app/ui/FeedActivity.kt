package com.holyvideo.app.ui

import android.app.Dialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.shuyu.gsyvideoplayer.GSYVideoManager
import com.holyvideo.app.HolyVideoApp
import com.holyvideo.app.R
import com.holyvideo.app.catalog.PlayerChrome
import com.holyvideo.app.catalog.PlayerSettings
import com.holyvideo.app.catalog.QualityTier
import com.holyvideo.app.data.ClipEntity
import com.holyvideo.app.data.playbackUrl
import com.holyvideo.app.data.canPlay
import com.holyvideo.app.data.playbackVariants
import com.holyvideo.app.databinding.ActivityFeedBinding
import com.holyvideo.app.catalog.SourceVariants
import com.holyvideo.app.youtube.YoutubeChallenge
import com.holyvideo.app.youtube.YoutubeVerifyFlow
import com.holyvideo.app.youtube.YoutubeEngine
import com.holyvideo.app.youtube.YoutubeException
import com.holyvideo.app.youtube.YoutubeHandoff
import com.holyvideo.app.youtube.YoutubeHeaders
import com.holyvideo.app.youtube.YoutubeSession
import com.holyvideo.app.youtube.YoutubeSessionStore
import com.holyvideo.app.youtube.YoutubeTokenPage
import com.holyvideo.app.youtube.YoutubeLadder
import com.holyvideo.app.youtube.YoutubePiece
import com.holyvideo.app.youtube.YoutubePrepared
import com.holyvideo.app.youtube.YoutubeStage
import com.holyvideo.app.youtube.YoutubeWarm
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

class FeedActivity : AppCompatActivity() {
    private lateinit var binding: ActivityFeedBinding
    private val model: FeedViewModel by viewModels()
    private var userPaused = false
    private var landscape = false
    private var scrubbing = false
    private var chromeVisible = true
    private var menuOpen = 0
    private var openDialog: Dialog? = null
    private val chromeHandler = Handler(Looper.getMainLooper())
    private val hideChrome = Runnable { setChromeVisible(false) }
    private var appliedKey = ""
    private var appliedTier = QualityTier.HIGHEST
    private var restoreSeekMs = -1L
    private var restorePaused = false
    private var restoreIndex = -1
    private var shownPlayer = PlayerSettings()
    private var playerApplied = false
    private val preloader by lazy { (application as HolyVideoApp).preloader }
    private val youtubeWarm by lazy { YoutubeWarm(applicationContext) }
    private var youtubeJob: Job? = null
    private var youtubeAutoOffered = ""
    private var youtubeRefreshOffered = ""
    private var pendingYoutube: YoutubeRequest? = null
    private var youtubeResumeStarted = false
    private val youtubeVerify = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        when (YoutubeVerifyFlow.onResult(result.resultCode == RESULT_OK, youtubeResumeStarted)) {
            YoutubeVerifyFlow.Step.Resume -> {
                val pending = pendingYoutube ?: return@registerForActivityResult
                pendingYoutube = null
                youtubeResumeStarted = true
                resolveYoutube(pending.clip, pending.tier, pending.seekMs, pending.stayPaused, refresh = true)
            }
            YoutubeVerifyFlow.Step.Cancel -> {
                val pending = pendingYoutube
                if (pending != null) showYoutubeFailure(pending.clip.itemKey, YoutubeChallenge.CANCELLED)
            }
            YoutubeVerifyFlow.Step.Ignore -> Unit
        }
    }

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
            onOpenSettings = { showSettings() },
            onToggleOrientation = { lockOrientation(!landscape) },
            onVideoTap = { onVideoSurfaceTap() },
            onChromeNudged = { touchChrome() },
        )
    }

    private val backToPortrait = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            lockOrientation(false)
        }
    }

    private val importPicker = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (!uris.isNullOrEmpty()) model.import(uris)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityFeedBinding.inflate(layoutInflater)
        setContentView(binding.root)
        onBackPressedDispatcher.addCallback(this, backToPortrait)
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
            binding.topBar.updatePadding(top = bars.top + dp(8), left = bars.left + dp(12), right = bars.right + dp(8))
            adapter.topInset = bars.top
            adapter.bottomInset = bars.bottom
            adapter.startInset = bars.left
            adapter.endInset = bars.right
            visibleHolders().forEach { it.layoutChrome() }
            insets
        }
        binding.pager.orientation = ViewPager2.ORIENTATION_VERTICAL
        binding.pager.offscreenPageLimit = 1
        adapter.onYoutube = { clip, tier, seek, paused, refresh ->
            resolveYoutube(clip, tier, seek, paused, refresh)
        }
        binding.pager.adapter = adapter
        binding.pager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                userPaused = false
                touchChrome()
                renderCounter(position)
                model.saveIndex(position)
                binding.pager.post { playPosition(position) }
            }

            override fun onPageScrollStateChanged(state: Int) {
                if (state == ViewPager2.SCROLL_STATE_IDLE) {
                    binding.pager.post { playPosition(binding.pager.currentItem) }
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
        binding.importButton.setOnClickListener {
            touchChrome()
            launchImport()
        }
        binding.libraryButton.setOnClickListener {
            touchChrome()
            startActivity(Intent(this, LibraryActivity::class.java))
        }
        binding.chromeToggle.setOnClickListener { setChromeVisible(!chromeVisible) }
        binding.emptyAction.setOnClickListener {
            if (model.ui.value.account.isNotBlank()) model.setAccount("") else launchImport()
        }
        if (landscape) setLandscape(true) else updatePagerInput()
        applyTopChipWidths()
        scheduleAutoHide()

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    model.ui.collect { state -> render(state) }
                }
                launch {
                    model.toasts.collect { message ->
                        Toast.makeText(this@FeedActivity, message, Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }

    private fun render(state: FeedUi) {
        binding.loading.visibility = if (state.loading && state.clips.isEmpty()) View.VISIBLE else View.GONE
        binding.empty.visibility = if (!state.loading && state.clips.isEmpty()) View.VISIBLE else View.GONE
        binding.emptyText.text = state.emptyHint
        binding.emptyAction.text = if (state.account.isNotBlank()) "清除筛选" else "导入文件"
        binding.catalogButton.text = state.title.ifBlank { "HolyVideo" }
        binding.accountButton.text = state.accountLabel
        adapter.muted = state.muted
        applyPlayerChrome(state)
        val tierChanged = state.qualityTier != appliedTier
        appliedTier = state.qualityTier
        adapter.qualityTier = state.qualityTier
        GSYVideoManager.instance().setNeedMute(state.muted)
        val signature = state.clips.joinToString("|") { "${it.catalogId}:${it.itemKey}:${it.mp4Url}" }
        val listChanged = signature != adapter.signature
        val keep = binding.pager.currentItem
        if (listChanged) adapter.submit(state.clips)
        if (!state.playerReady) {
            renderCounter(binding.pager.currentItem)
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
            val index = keep.coerceIn(0, state.clips.lastIndex)
            binding.pager.setCurrentItem(index, false)
            binding.pager.post { playPosition(index) }
        } else {
            visibleHolders().forEach { it.renderMute(state.muted) }
            if (tierChanged) {
                visibleHolders().firstOrNull { it.bindingAdapterPosition == binding.pager.currentItem }?.applyTier()
            }
        }
        renderCounter(binding.pager.currentItem)
    }

    private fun renderCounter(position: Int) {
        val total = adapter.itemCount
        binding.counter.text = if (total == 0) "" else "${position + 1} / $total"
    }

    private fun playPosition(position: Int) {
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
        if (clip.canPlay() && current.isActiveItem(clip.itemKey) && restoreSeekMs < 0L) {
            current.renderMute(muted)
            current.updatePresentation()
            return
        }
        val seek = restoreSeekMs
        val paused = seek >= 0L && (userPaused || restorePaused)
        if (seek >= 0L) {
            restoreSeekMs = -1L
            restorePaused = false
            if (paused) userPaused = true
        }
        holders.filter { it.bindingAdapterPosition != position }.forEach { holder ->
            holder.boundClip()?.let { leaving ->
                model.notePosition(leaving.catalogId, leaving.itemKey, holder.playbackPosition())
            }
            holder.idle()
        }
        youtubeJob?.cancel()
        GSYVideoManager.releaseAllVideos()
        val resume = if (seek >= 0L) seek else model.resumeMs(clip)
        val stayPaused = if (seek >= 0L) paused else !state.player.autoplay
        if (resume > 0L || stayPaused) {
            current.play(muted, seekMs = resume.coerceAtLeast(0L), stayPaused = stayPaused)
        } else {
            current.play(muted)
        }
        if (state.player.prefetch) {
            val neighbors = listOfNotNull(
                state.clips.getOrNull(position + 1),
                state.clips.getOrNull(position - 1),
            )
            preloader.preload(
                neighbors.filter { it.mp4Url.startsWith("http") }.map { it.playbackUrl(adapter.qualityTier) },
                com.holyvideo.app.player.MediaHeaders.forAttempt(0),
            )
            val upcoming = neighbors.firstOrNull { it.mediaType == "youtube" && !it.mp4Url.startsWith("http") }
            if (upcoming != null) youtubeWarm.warm(upcoming.postId, adapter.qualityTier)
        }
    }

    private fun resolveYoutube(
        clip: ClipEntity,
        tier: QualityTier,
        seekMs: Long,
        stayPaused: Boolean,
        refresh: Boolean,
    ) {
        youtubeJob?.cancel()
        youtubeJob = lifecycleScope.launch {
            if (YoutubeHandoff.playbackNeedsMint(
                    YoutubeSession.visitorData(),
                    clip.postId,
                    YoutubeSession.playerPot(clip.postId),
                )
            ) {
                mintPlayerToken(clip.postId)
            }
            val prepared = withContext(Dispatchers.IO) {
                try {
                    val resolved = YoutubeEngine.resolve(clip.postId, tier, refresh)
                    val audio = resolved.pair.audio
                    val ready = YoutubePrepared(
                        token = resolved.pair.token(clip.postId),
                        video = YoutubePiece(
                            resolved.videoUrl,
                            YoutubeLadder.mediaCacheKey(clip.postId, resolved.pair.video.itag, resolved.pair.video.codec),
                        ),
                        audio = if (audio == null || resolved.audioUrl == null) {
                            null
                        } else {
                            YoutubePiece(
                                resolved.audioUrl,
                                YoutubeLadder.mediaCacheKey(clip.postId, audio.itag, audio.codec),
                            )
                        },
                        headers = YoutubeHeaders.playback(),
                        rungs = resolved.rungs,
                        width = resolved.width,
                        height = resolved.height,
                    )
                    YoutubeStage.put(ready)
                    YoutubeRead(ready, null, false)
                } catch (error: YoutubeException) {
                    YoutubeRead(null, error.message ?: "没有读成", error.needsVerification)
                } catch (error: Exception) {
                    YoutubeRead(null, YoutubeEngine.redact(error.message ?: "没有读成"), YoutubeChallenge.needsUserVerification(error))
                }
            }
            val current = model.ui.value.clips.getOrNull(binding.pager.currentItem)
            if (current?.itemKey != clip.itemKey) return@launch
            val holder = visibleHolders().firstOrNull { it.bindingAdapterPosition == binding.pager.currentItem }
                ?: return@launch
            val ready = prepared.ready
            if (ready == null) {
                if (prepared.needsVerification && offerYoutubeVerification(clip, refresh)) {
                    pendingYoutube = YoutubeRequest(clip, tier, seekMs, stayPaused)
                    youtubeResumeStarted = false
                    holder.showReadFailure(prepared.message ?: "需要你在 YouTube 页面完成确认。取消不会改这条。")
                    youtubeVerify.launch(
                        YoutubeVerifyActivity.intent(
                            this@FeedActivity,
                            clip.postUrl.ifBlank { com.holyvideo.app.youtube.YoutubeLinks.watchUrl(clip.postId) },
                            clip.postId,
                        ),
                    )
                    return@launch
                }
                holder.showReadFailure(
                    if (prepared.needsVerification) YoutubeChallenge.STILL_BLOCKED else prepared.message ?: "没有读成",
                )
                return@launch
            }
            val encoded = SourceVariants.encode(
                ready.rungs.map { rung ->
                    com.holyvideo.app.catalog.SourceVariant(
                        url = "",
                        width = rung.width,
                        height = rung.height,
                        bitRate = rung.bitrate,
                        contentType = "youtube",
                        itag = rung.itag,
                        fps = rung.fps,
                        codec = rung.codec,
                        videoOnly = rung.videoOnly,
                        audioItag = rung.audioItag,
                    )
                },
            )
            model.noteLadder(clip.itemKey, encoded, ready.width, ready.height)
            holder.rememberRungs(encoded, ready.width, ready.height)
            val plan = YoutubeLadder.switch(ready.token, holder.playbackToken(), seekMs, stayPaused)
            if (plan == null && holder.playbackToken() == ready.token) return@launch
            graph().repository.rememberYoutubeLadder(clip.catalogId, clip.itemKey, ready.rungs, ready.width, ready.height)
            holder.playResolved(ready.token, seekMs, stayPaused)
        }
    }

    private suspend fun mintPlayerToken(videoId: String): Boolean = suspendCancellableCoroutine { cont ->
        val visitor = YoutubeSession.visitorData().orEmpty()
        if (visitor.isBlank() || videoId.isBlank()) {
            cont.resume(false)
            return@suspendCancellableCoroutine
        }
        var page: YoutubeTokenPage? = null
        page = YoutubeTokenPage(this) { mint ->
            if (mint != null) YoutubeSession.commit(null, mint)
            runCatching {
                YoutubeSessionStore(applicationContext).save(
                    YoutubeSession.cookie(),
                    YoutubeSession.visitorData(),
                )
            }
            page?.close()
            if (cont.isActive) cont.resume(YoutubeSession.hasPlayerToken(videoId))
        }
        cont.invokeOnCancellation { page?.close() }
        page?.start(videoId, visitor)
    }

    private fun offerYoutubeVerification(clip: ClipEntity, refresh: Boolean): Boolean {
        val key = clip.itemKey
        return if (refresh) {
            if (youtubeRefreshOffered == key) false else {
                youtubeRefreshOffered = key
                true
            }
        } else if (youtubeAutoOffered == key) {
            false
        } else {
            youtubeAutoOffered = key
            true
        }
    }

    private fun showYoutubeFailure(itemKey: String, message: String) {
        val current = model.ui.value.clips.getOrNull(binding.pager.currentItem)
        if (current?.itemKey != itemKey) return
        visibleHolders().firstOrNull { it.bindingAdapterPosition == binding.pager.currentItem }
            ?.showReadFailure(message)
    }

    private fun graph(): HolyVideoApp = application as HolyVideoApp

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
        openDialog = PlaylistSheet.show(this, clips, binding.pager.currentItem, ::jumpTo, ::endMenu)
    }

    private fun showSettings() {
        beginMenu()
        openDialog = SettingsSheet.show(
            activity = this,
            settings = model.ui.value.player,
            muted = model.ui.value.muted,
            landscape = landscape,
            topInsetPx = adapter.topInset,
            bottomInsetPx = adapter.bottomInset,
            startInsetPx = adapter.startInset,
            endInsetPx = adapter.endInset,
            onSettings = { model.updatePlayer { _ -> it } },
            onMuted = { muted ->
                model.setMuted(muted)
                GSYVideoManager.instance().setNeedMute(muted)
                visibleHolders().forEach { holder -> holder.renderMute(muted) }
            },
            onClearCache = {
                val cleared = try {
                    GSYVideoManager.instance().clearAllDefaultCache(applicationContext)
                    true
                } catch (_: Exception) {
                    false
                }
                val message = if (cleared) "已清除播放缓存" else "没能清除缓存"
                Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
            },
            onDismiss = ::endMenu,
        )
    }

    private fun showQuality() {
        val clip = model.ui.value.clips.getOrNull(binding.pager.currentItem) ?: return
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
        )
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
        importPicker.launch(
            arrayOf(
                "application/json",
                "text/csv",
                "text/comma-separated-values",
                "text/markdown",
                "text/plain",
                "application/octet-stream",
                "*/*",
            ),
        )
    }

    private fun openPost(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, "没有可打开链接的应用", Toast.LENGTH_SHORT).show()
        }
    }

    private fun rematch(clip: ClipEntity) {
        lifecycleScope.launch {
            val count = (application as HolyVideoApp).repository.rematchPost(clip.catalogId, clip.postId)
            val message = if (count > 0) "匹配到 $count 条直链" else "还是没有直链"
            Toast.makeText(this@FeedActivity, message, Toast.LENGTH_SHORT).show()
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
            Toast.makeText(this, "已改回手动控制方向", Toast.LENGTH_SHORT).show()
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
        adapter.playbackSpeed = player.speed
        adapter.loopPlayback = player.loop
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
        shownPlayer = player
        playerApplied = true
        if (!changed) return
        applyRequestedOrientation()
        visibleHolders().forEach { it.applyPlayerSettings() }
        scheduleAutoHide()
    }

    private fun applyOrientationUi() {
        updatePagerInput()
        applyTopChipWidths()
        visibleHolders().forEach { it.updatePresentation() }
    }

    private fun applyTopChipWidths() {
        binding.catalogButton.maxWidth = dp(if (landscape) 120 else 160)
        binding.accountButton.maxWidth = dp(if (landscape) 96 else 120)
    }

    private fun onVideoSurfaceTap(): Boolean {
        val toggles = PlayerChrome.videoTapTogglesPlayback(chromeVisible, landscape)
        if (!toggles) {
            setChromeVisible(true)
            return false
        }
        touchChrome()
        return true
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

    private fun setChromeVisible(visible: Boolean) {
        chromeVisible = visible
        adapter.chromeVisible = visible
        val show = if (visible) View.VISIBLE else View.GONE
        binding.catalogButton.visibility = show
        binding.accountButton.visibility = show
        binding.counter.visibility = show
        binding.importButton.visibility = show
        binding.libraryButton.visibility = show
        binding.chromeLabel.text = if (visible) "隐藏" else "显示"
        binding.chromeToggle.contentDescription = if (visible) "隐藏界面" else "显示界面"
        binding.topBar.gravity = Gravity.CENTER_VERTICAL or if (visible) Gravity.START else Gravity.END
        visibleHolders().forEach { it.applyChromeVisibility() }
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
        super.onSaveInstanceState(outState)
    }

    override fun onResume() {
        super.onResume()
        if (!userPaused) GSYVideoManager.onResume()
        model.refresh()
    }

    override fun onPause() {
        rememberCurrentPosition()
        super.onPause()
        GSYVideoManager.onPause()
    }

    private fun rememberCurrentPosition() {
        val holder = visibleHolders().firstOrNull { it.bindingAdapterPosition == binding.pager.currentItem } ?: return
        val clip = holder.boundClip() ?: return
        model.notePosition(clip.catalogId, clip.itemKey, holder.playbackPosition())
    }

    override fun onDestroy() {
        youtubeJob?.cancel()
        youtubeWarm.cancel()
        chromeHandler.removeCallbacks(hideChrome)
        GSYVideoManager.releaseAllVideos()
        super.onDestroy()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private data class YoutubeRead(
        val ready: YoutubePrepared?,
        val message: String?,
        val needsVerification: Boolean,
    )

    private data class YoutubeRequest(
        val clip: ClipEntity,
        val tier: QualityTier,
        val seekMs: Long,
        val stayPaused: Boolean,
    )

    companion object {
        private const val STATE_POSITION = "playback_position"
        private const val STATE_PAUSED = "playback_paused"
        private const val STATE_LANDSCAPE = "playback_landscape"
        private const val STATE_INDEX = "playback_index"
    }
}

package com.holyvideo.app.ui

import android.graphics.SurfaceTexture
import android.os.SystemClock
import android.view.GestureDetector
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import coil3.load
import coil3.request.crossfade
import com.holyvideo.app.catalog.FrameFit
import com.holyvideo.app.catalog.PlaybackFrame
import com.holyvideo.app.catalog.PlaybackPlan
import com.holyvideo.app.catalog.PlayerChrome
import com.holyvideo.app.catalog.SurfaceTap
import com.holyvideo.app.catalog.PlayerSettings
import com.holyvideo.app.catalog.QualityTier
import com.holyvideo.app.catalog.ScaleMode
import com.holyvideo.app.catalog.SourceVariants
import com.holyvideo.app.catalog.formatClock
import com.holyvideo.app.data.ClipEntity
import com.holyvideo.app.data.canPlay
import com.holyvideo.app.data.playbackUrl
import com.holyvideo.app.data.playbackVariants
import com.holyvideo.app.databinding.ItemFeedBinding
import com.holyvideo.app.pikpak.PikPakPlayback
import com.holyvideo.app.player.MediaHeaders
import com.holyvideo.app.player.PlaybackAddress
import com.holyvideo.app.player.PlaybackDebug
import com.holyvideo.app.player.XBoundPlayback
import com.holyvideo.app.player.XBufferIndicator
import com.holyvideo.app.player.XFeedEngine
import com.holyvideo.app.player.XFramePlacement
import com.holyvideo.app.player.XPlaybackListener
import com.holyvideo.app.telegram.DebugOverlay
import com.holyvideo.app.telegram.TelegramPlayback
import com.holyvideo.app.telegram.TelegramQualities
import com.holyvideo.app.telegram.TelegramSurface
import com.holyvideo.app.telegram.TelegramTapTrace
import com.holyvideo.app.telegram.TelegramQualityOption
import com.holyvideo.app.player.PlaybackAdvance
import com.holyvideo.app.player.SeekMath
import com.shuyu.gsyvideoplayer.listener.GSYStateUiListener
import com.shuyu.gsyvideoplayer.video.base.GSYVideoView
import kotlin.math.abs

class FeedAdapter(
    private val onOpen: (String) -> Unit,
    private val onRematch: (ClipEntity) -> Unit,
    private val onToggleMute: () -> Unit,
    private val onUserPaused: (Boolean) -> Unit,
    private val onScrubbing: (Boolean) -> Unit,
    private val onOpenPlaylist: () -> Unit,
    private val onOpenQuality: () -> Unit,
    private val onToggleOrientation: () -> Unit,
    private val onChromeNudged: () -> Unit,
    private val onToggleChrome: () -> Unit,
) : RecyclerView.Adapter<FeedAdapter.Holder>() {

    private val items = mutableListOf<ClipEntity>()
    var signature: String = ""
        private set
    var muted: Boolean = false
    var qualityTier: QualityTier = QualityTier.HIGHEST
    var playbackSpeed: Float = 1f
    var loopPlayback: Boolean = true
    var autoNextPlayback: Boolean = true
    var longPressBoost: Boolean = true
    var scaleMode: ScaleMode = ScaleMode.AUTO
    var releaseOnAudioFocusLoss: Boolean = true
    var confirmMobileData: Boolean = false
    var screenLandscape: Boolean = false
    var chromeVisible: Boolean = true
    var topInset: Int = 0
    var bottomInset: Int = 0
    var startInset: Int = 0
    var endInset: Int = 0
    var onTelegram: ((ClipEntity, Long, Boolean) -> Unit)? = null
    var onTelegramFull: ((ClipEntity, Long, Boolean) -> Unit)? = null
    var onPikPak: ((ClipEntity, Long, Boolean) -> Unit)? = null
    var onHttpPlaying: ((String) -> Unit)? = null
    var onHttpFailed: ((String) -> Unit)? = null
    var onHttpStalled: ((String) -> Unit)? = null
    var onWarmPlaying: ((ClipEntity, String) -> Unit)? = null
    var onWarmFailed: ((ClipEntity, String) -> Unit)? = null
    var onWarmStalled: ((ClipEntity, String) -> Unit)? = null
    var onWarmProgress: ((String, Long, Long, Long) -> Unit)? = null
    var onClipEnded: ((ClipEntity) -> Unit)? = null
    internal var xFeed: XFeedEngine? = null
    var onXReleased: ((Int) -> Unit)? = null
    var onXFallback: ((Int, String) -> Unit)? = null
    var previewOf: ((String) -> String?)? = null
    var requestPreview: ((String, (String) -> Unit) -> Unit)? = null
    var telegramQualities: ((String) -> List<TelegramQualityOption>)? = null
    var pikpakQualities: ((String) -> List<com.holyvideo.app.pikpak.PikPakQuality>)? = null
    var showDebugTrace: Boolean = false

    fun submit(clips: List<ClipEntity>, knownSignature: String? = null) {
        val old = items.toList()
        val next = clips.toList()
        val diff = DiffUtil.calculateDiff(object : DiffUtil.Callback() {
            override fun getOldListSize(): Int = old.size
            override fun getNewListSize(): Int = next.size
            override fun areItemsTheSame(oldPosition: Int, newPosition: Int): Boolean {
                val a = old[oldPosition]
                val b = next[newPosition]
                return a.catalogId == b.catalogId && a.itemKey == b.itemKey
            }
            override fun areContentsTheSame(oldPosition: Int, newPosition: Int): Boolean =
                old[oldPosition] == next[newPosition]
        }, true)
        items.clear()
        items.addAll(next)
        signature = knownSignature ?: next.joinToString("|") { "${it.catalogId}:${it.itemKey}:${it.mp4Url}" }
        diff.dispatchUpdatesTo(this)
    }

    override fun getItemCount(): Int = items.size

    override fun onCreateViewHolder(parent: android.view.ViewGroup, viewType: Int): Holder {
        val binding = ItemFeedBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return Holder(binding)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        holder.bind(items[position], muted)
    }

    override fun onViewRecycled(holder: Holder) {
        holder.idle()
        super.onViewRecycled(holder)
    }

    inner class Holder(private val binding: ItemFeedBinding) : RecyclerView.ViewHolder(binding.root) {
        private var clip: ClipEntity? = null
        private var session = 0
        private var attempt = 0
        private var tracking = false
        private var scrubArmed = false
        private var resumeAfterScrub = true
        private var startedUrl: String? = null
        private var wantsPause = false
        private var telegramFullTried = false
        private var sawFrame = false
        private var keepCover = false
        private var coverKey: String? = null
        private var pausingForHold = false
        private var pendingSeekMs = -1L
        private var pendingSeekAt = 0L
        private var lastPositionMs = 0L
        private var reportedW = 0
        private var reportedH = 0
        private var reportedRot = 0
        private var boosting = false
        private var xBound: XBoundPlayback? = null
        private var sawXPlay = false
        private var sawXFrame = false
        private var holdCoverForFirstFrame = false
        private var coverFramePresented = false
        private var revealToken = -1
        private val adoptBufferDelay = Runnable {
            if (xBound == null || sawXFrame || sawXPlay) return@Runnable
            if (binding.cover.visibility == View.VISIBLE) return@Runnable
            binding.buffering.visibility = View.VISIBLE
        }
        private var infoAlignPosted = false
        private var presentedLandscape: Boolean? = null
        private var railAlignedBottom = 0
        private var railTopMargin = 0
        private var railHeight = FrameLayout.LayoutParams.WRAP_CONTENT
        private var railScrolls = false
        private val xPoll: Runnable = object : Runnable {
            override fun run() {
                val bound = xBound ?: return
                applyXBuffer()
                val duration = bound.duration().takeIf { it > 0L } ?: activeDuration()
                val position = bound.position()
                syncProgress(position, duration)
                startedUrl?.let { url ->
                    if (PikPakPlayback.isStreamUrl(url) || TelegramPlayback.isStreamUrl(url)) {
                        onWarmProgress?.invoke(url, position, bound.bufferedPosition(), duration)
                    }
                }
                binding.root.postDelayed(this, 200)
            }
        }
        private val gesture = GestureDetector(
            binding.root.context,
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onDown(event: MotionEvent): Boolean = true

                override fun onSingleTapConfirmed(event: MotionEvent): Boolean {
                    if (PlayerChrome.surfaceTap(1, scrubArmed, boosting) == SurfaceTap.Chrome) onToggleChrome()
                    return true
                }

                override fun onDoubleTap(event: MotionEvent): Boolean {
                    if (PlayerChrome.surfaceTap(2, scrubArmed, boosting) == SurfaceTap.Playback) toggle()
                    return true
                }

                override fun onLongPress(event: MotionEvent) {
                    if (!longPressBoost || scrubArmed || boosting) return
                    val bound = xLive()
                    val state = binding.player.currentState
                    val gsyPlaying = state == GSYVideoView.CURRENT_STATE_PLAYING ||
                        state == GSYVideoView.CURRENT_STATE_PLAYING_BUFFERING_START
                    if (bound == null && !gsyPlaying) return
                    if (bound != null && !bound.isPlaying()) return
                    boosting = true
                    binding.root.parent?.requestDisallowInterceptTouchEvent(true)
                    if (bound != null) bound.setSpeed(PlayerSettings.LONG_PRESS_SPEED)
                    else binding.player.previewSpeed(PlayerSettings.LONG_PRESS_SPEED)
                    binding.speedBoost.visibility = View.VISIBLE
                }
            },
        )

        init {
            binding.tapShield.setOnTouchListener { _, event ->
                gesture.onTouchEvent(event)
                if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
                    endBoost()
                }
                true
            }
            binding.orientationButton.setOnClickListener {
                onChromeNudged()
                onToggleOrientation()
            }
            binding.muteButton.setOnClickListener {
                onChromeNudged()
                onToggleMute()
            }
            binding.portraitChromeButton.setOnClickListener { onToggleChrome() }
            binding.playlistButton.setOnClickListener {
                onChromeNudged()
                onOpenPlaylist()
            }
            binding.qualityButton.setOnClickListener {
                onChromeNudged()
                onOpenQuality()
            }
            binding.statusOpen.setOnClickListener {
                clip?.postUrl?.takeIf { it.isNotBlank() }?.let(onOpen)
            }
            binding.statusRetry.setOnClickListener {
                val item = clip
                if (item != null && item.mediaType == "telegram" && !item.mp4Url.startsWith("http")) {
                    telegramFullTried = false
                    sawFrame = false
                    onTelegram?.invoke(item, pendingSeekMs.coerceAtLeast(0L), wantsPause)
                } else if (item != null && item.mediaType == "pikpak") {
                    sawFrame = false
                    onPikPak?.invoke(item, pendingSeekMs.coerceAtLeast(0L), wantsPause)
                } else {
                    replay(0)
                }
            }
            binding.statusRematch.setOnClickListener { clip?.let(onRematch) }
            binding.caption.setOnClickListener {
                onChromeNudged()
                binding.caption.maxLines = if (binding.caption.maxLines <= 2) 12 else 2
            }
            binding.seek.setOnTouchListener { view, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        onChromeNudged()
                        view.parent?.requestDisallowInterceptTouchEvent(true)
                        armScrub()
                    }
                    MotionEvent.ACTION_MOVE -> view.parent?.requestDisallowInterceptTouchEvent(true)
                    MotionEvent.ACTION_UP -> view.parent?.requestDisallowInterceptTouchEvent(false)
                    MotionEvent.ACTION_CANCEL -> {
                        view.parent?.requestDisallowInterceptTouchEvent(false)
                        finishScrub(commit = false)
                    }
                }
                false
            }
            binding.seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (fromUser || tracking || scrubArmed) renderScrubPreview(progress)
                }

                override fun onStartTrackingTouch(seekBar: SeekBar?) {
                    tracking = true
                    armScrub()
                }

                override fun onStopTrackingTouch(seekBar: SeekBar?) {
                    finishScrub(commit = true)
                }
            })
        }

        fun bind(item: ClipEntity, mutedNow: Boolean) {
            if (scrubArmed || tracking) {
                scrubArmed = false
                tracking = false
                onScrubbing(false)
            }
            clip = item
            session++
            attempt = 0
            startedUrl = null
            wantsPause = false
            telegramFullTried = false
            sawFrame = false
            sawXFrame = false
            keepCover = false
            holdCoverForFirstFrame = false
            coverFramePresented = false
            revealToken = -1
            pendingSeekMs = -1L
            lastPositionMs = 0L
            reportedW = 0
            reportedH = 0
            reportedRot = 0
            scrubArmed = false
            tracking = false
            muted = mutedNow
            binding.account.text = item.account.ifBlank { "未知账号" }.let { if (it.startsWith("@")) it else "@$it" }
            binding.caption.text = item.caption.ifBlank { "（无文案）" }
            binding.caption.maxLines = 2
            val meta = listOf(
                item.durationLabel.ifBlank { formatClock(item.durationMs).takeIf { item.durationMs > 0 }.orEmpty() },
                item.createdAtShanghai,
                "上海",
            ).filter { it.isNotBlank() }
            binding.meta.text = meta.joinToString(" · ")
            binding.sensitive.visibility = if (item.possiblySensitive) View.VISIBLE else View.GONE
            val hasPost = item.postUrl.isNotBlank()
            binding.statusOpen.visibility = if (hasPost) View.VISIBLE else View.GONE
            val cachedPikPakCover = if (item.mediaType == "pikpak" && item.mediaKey.isNotBlank() &&
                com.holyvideo.app.pikpak.PikPakLinks.expired(item.previewImageUrl)
            ) {
                previewOf?.invoke(item.mediaKey).orEmpty()
            } else {
                ""
            }
            showCover(cachedPikPakCover.ifBlank { item.previewImageUrl })
            if (item.mediaType == "telegram" && item.previewImageUrl.isBlank() && item.mediaKey.isNotBlank()) {
                previewOf?.invoke(item.mediaKey)?.let { showCover(it) }
                requestPreview?.invoke(item.mediaKey) { path ->
                    if (clip?.itemKey != item.itemKey) return@invoke
                    val reveal = TelegramSurface.showIncoming(binding.cover, sawFrame || sawXFrame)
                    if (reveal) keepCover = true
                    showCover(path, reveal)
                    if (reveal && binding.statusTitle.text == "正在缓冲") hideStatus()
                }
            }
            if (item.mediaType == "pikpak" && item.mediaKey.isNotBlank() &&
                cachedPikPakCover.isBlank() &&
                (item.previewImageUrl.isBlank() || com.holyvideo.app.pikpak.PikPakLinks.expired(item.previewImageUrl))
            ) {
                requestPreview?.invoke(item.mediaKey) { path ->
                    if (clip?.itemKey != item.itemKey || path.isBlank()) return@invoke
                    showCover(path)
                }
            }
            hideStatus()
            binding.pauseIcon.visibility = View.GONE
            binding.buffering.visibility = View.GONE
            binding.scrubPreview.visibility = View.GONE
            binding.portraitScrubTime.visibility = View.GONE
            val playable = item.canPlay()
            binding.seek.isEnabled = playable
            binding.seek.alpha = if (playable) 1f else 0.35f
            binding.seek.max = SeekMath.barMax(item.durationMs)
            binding.seek.progress = 0
            binding.positionText.text = if (playable) clock(0L, item.durationMs) else ""
            renderMute(mutedNow)
            refreshQualityLabel()
            updatePresentation()
            if (!playable) showMissing()
        }

        fun renderMute(mutedNow: Boolean) {
            xLive()?.setSound(play = !wantsPause, volume = if (mutedNow) 0f else 1f)
            binding.muteIcon.setImageResource(
                if (mutedNow) com.holyvideo.app.R.drawable.ic_volume_off else com.holyvideo.app.R.drawable.ic_volume_on,
            )
            binding.muteLabel.text = if (mutedNow) "已静音" else "声音"
        }

        fun isActiveItem(itemKey: String): Boolean {
            if (clip?.itemKey == itemKey && xLive() != null) return true
            return clip?.itemKey == itemKey &&
                startedUrl != null &&
                binding.player.currentState in FeedViewModel.playingStates
        }

        fun playingHttpItemKey(): String? {
            val item = clip ?: return null
            val url = startedUrl ?: return null
            if (!url.startsWith("http") || TelegramPlayback.isStreamUrl(url)) return null
            if (wantsPause) return null
            val bound = xLive()
            if (bound != null) return if (bound.isPlaying()) item.itemKey else null
            if (binding.player.currentState != GSYVideoView.CURRENT_STATE_PLAYING) return null
            return item.itemKey
        }

        fun adoptPromoted(
            slot: Int,
            generation: Int,
            url: String,
            mutedNow: Boolean,
            seekMs: Long,
            stayPaused: Boolean,
        ): Boolean {
            val engine = xFeed ?: return false
            val item = clip ?: return false
            val bound = engine.bind(slot, generation)
            if (!bound.matches(url)) return false
            val pikpak = PikPakPlayback.isStreamUrl(url)
            val telegram = TelegramPlayback.isStreamUrl(url)
            val warmStream = pikpak || telegram
            session++
            val token = session
            startedUrl = url
            wantsPause = stayPaused
            sawXPlay = false
            sawXFrame = false
            holdCoverForFirstFrame = true
            coverFramePresented = false
            revealToken = -1
            xBound = bound
            if (seekMs > 0L) lastPositionMs = seekMs
            binding.xSurface.visibility = View.VISIBLE
            // Cover or an already-ready slot should not flash a spinner on promote.
            binding.root.removeCallbacks(adoptBufferDelay)
            binding.buffering.visibility = View.GONE
            if (binding.cover.visibility != View.VISIBLE &&
                !bound.hasRenderedFrame() &&
                !bound.isPlaying()
            ) {
                binding.root.postDelayed(adoptBufferDelay, 300L)
            }
            binding.seek.isEnabled = true
            binding.pauseIcon.visibility = if (stayPaused) View.VISIBLE else View.GONE
            bound.setLoop(loopPlayback)
            bound.setSpeed(playbackSpeed)
            if (seekMs > 0L) bound.seekTo(seekMs)
            bound.setSound(play = !stayPaused, volume = if (mutedNow || stayPaused) 0f else 1f)
            fun markRenderedFrame() {
                if (token != session || xBound !== bound || sawXFrame) return
                sawXFrame = true
                val where = when {
                    telegram -> "telegram"
                    pikpak -> "pikpak"
                    else -> "x"
                }
                scheduleFrameReveal(item, "rendering-start", where) {
                    if (telegram) TelegramTapTrace.mark("frame")
                }
                applyXBuffer()
            }
            val listener = object : XPlaybackListener {
                override fun onPlayingState() {
                    if (token != session || xBound !== bound) return
                    if (!holdCoverForFirstFrame) {
                        binding.cover.visibility = View.GONE
                    }
                    hideStatus()
                    if (wantsPause) {
                        bound.pause()
                        binding.pauseIcon.visibility = View.VISIBLE
                        applyXBuffer()
                        return
                    }
                    binding.pauseIcon.visibility = View.GONE
                    if (!sawXPlay) {
                        sawXPlay = true
                        onUserPaused(false)
                        if (warmStream) onWarmPlaying?.invoke(item, url)
                        onHttpPlaying?.invoke(item.itemKey)
                    }
                    applyXBuffer()
                }

                override fun onReadyPaused() {
                    if (token != session || xBound !== bound) return
                    if (!holdCoverForFirstFrame) {
                        binding.cover.visibility = View.GONE
                    }
                    binding.pauseIcon.visibility = View.VISIBLE
                    hideStatus()
                    applyXBuffer()
                }

                override fun onBuffering() {
                    if (token != session || xBound !== bound) return
                    applyXBuffer()
                    if (sawXPlay && binding.buffering.visibility == View.VISIBLE) {
                        if (warmStream) onWarmStalled?.invoke(item, url)
                        onHttpStalled?.invoke(item.itemKey)
                    }
                }

                override fun onRenderedFrame() {
                    if (token != session || xBound !== bound) return
                    markRenderedFrame()
                }

                override fun onVideoSize(width: Int, height: Int, rotation: Int) {
                    if (token != session || xBound !== bound) return
                    if (width == reportedW && height == reportedH && rotation == reportedRot) return
                    reportedW = width
                    reportedH = height
                    reportedRot = rotation
                    applyXFit()
                }

                override fun onError() {
                    if (token != session || xBound !== bound) return
                    if (warmStream) onWarmFailed?.invoke(item, url) else onHttpFailed?.invoke(item.itemKey)
                    abandonX("error")
                    binding.buffering.visibility = View.GONE
                    binding.cover.visibility = View.VISIBLE
                    if (warmStream) {
                        showStatus(
                            title = "没能播出来",
                            body = if (telegram) "这一条没有播出来。可以重试" else "这一条没有从网盘播出来。可以重试",
                            retry = true,
                            rematch = false,
                        )
                    } else {
                        showStatus(
                            title = "没能播出来",
                            body = "直链可能过期、被拒绝，或暂时连不上。可以重试，也可以打开原帖。",
                            retry = true,
                            rematch = false,
                        )
                    }
                }

                override fun onEnded() {
                    if (token != session || xBound !== bound) return
                    handleClipEnded()
                }

                override fun onFocusLoss() {
                    if (token != session || xBound !== bound) return
                    wantsPause = true
                    binding.pauseIcon.visibility = View.VISIBLE
                    onUserPaused(true)
                    if (releaseOnAudioFocusLoss) abandonX("audio-focus")
                    else bound.pause()
                }
            }
            binding.xSurface.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
                    if (token != session || xBound !== bound) return
                    bound.attach(Surface(texture), listener)
                    applyXFit()
                }

                override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) {
                    if (token != session) return
                    applyXFit()
                }

                override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
                    if (xBound === bound) bound.detach()
                    return true
                }

                override fun onSurfaceTextureUpdated(texture: SurfaceTexture) {
                    if (token != session || xBound !== bound) return
                    markRenderedFrame()
                }
            }
            val texture = binding.xSurface.surfaceTexture
            if (binding.xSurface.isAvailable && texture != null) {
                bound.attach(Surface(texture), listener)
            }
            binding.root.removeCallbacks(xPoll)
            binding.root.post(xPoll)
            return true
        }

        fun play(mutedNow: Boolean, seekMs: Long = -1L, stayPaused: Boolean = false) {
            val item = clip ?: return
            renderMute(mutedNow)
            refreshQualityLabel()
            if (item.mediaType == "telegram" && !item.mp4Url.startsWith("http")) {
                telegramFullTried = false
                sawFrame = false
                hideStatus()
                // Keep the still up; only spin when there is no cover to look at.
                showWaitingChrome(item)
                onTelegram?.invoke(item, if (seekMs >= 0L) seekMs else 0L, stayPaused)
                return
            }
            if (item.mediaType == "pikpak") {
                sawFrame = false
                hideStatus()
                showWaitingChrome(item)
                onPikPak?.invoke(item, if (seekMs >= 0L) seekMs else 0L, stayPaused)
                return
            }
            if (!item.mp4Url.startsWith("http")) {
                showMissing()
                return
            }
            val url = item.playbackUrl(qualityTier)
            val anchored = seekMs >= 0L
            if (!anchored && !stayPaused && xLive()?.matches(url) == true) {
                updatePresentation()
                return
            }
            val busy = startedUrl == url && binding.player.currentState !in setOf(
                GSYVideoView.CURRENT_STATE_NORMAL,
                GSYVideoView.CURRENT_STATE_ERROR,
                GSYVideoView.CURRENT_STATE_AUTO_COMPLETE,
            )
            if (!anchored && !stayPaused && busy) {
                updatePresentation()
                return
            }
            replay(0, seekMs = if (anchored) seekMs else 0L, stayPaused = stayPaused)
        }

        fun playFromUser() {
            wantsPause = false
            val bound = xLive()
            if (bound != null) {
                if (bound.isEnded()) {
                    replay(0)
                    return
                }
                bound.setSound(play = true, volume = if (muted) 0f else 1f)
                binding.pauseIcon.visibility = View.GONE
                onUserPaused(false)
                return
            }
            when (binding.player.currentState) {
                GSYVideoView.CURRENT_STATE_PAUSE -> {
                    binding.player.onVideoResume(false)
                    binding.pauseIcon.visibility = View.GONE
                    onUserPaused(false)
                }
                GSYVideoView.CURRENT_STATE_PLAYING,
                GSYVideoView.CURRENT_STATE_PLAYING_BUFFERING_START,
                -> onUserPaused(false)
                else -> replay(0)
            }
        }

        fun refreshQuality() {
            refreshQualityLabel()
        }

        /** Window position of the quality control, so the menu can open beside it. */
        fun qualityButtonOnScreen(): android.graphics.Rect? {
            val button = binding.qualityButton
            if (!button.isShown || button.width <= 0 || button.height <= 0) return null
            val origin = IntArray(2)
            button.getLocationOnScreen(origin)
            return android.graphics.Rect(origin[0], origin[1], origin[0] + button.width, origin[1] + button.height)
        }

        fun applyTier(): Boolean {
            val item = clip ?: return false
            refreshQualityLabel()
            if (item.mediaType == "telegram" && !item.mp4Url.startsWith("http")) {
                val chosen = TelegramQualities.select(
                    telegramQualities?.invoke(item.mediaKey).orEmpty(),
                    qualityTier,
                )
                val url = chosen?.let { TelegramPlayback.streamUrl(it.fileId) }
                val playing = binding.player.currentState in FeedViewModel.playingStates
                if (url != null && url == startedUrl && playing) return false
                val paused = wantsPause || binding.player.currentState == GSYVideoView.CURRENT_STATE_PAUSE
                val position = binding.player.currentPositionWhenPlaying.toLong().coerceAtLeast(lastPositionMs)
                onTelegram?.invoke(item, position.coerceAtLeast(0L), paused)
                return true
            }
            if (item.mediaType == "pikpak") {
                val ref = com.holyvideo.app.pikpak.PikPakRef.parse(item.mediaKey)
                val chosen = com.holyvideo.app.pikpak.PikPakQualities.select(
                    pikpakQualities?.invoke(item.mediaKey).orEmpty(),
                    qualityTier,
                )
                val url = if (ref != null) {
                    com.holyvideo.app.pikpak.PikPakPlayback.streamUrl(ref.gcid, ref.fileId, chosen?.mediaId ?: ref.mediaId)
                } else {
                    null
                }
                val playing = binding.player.currentState in FeedViewModel.playingStates
                if (url != null && url == startedUrl && playing) return false
                val paused = wantsPause || binding.player.currentState == GSYVideoView.CURRENT_STATE_PAUSE
                val position = binding.player.currentPositionWhenPlaying.toLong().coerceAtLeast(lastPositionMs)
                onPikPak?.invoke(item, position.coerceAtLeast(0L), paused)
                return true
            }
            if (!item.mp4Url.startsWith("http")) return false
            val bound = xLive()
            if (bound != null) {
                val position = bound.position().coerceAtLeast(lastPositionMs)
                val paused = wantsPause || bound.isPaused()
                val plan = PlaybackPlan.switchQuality(item.playbackVariants(), qualityTier, position, paused) ?: return false
                if (plan.url == startedUrl) return false
                abandonX("quality")
                replay(attempt, seekMs = plan.seekMs, stayPaused = plan.stayPaused, forcedUrl = plan.url)
                return true
            }
            val paused = wantsPause || binding.player.currentState == GSYVideoView.CURRENT_STATE_PAUSE
            val position = binding.player.currentPositionWhenPlaying.toLong().coerceAtLeast(0L)
            val plan = PlaybackPlan.switchQuality(item.playbackVariants(), qualityTier, position, paused) ?: return false
            if (plan.url == startedUrl && binding.player.currentState in FeedViewModel.playingStates) return false
            replay(attempt, seekMs = plan.seekMs, stayPaused = plan.stayPaused, forcedUrl = plan.url)
            return true
        }

        fun updatePresentation() {
            val fit = currentFit()
            binding.cover.scaleType = if (fit == FrameFit.COVER) {
                ImageView.ScaleType.CENTER_CROP
            } else {
                ImageView.ScaleType.FIT_CENTER
            }
            binding.orientationLabel.text = if (screenLandscape) "竖屏" else "横屏"
            val previous = presentedLandscape
            if (previous != null && previous != screenLandscape && (scrubArmed || tracking)) {
                finishScrub(commit = false)
            }
            presentedLandscape = screenLandscape
            layoutChrome()
            if (xLive() != null) applyXFit()
            else if (startedUrl != null) binding.player.applyFit(fit)
        }

        fun layoutChrome() {
            val landscape = screenLandscape
            val rail = binding.sideRail
            rail.orientation = LinearLayout.VERTICAL
            rail.gravity = Gravity.CENTER_HORIZONTAL
            val seekLp = binding.seekColumn.layoutParams as FrameLayout.LayoutParams
            seekLp.bottomMargin = bottomInset
            seekLp.marginStart = startInset
            seekLp.marginEnd = endInset
            binding.seekColumn.layoutParams = seekLp
            binding.portraitChromeButton.visibility = View.GONE
            binding.muteButton.visibility = View.GONE
            binding.positionText.visibility = View.GONE
            binding.playlistButton.visibility = View.VISIBLE
            binding.qualityButton.visibility = View.VISIBLE
            binding.orientationButton.visibility = View.VISIBLE
            val buttons = railButtons()
            val gap = dp(if (landscape) PlayerChrome.LANDSCAPE_GAP_DP else PlayerChrome.PORTRAIT_GAP_DP)
            var seen = false
            buttons.forEach { view ->
                val lp = view.layoutParams as LinearLayout.LayoutParams
                lp.width = dp(64)
                lp.weight = 0f
                lp.marginStart = 0
                val showing = view.visibility != View.GONE
                lp.topMargin = if (!showing || !seen) 0 else gap
                if (showing) seen = true
                view.layoutParams = lp
            }
            val parentH = binding.root.height.takeIf { it > 0 }
                ?: binding.root.resources.displayMetrics.heightPixels
            val timeRow = dp(PlayerChrome.PORTRAIT_TIME_SLOT_DP)
            val measuredButton = binding.orientationButton.height
            val lastButton = if (measuredButton > 0) measuredButton else dp(PlayerChrome.MIN_BUTTON_DP)
            val bottomClear = PlayerChrome.sideRailBottomMarginPx(
                bottomInsetPx = bottomInset,
                seekBarPx = dp(PlayerChrome.SEEK_BAR_DP),
                seekPaddingBottomPx = dp(PlayerChrome.SEEK_COLUMN_PADDING_BOTTOM_DP),
                timeRowPx = timeRow,
                lastButtonPx = lastButton,
            )
            railAlignedBottom = bottomClear
            val visible = buttons.count { it.visibility != View.GONE }
            val content = dp(PlayerChrome.sideContentHeightDp(visible, landscape))
            val frame = PlayerChrome.sideRailFrame(
                parentPx = parentH,
                topInsetPx = topInset,
                topBarPx = 0,
                bottomMarginPx = bottomClear,
                contentPx = content,
            )
            railTopMargin = frame.topMarginPx
            railHeight = if (frame.scrolls) frame.heightPx else FrameLayout.LayoutParams.WRAP_CONTENT
            railScrolls = frame.scrolls
            val timeBottom = PlayerChrome.portraitMetaBottomPx(
                bottomInsetPx = bottomInset,
                seekBarPx = dp(PlayerChrome.SEEK_BAR_DP),
                seekPaddingBottomPx = dp(PlayerChrome.SEEK_COLUMN_PADDING_BOTTOM_DP),
                gapPx = dp(PlayerChrome.PORTRAIT_TIME_GAP_DP),
            )
            val labelBottom = bottomInParent(binding.orientationLabel, binding.root)
            val aligned = PlayerChrome.portraitInfoPaddingBottomPx(binding.root.height, labelBottom)
            val bottomPad = if (aligned >= 0) aligned else timeBottom
            val endPad = endInset + dp(if (landscape) 76 else 72)
            binding.bottomBlock.setPadding(startInset + dp(16), binding.bottomBlock.paddingTop, endPad, bottomPad)
            val parentW = binding.root.width
            if (parentW > 0) {
                binding.bottomBlock.measure(
                    View.MeasureSpec.makeMeasureSpec(parentW, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                )
                val desired = binding.bottomBlock.measuredHeight
                val blockLp = binding.bottomBlock.layoutParams
                if (desired > 0 && kotlin.math.abs(blockLp.height - desired) > 1) {
                    blockLp.height = desired
                    binding.bottomBlock.layoutParams = blockLp
                }
            }
            val timeLp = binding.portraitScrubTime.layoutParams as FrameLayout.LayoutParams
            timeLp.width = FrameLayout.LayoutParams.MATCH_PARENT
            timeLp.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            timeLp.bottomMargin = timeBottom
            timeLp.marginStart = 0
            timeLp.marginEnd = 0
            binding.portraitScrubTime.gravity = Gravity.CENTER
            binding.portraitScrubTime.setPadding(0, binding.portraitScrubTime.paddingTop, 0, binding.portraitScrubTime.paddingBottom)
            binding.portraitScrubTime.layoutParams = timeLp
            if (!infoAlignPosted) {
                infoAlignPosted = true
                val seen = labelBottom
                binding.root.post {
                    infoAlignPosted = false
                    val now = bottomInParent(binding.orientationLabel, binding.root)
                    if (now > 0 && now != seen) layoutChrome()
                }
            }
            val scrim = binding.bottomScrim.layoutParams
            val scrimHeight = dp(if (landscape) 180 else 280)
            if (scrim.height != scrimHeight) {
                scrim.height = scrimHeight
                binding.bottomScrim.layoutParams = scrim
            }
            applyChromeVisibility()
        }

        fun applyChromeVisibility() {
            val landscape = screenLandscape
            val show = chromeVisible
            val scrubbing = scrubArmed || tracking
            val showSeek = PlayerChrome.seekShown(show, scrubbing)
            val showMeta = PlayerChrome.metaShown(landscape, show, scrubbing)
            binding.bottomBlock.visibility = if (showMeta) View.VISIBLE else View.GONE
            binding.bottomScrim.visibility = if (show) View.VISIBLE else View.GONE
            binding.seekColumn.visibility = if (showSeek) View.VISIBLE else View.GONE
            binding.positionText.visibility = View.GONE
            val showClock = PlayerChrome.elapsedShown(landscape, scrubbing) && showSeek
            binding.portraitScrubTime.visibility = if (showClock) View.VISIBLE else View.GONE
            binding.scrubPreview.visibility = View.GONE
            binding.playlistButton.visibility = if (show) View.VISIBLE else View.GONE
            binding.qualityButton.visibility = if (show) View.VISIBLE else View.GONE
            binding.orientationButton.visibility = if (show) View.VISIBLE else View.GONE
            binding.portraitChromeButton.visibility = View.GONE
            binding.muteButton.visibility = View.GONE
            binding.sideColumn.visibility = View.VISIBLE
            binding.sideScroller.visibility = if (show) View.VISIBLE else View.GONE
            placeRail(hidden = !show)
        }

        private fun bottomInParent(view: View, ancestor: View): Int {
            if (view.height <= 0) return -1
            var top = 0
            var current: View? = view
            while (current != null && current !== ancestor) {
                top += current.top
                val parent = current.parent as? View ?: return -1
                if (parent is android.widget.ScrollView) top -= parent.scrollY
                current = parent
            }
            if (current !== ancestor) return -1
            return top + view.height
        }

        private fun railButtons(): List<View> {
            return listOf(
                binding.muteButton,
                binding.playlistButton,
                binding.qualityButton,
                binding.orientationButton,
            )
        }

        private fun placeRail(hidden: Boolean) {
            val column = binding.sideColumn
            val scroller = binding.sideScroller
            val lp = column.layoutParams as FrameLayout.LayoutParams
            lp.width = FrameLayout.LayoutParams.WRAP_CONTENT
            lp.gravity = Gravity.END or Gravity.BOTTOM
            lp.marginStart = 0
            lp.marginEnd = endInset + dp(if (screenLandscape) 4 else 8)
            val scrollLp = scroller.layoutParams as LinearLayout.LayoutParams
            scrollLp.width = LinearLayout.LayoutParams.WRAP_CONTENT
            if (hidden) {
                column.visibility = View.GONE
                scroller.layoutParams = scrollLp
                column.layoutParams = lp
                return
            }
            column.visibility = View.VISIBLE
            if (railScrolls && railHeight > 0) {
                lp.height = railHeight
                lp.topMargin = railTopMargin
                lp.bottomMargin = railAlignedBottom
                scrollLp.height = 0
                scrollLp.weight = 1f
                scroller.isVerticalScrollBarEnabled = true
                scroller.post { scroller.fullScroll(View.FOCUS_DOWN) }
            } else {
                lp.height = FrameLayout.LayoutParams.WRAP_CONTENT
                lp.topMargin = 0
                lp.bottomMargin = railAlignedBottom
                scrollLp.height = LinearLayout.LayoutParams.WRAP_CONTENT
                scrollLp.weight = 0f
                scroller.isVerticalScrollBarEnabled = false
            }
            scroller.isScrollbarFadingEnabled = false
            scroller.layoutParams = scrollLp
            column.layoutParams = lp
        }

        fun playbackPosition(): Long = lastPositionMs

        fun boundClip(): ClipEntity? = clip

        fun applyPlayerSettings() {
            xLive()?.let { bound ->
                bound.setSpeed(if (boosting) PlayerSettings.LONG_PRESS_SPEED else playbackSpeed)
                bound.setLoop(loopPlayback)
            }
            binding.player.applyPlayback(
                speed = playbackSpeed,
                loop = loopPlayback,
                releaseOnFocusLoss = releaseOnAudioFocusLoss,
                confirmMobile = confirmMobileData,
                live = startedUrl != null,
            )
            if (boosting) binding.player.previewSpeed(PlayerSettings.LONG_PRESS_SPEED)
            updatePresentation()
        }

        private fun endBoost() {
            if (!boosting) return
            boosting = false
            binding.root.parent?.requestDisallowInterceptTouchEvent(false)
            val bound = xLive()
            if (bound != null) bound.setSpeed(playbackSpeed) else binding.player.previewSpeed(playbackSpeed)
            binding.speedBoost.visibility = View.GONE
        }

        fun idle() {
            if (scrubArmed || tracking) {
                scrubArmed = false
                tracking = false
                onScrubbing(false)
            }
            // Keep the director slot alive for a neighboring page; the engine only
            // detaches this holder's Surface. Non-kept slots are stopped by claim().
            abandonX(null, detachOnly = true)
            session++
            startedUrl = null
            wantsPause = false
            telegramFullTried = false
            sawFrame = false
            sawXFrame = false
            coverFramePresented = false
            revealToken = -1
            boosting = false
            binding.speedBoost.visibility = View.GONE
            binding.player.onFrameKnown = null
            binding.player.onRendered = null
            binding.buffering.visibility = View.GONE
            binding.tapTrace.visibility = View.GONE
            binding.pauseIcon.visibility = View.GONE
            binding.scrubPreview.visibility = View.GONE
            binding.portraitScrubTime.visibility = View.GONE
            applyChromeVisibility()
            clip?.let { showCover(it.previewImageUrl) }
        }

        private fun replay(
            nextAttempt: Int,
            seekMs: Long = 0L,
            stayPaused: Boolean = false,
            forcedUrl: String? = null,
            cache: Boolean = true,
        ) {
            val item = clip ?: return
            val forced = forcedUrl.orEmpty()
            val url = PlaybackAddress.resolve(forced, item.playbackUrl(qualityTier))
            if (url == null) {
                if (item.mediaType == "pikpak") {
                    onPikPak?.invoke(item, seekMs.coerceAtLeast(0L), stayPaused)
                    return
                }
                showMissing()
                return
            }
            val direct = TelegramPlayback.localPlaybackUrl(url)
            attempt = nextAttempt
            if (xBound != null) abandonX("replay")
            val token = ++session
            startedUrl = url
            wantsPause = stayPaused
            if (seekMs > 0L) lastPositionMs = seekMs
            updatePresentation()
            val telegramStream = TelegramPlayback.isStreamUrl(url)
            val pikpakStream = PikPakPlayback.isStreamUrl(url)
            val stream = telegramStream || pikpakStream
            holdCoverForFirstFrame = false
            coverFramePresented = false
            revealToken = -1
            binding.player.onFrameKnown = { width, height, rotation ->
                if (token == session && width > 0 && height > 0) {
                    if (telegramStream) {
                        TelegramTapTrace.mark("size")
                        TelegramTapTrace.detail("dim", "${width}x$height")
                    }
                    val changed = width != reportedW || height != reportedH || rotation != reportedRot
                    if (changed) {
                        reportedW = width
                        reportedH = height
                        reportedRot = rotation
                        updatePresentation()
                    }
                }
            }
            binding.player.onRendered = rendered@{
                if (token != session || sawFrame) return@rendered
                val where = when {
                    telegramStream -> "telegram"
                    pikpakStream -> "pikpak"
                    else -> "gsy"
                }
                scheduleFrameReveal(item, "rendering-start", where) {
                    if (telegramStream) {
                        TelegramTapTrace.mark("frame")
                        TelegramTapTrace.takeReport("frame")?.let { PlaybackDebug.note("tg-trace", *it.toTypedArray()) }
                        showTapTrace()
                    }
                }
            }
            if (telegramStream) showTapTrace() else hideStatus()
            val cover = item.previewImageUrl.ifBlank { previewOf?.invoke(item.mediaKey).orEmpty() }
            // Any available cover stays above the surface until the first real
            // rendered frame, so switching clips cannot flash black or an old frame.
            keepCover = cover.isNotBlank()
            showCover(cover)
            // Cover-backed clips should not flash a spinner over the still.
            binding.buffering.visibility = if (keepCover) View.GONE else View.VISIBLE
            binding.seek.isEnabled = true
            if (seekMs > 0L) {
                pendingSeekMs = seekMs
                pendingSeekAt = SystemClock.elapsedRealtime()
                val duration = activeDuration().takeIf { it > 0L } ?: item.durationMs
                val max = SeekMath.barMax(duration)
                binding.seek.max = max
                binding.seek.progress = SeekMath.progressFor(seekMs, max, duration)
                binding.positionText.text = clock(seekMs, duration)
            }
            binding.player.setGSYVideoProgressListener { _, _, current, duration ->
                if (token != session) return@setGSYVideoProgressListener
                syncProgress(current.toLong(), duration.toLong())
            }
            binding.player.setGSYStateUiListener(GSYStateUiListener { state ->
                if (token != session) return@GSYStateUiListener
                when (state) {
                    GSYVideoView.CURRENT_STATE_PREPAREING,
                    GSYVideoView.CURRENT_STATE_PLAYING_BUFFERING_START,
                    -> {
                        val showSpinner = when {
                            // A cover stays up until the first rendered frame; wait quietly.
                            keepCover && !sawFrame -> false
                            // Real rebuffer after a frame, or no cover at all.
                            else -> true
                        }
                        binding.buffering.visibility = if (showSpinner) View.VISIBLE else View.GONE
                        if (state == GSYVideoView.CURRENT_STATE_PLAYING_BUFFERING_START) {
                            if (stream) startedUrl?.let { onWarmStalled?.invoke(item, it) }
                            onHttpStalled?.invoke(item.itemKey)
                        }
                        if (stream && !sawFrame && !keepCover) {
                            showStatus("正在缓冲", "开头到了就播放", retry = false, rematch = false)
                        }
                    }

                    GSYVideoView.CURRENT_STATE_PLAYING -> {
                        flushPendingSeekIfNeeded()
                        val hideCover = TelegramSurface.hideCover(stream, keepCover, sawFrame)
                        if (hideCover) {
                            binding.cover.visibility = View.GONE
                        } else {
                            PlaybackDebug.note(
                                "telegram-playing",
                                "cover" to "kept",
                                "reason" to "waiting-frame",
                                "clip" to item.itemKey,
                            )
                        }
                        binding.buffering.visibility = View.GONE
                        hideStatus()
                        if (wantsPause) {
                            if (!pausingForHold) {
                                pausingForHold = true
                                binding.player.onVideoPause()
                                pausingForHold = false
                            }
                            binding.pauseIcon.visibility = View.VISIBLE
                            return@GSYStateUiListener
                        }
                        binding.pauseIcon.visibility = View.GONE
                        onUserPaused(false)
                        if (stream) startedUrl?.let { onWarmPlaying?.invoke(item, it) }
                        onHttpPlaying?.invoke(item.itemKey)
                    }

                    GSYVideoView.CURRENT_STATE_PAUSE -> {
                        flushPendingSeekIfNeeded()
                        binding.buffering.visibility = View.GONE
                        binding.pauseIcon.visibility = View.VISIBLE
                    }

                    GSYVideoView.CURRENT_STATE_AUTO_COMPLETE -> {
                        handleClipEnded()
                    }

                    GSYVideoView.CURRENT_STATE_ERROR -> {
                        onHttpFailed?.invoke(item.itemKey)
                        onFailed(token)
                    }
                }
            })
            if (telegramStream) {
                PlaybackDebug.note("player-attach", "kind" to "telegram", "clip" to item.itemKey)
            }
            if (pikpakStream) {
                PlaybackDebug.note("player-attach", "kind" to "pikpak", "clip" to item.itemKey)
            }
            val started = binding.player.playUrl(
                url = url,
                headers = if (cache && direct == null) MediaHeaders.forAttempt(attempt) else emptyMap(),
                title = item.caption,
                seekMs = seekMs,
                loop = loopPlayback,
                speed = playbackSpeed,
                releaseOnFocusLoss = releaseOnAudioFocusLoss,
                confirmMobile = confirmMobileData,
                cache = cache && direct == null,
            )
            if (!started) onFailed(token)
        }

        private fun onFailed(token: Int) {
            if (token != session) return
            val playing = startedUrl.orEmpty()
            if (PikPakPlayback.isStreamUrl(playing)) {
                binding.buffering.visibility = View.GONE
                binding.cover.visibility = View.VISIBLE
                showStatus(
                    title = "没能播出来",
                    body = "这一条没有从网盘播出来。可以重试。",
                    retry = true,
                    rematch = false,
                )
                return
            }
            if (TelegramPlayback.isStreamUrl(playing)) {
                val item = clip
                if (!telegramFullTried && !sawFrame && item != null) {
                    telegramFullTried = true
                    onTelegramFull?.invoke(item, pendingSeekMs.coerceAtLeast(0L), wantsPause)
                    return
                }
                binding.buffering.visibility = View.GONE
                binding.cover.visibility = View.VISIBLE
                showStatus(
                    title = "没能播出来",
                    body = "这一条没有播出来。可以重试。",
                    retry = true,
                    rematch = false,
                )
                return
            }
            if (TelegramPlayback.localPlaybackUrl(playing) != null) {
                binding.buffering.visibility = View.GONE
                binding.cover.visibility = View.VISIBLE
                showStatus(
                    title = "没能播出来",
                    body = "这一条的缓存没有播出来。可以重试。",
                    retry = true,
                    rematch = false,
                )
                return
            }
            if (attempt == 0) {
                replay(
                    nextAttempt = 1,
                    seekMs = pendingSeekMs.coerceAtLeast(0L),
                    stayPaused = wantsPause,
                    forcedUrl = startedUrl,
                )
                return
            }
            binding.buffering.visibility = View.GONE
            binding.cover.visibility = View.VISIBLE
            showStatus(
                title = "没能播出来",
                body = "直链可能过期、被拒绝，或暂时连不上。可以重试，也可以打开原帖。",
                retry = true,
                rematch = false,
            )
        }

        private fun toggle() {
            val bound = xLive()
            if (bound != null) {
                if (bound.isPlaying() && !wantsPause) {
                    wantsPause = true
                    bound.pause()
                    binding.pauseIcon.visibility = View.VISIBLE
                    onUserPaused(true)
                } else if (bound.isEnded()) {
                    replay(0)
                } else {
                    wantsPause = false
                    bound.setSound(play = true, volume = if (muted) 0f else 1f)
                    binding.pauseIcon.visibility = View.GONE
                    onUserPaused(false)
                }
                return
            }
            val player = binding.player
            when (player.currentState) {
                GSYVideoView.CURRENT_STATE_PLAYING -> {
                    wantsPause = true
                    player.onVideoPause()
                    binding.pauseIcon.visibility = View.VISIBLE
                    onUserPaused(true)
                }
                GSYVideoView.CURRENT_STATE_PAUSE -> {
                    wantsPause = false
                    player.onVideoResume(false)
                    binding.pauseIcon.visibility = View.GONE
                    onUserPaused(false)
                }
                GSYVideoView.CURRENT_STATE_AUTO_COMPLETE,
                GSYVideoView.CURRENT_STATE_NORMAL,
                -> replay(0)
            }
        }

        private fun armScrub() {
            if (!binding.seek.isEnabled) return
            if (scrubArmed) return
            scrubArmed = true
            resumeAfterScrub = binding.pauseIcon.visibility != View.VISIBLE &&
                xLive()?.isPaused() != true &&
                binding.player.currentState != GSYVideoView.CURRENT_STATE_PAUSE
            onScrubbing(true)
            applyChromeVisibility()
            renderScrubPreview(binding.seek.progress)
        }

        private fun finishScrub(commit: Boolean) {
            if (!scrubArmed && !tracking) return
            val progress = binding.seek.progress
            val resume = resumeAfterScrub
            scrubArmed = false
            tracking = false
            onScrubbing(false)
            applyChromeVisibility()
            if (!commit || !binding.seek.isEnabled) {
                if (!commit) restoreScrubThumb()
                return
            }
            val target = SeekMath.positionMs(progress, binding.seek.max, activeDuration())
            commitSeek(target, resume)
        }

        private fun commitSeek(target: Long, resume: Boolean) {
            val item = clip ?: return
            if (!item.canPlay()) return
            if (item.mediaType == "telegram" && startedUrl == null) {
                onTelegram?.invoke(item, target, !resume)
                return
            }
            if (item.mediaType == "pikpak" && startedUrl == null) {
                onPikPak?.invoke(item, target, !resume)
                return
            }
            pendingSeekMs = target
            pendingSeekAt = SystemClock.elapsedRealtime()
            lastPositionMs = target
            wantsPause = !resume
            val bound = xLive()
            if (bound != null) {
                bound.seekTo(target)
                if (resume) {
                    wantsPause = false
                    bound.setSound(play = true, volume = if (muted) 0f else 1f)
                    binding.pauseIcon.visibility = View.GONE
                    onUserPaused(false)
                } else {
                    bound.pause()
                    binding.pauseIcon.visibility = View.VISIBLE
                    onUserPaused(true)
                }
                return
            }
            val state = binding.player.currentState
            val ready = state == GSYVideoView.CURRENT_STATE_PLAYING ||
                state == GSYVideoView.CURRENT_STATE_PAUSE ||
                state == GSYVideoView.CURRENT_STATE_PLAYING_BUFFERING_START
            binding.positionText.text = clock(target, activeDuration())
            if (ready && startedUrl != null) {
                binding.player.seekTo(target)
                if (resume) {
                    wantsPause = false
                    if (state == GSYVideoView.CURRENT_STATE_PAUSE) binding.player.onVideoResume(false)
                    binding.pauseIcon.visibility = View.GONE
                    onUserPaused(false)
                } else {
                    if (state != GSYVideoView.CURRENT_STATE_PAUSE) binding.player.onVideoPause()
                    binding.pauseIcon.visibility = View.VISIBLE
                    onUserPaused(true)
                }
                return
            }
            // Preparing / not ready yet: keep pendingSeekMs and apply after READY. Do not replay.
            if (startedUrl != null &&
                (state == GSYVideoView.CURRENT_STATE_PREPAREING ||
                    state == GSYVideoView.CURRENT_STATE_PLAYING_BUFFERING_START)
            ) {
                return
            }
            if (startedUrl != null && state == GSYVideoView.CURRENT_STATE_NORMAL) {
                // Between clips or after stop — start again with seekOnStart.
                replay(attempt, seekMs = target, stayPaused = !resume, forcedUrl = startedUrl)
                return
            }
            if (startedUrl == null) {
                replay(attempt, seekMs = target, stayPaused = !resume, forcedUrl = null)
                return
            }
            // Other not-ready states (error/auto-complete): restart once with the target.
            replay(attempt, seekMs = target, stayPaused = !resume, forcedUrl = startedUrl)
        }

        private fun syncProgress(current: Long, duration: Long) {
            if (tracking || scrubArmed || duration <= 0L) return
            if (pendingSeekMs >= 0L) {
                val close = abs(current - pendingSeekMs) < 800L
                val stale = SystemClock.elapsedRealtime() - pendingSeekAt > 1_600L
                if (!close && !stale) return
                pendingSeekMs = -1L
            }
            val max = SeekMath.barMax(duration)
            if (binding.seek.max != max) binding.seek.max = max
            binding.seek.progress = SeekMath.progressFor(current, max, duration)
            binding.positionText.text = clock(current, duration)
            lastPositionMs = current
        }

        private fun restoreScrubThumb() {
            val duration = activeDuration()
            val current = lastPositionMs.coerceAtLeast(0L)
            val max = SeekMath.barMax(duration)
            binding.seek.max = max
            binding.seek.progress = SeekMath.progressFor(current, max, duration)
            if (screenLandscape) binding.positionText.text = clock(current, duration)
        }

        private fun renderScrubPreview(progress: Int) {
            val duration = activeDuration()
            val target = SeekMath.positionMs(progress, binding.seek.max, duration)
            val label = clock(target, duration)
            binding.scrubPreview.text = label
            binding.portraitScrubTime.text = label
            if (screenLandscape) binding.positionText.text = label
        }


        private fun handleClipEnded() {
            binding.root.removeCallbacks(adoptBufferDelay)
            binding.buffering.visibility = View.GONE
            val item = clip
            val index = bindingAdapterPosition
            val hasNext = index >= 0 && index + 1 < itemCount
            when (
                PlaybackAdvance.afterEnded(
                    loop = loopPlayback,
                    autoNext = autoNextPlayback,
                    hasNext = hasNext,
                )
            ) {
                PlaybackAdvance.Action.Next -> {
                    if (item != null) onClipEnded?.invoke(item)
                }
                PlaybackAdvance.Action.ReplayCurrent -> {
                    // Looping is already applied on the player; ignore a spurious end.
                }
                PlaybackAdvance.Action.Stop -> {
                    binding.cover.visibility = View.VISIBLE
                    binding.pauseIcon.visibility = View.VISIBLE
                    wantsPause = true
                    onUserPaused(true)
                }
            }
        }

        private fun flushPendingSeekIfNeeded() {
            val target = pendingSeekMs
            if (target < 0L || startedUrl == null || xBound != null) return
            val state = binding.player.currentState
            val ready = state == GSYVideoView.CURRENT_STATE_PLAYING ||
                state == GSYVideoView.CURRENT_STATE_PAUSE ||
                state == GSYVideoView.CURRENT_STATE_PLAYING_BUFFERING_START
            if (!ready) return
            if (abs(lastPositionMs - target) < 800L) return
            binding.player.seekTo(target)
        }

        private fun xLive(): XBoundPlayback? = xBound?.takeIf { it.matches(startedUrl) }

        private fun applyXBuffer() {
            val bound = xLive() ?: return
            val show = XBufferIndicator.show(
                playing = bound.isPlaying(),
                rendered = bound.hasRenderedFrame() || sawXFrame,
                buffering = bound.isBuffering(),
                playedOnce = sawXPlay,
            )
            if (show || sawXFrame || sawXPlay || bound.hasRenderedFrame()) {
                binding.root.removeCallbacks(adoptBufferDelay)
            }
            binding.buffering.visibility = if (show) View.VISIBLE else View.GONE
            val hideCover = if (holdCoverForFirstFrame) {
                coverFramePresented
            } else {
                bound.isPlaying() || bound.hasRenderedFrame() || sawXFrame
            }
            if (!show && hideCover) {
                binding.cover.visibility = View.GONE
            }
        }

        private fun abandonX(reason: String?, detachOnly: Boolean = false) {
            val bound = xBound ?: return
            xBound = null
            sawXPlay = false
            holdCoverForFirstFrame = false
            coverFramePresented = false
            revealToken = -1
            binding.root.removeCallbacks(xPoll)
            binding.root.removeCallbacks(adoptBufferDelay)
            binding.xSurface.surfaceTextureListener = null
            // INVISIBLE keeps the TextureView Surface alive across page leave.
            binding.xSurface.visibility = View.INVISIBLE
            bound.detach()
            if (detachOnly) return
            if (reason == null) onXReleased?.invoke(bound.slot) else onXFallback?.invoke(bound.slot, reason)
        }

        private fun applyXFit() {
            val viewW = binding.root.width
            val viewH = binding.root.height
            if (viewW <= 0 || viewH <= 0) {
                binding.root.post { if (xBound != null) applyXFit() }
                return
            }
            val (videoW, videoH) = PlaybackFrame.displaySize(reportedW, reportedH, reportedRot)
            val (width, height) = XFramePlacement.size(viewW, viewH, videoW, videoH, currentFit())
            val params = binding.xSurface.layoutParams as FrameLayout.LayoutParams
            if (params.width != width || params.height != height) {
                params.width = width
                params.height = height
                params.gravity = Gravity.CENTER
                binding.xSurface.layoutParams = params
            }
        }

        private fun activeDuration(): Long {
            val bound = xLive()
            if (bound != null) {
                val fromSlot = bound.duration()
                if (fromSlot > 0L) return fromSlot
                return clip?.durationMs?.takeIf { it > 0L } ?: 0L
            }
            val reported = binding.player.duration.toLong()
            if (reported > 0L) return reported
            return clip?.durationMs?.takeIf { it > 0L } ?: 0L
        }

        private fun clock(position: Long, duration: Long): String {
            val total = if (duration > 0L) formatClock(duration) else "--:--"
            return formatClock(position.coerceAtLeast(0L)) + " / " + total
        }

        private fun currentFit(): FrameFit {
            val (width, height) = if (reportedW > 0 && reportedH > 0) {
                PlaybackFrame.displaySize(reportedW, reportedH, reportedRot)
            } else {
                metadataSize()
            }
            return PlaybackFrame.fit(width, height, screenLandscape, scaleMode)
        }

        private fun metadataSize(): Pair<Int, Int> {
            val item = clip ?: return 0 to 0
            val selected = SourceVariants.select(item.playbackVariants(), qualityTier)
            return PlaybackFrame.resolveSize(
                item.width,
                item.height,
                selected?.width ?: 0,
                selected?.height ?: 0,
            )
        }

        private fun dp(value: Int): Int = (value * binding.root.resources.displayMetrics.density).toInt()

        private fun refreshQualityLabel() {
            val item = clip
            val chosen = item?.playbackVariants()?.let { SourceVariants.select(it, qualityTier) }
            binding.qualityLabel.text = when {
                item?.mediaType == "telegram" && !item.mp4Url.startsWith("http") -> {
                    val option = TelegramQualities.select(
                        telegramQualities?.invoke(item.mediaKey).orEmpty(),
                        qualityTier,
                    )
                    if (option == null) "清晰度" else TelegramQualities.compact(option)
                }
                item?.mediaType == "pikpak" -> {
                    val option = com.holyvideo.app.pikpak.PikPakQualities.shown(
                        pikpakQualities?.invoke(item.mediaKey).orEmpty(),
                        qualityTier,
                        startedUrl,
                    )
                    if (option == null) "清晰度" else com.holyvideo.app.pikpak.PikPakQualities.playingLabel(option)
                }
                item == null || !item.mp4Url.startsWith("http") -> "清晰度"
                chosen == null -> "清晰度"
                else -> SourceVariants.compact(chosen)
            }
        }

        fun showTapTrace() {
            val line = TelegramTapTrace.line()
            binding.tapTrace.text = line
            binding.tapTrace.visibility = if (DebugOverlay.visible(showDebugTrace, line)) View.VISIBLE else View.GONE
        }

        private fun scheduleFrameReveal(
            item: ClipEntity,
            signal: String,
            where: String,
            onFirstFrame: (() -> Unit)? = null,
        ) {
            val token = session
            if (sawFrame || revealToken == token) return
            revealToken = token
            // Let the TextureView/SurfaceFrame present the new buffer for a
            // full frame before removing the cover. Hiding in the frame-source
            // callback itself can expose one blank compositor frame.
            binding.root.postOnAnimation {
                if (token != session || sawFrame) return@postOnAnimation
                binding.root.postOnAnimation {
                    if (token != session || sawFrame) return@postOnAnimation
                    revealToken = -1
                    coverFramePresented = true
                    onFirstFrame?.invoke()
                    noteRendered(item, signal, where)
                }
            }
        }

        private fun noteRendered(item: ClipEntity, signal: String, where: String = "telegram") {
            if (sawFrame) return
            sawFrame = true
            coverFramePresented = true
            if (TelegramSurface.hideCover(stream = true, keepCover = keepCover, rendered = true)) {
                binding.cover.visibility = View.GONE
            }
            binding.buffering.visibility = View.GONE
            PlaybackDebug.note(
                "rendered-frame",
                "where" to where,
                "signal" to signal,
                "clip" to item.itemKey,
            )
            showTapTrace()
        }

        fun showBufferNote(message: String) {
            showTapTrace()
            val item = clip
            val cover = item?.previewImageUrl.orEmpty().ifBlank {
                previewOf?.invoke(item?.mediaKey.orEmpty()).orEmpty()
            }
            if ((item?.mediaType == "telegram" || item?.mediaType == "pikpak") && cover.isNotBlank()) {
                keepCover = true
                showCover(cover)
                // Do not put a spinner on top of the still while TDLib / PikPak resolve.
                binding.buffering.visibility = View.GONE
                hideStatus()
                return
            }
            keepCover = false
            binding.buffering.visibility = View.VISIBLE
            showStatus("正在缓冲", message, retry = false, rematch = false)
        }

        /** Spinner only when there is no still to cover the wait. */
        private fun showWaitingChrome(item: ClipEntity) {
            val cover = item.previewImageUrl.ifBlank { previewOf?.invoke(item.mediaKey).orEmpty() }
            if (cover.isNotBlank()) {
                keepCover = true
                showCover(cover)
                binding.buffering.visibility = View.GONE
            } else {
                keepCover = false
                binding.buffering.visibility = View.VISIBLE
            }
        }

        fun showReadFailure(message: String) {
            keepCover = false
            binding.buffering.visibility = View.GONE
            val cached = clip?.previewImageUrl.orEmpty().ifBlank {
                previewOf?.invoke(clip?.mediaKey.orEmpty()).orEmpty()
            }
            showCover(cached.ifBlank { clip?.previewImageUrl })
            showStatus("没能播出来", message, retry = true, rematch = false)
        }

        fun playFile(path: String, seekMs: Long, stayPaused: Boolean) {
            replay(0, seekMs = seekMs.coerceAtLeast(0L), stayPaused = stayPaused, forcedUrl = path, cache = false)
            refreshQualityLabel()
        }

        private fun showMissing() {
            showCover(clip?.previewImageUrl)
            binding.buffering.visibility = View.GONE
            binding.seek.isEnabled = false
            binding.seek.alpha = 0.35f
            showStatus(
                title = "暂无直链",
                body = "这条只有原帖链接，还没有可播放的 mp4。导入对应的 JSON 后可以重新匹配。",
                retry = false,
                rematch = true,
            )
        }

        private fun showStatus(title: String, body: String, retry: Boolean, rematch: Boolean) {
            binding.statusCard.visibility = View.VISIBLE
            binding.statusTitle.text = title
            binding.statusBody.text = body
            binding.statusRetry.visibility = if (retry) View.VISIBLE else View.GONE
            binding.statusRematch.visibility = if (rematch) View.VISIBLE else View.GONE
        }

        private fun hideStatus() {
            binding.statusCard.visibility = View.GONE
        }

        private fun loadCoverFile(file: java.io.File) {
            binding.cover.load(file) {
                crossfade(false)
                memoryCacheKey(com.holyvideo.app.telegram.TelegramThumbPlan.coilKey(file))
            }
        }

        private fun showCover(url: String?, reveal: Boolean = true) {
            if (reveal) binding.cover.visibility = View.VISIBLE
            if (TelegramSurface.sameCover(coverKey, url)) return
            coverKey = url
            when {
                url.isNullOrBlank() -> {
                    coverKey = null
                    binding.cover.setImageDrawable(null)
                }
                url.startsWith("/") -> loadCoverFile(java.io.File(url))
                url.startsWith("file://") -> loadCoverFile(java.io.File(url.removePrefix("file://")))
                else -> binding.cover.load(url) { crossfade(false) }
            }
        }
    }
}

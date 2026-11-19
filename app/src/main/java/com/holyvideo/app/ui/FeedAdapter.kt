package com.holyvideo.app.ui

import android.os.SystemClock
import android.view.GestureDetector
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.widget.SeekBar
import androidx.recyclerview.widget.RecyclerView
import coil.load
import com.holyvideo.app.catalog.PlaybackPlan
import com.holyvideo.app.catalog.QualityTier
import com.holyvideo.app.catalog.SourceVariants
import com.holyvideo.app.catalog.formatClock
import com.holyvideo.app.data.ClipEntity
import com.holyvideo.app.data.playbackUrl
import com.holyvideo.app.data.playbackVariants
import com.holyvideo.app.databinding.ItemFeedBinding
import com.holyvideo.app.player.MediaHeaders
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
) : RecyclerView.Adapter<FeedAdapter.Holder>() {

    private val items = mutableListOf<ClipEntity>()
    var signature: String = ""
        private set
    var muted: Boolean = false
    var qualityTier: QualityTier = QualityTier.HIGHEST
    var bottomInset: Int = 0

    fun submit(clips: List<ClipEntity>) {
        items.clear()
        items.addAll(clips)
        signature = clips.joinToString("|") { "${it.catalogId}:${it.itemKey}:${it.mp4Url}" }
        notifyDataSetChanged()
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
        private var pausingForHold = false
        private var pendingSeekMs = -1L
        private var pendingSeekAt = 0L
        private val gesture = GestureDetector(
            binding.root.context,
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onSingleTapConfirmed(event: MotionEvent): Boolean {
                    if (scrubArmed) return true
                    toggle()
                    return true
                }
            },
        )

        init {
            binding.tapShield.setOnTouchListener { _, event ->
                gesture.onTouchEvent(event)
                true
            }
            binding.muteButton.setOnClickListener { onToggleMute() }
            binding.playlistButton.setOnClickListener { onOpenPlaylist() }
            binding.qualityButton.setOnClickListener { onOpenQuality() }
            binding.openButton.setOnClickListener {
                clip?.postUrl?.takeIf { it.isNotBlank() }?.let(onOpen)
            }
            binding.statusOpen.setOnClickListener {
                clip?.postUrl?.takeIf { it.isNotBlank() }?.let(onOpen)
            }
            binding.statusRetry.setOnClickListener { replay(0) }
            binding.statusRematch.setOnClickListener { clip?.let(onRematch) }
            binding.caption.setOnClickListener {
                binding.caption.maxLines = if (binding.caption.maxLines <= 2) 12 else 2
            }
            binding.seek.setOnTouchListener { view, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        view.parent?.requestDisallowInterceptTouchEvent(true)
                        armScrub()
                    }
                    MotionEvent.ACTION_MOVE -> view.parent?.requestDisallowInterceptTouchEvent(true)
                    MotionEvent.ACTION_UP -> view.parent?.requestDisallowInterceptTouchEvent(false)
                    MotionEvent.ACTION_CANCEL -> {
                        view.parent?.requestDisallowInterceptTouchEvent(false)
                        if (!tracking) finishScrub(commit = false)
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
            clip = item
            session++
            attempt = 0
            startedUrl = null
            wantsPause = false
            pendingSeekMs = -1L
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
            binding.openButton.visibility = if (hasPost) View.VISIBLE else View.GONE
            binding.statusOpen.visibility = if (hasPost) View.VISIBLE else View.GONE
            showCover(item.previewImageUrl)
            hideStatus()
            binding.pauseIcon.visibility = View.GONE
            binding.buffering.visibility = View.GONE
            binding.scrubPreview.visibility = View.GONE
            val playable = item.mp4Url.startsWith("http")
            binding.seek.isEnabled = playable
            binding.seek.alpha = if (playable) 1f else 0.35f
            binding.seek.max = SeekMath.barMax(item.durationMs)
            binding.seek.progress = 0
            binding.positionText.text = if (playable) clock(0L, item.durationMs) else ""
            renderMute(mutedNow)
            refreshQualityLabel()
            applyBottomInset(bottomInset)
            if (!playable) showMissing()
        }

        fun renderMute(mutedNow: Boolean) {
            binding.muteIcon.setImageResource(
                if (mutedNow) com.holyvideo.app.R.drawable.ic_volume_off else com.holyvideo.app.R.drawable.ic_volume_on,
            )
            binding.muteLabel.text = if (mutedNow) "已静音" else "声音"
        }

        fun isActiveItem(itemKey: String): Boolean {
            return clip?.itemKey == itemKey &&
                startedUrl != null &&
                binding.player.currentState in FeedViewModel.playingStates
        }

        fun play(mutedNow: Boolean) {
            val item = clip ?: return
            renderMute(mutedNow)
            refreshQualityLabel()
            if (!item.mp4Url.startsWith("http")) {
                showMissing()
                return
            }
            val url = item.playbackUrl(qualityTier)
            if (startedUrl == url && binding.player.currentState in FeedViewModel.playingStates) return
            replay(0)
        }

        fun playFromUser() {
            wantsPause = false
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

        fun applyTier() {
            val item = clip ?: return
            refreshQualityLabel()
            if (!item.mp4Url.startsWith("http")) return
            val paused = wantsPause || binding.player.currentState == GSYVideoView.CURRENT_STATE_PAUSE
            val position = binding.player.currentPositionWhenPlaying.toLong().coerceAtLeast(0L)
            val plan = PlaybackPlan.switchQuality(item.playbackVariants(), qualityTier, position, paused) ?: return
            if (plan.url == startedUrl && binding.player.currentState in FeedViewModel.playingStates) return
            replay(attempt, seekMs = plan.seekMs, stayPaused = plan.stayPaused, forcedUrl = plan.url)
        }

        fun applyBottomInset(px: Int) {
            val params = binding.seekColumn.layoutParams as? android.widget.FrameLayout.LayoutParams ?: return
            if (params.bottomMargin != px) {
                params.bottomMargin = px
                binding.seekColumn.layoutParams = params
            }
            val pad = px + (108 * binding.root.resources.displayMetrics.density).toInt()
            if (binding.bottomBlock.paddingBottom != pad) {
                binding.bottomBlock.setPadding(
                    binding.bottomBlock.paddingLeft,
                    binding.bottomBlock.paddingTop,
                    binding.bottomBlock.paddingRight,
                    pad,
                )
            }
        }

        fun idle() {
            if (scrubArmed || tracking) {
                scrubArmed = false
                tracking = false
                onScrubbing(false)
            }
            session++
            startedUrl = null
            wantsPause = false
            binding.buffering.visibility = View.GONE
            binding.pauseIcon.visibility = View.GONE
            binding.scrubPreview.visibility = View.GONE
            clip?.let { showCover(it.previewImageUrl) }
        }

        private fun replay(
            nextAttempt: Int,
            seekMs: Long = 0L,
            stayPaused: Boolean = false,
            forcedUrl: String? = null,
        ) {
            val item = clip ?: return
            val url = forcedUrl?.takeIf { it.startsWith("http") } ?: item.playbackUrl(qualityTier)
            if (!url.startsWith("http")) {
                showMissing()
                return
            }
            attempt = nextAttempt
            val token = ++session
            startedUrl = url
            wantsPause = stayPaused
            hideStatus()
            showCover(item.previewImageUrl)
            binding.buffering.visibility = View.VISIBLE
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
                    -> binding.buffering.visibility = View.VISIBLE

                    GSYVideoView.CURRENT_STATE_PLAYING -> {
                        binding.buffering.visibility = View.GONE
                        binding.cover.visibility = View.GONE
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
                    }

                    GSYVideoView.CURRENT_STATE_PAUSE -> {
                        binding.buffering.visibility = View.GONE
                        binding.pauseIcon.visibility = View.VISIBLE
                    }

                    GSYVideoView.CURRENT_STATE_ERROR -> onFailed(token)
                }
            })
            val started = binding.player.playUrl(url, MediaHeaders.forAttempt(attempt), item.caption, seekMs)
            if (!started) onFailed(token)
        }

        private fun onFailed(token: Int) {
            if (token != session) return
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
            }
        }

        private fun armScrub() {
            if (!binding.seek.isEnabled) return
            if (scrubArmed) return
            scrubArmed = true
            resumeAfterScrub = binding.pauseIcon.visibility != View.VISIBLE &&
                binding.player.currentState != GSYVideoView.CURRENT_STATE_PAUSE
            onScrubbing(true)
            binding.scrubPreview.visibility = View.VISIBLE
            renderScrubPreview(binding.seek.progress)
        }

        private fun finishScrub(commit: Boolean) {
            if (!scrubArmed && !tracking) return
            val progress = binding.seek.progress
            val resume = resumeAfterScrub
            scrubArmed = false
            tracking = false
            onScrubbing(false)
            binding.scrubPreview.visibility = View.GONE
            if (!commit || !binding.seek.isEnabled) return
            val target = SeekMath.positionMs(progress, binding.seek.max, activeDuration())
            commitSeek(target, resume)
        }

        private fun commitSeek(target: Long, resume: Boolean) {
            val item = clip ?: return
            if (!item.mp4Url.startsWith("http")) return
            pendingSeekMs = target
            pendingSeekAt = SystemClock.elapsedRealtime()
            wantsPause = !resume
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
        }

        private fun renderScrubPreview(progress: Int) {
            val duration = activeDuration()
            val target = SeekMath.positionMs(progress, binding.seek.max, duration)
            val label = clock(target, duration)
            binding.scrubPreview.text = label
            binding.positionText.text = label
        }

        private fun activeDuration(): Long {
            val reported = binding.player.duration.toLong()
            if (reported > 0L) return reported
            return clip?.durationMs?.takeIf { it > 0L } ?: 0L
        }

        private fun clock(position: Long, duration: Long): String {
            val total = if (duration > 0L) formatClock(duration) else "--:--"
            return formatClock(position.coerceAtLeast(0L)) + " / " + total
        }

        private fun refreshQualityLabel() {
            val item = clip
            val chosen = item?.playbackVariants()?.let { SourceVariants.select(it, qualityTier) }
            binding.qualityLabel.text = when {
                item == null || !item.mp4Url.startsWith("http") -> "清晰度"
                chosen == null -> "清晰度"
                else -> SourceVariants.compact(chosen)
            }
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

        private fun showCover(url: String?) {
            binding.cover.visibility = View.VISIBLE
            if (url.isNullOrBlank()) {
                binding.cover.setImageDrawable(null)
            } else {
                binding.cover.load(url) {
                    crossfade(true)
                }
            }
        }
    }
}

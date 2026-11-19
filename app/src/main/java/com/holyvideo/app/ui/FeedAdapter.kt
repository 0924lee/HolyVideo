package com.holyvideo.app.ui

import android.view.GestureDetector
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import coil.load
import com.shuyu.gsyvideoplayer.listener.GSYStateUiListener
import com.shuyu.gsyvideoplayer.video.base.GSYVideoView
import com.holyvideo.app.catalog.formatClock
import com.holyvideo.app.data.ClipEntity
import com.holyvideo.app.databinding.ItemFeedBinding
import com.holyvideo.app.player.MediaHeaders

class FeedAdapter(
    private val onOpen: (String) -> Unit,
    private val onRematch: (ClipEntity) -> Unit,
    private val onToggleMute: () -> Unit,
    private val onUserPaused: (Boolean) -> Unit,
) : RecyclerView.Adapter<FeedAdapter.Holder>() {

    private val items = mutableListOf<ClipEntity>()
    var signature: String = ""
        private set
    var muted: Boolean = false

    fun submit(clips: List<ClipEntity>) {
        items.clear()
        items.addAll(clips)
        signature = clips.joinToString("|") { "${it.catalogId}:${it.itemKey}:${it.mp4Url}" }
        notifyDataSetChanged()
    }

    override fun getItemCount(): Int = items.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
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
        private var startedUrl: String? = null
        private val gesture = GestureDetector(
            binding.root.context,
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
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
            binding.seek.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: android.widget.SeekBar?, progress: Int, fromUser: Boolean) {
                    if (!fromUser) return
                    val duration = binding.player.duration
                    if (duration > 0) {
                        binding.positionText.text = formatClock(progress * duration / binding.seek.max) +
                            " / " + formatClock(duration)
                    }
                }

                override fun onStartTrackingTouch(seekBar: android.widget.SeekBar?) {
                    tracking = true
                    binding.seek.parent?.requestDisallowInterceptTouchEvent(true)
                }

                override fun onStopTrackingTouch(seekBar: android.widget.SeekBar?) {
                    tracking = false
                    binding.seek.parent?.requestDisallowInterceptTouchEvent(false)
                    val duration = binding.player.duration
                    if (duration > 0) {
                        binding.player.seekTo(binding.seek.progress * duration / binding.seek.max)
                    }
                }
            })
        }

        fun bind(item: ClipEntity, mutedNow: Boolean) {
            clip = item
            session++
            attempt = 0
            startedUrl = null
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
            binding.seek.progress = 0
            binding.positionText.text = ""
            renderMute(mutedNow)
            if (!item.mp4Url.startsWith("http")) {
                showMissing()
            }
        }

        fun renderMute(mutedNow: Boolean) {
            binding.muteIcon.setImageResource(
                if (mutedNow) com.holyvideo.app.R.drawable.ic_volume_off else com.holyvideo.app.R.drawable.ic_volume_on,
            )
            binding.muteLabel.text = if (mutedNow) "已静音" else "声音"
        }

        fun isSettled(url: String): Boolean {
            return startedUrl == url && binding.player.currentState in FeedViewModel.playingStates
        }

        fun play(mutedNow: Boolean) {
            val item = clip ?: return
            renderMute(mutedNow)
            if (!item.mp4Url.startsWith("http")) {
                showMissing()
                return
            }
            if (startedUrl == item.mp4Url && binding.player.currentState in FeedViewModel.playingStates) {
                return
            }
            replay(0)
        }

        fun idle() {
            session++
            startedUrl = null
            binding.buffering.visibility = View.GONE
            binding.pauseIcon.visibility = View.GONE
            clip?.let { showCover(it.previewImageUrl) }
        }

        private fun replay(nextAttempt: Int) {
            val item = clip ?: return
            if (!item.mp4Url.startsWith("http")) {
                showMissing()
                return
            }
            attempt = nextAttempt
            val token = ++session
            startedUrl = item.mp4Url
            hideStatus()
            showCover(item.previewImageUrl)
            binding.buffering.visibility = View.VISIBLE
            binding.player.setGSYVideoProgressListener { _, _, current, duration ->
                if (token != session || tracking || duration <= 0) return@setGSYVideoProgressListener
                binding.seek.progress = (current * binding.seek.max / duration).toInt()
                binding.positionText.text = formatClock(current) + " / " + formatClock(duration)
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
                        binding.pauseIcon.visibility = View.GONE
                        hideStatus()
                        onUserPaused(false)
                    }

                    GSYVideoView.CURRENT_STATE_PAUSE -> {
                        binding.buffering.visibility = View.GONE
                        binding.pauseIcon.visibility = View.VISIBLE
                    }

                    GSYVideoView.CURRENT_STATE_ERROR -> onFailed(token)
                }
            })
            val started = binding.player.playUrl(item.mp4Url, MediaHeaders.forAttempt(attempt), item.caption)
            if (!started) onFailed(token)
        }

        private fun onFailed(token: Int) {
            if (token != session) return
            if (attempt == 0) {
                replay(1)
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
                    player.onVideoPause()
                    binding.pauseIcon.visibility = View.VISIBLE
                    onUserPaused(true)
                }
                GSYVideoView.CURRENT_STATE_PAUSE -> {
                    player.onVideoResume()
                    binding.pauseIcon.visibility = View.GONE
                    onUserPaused(false)
                }
            }
        }

        private fun showMissing() {
            showCover(clip?.previewImageUrl)
            binding.buffering.visibility = View.GONE
            binding.seek.visibility = View.GONE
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
            binding.seek.visibility = if (retry) View.VISIBLE else View.GONE
        }

        private fun hideStatus() {
            binding.statusCard.visibility = View.GONE
            binding.seek.visibility = View.VISIBLE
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

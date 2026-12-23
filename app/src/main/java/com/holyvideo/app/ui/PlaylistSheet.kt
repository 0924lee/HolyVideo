package com.holyvideo.app.ui

import android.app.Dialog
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil3.load
import coil3.request.CachePolicy
import coil3.request.crossfade
import coil3.request.error
import coil3.request.placeholder
import com.holyvideo.app.telegram.TelegramThumbPlan
import com.holyvideo.app.telegram.TelegramMediaGrid
import com.holyvideo.app.telegram.TelegramPlayback
import java.io.File
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.holyvideo.app.R
import com.holyvideo.app.data.ClipEntity
import com.holyvideo.app.databinding.DialogPlaylistBinding
import com.holyvideo.app.databinding.ItemMediaCellBinding
import com.holyvideo.app.databinding.ItemPlaylistBinding

/**
 * 当前列表高度取屏幕的 [HEIGHT_PERCENT]%，不用固定 px。
 * 列表底部留出导航条 inset，最后一行不被系统栏挡住。
 */
internal object PlaylistSheetMetrics {
    const val HEIGHT_PERCENT = 82
    const val LIST_BOTTOM_PADDING_DP = 24

    fun sheetHeightPx(screenHeightPx: Int): Int {
        if (screenHeightPx <= 0) return 1
        return (screenHeightPx.toLong() * HEIGHT_PERCENT / 100).toInt().coerceAtLeast(1)
    }

    fun listBottomPaddingPx(density: Float, navigationInsetPx: Int): Int {
        val base = LIST_BOTTOM_PADDING_DP * density.coerceAtLeast(0f)
        return (base + navigationInsetPx.coerceAtLeast(0)).toInt()
    }
}

object PlaylistSheet {
    fun show(
        activity: AppCompatActivity,
        clips: List<ClipEntity>,
        currentIndex: Int,
        onJump: (Int) -> Unit,
        onDismiss: () -> Unit = {},
        requestPreview: (String, (String) -> Unit) -> Unit = { _, _ -> },
        onPreviewFocus: (List<String>, List<String>) -> Unit = { _, _ -> },
    ): Dialog? {
        if (clips.isEmpty()) return null
        val entries = PlaylistNavigation.entries(clips, currentIndex)
        val dialog = MotionSheetDialog(activity)
        val binding = DialogPlaylistBinding.inflate(activity.layoutInflater)
        binding.title.text = com.holyvideo.app.ui.compose.hostText(activity, "当前列表")
        binding.subtitle.text = com.holyvideo.app.ui.compose.hostText(activity, "共 {count} 条 · 点一条就从那里播放", mapOf("count" to entries.size.toString()))
        val grid = TelegramMediaGrid.usesGrid(entries.map { it.mediaType })
        binding.list.setHasFixedSize(true)
        binding.list.itemAnimator = null
        if (grid) {
            val span = TelegramMediaGrid.SPAN
            val layout = GridLayoutManager(activity, span)
            layout.initialPrefetchItemCount = span * 2
            binding.list.layoutManager = layout
            binding.list.setItemViewCacheSize(span * (TelegramMediaGrid.EXTRA_ROWS + 2))
            binding.list.setRecycledViewPool(RecyclerView.RecycledViewPool().apply {
                setMaxRecycledViews(0, span * 8)
            })
            binding.list.adapter = Cells(entries, requestPreview) { index ->
                dialog.dismiss()
                onJump(index)
            }
            val current = entries.indexOfFirst { it.current }.coerceAtLeast(0)
            val seeded = TelegramMediaGrid.focus(
                entries.size,
                (current - span).coerceAtLeast(0),
                (current + span * 2).coerceAtMost(entries.lastIndex),
            )
            onPreviewFocus(keysOf(entries, seeded.visible), keysOf(entries, seeded.nearby))
            binding.list.addOnScrollListener(object : RecyclerView.OnScrollListener() {
                private var bandFirst = -1
                private var bandLast = -1

                override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) = publish()

                override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) = publish()

                private fun publish() {
                    val first = layout.findFirstVisibleItemPosition()
                    val last = layout.findLastVisibleItemPosition()
                    if (first == RecyclerView.NO_POSITION || last == RecyclerView.NO_POSITION) return
                    if (first == bandFirst && last == bandLast) return
                    bandFirst = first
                    bandLast = last
                    val focus = TelegramMediaGrid.focus(entries.size, first, last)
                    onPreviewFocus(keysOf(entries, focus.visible), keysOf(entries, focus.nearby))
                }
            })
        } else {
            binding.list.layoutManager = LinearLayoutManager(activity)
            binding.list.setItemViewCacheSize(8)
            binding.list.adapter = Rows(entries, requestPreview) { index ->
                dialog.dismiss()
                onJump(index)
            }
        }
        binding.fastScroller.attach(binding.list)
        dialog.setContentView(binding.root)
        dialog.setOnDismissListener { onDismiss() }
        dialog.window?.setWindowAnimations(0)
        dialog.setOnShowListener {
            val sheet = dialog.findViewById<FrameLayout>(com.google.android.material.R.id.design_bottom_sheet) ?: return@setOnShowListener
            val height = PlaylistSheetMetrics.sheetHeightPx(activity.resources.displayMetrics.heightPixels)
            sheet.layoutParams.height = height
            val list = binding.list
            val padStart = list.paddingStart
            val padTop = list.paddingTop
            val padEnd = list.paddingEnd
            ViewCompat.setOnApplyWindowInsetsListener(list) { view, insets ->
                val nav = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
                val bottom = PlaylistSheetMetrics.listBottomPaddingPx(view.resources.displayMetrics.density, nav)
                view.setPaddingRelative(padStart, padTop, padEnd, bottom)
                insets
            }
            ViewCompat.requestApplyInsets(list)
            sheet.translationY = height.toFloat()
            val behavior = BottomSheetBehavior.from(sheet)
            behavior.peekHeight = height
            behavior.skipCollapsed = true
            behavior.isDraggable = false
            behavior.state = BottomSheetBehavior.STATE_EXPANDED
            dialog.sheetBehavior = behavior
            val window = dialog.window
            window?.setWindowAnimations(0)
            val dimTo = window?.attributes?.dimAmount?.takeIf { it > 0.01f } ?: 0.6f
            window?.setDimAmount(0f)
            val outside = dialog.findViewById<View>(com.google.android.material.R.id.touch_outside)
            outside?.alpha = 0f
            val motion = PanelMotion(
                view = sheet,
                axis = PanelMotion.Axis.Y,
                hidden = height.toFloat(),
                shown = 0f,
                dimTo = dimTo,
                onDim = { amount ->
                    window?.setDimAmount(amount)
                    outside?.alpha = (amount / dimTo).coerceIn(0f, 1f)
                },
                durationScale = { animatorDurationScale(activity) },
            )
            motion.onOpened = { if (dialog.isShowing) behavior.isDraggable = true }
            dialog.motion = motion
            sheet.addOnLayoutChangeListener { view, _, _, _, _, _, _, _, _ ->
                view.translationY = motion.heldTranslation()
            }
            val current = entries.indexOfFirst { it.current }.coerceAtLeast(0)
            binding.list.post {
                (binding.list.layoutManager as? LinearLayoutManager)?.scrollToPositionWithOffset(current, if (grid) 0 else 48)
            }
            sheet.post { motion.open() }
        }
        dialog.show()
        return dialog
    }

    private fun keysOf(entries: List<PlaylistEntry>, indexes: List<Int>): List<String> {
        return indexes.mapNotNull { index -> entries.getOrNull(index)?.mediaKey?.takeIf { it.isNotBlank() } }
    }

    private class Cells(
        private val entries: List<PlaylistEntry>,
        private val requestPreview: (String, (String) -> Unit) -> Unit,
        private val onPick: (Int) -> Unit,
    ) : RecyclerView.Adapter<Cells.Holder>() {
        init {
            setHasStableIds(true)
        }

        override fun getItemCount(): Int = entries.size

        override fun getItemId(position: Int): Long = entries[position].index.toLong()

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val binding = ItemMediaCellBinding.inflate(LayoutInflater.from(parent.context), parent, false)
            return Holder(binding)
        }

        override fun onBindViewHolder(holder: Holder, position: Int) = holder.bind(entries[position])

        override fun onViewRecycled(holder: Holder) {
            holder.clear()
        }

        private inner class Holder(private val binding: ItemMediaCellBinding) : RecyclerView.ViewHolder(binding.root) {
            fun bind(entry: PlaylistEntry) {
                binding.root.tag = entry.mediaKey
                val clock = entry.durationLabel
                binding.duration.text = clock
                binding.duration.visibility = if (clock.isBlank()) View.GONE else View.VISIBLE
                binding.currentStroke.visibility = if (entry.current) View.VISIBLE else View.GONE
                val playing = if (entry.current) "，正在播放" else ""
                val length = if (clock.isBlank()) "" else "，$clock"
                binding.root.contentDescription = "第 ${entry.index + 1} 条$length$playing"
                binding.thumb.setImageResource(R.drawable.bg_thumb)
                val catalog = TelegramPlayback.previewSource(entry.thumbnailUrl, null)
                if (!catalog.isNullOrBlank()) {
                    loadThumb(catalog, entry.mediaKey)
                } else if (entry.mediaKey.isNotBlank()) {
                    requestPreview(entry.mediaKey) { path ->
                        if (binding.root.tag == entry.mediaKey) loadThumb(path, entry.mediaKey)
                    }
                }
                binding.root.setOnClickListener { onPick(entry.index) }
            }

            fun clear() {
                binding.root.tag = null
                binding.thumb.setImageDrawable(null)
            }

            private fun loadThumb(url: String, mediaKey: String) {
                val file = when {
                    url.startsWith("/") -> File(url)
                    url.startsWith("file://") -> File(url.removePrefix("file://"))
                    else -> null
                }
                if (file == null) {
                    binding.thumb.load(url) {
                        crossfade(false)
                        size(360)
                        placeholder(R.drawable.bg_thumb)
                        error(R.drawable.bg_thumb)
                    }
                    return
                }
                val shown = binding.thumb.drawable
                binding.thumb.load(file) {
                    crossfade(false)
                    size(360)
                    memoryCacheKey(TelegramThumbPlan.coilKey(file))
                    diskCachePolicy(CachePolicy.DISABLED)
                    placeholder(shown ?: binding.root.context.getDrawable(R.drawable.bg_thumb))
                    error(R.drawable.bg_thumb)
                }
            }
        }
    }

    private class Rows(
        private val entries: List<PlaylistEntry>,
        private val requestPreview: (String, (String) -> Unit) -> Unit,
        private val onPick: (Int) -> Unit,
    ) : RecyclerView.Adapter<Rows.Holder>() {
        override fun getItemCount(): Int = entries.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val binding = ItemPlaylistBinding.inflate(LayoutInflater.from(parent.context), parent, false)
            return Holder(binding)
        }

        override fun onBindViewHolder(holder: Holder, position: Int) = holder.bind(entries[position])

        private inner class Holder(private val binding: ItemPlaylistBinding) : RecyclerView.ViewHolder(binding.root) {
            fun bind(entry: PlaylistEntry) {
                binding.caption.text = entry.caption
                val account = entry.account.let { if (it.isBlank()) "" else if (it.startsWith("@")) it else "@$it" }
                val bits = listOfNotNull(
                    "${entry.index + 1}",
                    entry.durationLabel.takeIf { it.isNotBlank() },
                    account.takeIf { it.isNotBlank() },
                    "正在播放".takeIf { entry.current },
                )
                binding.meta.text = bits.joinToString(" · ")
                binding.meta.setTextColor(
                    binding.root.context.getColor(if (entry.current) R.color.brass else R.color.muted),
                )
                binding.root.setBackgroundColor(
                    if (entry.current) binding.root.context.getColor(R.color.row) else 0x00000000,
                )
                val catalog = entry.thumbnailUrl
                val shown = TelegramPlayback.previewSource(catalog, null)
                if (!shown.isNullOrBlank()) {
                    loadThumb(shown)
                } else if (entry.mediaType == "telegram" && entry.mediaKey.isNotBlank()) {
                    binding.thumb.setImageResource(R.drawable.bg_thumb)
                    requestPreview(entry.mediaKey) { path ->
                        if (bindingAdapterPosition == entry.index) loadThumb(path)
                    }
                } else {
                    binding.thumb.setImageResource(R.drawable.bg_thumb)
                }
                binding.root.setOnClickListener { onPick(entry.index) }
            }

            private fun loadThumb(url: String) {
                val data: Any = when {
                    url.startsWith("/") -> File(url)
                    url.startsWith("file://") -> File(url.removePrefix("file://"))
                    else -> url
                }
                val shown = binding.thumb.drawable
                binding.thumb.load(data) {
                    crossfade(false)
                    size(240)
                    if (data is File) {
                        memoryCacheKey(TelegramThumbPlan.coilKey(data))
                        diskCachePolicy(CachePolicy.DISABLED)
                    }
                    placeholder(shown ?: binding.root.context.getDrawable(R.drawable.bg_thumb))
                    error(R.drawable.bg_thumb)
                }
            }
        }
    }
}

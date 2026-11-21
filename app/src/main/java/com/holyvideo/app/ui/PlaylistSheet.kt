package com.holyvideo.app.ui

import android.app.Dialog
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil.load
import com.holyvideo.app.telegram.TelegramPlayback
import java.io.File
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.holyvideo.app.R
import com.holyvideo.app.data.ClipEntity
import com.holyvideo.app.databinding.DialogPlaylistBinding
import com.holyvideo.app.databinding.ItemPlaylistBinding

object PlaylistSheet {
    fun show(
        activity: AppCompatActivity,
        clips: List<ClipEntity>,
        currentIndex: Int,
        onJump: (Int) -> Unit,
        onDismiss: () -> Unit = {},
        requestPreview: (String, (String) -> Unit) -> Unit = { _, _ -> },
    ): Dialog? {
        if (clips.isEmpty()) return null
        val entries = PlaylistNavigation.entries(clips, currentIndex)
        val dialog = BottomSheetDialog(activity)
        val binding = DialogPlaylistBinding.inflate(activity.layoutInflater)
        binding.title.text = "当前列表"
        binding.subtitle.text = "共 ${entries.size} 条 · 点一条就从那里播放"
        binding.list.layoutManager = LinearLayoutManager(activity)
        binding.list.setHasFixedSize(true)
        binding.list.setItemViewCacheSize(8)
        binding.list.adapter = Rows(entries, requestPreview) { index ->
            dialog.dismiss()
            onJump(index)
        }
        dialog.setContentView(binding.root)
        dialog.setOnDismissListener { onDismiss() }
        dialog.setOnShowListener {
            val sheet = dialog.findViewById<FrameLayout>(com.google.android.material.R.id.design_bottom_sheet) ?: return@setOnShowListener
            val height = (activity.resources.displayMetrics.heightPixels * 0.82f).toInt()
            sheet.layoutParams.height = height
            val behavior = BottomSheetBehavior.from(sheet)
            behavior.peekHeight = height
            behavior.skipCollapsed = true
            behavior.state = BottomSheetBehavior.STATE_EXPANDED
            val current = entries.indexOfFirst { it.current }.coerceAtLeast(0)
            binding.list.post {
                (binding.list.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(current, 48)
            }
        }
        dialog.show()
        return dialog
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
                binding.thumb.load(data) {
                    crossfade(false)
                    size(240)
                    placeholder(R.drawable.bg_thumb)
                    error(R.drawable.bg_thumb)
                }
            }
        }
    }
}

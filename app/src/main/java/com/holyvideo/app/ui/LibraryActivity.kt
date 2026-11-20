package com.holyvideo.app.ui

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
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
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.holyvideo.app.data.CatalogEntity
import com.holyvideo.app.data.SettingsStore
import com.holyvideo.app.databinding.ActivityLibraryBinding
import com.holyvideo.app.databinding.ItemCatalogBinding
import kotlinx.coroutines.launch

class LibraryActivity : AppCompatActivity() {
    private lateinit var binding: ActivityLibraryBinding
    private val model: LibraryViewModel by viewModels()
    private var playAfterImport = false
    private val rows = CatalogRows { catalog, delete ->
        if (delete) confirmDelete(catalog) else model.play(catalog.id)
    }

    private val picker = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (!uris.isNullOrEmpty()) model.import(uris, playAfterImport)
    }
    private val collectFromX = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val id = result.data?.getStringExtra(XCollectActivity.EXTRA_CATALOG_ID)
        if (result.resultCode == RESULT_OK && !id.isNullOrBlank()) model.play(id)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityLibraryBinding.inflate(layoutInflater)
        setContentView(binding.root)
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.updatePadding(top = bars.top, bottom = bars.bottom)
            insets
        }
        binding.list.layoutManager = LinearLayoutManager(this)
        binding.list.adapter = rows
        binding.backButton.setOnClickListener { finish() }
        binding.collectFromX.setOnClickListener {
            collectFromX.launch(Intent(this, XCollectActivity::class.java))
        }
        binding.importFiles.setOnClickListener {
            playAfterImport = false
            launchPicker()
        }
        binding.importJson.setOnClickListener {
            playAfterImport = true
            launchPicker()
        }
        binding.playAll.setOnClickListener { model.play(SettingsStore.ALL) }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    model.ui.collect { state ->
                        binding.progress.visibility = if (state.loading || state.importing) View.VISIBLE else View.GONE
                        binding.importFiles.isEnabled = !state.importing
                        binding.importJson.isEnabled = !state.importing
                        binding.collectFromX.isEnabled = !state.importing
                        rows.submit(state.catalogs)
                        binding.empty.visibility = if (!state.loading && state.catalogs.isEmpty()) View.VISIBLE else View.GONE
                    }
                }
                launch {
                    model.toasts.collect { Toast.makeText(this@LibraryActivity, it, Toast.LENGTH_LONG).show() }
                }
                launch {
                    model.playCatalog.collect { finish() }
                }
            }
        }
    }

    private fun launchPicker() {
        picker.launch(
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

    private fun confirmDelete(catalog: CatalogEntity) {
        val message = if (catalog.sourceKind == "bundled") {
            "从这台手机移除「${catalog.name}」。下次打开不会自动加回来。想再看，用原来的 JSON 重新导入。其它已导入的目录还在。"
        } else {
            "只从这台手机的 HolyVideo 里删掉这份目录，不会删除原帖。"
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("移除「${catalog.name}」")
            .setMessage(message)
            .setNegativeButton("取消", null)
            .setPositiveButton("移除") { _, _ -> model.delete(catalog.id) }
            .show()
    }
}

private class CatalogRows(
    private val onAction: (CatalogEntity, Boolean) -> Unit,
) : RecyclerView.Adapter<CatalogRows.Holder>() {
    private val items = mutableListOf<CatalogEntity>()

    fun submit(catalogs: List<CatalogEntity>) {
        items.clear()
        items.addAll(catalogs)
        notifyDataSetChanged()
    }

    override fun getItemCount(): Int = items.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val binding = ItemCatalogBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return Holder(binding)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) = holder.bind(items[position])

    inner class Holder(private val binding: ItemCatalogBinding) : RecyclerView.ViewHolder(binding.root) {
        fun bind(item: CatalogEntity) {
            binding.name.text = item.name
            val kind = if (item.sourceKind == "bundled") "内置 · 可移除" else "导入"
            val missing = (item.clipCount - item.playableCount).coerceAtLeast(0)
            binding.detail.text = if (missing == 0) {
                "$kind · ${item.clipCount} 条可播放"
            } else {
                "$kind · ${item.clipCount} 条 · $missing 条暂无直链"
            }
            binding.fileName.text = item.fileName
            binding.deleteButton.visibility = View.VISIBLE
            binding.playButton.setOnClickListener { onAction(item, false) }
            binding.deleteButton.setOnClickListener { onAction(item, true) }
            binding.root.setOnClickListener { onAction(item, false) }
        }
    }
}

package com.holyvideo.app.ui

import android.content.Intent
import android.os.Bundle
import android.text.InputFilter
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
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
import com.holyvideo.app.catalog.CatalogNames
import com.holyvideo.app.catalog.CatalogSource
import com.holyvideo.app.data.CatalogEntity
import com.holyvideo.app.xcollect.XCollectCopy
import com.holyvideo.app.youtube.YoutubeVerifyFlow
import com.holyvideo.app.data.SettingsStore
import com.holyvideo.app.databinding.ActivityLibraryBinding
import com.holyvideo.app.databinding.ItemCatalogBinding
import kotlinx.coroutines.launch

class LibraryActivity : AppCompatActivity() {
    private lateinit var binding: ActivityLibraryBinding
    private val model: LibraryViewModel by viewModels()
    private var playAfterImport = false
    private val rows = CatalogRows(
        onPlay = { model.play(it.id) },
        onDelete = { confirmDelete(it) },
        onRename = { promptRename(it) },
        onUpdate = { model.refreshOne(it.id) },
    )

    private val picker = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (!uris.isNullOrEmpty()) model.import(uris, playAfterImport)
    }
    private val exportAll = registerForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) model.exportAll(uri)
    }
    private val collectFromYoutube = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        // The new catalog is already saved. The list updates from the repository.
    }
    private var youtubeResumeStarted = false
    private val youtubeVerify = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val id = result.data?.getStringExtra(YoutubeVerifyActivity.EXTRA_CATALOG_ID).orEmpty()
        when (YoutubeVerifyFlow.onResult(result.resultCode == RESULT_OK && id.isNotBlank(), youtubeResumeStarted)) {
            YoutubeVerifyFlow.Step.Resume -> {
                youtubeResumeStarted = true
                model.retryAfterYoutubeVerification(id)
            }
            YoutubeVerifyFlow.Step.Cancel -> Unit
            YoutubeVerifyFlow.Step.Ignore -> Unit
        }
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
        binding.collectFromYoutube.setOnClickListener {
            collectFromYoutube.launch(Intent(this, YoutubeCollectActivity::class.java))
        }
        binding.license.setOnClickListener { showLicense() }
        binding.importFiles.setOnClickListener {
            playAfterImport = false
            launchPicker()
        }
        binding.importJson.setOnClickListener {
            playAfterImport = true
            launchPicker()
        }
        binding.playAll.setOnClickListener { model.play(SettingsStore.ALL) }
        binding.exportAll.setOnClickListener {
            if (model.ui.value.catalogs.isEmpty()) {
                Toast.makeText(this, "还没有可导出的目录", Toast.LENGTH_SHORT).show()
            } else {
                exportAll.launch("HolyVideo目录.zip")
            }
        }
        binding.updateAll.setOnClickListener { model.refreshAll() }
        binding.cancelRefresh.setOnClickListener { model.cancelRefresh() }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    model.ui.collect { state ->
                        binding.progress.visibility = if (state.loading || state.importing) View.VISIBLE else View.GONE
                        binding.importFiles.isEnabled = !state.importing
                        binding.importJson.isEnabled = !state.importing
                        binding.collectFromX.isEnabled = !state.importing
                        binding.collectFromYoutube.isEnabled = !state.importing
                        binding.exportAll.isEnabled = !state.importing && !state.refreshing && state.catalogs.isNotEmpty()
                        binding.updateAll.isEnabled = !state.importing && !state.refreshing && state.catalogs.isNotEmpty()
                        binding.playAll.isEnabled = !state.refreshing
                        binding.refreshBar.visibility = if (state.refreshing || state.refreshStatus.isNotBlank()) View.VISIBLE else View.GONE
                        binding.refreshStatus.text = state.refreshStatus
                        binding.cancelRefresh.visibility = if (state.refreshing) View.VISIBLE else View.GONE
                        rows.submit(state.catalogs, state.refreshing)
                        binding.empty.visibility = if (!state.loading && state.catalogs.isEmpty()) View.VISIBLE else View.GONE
                    }
                }
                launch {
                    model.toasts.collect { Toast.makeText(this@LibraryActivity, it, Toast.LENGTH_LONG).show() }
                }
                launch {
                    model.playCatalog.collect { finish() }
                }
                launch {
                    model.prompts.collect { prompt ->
                        when (prompt) {
                            is LibraryPrompt.Login -> promptLogin(prompt.message)
                            is LibraryPrompt.Configure -> promptSource(prompt.id, prompt.title, prompt.message)
                            is LibraryPrompt.Notice -> MaterialAlertDialogBuilder(this@LibraryActivity)
                                .setTitle(prompt.title)
                                .setMessage(prompt.message)
                                .setPositiveButton("知道了", null)
                                .show()
                            is LibraryPrompt.YoutubeVerify -> {
                                youtubeResumeStarted = false
                                youtubeVerify.launch(
                                    YoutubeVerifyActivity.intent(this@LibraryActivity, prompt.url, "", prompt.id),
                                )
                            }
                        }
                    }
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
            "从这台手机移除「${catalog.displayTitle()}」。下次打开不会自动加回来。想再看，用原来的 JSON 重新导入。其它已导入的目录还在。"
        } else {
            "只从这台手机的 HolyVideo 里删掉这份目录，不会删除原帖。"
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("移除「${catalog.displayTitle()}」")
            .setMessage(message)
            .setNegativeButton("取消", null)
            .setPositiveButton("移除") { _, _ -> model.delete(catalog.id) }
            .show()
    }

    private fun promptRename(catalog: CatalogEntity) {
        val input = EditText(this).apply {
            setText(catalog.displayTitle())
            setSelection(text?.length ?: 0)
            isSingleLine = true
            filters = arrayOf(InputFilter.LengthFilter(CatalogNames.MAX))
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            hint = "显示名称"
            setHintTextColor(getColor(com.holyvideo.app.R.color.muted))
            setTextColor(getColor(com.holyvideo.app.R.color.paper))
        }
        val wrap = FrameLayout(this).apply {
            val pad = (20 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad / 2, pad, 0)
            addView(input)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("改名")
            .setView(wrap)
            .setNegativeButton("取消", null)
            .setPositiveButton("保存") { _, _ -> model.rename(catalog.id, input.text?.toString().orEmpty()) }
            .show()
    }

    private fun promptLogin(message: String) {
        val input = EditText(this).apply {
            hint = XCollectCopy.cookieHint
            isSingleLine = false
            maxLines = 4
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            setHintTextColor(getColor(com.holyvideo.app.R.color.muted))
            setTextColor(getColor(com.holyvideo.app.R.color.paper))
        }
        val remember = CheckBox(this).apply {
            text = XCollectCopy.remember
            isChecked = true
            setTextColor(getColor(com.holyvideo.app.R.color.paper))
        }
        val help = com.google.android.material.button.MaterialButton(this).apply {
            text = XCollectCopy.helpButton
            setOnClickListener {
                MaterialAlertDialogBuilder(this@LibraryActivity)
                    .setTitle(XCollectCopy.helpTitle)
                    .setMessage(XCollectCopy.help)
                    .setPositiveButton("知道了", null)
                    .show()
            }
        }
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (20 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad / 2, pad, 0)
            addView(input)
            addView(remember)
            addView(help)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("X 登录")
            .setMessage(message)
            .setView(wrap)
            .setNegativeButton("取消", null)
            .setPositiveButton("继续") { _, _ ->
                model.submitLogin(input.text?.toString().orEmpty(), remember.isChecked)
            }
            .show()
    }

    private fun promptSource(id: String, title: String, message: String) {
        val input = EditText(this).apply {
            hint = "X 用户名，多个用空格"
            isSingleLine = true
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            setHintTextColor(getColor(com.holyvideo.app.R.color.muted))
            setTextColor(getColor(com.holyvideo.app.R.color.paper))
        }
        val wrap = FrameLayout(this).apply {
            val pad = (20 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad / 2, pad, 0)
            addView(input)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("设置「$title」的来源")
            .setMessage(message)
            .setView(wrap)
            .setNegativeButton("取消", null)
            .setPositiveButton("保存并更新") { _, _ -> model.submitSource(id, input.text?.toString().orEmpty()) }
            .show()
    }

    private fun showLicense() {
        MaterialAlertDialogBuilder(this)
            .setTitle("许可")
            .setMessage(com.holyvideo.app.AppLicense.summary)
            .setPositiveButton("知道了", null)
            .show()
    }
}

private class CatalogRows(
    private val onPlay: (CatalogEntity) -> Unit,
    private val onDelete: (CatalogEntity) -> Unit,
    private val onRename: (CatalogEntity) -> Unit,
    private val onUpdate: (CatalogEntity) -> Unit,
) : RecyclerView.Adapter<CatalogRows.Holder>() {
    private val items = mutableListOf<CatalogEntity>()
    private var busy = false

    fun submit(catalogs: List<CatalogEntity>, refreshing: Boolean) {
        items.clear()
        items.addAll(catalogs)
        busy = refreshing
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
            binding.name.text = item.displayTitle()
            binding.sourceLine.text = CatalogSource.label(item.sourcePlatform, item.sourceHandles())
            val kind = if (item.sourceKind == "bundled") "内置 · 可移除" else "导入"
            val missing = (item.clipCount - item.playableCount).coerceAtLeast(0)
            binding.detail.text = if (missing == 0) {
                "$kind · ${item.clipCount} 条可播放"
            } else {
                "$kind · ${item.clipCount} 条 · $missing 条暂无直链"
            }
            binding.fileName.text = item.fileName
            binding.deleteButton.visibility = View.VISIBLE
            binding.updateButton.isEnabled = !busy
            binding.renameButton.isEnabled = !busy
            binding.deleteButton.isEnabled = !busy
            binding.updateButton.setOnClickListener { onUpdate(item) }
            binding.renameButton.setOnClickListener { onRename(item) }
            binding.playButton.setOnClickListener { onPlay(item) }
            binding.deleteButton.setOnClickListener { onDelete(item) }
            binding.root.setOnClickListener { onPlay(item) }
        }
    }
}

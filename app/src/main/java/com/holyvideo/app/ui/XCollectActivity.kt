package com.holyvideo.app.ui

import android.content.Intent
import android.os.Bundle
import android.text.method.PasswordTransformationMethod
import android.view.View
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
import com.holyvideo.app.databinding.ActivityXCollectBinding
import com.holyvideo.app.xcollect.XCollectCopy
import kotlinx.coroutines.launch

class XCollectActivity : AppCompatActivity() {
    private lateinit var binding: ActivityXCollectBinding
    private val model: XCollectViewModel by viewModels()
    private var pendingExport: String? = null
    private var seenClear = 0
    private val createDocument = registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val text = pendingExport
        pendingExport = null
        if (uri == null || text == null) return@registerForActivityResult
        contentResolver.openOutputStream(uri)?.use { stream ->
            stream.write(text.toByteArray(Charsets.UTF_8))
        }
        Toast.makeText(this, "已导出", Toast.LENGTH_SHORT).show()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityXCollectBinding.inflate(layoutInflater)
        setContentView(binding.root)
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.updatePadding(top = bars.top, bottom = bars.bottom)
            insets
        }
        binding.introText.text = XCollectCopy.intro
        binding.cookieHelp.text = XCollectCopy.cookieHelp
        binding.cookiePaste.hint = XCollectCopy.cookieHint
        binding.authTokenInput.hint = XCollectCopy.tokenHint
        binding.ct0Input.hint = XCollectCopy.ct0Hint
        binding.rememberCookies.text = XCollectCopy.remember
        binding.rememberDetail.text = XCollectCopy.rememberDetail
        binding.skipReplies.text = XCollectCopy.skipReplies
        binding.includeRetweets.text = XCollectCopy.includeRetweets
        binding.includeDetail.text = XCollectCopy.includeDetail
        binding.limitLabel.text = XCollectCopy.limitLabel
        binding.limitHelp.text = XCollectCopy.limitHelp
        binding.limitInput.hint = XCollectCopy.limitHint
        binding.notesText.text = XCollectCopy.notes
        binding.cookiePaste.transformationMethod = PasswordTransformationMethod.getInstance()
        binding.backButton.setOnClickListener { finish() }
        model.savedHint()?.let { hint ->
            binding.savedHint.visibility = View.VISIBLE
            binding.savedHint.text = hint
        }
        binding.forgetButton.setOnClickListener {
            model.forget()
        }
        binding.startButton.setOnClickListener { start() }
        binding.playButton.setOnClickListener {
            val id = model.catalogId() ?: return@setOnClickListener
            setResult(RESULT_OK, Intent().putExtra(EXTRA_CATALOG_ID, id))
            finish()
        }
        binding.exportJson.setOnClickListener {
            val (name, text) = model.exportJson() ?: return@setOnClickListener
            pendingExport = text
            createDocument.launch(name)
        }
        binding.exportMarkdown.setOnClickListener {
            val (name, text) = model.exportMarkdown() ?: return@setOnClickListener
            pendingExport = text
            createDocument.launch(name)
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                model.ui.collect { state ->
                    binding.progress.visibility = if (state.running) View.VISIBLE else View.GONE
                    binding.startButton.isEnabled = !state.running
                    binding.statusText.text = state.status
                    binding.playButton.visibility = if (state.canPlay) View.VISIBLE else View.GONE
                    binding.exportRow.visibility = if (state.canExport) View.VISIBLE else View.GONE
                    if (state.hasSavedLogin) {
                        binding.savedHint.visibility = View.VISIBLE
                        if (binding.savedHint.text.isNullOrBlank()) {
                            binding.savedHint.text = XCollectCopy.saved
                        }
                    }
                    if (state.clearPaste != seenClear) {
                        seenClear = state.clearPaste
                        binding.cookiePaste.text?.clear()
                        binding.authTokenInput.text?.clear()
                        binding.ct0Input.text?.clear()
                        if (!state.hasSavedLogin) binding.savedHint.visibility = View.GONE
                    }
                }
            }
        }
    }

    private fun start() {
        val limit = binding.limitInput.text?.toString()?.trim().orEmpty().toIntOrNull() ?: 0
        model.start(
            handle = binding.handleInput.text?.toString().orEmpty(),
            userId = binding.userIdInput.text?.toString().orEmpty(),
            cookiePaste = binding.cookiePaste.text?.toString().orEmpty(),
            authToken = binding.authTokenInput.text?.toString().orEmpty(),
            ct0 = binding.ct0Input.text?.toString().orEmpty(),
            remember = binding.rememberCookies.isChecked,
            skipReplies = binding.skipReplies.isChecked,
            includeRetweets = binding.includeRetweets.isChecked,
            limit = limit,
        )
    }

    companion object {
        const val EXTRA_CATALOG_ID = "catalogId"
    }
}

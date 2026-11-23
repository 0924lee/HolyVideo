package com.holyvideo.app.ui

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.holyvideo.app.catalog.DocumentSave
import com.holyvideo.app.ui.compose.HolyTheme
import com.holyvideo.app.ui.compose.LibraryScreen
import com.holyvideo.app.ui.compose.SyncSystemBars
import kotlinx.coroutines.launch

class LibraryActivity : AppCompatActivity() {
    private val model: LibraryViewModel by viewModels()
    private var playAfterImport = false

    private val picker = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (!uris.isNullOrEmpty()) model.import(uris, playAfterImport)
    }
    private val exportAll = registerForActivityResult(ActivityResultContracts.CreateDocument(DocumentSave.PLAYLIST_MIME)) { uri ->
        if (uri != null) model.exportAll(uri)
    }
    private val collectFromX = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val id = result.data?.getStringExtra(XCollectActivity.EXTRA_CATALOG_ID)
            ?: result.data?.getStringExtra(TelegramCollectActivity.EXTRA_CATALOG_ID)
        if (result.resultCode == RESULT_OK && !id.isNullOrBlank()) model.play(id)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            HolyTheme {
                SyncSystemBars()
                LibraryScreen(
                    model = model,
                    onBack = { finish() },
                    onCollectX = { collectFromX.launch(Intent(this, XCollectActivity::class.java)) },
                    onCollectTelegram = { collectFromX.launch(Intent(this, TelegramCollectActivity::class.java)) },
                    onImport = { play ->
                        playAfterImport = play
                        launchPicker()
                    },
                    onExportAll = { exportAll.launch(DocumentSave.PLAYLIST_NAME) },
                )
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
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
}

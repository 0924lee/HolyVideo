package com.holyvideo.app.ui

import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.holyvideo.app.catalog.DocumentSave
import com.holyvideo.app.ui.compose.HolyTheme
import com.holyvideo.app.ui.compose.ImportScreen
import com.holyvideo.app.ui.compose.LibraryScreen
import com.holyvideo.app.ui.compose.SyncSystemBars
import kotlinx.coroutines.launch

class LibraryActivity : AppCompatActivity() {
    private val model: LibraryViewModel by viewModels()
    private val xCollect: XCollectViewModel by viewModels()
    private val telegramCollect: TelegramCollectViewModel by viewModels()
    private var pendingGenerated: String? = null

    private val picker = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (!uris.isNullOrEmpty()) model.import(uris, playJson = false)
        else model.importPickerDismissed()
    }
    private val exportAll = registerForActivityResult(ActivityResultContracts.CreateDocument(DocumentSave.PLAYLIST_MIME)) { uri ->
        if (uri != null) model.exportAll(uri)
    }
    private val saveGenerated = registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val text = pendingGenerated
        pendingGenerated = null
        if (uri == null || text == null) return@registerForActivityResult
        contentResolver.openOutputStream(uri)?.use { stream -> stream.write(text.toByteArray(Charsets.UTF_8)) }
        Toast.makeText(this, com.holyvideo.app.ui.compose.hostText(this, "已导出"), Toast.LENGTH_SHORT).show()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            HolyTheme {
                com.holyvideo.app.ui.compose.HostLocalization(
                    com.holyvideo.app.leepark.ParkLanguage.selected(this),
                ) {
                SyncSystemBars()
                var importing by remember { mutableStateOf(false) }
                val ease = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
                Box(Modifier.fillMaxSize()) {
                    LibraryScreen(
                        model = model,
                        onBack = { finish() },
                        onImport = { importing = true },
                        onExportAll = { exportAll.launch(DocumentSave.PLAYLIST_NAME) },
                    )
                    AnimatedVisibility(
                        visible = importing,
                        modifier = Modifier.fillMaxSize(),
                        enter = slideInHorizontally(animationSpec = tween(durationMillis = (320 * 1.5f).toInt(), easing = ease)) { it },
                        exit = slideOutHorizontally(animationSpec = tween(durationMillis = (260 * 1.5f).toInt(), easing = ease)) { it },
                    ) {
                        ImportScreen(
                            library = model,
                            x = xCollect,
                            telegram = telegramCollect,
                            onBack = { importing = false },
                            onPickFile = { launchPicker() },
                            onExport = { name, text ->
                                pendingGenerated = text
                                saveGenerated.launch(name)
                            },
                            onPlay = { id -> model.play(id) },
                        )
                    }
                }
                }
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

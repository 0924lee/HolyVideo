package com.holyvideo.app.ui

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import com.holyvideo.app.ui.compose.HolyTheme
import com.holyvideo.app.ui.compose.SyncSystemBars
import com.holyvideo.app.ui.compose.XCollectScreen

class XCollectActivity : AppCompatActivity() {
    private val model: XCollectViewModel by viewModels()
    private var pendingExport: String? = null
    private val createDocument = registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val text = pendingExport
        pendingExport = null
        if (uri == null || text == null) return@registerForActivityResult
        contentResolver.openOutputStream(uri)?.use { stream ->
            stream.write(text.toByteArray(Charsets.UTF_8))
        }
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
                XCollectScreen(
                    model = model,
                    onBack = { finish() },
                    onExport = { name, text ->
                        pendingExport = text
                        createDocument.launch(name)
                    },
                    onPlay = { id ->
                        setResult(RESULT_OK, Intent().putExtra(EXTRA_CATALOG_ID, id))
                        finish()
                    },
                )
                }
            }
        }
    }

    companion object {
        const val EXTRA_CATALOG_ID = "catalogId"
    }
}

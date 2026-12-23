package com.holyvideo.app.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import com.holyvideo.app.ui.compose.HolyTheme
import com.holyvideo.app.ui.compose.SyncSystemBars
import com.holyvideo.app.ui.compose.TelegramCollectScreen

class TelegramCollectActivity : AppCompatActivity() {
    private val model: TelegramCollectViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            HolyTheme {
                com.holyvideo.app.ui.compose.HostLocalization(
                    com.holyvideo.app.leepark.ParkLanguage.selected(this),
                ) {
                SyncSystemBars()
                TelegramCollectScreen(
                    model = model,
                    onBack = { finish() },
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

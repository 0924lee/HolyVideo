package com.holyvideo.app.cms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.holyvideo.app.HolyVideoApp
import com.holyvideo.app.R
import com.holyvideo.app.shell.Appearance
import com.holyvideo.app.ui.compose.CmsPlayerScreen
import com.holyvideo.app.ui.compose.HolyTheme
import kotlinx.coroutines.launch

class CmsPlayerActivity : ComponentActivity() {
    private val model: CmsPlayerViewModel by viewModels()
    private var userLandscape: Boolean? = null
    private val noisy = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) model.pauseForLeave()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val sessionId = intent.getStringExtra(EXTRA_SESSION).orEmpty()
        model.start(sessionId)
        lifecycleScope.launch {
            val appearance = (application as HolyVideoApp).settings.readPlayer()
            if (appearance.keepScreenOn) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            if (appearance.followSensor) {
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
            }
        }
        setContent {
            HolyTheme(Appearance().forPlaybackChrome()) {
                CmsPlayerScreen(
                    model = model,
                    onBack = { finish() },
                    onRotate = { toggleOrientation() },
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        ContextCompat.registerReceiver(
            this,
            noisy,
            IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }

    override fun onResume() {
        super.onResume()
        model.refreshClock()
    }

    override fun onPause() {
        model.pauseForLeave()
        super.onPause()
    }

    override fun onStop() {
        unregisterReceiver(noisy)
        super.onStop()
    }

    override fun finish() {
        super.finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(R.anim.cms_hold, R.anim.cms_player_out)
    }

    private fun toggleOrientation() {
        val landscape = userLandscape != true && resources.configuration.orientation != android.content.res.Configuration.ORIENTATION_LANDSCAPE
        userLandscape = landscape
        requestedOrientation = if (landscape) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
    }

    companion object {
        const val EXTRA_SESSION = "cms.session"

        fun intent(context: Context, sessionId: String): Intent {
            return Intent(context, CmsPlayerActivity::class.java).putExtra(EXTRA_SESSION, sessionId)
        }

        fun launch(context: Context, sessionId: String) {
            context.startActivity(intent(context, sessionId))
            val activity = context as? android.app.Activity ?: return
            @Suppress("DEPRECATION")
            activity.overridePendingTransition(R.anim.cms_player_in, R.anim.cms_hold)
        }
    }
}

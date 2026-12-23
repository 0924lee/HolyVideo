package com.holyvideo.app.park

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.SurfaceView
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.holyvideo.app.shell.Appearance
import com.holyvideo.app.ui.compose.HolyIcons
import com.holyvideo.app.ui.compose.HolyTheme
import top.yukonga.miuix.kmp.basic.Icon

/**
 * Website playback. The only address here is the local session opened by
 * [ParkMediaSessions]. Other imports keep [com.holyvideo.app.cms.CmsPlayerActivity].
 */
@UnstableApi
class ParkPlayerActivity : ComponentActivity() {
    private var sessionId: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        sessionId = intent.getStringExtra(EXTRA_SESSION).orEmpty()
        val playback = ParkMediaSessions.get(sessionId)
        if (playback == null || !playback.url.startsWith("http://127.0.0.1:")) {
            finish()
            return
        }
        setContent {
            HolyTheme(Appearance().forPlaybackChrome()) {
                com.holyvideo.app.ui.compose.HostLocalization(
                    com.holyvideo.app.leepark.ParkLanguage.selected(this),
                ) {
                val player = remember(playback.url) {
                    ExoPlayer.Builder(this@ParkPlayerActivity).build().apply {
                        setMediaItem(MediaItem.fromUri(playback.url))
                        prepare()
                        playWhenReady = true
                    }
                }
                DisposableEffect(player) {
                    onDispose { player.release() }
                }
                Box(Modifier.fillMaxSize().background(Color.Black)) {
                    AndroidView(
                        factory = { context ->
                            SurfaceView(context).also { player.setVideoSurfaceView(it) }
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                    Box(
                        Modifier
                            .align(Alignment.TopStart)
                            .statusBarsPadding()
                            .padding(8.dp)
                            .clickable { finish() }
                            .padding(8.dp),
                    ) {
                        Icon(HolyIcons.Back, contentDescription = com.holyvideo.app.ui.compose.hostText(this@ParkPlayerActivity, "返回"), tint = Color.White)
                    }
                }
                }
            }
        }
    }

    override fun onDestroy() {
        ParkMediaSessions.close(sessionId)
        super.onDestroy()
    }

    companion object {
        private const val EXTRA_SESSION = "park.session"

        fun launch(context: Context, sessionId: String) {
            val intent = Intent(context, ParkPlayerActivity::class.java).putExtra(EXTRA_SESSION, sessionId)
            if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }
    }
}

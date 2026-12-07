package com.holyvideo.app.ui.compose

import android.app.Activity
import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.view.SurfaceView
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.holyvideo.app.park.ParkLoads
import com.holyvideo.app.park.ParkMediaSessions
import com.holyvideo.app.park.ParkVideo
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal enum class ParkDisplay { Inline, Portrait, Landscape }

internal data class ParkShow(
    val session: String,
    val title: String,
    val videos: List<ParkVideo>,
    val index: Int,
    val catalogId: String,
    val workId: String,
    val episodeId: String,
    val startMs: Long = 0L,
)

/**
 * Inline, portrait and landscape playback on the local session.
 * Website sources never go through the shared CMS player.
 */
@UnstableApi
@Composable
internal fun ParkStage(
    show: ParkShow,
    closeOnBack: Boolean,
    onClose: () -> Unit,
    onQuality: suspend (Int) -> Unit,
    onProgress: (Long) -> Unit = {},
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val scope = rememberCoroutineScope()
    val session = ParkMediaSessions.get(show.session)
    val url = session?.url.orEmpty()
    val live = session?.live == true
    var mode by remember(show.workId, show.episodeId) { mutableStateOf(ParkDisplay.Inline) }
    var controls by remember { mutableStateOf(true) }
    var speedIndex by remember { mutableIntStateOf(2) }
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var playing by remember { mutableStateOf(true) }
    var failed by remember(show.session) { mutableStateOf("") }
    var qualities by remember { mutableStateOf(false) }
    var reload by remember(show.session) { mutableIntStateOf(0) }
    val speeds = remember { floatArrayOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f) }
    val player = remember {
        ExoPlayer.Builder(context).build().apply { playWhenReady = true }
    }
    DisposableEffect(show.session) {
        onDispose { ParkMediaSessions.close(show.session) }
    }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                failed = "播放没有开始"
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }
    DisposableEffect(mode) {
        activity?.requestedOrientation = when (mode) {
            ParkDisplay.Inline -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            ParkDisplay.Portrait -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            ParkDisplay.Landscape -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
        val window = activity?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            if (mode != ParkDisplay.Inline) {
                activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            }
        }
    }
    LaunchedEffect(url, reload) {
        if (!url.startsWith("http://127.0.0.1")) {
            failed = "播放没有开始"
            return@LaunchedEffect
        }
        failed = ""
        val resume = player.currentPosition
        player.setMediaItem(MediaItem.fromUri(url))
        player.prepare()
        val target = if (resume > 0L) resume else show.startMs
        if (target > 0L) player.seekTo(target)
        player.playWhenReady = true
    }
    LaunchedEffect(player) {
        while (true) {
            position = player.currentPosition.coerceAtLeast(0L)
            duration = player.duration.coerceAtLeast(0L)
            playing = player.isPlaying
            if (position > 0L) onProgress(position)
            delay(250)
        }
    }
    fun leave() {
        if (mode != ParkDisplay.Inline) mode = ParkDisplay.Inline else if (closeOnBack) onClose()
    }
    BackHandler(enabled = mode != ParkDisplay.Inline || closeOnBack) { leave() }
    val stage = @Composable { fullscreen: Boolean ->
        ParkStageBody(
            title = show.title,
            player = player,
            live = live,
            fullscreen = fullscreen,
            controls = controls,
            onControls = { controls = it },
            position = position,
            duration = duration,
            playing = playing,
            speed = speeds[speedIndex],
            quality = show.videos.getOrNull(show.index)?.label?.ifBlank { "清晰度" } ?: "清晰度",
            qualities = if (qualities) show.videos.map { it.label.ifBlank { "清晰度" } } else emptyList(),
            failed = failed,
            onBack = { leave() },
            onToggle = { player.playWhenReady = !player.isPlaying },
            onSeek = { player.seekTo(it.coerceIn(0L, duration.coerceAtLeast(0L))) },
            onSpeed = {
                speedIndex = (speedIndex + 1) % speeds.size
                player.setPlaybackSpeed(speeds[speedIndex])
            },
            onHold = { held -> player.setPlaybackSpeed(if (held) 2f else speeds[speedIndex]) },
            onQuality = {
                if (show.videos.size > 1) qualities = !qualities
            },
            onPick = { index ->
                qualities = false
                if (index != show.index) {
                    scope.launch {
                        try {
                            onQuality(index)
                        } catch (failure: Throwable) {
                            failed = ParkLoads.failureMessage(failure, "清晰度没有换过去") ?: throw failure
                        }
                    }
                }
            },
            onMode = {
                mode = when (mode) {
                    ParkDisplay.Landscape -> ParkDisplay.Portrait
                    else -> ParkDisplay.Landscape
                }
            },
            onFullscreen = {
                mode = if (mode == ParkDisplay.Inline) {
                    if ((player.videoSize.width.toFloat() / player.videoSize.height.coerceAtLeast(1)) >= 1f) {
                        ParkDisplay.Landscape
                    } else {
                        ParkDisplay.Portrait
                    }
                } else {
                    ParkDisplay.Inline
                }
            },
            onRetry = { reload++ },
            onVolume = { delta -> parkAdjustVolume(context, delta) },
            onBrightness = { delta -> parkAdjustBrightness(activity, delta) },
        )
    }
    if (mode == ParkDisplay.Inline) {
        Box(Modifier.fillMaxWidth().height(220.dp).clip(RoundedCornerShape(18.dp))) { stage(false) }
    } else {
        Dialog(
            onDismissRequest = { mode = ParkDisplay.Inline },
            properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
        ) {
            Box(Modifier.fillMaxSize().background(Color.Black)) { stage(true) }
        }
    }
}

@UnstableApi
@Composable
private fun ParkStageBody(
    title: String,
    player: ExoPlayer,
    live: Boolean,
    fullscreen: Boolean,
    controls: Boolean,
    onControls: (Boolean) -> Unit,
    position: Long,
    duration: Long,
    playing: Boolean,
    speed: Float,
    quality: String,
    qualities: List<String>,
    failed: String,
    onBack: () -> Unit,
    onToggle: () -> Unit,
    onSeek: (Long) -> Unit,
    onSpeed: () -> Unit,
    onHold: (Boolean) -> Unit,
    onQuality: () -> Unit,
    onPick: (Int) -> Unit,
    onMode: () -> Unit,
    onFullscreen: () -> Unit,
    onRetry: () -> Unit,
    onVolume: (Float) -> Unit,
    onBrightness: (Float) -> Unit,
) {
    var dragFrom by remember { mutableLongStateOf(0L) }
    var dragX by remember { mutableFloatStateOf(0f) }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(live, duration) {
                detectTapGestures(
                    onTap = { onControls(!controls) },
                    onDoubleTap = { offset ->
                        if (live || duration <= 0L) return@detectTapGestures
                        val delta = when {
                            offset.x <= size.width * 0.2f -> -5_000L
                            offset.x >= size.width * 0.8f -> 5_000L
                            else -> 0L
                        }
                        if (delta != 0L) onSeek(position + delta)
                    },
                    onPress = {
                        val released = try {
                            withTimeout(450) { tryAwaitRelease() }
                            true
                        } catch (_: TimeoutCancellationException) {
                            false
                        }
                        if (!released && !live) {
                            onHold(true)
                            tryAwaitRelease()
                            onHold(false)
                        }
                    },
                )
            }
            .pointerInput(live, duration) {
                detectHorizontalDragGestures(
                    onDragStart = {
                        dragFrom = position
                        dragX = 0f
                    },
                    onHorizontalDrag = { _, drag ->
                        if (live || duration <= 0L) return@detectHorizontalDragGestures
                        dragX += drag
                        val span = duration.coerceAtMost(120_000L)
                        onSeek(dragFrom + (dragX / size.width.toFloat().coerceAtLeast(1f) * span).toLong())
                    },
                )
            }
            .pointerInput(Unit) {
                var origin = 0f
                detectVerticalDragGestures(
                    onDragStart = { origin = it.x },
                    onVerticalDrag = { _, drag ->
                        val delta = -drag / size.height.toFloat().coerceAtLeast(1f)
                        if (origin > size.width * 2f / 3f) onVolume(delta) else if (origin < size.width / 3f) onBrightness(delta)
                    },
                )
            },
    ) {
        AndroidView(
            factory = { viewContext ->
                SurfaceView(viewContext).also { surface -> player.setVideoSurfaceView(surface) }
            },
            modifier = Modifier.fillMaxSize(),
        )
        if (controls || failed.isNotBlank()) {
            Column(Modifier.fillMaxSize()) {
                Row(
                    Modifier.fillMaxWidth().statusBarsPadding().background(Color.Black.copy(alpha = 0.45f)).padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ParkChrome("返回", onBack)
                    Text(
                        title,
                        modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                        color = Color.White,
                        style = MiuixTheme.textStyles.body2,
                        maxLines = 1,
                    )
                }
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    if (failed.isNotBlank()) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(failed, color = Color.White, style = MiuixTheme.textStyles.body2)
                            ParkChrome("重试", onRetry)
                        }
                    }
                }
                Column(Modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.45f)).padding(8.dp)) {
                    if (!live && duration > 0L) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(28.dp)
                                .pointerInput(duration, position) {
                                    detectTapGestures { offset ->
                                        onSeek((offset.x / size.width.toFloat().coerceAtLeast(1f) * duration).toLong())
                                    }
                                }
                                .pointerInput(duration) {
                                    detectHorizontalDragGestures { change, _ ->
                                        onSeek((change.position.x / size.width.toFloat().coerceAtLeast(1f) * duration).toLong())
                                    }
                                },
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(Color.White.copy(alpha = 0.28f)))
                            Box(
                                Modifier
                                    .fillMaxWidth(if (duration == 0L) 0f else (position.toFloat() / duration).coerceIn(0f, 1f))
                                    .height(4.dp)
                                    .background(Color.White),
                            )
                        }
                    }
                    if (qualities.isNotEmpty()) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            qualities.forEachIndexed { index, label ->
                                ParkChrome(label, { onPick(index) })
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ParkChrome(if (playing) "暂停" else "播放", onToggle)
                        Text(
                            if (live) "直播" else "${parkClock(position)}  /  ${parkClock(duration)}",
                            color = Color.White,
                            style = MiuixTheme.textStyles.footnote1,
                            modifier = Modifier.weight(1f),
                        )
                        if (!live) ParkChrome(parkSpeed(speed), onSpeed)
                        ParkChrome(quality, onQuality)
                        ParkChrome(if (fullscreen) "竖屏" else "横屏", onMode)
                        ParkChrome(if (fullscreen) "退出" else "全屏", onFullscreen)
                    }
                }
            }
        }
    }
}

@Composable
private fun ParkChrome(label: String, onClick: () -> Unit) {
    Text(
        label,
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        color = Color.White,
        style = MiuixTheme.textStyles.button,
    )
}

private fun parkSpeed(speed: Float): String = when (speed) {
    0.5f -> "0.5x"
    0.75f -> "0.75x"
    1.25f -> "1.25x"
    1.5f -> "1.5x"
    2f -> "2x"
    else -> "1x"
}

private fun parkClock(ms: Long): String {
    val total = (ms / 1000L).coerceAtLeast(0L)
    val hours = total / 3600L
    val minutes = (total % 3600L) / 60L
    val seconds = total % 60L
    return if (hours > 0L) "%d:%02d:%02d".format(hours, minutes, seconds) else "%d:%02d".format(minutes, seconds)
}

private fun parkAdjustVolume(context: android.content.Context, delta: Float) {
    val audio = context.getSystemService(AudioManager::class.java) ?: return
    val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
    val current = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
    val next = (current + delta * max).toInt().coerceIn(0, max)
    audio.setStreamVolume(AudioManager.STREAM_MUSIC, next, 0)
}

private fun parkAdjustBrightness(activity: Activity?, delta: Float) {
    val window = activity?.window ?: return
    val current = window.attributes.screenBrightness.let { if (it < 0f) 0.5f else it }
    window.attributes = window.attributes.apply { screenBrightness = (current + delta).coerceIn(0.01f, 1f) }
}

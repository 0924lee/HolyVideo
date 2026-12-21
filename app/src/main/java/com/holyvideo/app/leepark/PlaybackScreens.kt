@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.holyvideo.app.leepark

import android.app.Activity
import android.content.Context
import android.media.AudioManager
import android.speech.tts.TextToSpeech
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.items as listItems
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.foundation.focusable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.coroutines.resume
import kotlin.math.roundToInt
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import androidx.media3.exoplayer.ExoPlayer
import com.Leepark.Lee_park.VoicePlaybackService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.window.WindowDialog
import uniffi.park_ffi.BrowseMethod
import uniffi.park_ffi.ChapterKey
import uniffi.park_ffi.DownloadBook
import uniffi.park_ffi.DownloadRowInfo
import uniffi.park_ffi.Request
import uniffi.park_ffi.NovelDocument
import uniffi.park_ffi.OnlineGame
import uniffi.park_ffi.PlaybackSession
import uniffi.park_ffi.VideoLine
import uniffi.park_ffi.VideoLines
import uniffi.park_ffi.WebPlayback
import uniffi.park_ffi.VoiceCue

/** 挂起执行 WebView 脚本并取回 JSON 编码结果（游戏存档校验/注入用）。 */
private suspend fun WebView.evalJsValue(script: String): String? = suspendCancellableCoroutine { cont ->
    evaluateJavascript(script) { value -> if (cont.isActive) cont.resume(value) }
}

private fun isLightBackground(color: Color): Boolean =
    color.red * 0.299f + color.green * 0.587f + color.blue * 0.114f > 0.55f

private suspend fun resolveChapters(runtime: LeeParkRuntime, db: ParkDb, work: ParkWork): List<ParkChapter> {
    val local = withContext(Dispatchers.IO) { db.chapters(work.source, work.id) }
    if (local.isNotEmpty()) return local
    return withContext(Dispatchers.IO) {
        runCatching {
            val raw = runtime.browse(work.source, BrowseMethod.DETAIL, JSONArray().put(work.id).toString())
            val detail = JSONObject(raw.content.orEmpty())
            val array = detail.optJSONArray("chapters") ?: JSONArray()
            val out = mutableListOf<ParkChapter>()
            for (i in 0 until array.length()) {
                val o = array.optJSONObject(i) ?: continue
                val id = o.optString("id").ifBlank { o.optString("chapterId") }
                if (id.isNotBlank()) out.add(
                    ParkChapter(id, o.optString("title").ifBlank { o.optString("name") }.ifBlank { id },
                        o.optInt("sort", i), false, 0, 0, 0, 0)
                )
            }
            out
        }.getOrDefault(emptyList())
    }
}

@Composable
private fun ExoSurface(player: ExoPlayer, modifier: Modifier, mirror: Boolean = false) {
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            SurfaceView(ctx).also { surface ->
                player.setVideoSurfaceView(surface)
            }
        },
        update = { surface ->
            player.setVideoSurfaceView(surface)
        },
    )
}

@Composable
fun ParkProgressBar(
    position: Long,
    duration: Long,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    buffered: Long = 0,
    onScrubChanged: ((Float?) -> Unit)? = null,
    onSeek: (Float) -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val computedFraction = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
    var dragFraction by remember { mutableStateOf<Float?>(null) }
    val fraction = dragFraction ?: computedFraction
    val bufferedFraction = if (duration > 0) (buffered.toFloat() / duration).coerceIn(0f, 1f) else 0f
    var widthPx by remember { mutableIntStateOf(1) }
    Box(
        modifier
            .height(28.dp)
            .fillMaxWidth()
            .onSizeChanged { widthPx = it.width.coerceAtLeast(1) }
            .pointerInput(enabled, duration) {
                if (!enabled || duration <= 0) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var target = (down.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                    dragFraction = target
                    onScrubChanged?.invoke(target)
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        target = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        dragFraction = target
                        onScrubChanged?.invoke(target)
                        change.consume()
                    }
                    dragFraction = null
                    onScrubChanged?.invoke(null)
                    onSeek(target)
                }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        val trackHeight = if (dragFraction != null) 5.dp else 4.dp
        Box(Modifier.fillMaxWidth().height(trackHeight).clip(RoundedCornerShape(2.dp)).background(Color.White.copy(alpha = 0.32f)))
        if (bufferedFraction > 0f && bufferedFraction > fraction) {
            Box(
                Modifier.fillMaxWidth(bufferedFraction).height(trackHeight).clip(RoundedCornerShape(2.dp))
                    .background(Color.White.copy(alpha = 0.22f)),
            )
        }
        Box(Modifier.fillMaxWidth(fraction).height(trackHeight).clip(RoundedCornerShape(2.dp)).background(colors.primary))
        Box(
            Modifier
                .offset { IntOffset((widthPx * fraction - (if (dragFraction != null) 7.dp else 6.dp).toPx()).toInt(), 0) }
                .size(if (dragFraction != null) 14.dp else 12.dp)
                .clip(CircleShape)
                .background(colors.primary),
        )
    }
}

private fun formatDuration(ms: Long): String {
    if (ms <= 0) return "00:00"
    val total = ms / 1000
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}

@Composable
fun VideoScreen(
    runtime: LeeParkRuntime,
    db: ParkDb,
    prefs: ParkPrefs,
    work: ParkWork,
    chapterId: String?,
    onBack: () -> Unit,
    onPush: (ParkScreen) -> Unit,
    playlist: List<ParkWork>? = null,
    initialPlaylistIndex: Int = 0,
    incognito: Boolean = false,
) {
    val colors = MiuixTheme.colorScheme
    val queue = remember(playlist) { playlist.orEmpty() }
    val startIndex = initialPlaylistIndex.coerceIn(0, (queue.size - 1).coerceAtLeast(0))
    var queueIndex by remember(work.source, work.id) { mutableIntStateOf(startIndex) }
    var currentWork by remember(work.source, work.id) {
        mutableStateOf(if (queue.isNotEmpty() && startIndex in queue.indices) queue[startIndex] else work)
    }
    var activeChapterId by remember(work.source, work.id) { mutableStateOf(chapterId) }
    fun selectQueue(index: Int) {
        if (index !in queue.indices) return
        if (index == queueIndex) return
        queueIndex = index
        activeChapterId = null
        currentWork = queue[index]
    }
    var chapters by remember(currentWork.source, currentWork.id) { mutableStateOf<List<ParkChapter>>(emptyList()) }
    var ready by remember(currentWork.source, currentWork.id) { mutableStateOf(false) }
    LaunchedEffect(currentWork.source, currentWork.id) {
        val loaded = resolveChapters(runtime, db, currentWork).toMutableList()
        var cid = activeChapterId
        if (cid.isNullOrBlank()) {
            val history = withContext(Dispatchers.IO) {
                runCatching { db.history(200).firstOrNull { it.work.source == currentWork.source && it.work.id == currentWork.id } }.getOrNull()
            }
            val savedId = history?.chapterId?.takeIf { id -> loaded.any { it.id == id } }
            if (savedId != null) {
                cid = savedId
                activeChapterId = savedId
            }
        }
        if (cid != null && cid.isNotBlank() && loaded.none { it.id == cid }) {
            loaded.add(0, ParkChapter(cid, cid, -1, false, 0, 0, 0, 0))
        }
        if (loaded.isEmpty()) loaded.add(ParkChapter("_", "正片", 0, false, 0, 0, 0, 0))
        chapters = loaded
        ready = true
    }
    if (!ready) {
        Box(Modifier.fillMaxSize().background(colors.background), contentAlignment = Alignment.Center) {
            Text("正在加载分集…", color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.body2)
        }
        return
    }
    val initialIndex = chapters.indexOfFirst { it.id == activeChapterId }.let { if (it >= 0) it else 0 }
    val pagerState = rememberPagerState(initialPage = initialIndex) { chapters.size }
    val scope = rememberCoroutineScope()
    // 分集使用垂直 Pager（对应旧版 video_episode_pager.dart）：只在吸附完成后提交切换，
    // 非当前页不创建播放器；当前页的选集/上一集/下一集通过滚动 Pager 切换。
    VerticalPager(
        state = pagerState,
        modifier = Modifier.fillMaxSize().background(Color.Black),
        beyondViewportPageCount = 0,
        key = { chapters[it].id },
    ) { index ->
        if (pagerState.currentPage == index) {
            val chapter = chapters[index]
            key(chapter.id) {
                VideoEpisodePlayer(
                    runtime = runtime,
                    db = db,
                    prefs = prefs,
                    work = currentWork,
                    chapters = chapters,
                    chapterIndex = index,
                    chapterTitle = chapter.title,
                    onSelectChapter = { target ->
                        if (target in chapters.indices) scope.launch { pagerState.animateScrollToPage(target) }
                    },
                    onBack = onBack,
                    onPush = onPush,
                    playlist = queue,
                    playlistIndex = queueIndex,
                    incognito = incognito,
                    onPlaylistSelect = { selectQueue(it) },
                    onPlaylistNext = if (queueIndex < queue.lastIndex) ({ selectQueue(queueIndex + 1) }) else null,
                    onPlaylistPrevious = if (queueIndex > 0) ({ selectQueue(queueIndex - 1) }) else null,
                )
            }
        } else {
            Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
                Text(
                    chapters[index].title,
                    color = Color.White.copy(alpha = 0.65f),
                    style = MiuixTheme.textStyles.body2,
                    maxLines = 2,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun SpeedButton(
    player: ExoPlayer,
    prefs: ParkPrefs,
    temporarySpeed: Boolean,
    onTemporarySpeedChange: (Boolean) -> Unit,
    onOpenSpeed: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    Box(
        modifier
            .height(38.dp)
            .padding(horizontal = 2.dp)
            .clip(RoundedCornerShape(10.dp))
            .pointerInput(player, prefs.playbackSpeed, temporarySpeed) {
                detectTapGestures(
                    onTap = { onOpenSpeed() },
                    onLongPress = {
                        player.setPlaybackSpeed(TEMP_SPEED)
                        onTemporarySpeedChange(true)
                    },
                    onPress = {
                        tryAwaitRelease()
                        if (temporarySpeed) {
                            player.setPlaybackSpeed(prefs.playbackSpeed)
                            onTemporarySpeedChange(false)
                        }
                    },
                )
            }
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            if (temporarySpeed) "${TEMP_SPEED}x 快进" else "${prefs.playbackSpeed}x",
            color = if (temporarySpeed) Color(0xFFFFD54F) else Color.White,
            style = MiuixTheme.textStyles.footnote1,
            maxLines = 1,
        )
    }
}

@Composable
private fun VideoEpisodePlayer(
    runtime: LeeParkRuntime,
    db: ParkDb,
    prefs: ParkPrefs,
    work: ParkWork,
    chapters: List<ParkChapter>,
    chapterIndex: Int,
    chapterTitle: String,
    onSelectChapter: (Int) -> Unit,
    onBack: () -> Unit,
    onPush: (ParkScreen) -> Unit,
    playlist: List<ParkWork> = emptyList(),
    playlistIndex: Int = 0,
    incognito: Boolean = false,
    onPlaylistSelect: (Int) -> Unit = {},
    onPlaylistNext: (() -> Unit)? = null,
    onPlaylistPrevious: (() -> Unit)? = null,
) {
    val colors = MiuixTheme.colorScheme
    val context = LocalContext.current
    val activity = context as? Activity
    val view = LocalView.current
    val configuration = LocalConfiguration.current
    val activeChapter = chapters.getOrNull(chapterIndex)?.id ?: "_"
    var selectedLine by remember { mutableIntStateOf(0) }
    var lines by remember { mutableStateOf<VideoLines?>(null) }
    var session by remember { mutableStateOf<PlaybackSession?>(null) }
    var webPlayback by remember { mutableStateOf<WebPlayback?>(null) }
    var options by remember { mutableStateOf<List<VideoLine>>(emptyList()) }
    var videoUrl by remember { mutableStateOf<String?>(null) }
    var webUrl by remember { mutableStateOf<String?>(null) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var webCustomView by remember { mutableStateOf<View?>(null) }
    var webCustomCallback by remember { mutableStateOf<WebChromeClient.CustomViewCallback?>(null) }
    var webLastPosition by remember { mutableStateOf(0.0) }
    var webLastPaused by remember { mutableStateOf(false) }
    var webReloadKey by remember { mutableIntStateOf(0) }
    var webChallenge by remember { mutableStateOf(false) }
    val webPrefs = remember(context) { context.getSharedPreferences("leepark_web_video", Context.MODE_PRIVATE) }
    val webKey = "${work.source}|${work.id}|$activeChapter"
    val webInitialState = remember(webUrl, webKey) {
        if (webUrl == null) null else {
            val dbPosition = runCatching { db.chapter(work.source, work.id, activeChapter)?.position ?: 0 }.getOrDefault(0)
            val savedPosition = maxOf(webPrefs.getFloat("pos_$webKey", 0f), dbPosition.toFloat()).toDouble()
            savedPosition to webPrefs.getBoolean("paused_$webKey", false)
        }
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    var fullscreen by remember { mutableStateOf(false) }
    var controlsVisible by remember { mutableStateOf(true) }
    var episodesOpen by remember { mutableStateOf(false) }
    var playlistOpen by remember { mutableStateOf(false) }
    var seriesWorks by remember(work.source, work.id) { mutableStateOf<List<ParkWork>>(emptyList()) }
    var displayLandscape by remember(work.source, work.id) { mutableStateOf(false) }
    val backgroundLease = remember(work.source, work.id, activeChapter) { "video:${work.source}:${work.id}:$activeChapter" }
    var playing by remember { mutableStateOf(false) }
    var position by remember { mutableStateOf(0L) }
    var duration by remember { mutableStateOf(0L) }
    var isLive by remember { mutableStateOf(work.category == "live") }
    var gestureHint by remember { mutableStateOf<String?>(null) }
    var temporarySpeed by remember { mutableStateOf(false) }
    var speedSheetOpen by remember { mutableStateOf(false) }
    var danmakuSheetOpen by remember { mutableStateOf(false) }
    var buffering by remember { mutableStateOf(false) }
    var ended by remember { mutableStateOf(false) }
    var bufferedPosition by remember { mutableStateOf(0L) }
    var scrubbingPreview by remember { mutableStateOf<Long?>(null) }
    var controlsInteraction by remember { mutableIntStateOf(0) }
    var completionHandled by remember(activeChapter) { mutableStateOf(false) }
    var playerErrorRetries by remember(activeChapter) { mutableIntStateOf(0) }
    var lineInitialized by remember(activeChapter) { mutableStateOf(false) }
    var autoPaused by remember { mutableStateOf(false) }
    var rightHeld by remember { mutableStateOf(false) }
    var rightSpeedActive by remember { mutableStateOf(false) }
    var brightnessOverride by remember { mutableStateOf<Float?>(null) }
    var gestureLevelKind by remember { mutableStateOf<String?>(null) }
    var gestureLevelValue by remember { mutableStateOf(0f) }
    var downloadInfo by remember { mutableStateOf<DownloadRowInfo?>(null) }
    var isVoiceWork by remember(work.source) { mutableStateOf(work.mediaKind == "voice" || work.mediaKind == "asmr") }
    val focusRequester = remember { FocusRequester() }
    val window = activity?.window
    val initialWindowBrightness = remember(activity) {
        window?.attributes?.screenBrightness ?: android.view.WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
    }
    val scope = rememberCoroutineScope()
    val captureBusy by ParkCaptureService.busy.collectAsState()
    val captureFailures by ParkCaptureService.failures.collectAsState()
    val captureKey = work.source to work.id
    val recording = captureKey in captureBusy
    val windowManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    val player = remember { ExoPlayer.Builder(context).build() }

    fun setDisplayLandscape(landscape: Boolean) {
        displayLandscape = landscape
        runCatching {
            activity?.requestedOrientation = if (landscape) {
                android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            } else {
                android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            }
        }
    }

    fun applyWindowBrightness(value: Float) {
        runCatching {
            val w = activity?.window ?: return
            w.attributes = w.attributes.apply { screenBrightness = value.coerceIn(0.02f, 1f) }
        }
    }

    fun restoreWindowBrightness() {
        runCatching {
            val w = activity?.window ?: return
            w.attributes = w.attributes.apply { screenBrightness = initialWindowBrightness }
        }
    }

    fun currentVolumeFraction(): Float {
        val audio = windowManager ?: return 1f
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        return (audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / max).coerceIn(0f, 1f)
    }

    fun setVolumeFraction(value: Float) {
        val audio = windowManager ?: return
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val target = (value.coerceIn(0f, 1f) * max).roundToInt().coerceIn(0, max)
        runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0) }
    }

    fun startTemporarySpeed() {
        if (isLive || temporarySpeed || videoUrl == null) return
        temporarySpeed = true
        runCatching { player.setPlaybackSpeed(TEMP_SPEED) }
        controlsInteraction++
    }

    fun endTemporarySpeed() {
        if (!temporarySpeed) return
        temporarySpeed = false
        runCatching { player.setPlaybackSpeed(prefs.playbackSpeed) }
        if (rightSpeedActive) {
            rightSpeedActive = false
        }
    }

    fun saveVideoPositionNow() {
        if (videoUrl == null || isLive || incognito) return
        val sec = (position / 1000L).toInt()
        if (sec <= 0) return
        val title = chapters.firstOrNull { it.id == activeChapter }?.title ?: chapterTitle
        val total = (duration / 1000L).toInt().takeIf { it > 0 }
        runCatching { db.saveMediaPosition(work, activeChapter, title, sec, total) }
    }

    fun togglePlayback() {
        controlsInteraction++
        if (videoUrl != null) {
            if (ended || player.playbackState == Player.STATE_ENDED) {
                ended = false
                completionHandled = false
                runCatching { player.seekTo(0) }
                player.play()
            } else if (player.isPlaying) {
                player.pause()
            } else {
                player.play()
            }
        } else if (webUrl != null) {
            webViewRef?.evaluateJavascript(WebVideoState.mediaKeyScript("toggle"), null)
        }
    }

    fun seekVideoBySeconds(seconds: Int) {
        if (isLive || videoUrl == null || duration <= 0) return
        val target = VideoPlaybackLogic.seekBy(position, seconds * 1000L, duration)
        runCatching { player.seekTo(target) }
        position = target
        gestureHint = if (seconds > 0) "+${seconds}秒" else "${seconds}秒"
        controlsInteraction++
    }

    fun toggleMute() {
        val current = currentVolumeFraction()
        if (current > 0.001f) {
            setVolumeFraction(0f)
            gestureHint = "音量 0%"
        } else {
            setVolumeFraction(1f)
            gestureHint = "音量 100%"
        }
        controlsInteraction++
    }

    fun skipNext() {
        if (chapterIndex < chapters.lastIndex) onSelectChapter(chapterIndex + 1)
        else onPlaylistNext?.invoke()
    }

    fun toggleFullscreenPlayer() {
        val next = !fullscreen
        fullscreen = next
        if (next) {
            val landscape = runCatching {
                val size = player.videoSize
                size.width <= 0 || size.height <= 0 || size.width >= size.height
            }.getOrDefault(true)
            setDisplayLandscape(landscape)
        } else {
            displayLandscape = false
            runCatching {
                activity?.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
        controlsInteraction++
        runCatching { focusRequester.requestFocus() }
    }

    DisposableEffect(player) {
        onDispose { runCatching { player.release() } }
    }
    DisposableEffect(player, activeChapter) {
        val listener = object : Player.Listener {
            override fun onPlayerError(playbackError: PlaybackException) {
                if (webUrl != null) return
                if (options.size > 1 && playerErrorRetries < options.size - 1) {
                    playerErrorRetries++
                    val next = (selectedLine + 1) % options.size
                    selectedLine = next
                    gestureHint = "线路播放失败，正在切换：${options.getOrNull(next)?.label ?: "线路 ${next + 1}"}"
                    retry++
                } else if (videoUrl != null) {
                    error = "播放失败：${playbackError.errorCodeName.ifBlank { "未知错误" }}"
                    loading = false
                }
            }
        }
        player.addListener(listener)
        onDispose { runCatching { player.removeListener(listener) } }
    }
    DisposableEffect(Unit) {
        onDispose {
            runCatching { restoreWindowBrightness() }
            runCatching { window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
            runCatching { activity?.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
        }
    }
    LaunchedEffect(work.source, work.id) {
        seriesWorks = withContext(Dispatchers.IO) {
            runCatching {
                val raw = runtime.browse(work.source, BrowseMethod.DETAIL, JSONArray().put(work.id).toString()).content.orEmpty()
                ParkDetailExtras.parseRelatedWorks(work.source, JSONObject(raw).optJSONArray("series"))
            }.getOrDefault(emptyList())
        }
    }
    DisposableEffect(prefs.voiceBackground, videoUrl, activeChapter) {
        val lease = backgroundLease
        if (prefs.voiceBackground && videoUrl != null) {
            runCatching {
                VoicePlaybackService.start(
                    context, lease, work.title, "播放", "暂停", { },
                ) { action ->
                    when (action) {
                        "play" -> player.play()
                        "pause", "stop" -> player.pause()
                    }
                }
                VoicePlaybackService.setPlaying(lease, player.isPlaying, true)
            }
        }
        onDispose {
            if (prefs.voiceBackground) runCatching { VoicePlaybackService.stop(context, lease) }
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            runCatching { session?.revoke(); session?.close() }
            runCatching { lines?.close() }
            runCatching { webPlayback?.close() }
        }
    }

    LaunchedEffect(work.source, work.id) {
        isLive = runCatching {
            val manifest = JSONObject(runtime.sourceManifestJson(work.source))
            manifest.optString("category") == "live" || manifest.optString("type") == "live"
        }.getOrDefault(isLive)
        isVoiceWork = runCatching {
            val manifest = JSONObject(runtime.sourceManifestJson(work.source))
            val type = manifest.optString("type")
            val category = manifest.optString("category")
            type == "voice" || category == "asmr" || category == "voice"
        }.getOrDefault(isVoiceWork) || work.mediaKind == "voice" || work.mediaKind == "asmr"
    }
    LaunchedEffect(captureFailures.contains(captureKey)) {
        if (captureFailures.contains(captureKey)) {
            android.widget.Toast.makeText(context, "录制失败，请重试", android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    var lastSavedSecond by remember(activeChapter) { mutableIntStateOf(-1) }

    LaunchedEffect(activeChapter, selectedLine, retry) {
        loading = true
        error = null
        webUrl = null
        videoUrl = null
        playing = false
        buffering = false
        ended = false
        bufferedPosition = 0L
        scrubbingPreview = null
        completionHandled = false
        gestureLevelKind = null
        gestureHint = null
        lastSavedSecond = -1
        runCatching { player.stop() }
        try {
            val loaded = withContext(Dispatchers.IO) {
                val fresh = runtime.videoLines(work.source, work.id, activeChapter)
                val web = fresh.webPlayback()
                if (web != null) {
                    LoadedVideo(fresh, emptyList(), null, web.url(), null, web)
                } else {
                    val opts = fresh.options()
                    if (opts.isEmpty()) throw IllegalStateException("没有可用的播放线路")
                    val preferred = opts.indexOfFirst { it.preferred }
                    val initialSelected = if (lineInitialized) selectedLine else preferred.takeIf { it >= 0 } ?: selectedLine
                    val candidates = VideoPlaybackLogic.orderedLineIndexes(initialSelected, preferred, opts.size)
                    var chosen = -1
                    var route: PlaybackSession? = null
                    var lastError: Throwable? = null
                    for (idx in candidates) {
                        try {
                            val opened = runtime.withRequest { req -> fresh.play(idx, req) }
                            route = opened
                            chosen = idx
                            break
                        } catch (t: Throwable) {
                            if (t is CancellationException) throw t
                            lastError = t
                        }
                    }
                    val opened = route ?: throw (lastError ?: IllegalStateException("没有可用的播放线路"))
                    LoadedVideo(fresh, opts, opened.localUrl(), null, opened, null, chosen)
                }
            }
            runCatching { session?.revoke(); session?.close(); lines?.close(); webPlayback?.close() }
            lines = loaded.lines
            options = loaded.options
            session = loaded.session
            webPlayback = loaded.webPlayback
            webUrl = loaded.webUrl
            videoUrl = loaded.url
            if (loaded.chosenIndex >= 0) selectedLine = loaded.chosenIndex
            lineInitialized = true
            if (loaded.url != null) {
                player.setMediaItem(MediaItem.fromUri(loaded.url))
                player.setPlaybackSpeed(if (temporarySpeed) TEMP_SPEED else prefs.playbackSpeed)
                player.prepare()
                // 从本地 chapters.position 恢复上次播放秒数（直播不恢复）。
                if (!isLive) {
                    val savedSeconds = runCatching { db.chapter(work.source, work.id, activeChapter)?.position ?: 0 }.getOrDefault(0)
                    if (savedSeconds > 0) runCatching { player.seekTo(savedSeconds * 1000L) }
                }
                player.playWhenReady = true
            }
        } catch (t: Throwable) {
            error = sourceErrorText(t)
        } finally {
            loading = false
        }
    }

    LaunchedEffect(videoUrl) {
        while (isActive && videoUrl != null) {
            playing = player.isPlaying
            buffering = player.playbackState == Player.STATE_BUFFERING
            ended = player.playbackState == Player.STATE_ENDED
            bufferedPosition = player.bufferedPosition.coerceAtLeast(0L)
            if (prefs.voiceBackground) runCatching { VoicePlaybackService.setPlaying(backgroundLease, playing, true) }
            position = player.currentPosition.coerceAtLeast(0L)
            val d = player.duration
            duration = if (d > 0) d else 0L
            if (!isLive && duration > 0) {
                val sec = (position / 1000L).toInt()
                if (sec > 0 && kotlin.math.abs(sec - lastSavedSecond) >= 3) {
                    lastSavedSecond = sec
                    val title = chapters.firstOrNull { it.id == activeChapter }?.title ?: chapterTitle
                    val total = (duration / 1000L).toInt()
                    if (!incognito) scope.launch(Dispatchers.IO) {
                        runCatching { db.saveMediaPosition(work, activeChapter, title, sec, total.takeIf { it > 0 }) }
                    }
                }
            }
            if (player.playbackState == Player.STATE_ENDED) {
                playing = false
                if (!completionHandled) {
                    completionHandled = true
                    if (chapterIndex < chapters.lastIndex) onSelectChapter(chapterIndex + 1)
                    else onPlaylistNext?.invoke()
                }
            } else {
                completionHandled = false
            }
            delay(300)
        }
    }

    // 离开章节/页面时保存最终播放秒数。
    DisposableEffect(activeChapter) {
        onDispose { saveVideoPositionNow() }
    }

    // 全屏只留画面：系统栏隐藏，退出全屏恢复。
    DisposableEffect(fullscreen) {
        val controller = activity?.let { WindowCompat.getInsetsController(it.window, view) }
        val dark = isLightBackground(colors.background)
        if (fullscreen) {
            controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller?.hide(WindowInsetsCompat.Type.systemBars())
            controller?.isAppearanceLightStatusBars = false
            controller?.isAppearanceLightNavigationBars = false
        } else {
            controller?.show(WindowInsetsCompat.Type.systemBars())
            controller?.isAppearanceLightStatusBars = dark
            controller?.isAppearanceLightNavigationBars = dark
        }
        onDispose {}
    }

    BackHandler(enabled = fullscreen) { toggleFullscreenPlayer() }

    fun clearWebCustomView() {
        val child = webCustomView
        if (child != null) (child.parent as? ViewGroup)?.removeView(child)
        webCustomView = null
        webCustomCallback = null
    }

    fun saveWebState(forceDb: Boolean) {
        if (webUrl == null) return
        val position = webLastPosition.coerceAtLeast(0.0)
        webPrefs.edit()
            .putFloat("pos_$webKey", position.toFloat())
            .putBoolean("paused_$webKey", webLastPaused)
            .apply()
        if (forceDb && !incognito) {
            scope.launch(Dispatchers.IO) {
                runCatching {
                    db.saveMediaPosition(work, activeChapter, chapterTitle, position.toInt())
                }
            }
        }
    }

    BackHandler(enabled = webCustomView != null) {
        val callback = webCustomCallback
        clearWebCustomView()
        fullscreen = false
        runCatching { callback?.onCustomViewHidden() }
    }

    // 离开分集/页面时保存 Web 视频播放位置与暂停状态。
    DisposableEffect(webUrl, activeChapter) {
        val activeWeb = webUrl != null
        onDispose {
            if (activeWeb) {
                saveWebState(forceDb = true)
                clearWebCustomView()
            }
        }
    }

    // WebView 生命周期：切后台暂停页面并保存进度；回前台恢复。
    DisposableEffect(lifecycleOwner, webUrl) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> {
                    runCatching { webViewRef?.onPause() }
                    saveWebState(forceDb = true)
                }
                Lifecycle.Event.ON_RESUME -> runCatching { webViewRef?.onResume() }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // 视频生命周期：非后台音频在切后台时暂停并保存进度，回前台恢复；亮度覆盖恢复/重应用。
    DisposableEffect(lifecycleOwner, videoUrl) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> {
                    if (videoUrl != null) {
                        val allowBackground = prefs.voiceBackground && isVoiceWork
                        if (!allowBackground && player.isPlaying) {
                            autoPaused = true
                            runCatching { player.pause() }
                        }
                        saveVideoPositionNow()
                        restoreWindowBrightness()
                    }
                }
                Lifecycle.Event.ON_RESUME -> {
                    if (videoUrl != null) {
                        brightnessOverride?.let { applyWindowBrightness(it) }
                        if (autoPaused) {
                            autoPaused = false
                            runCatching { player.play() }
                        }
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // 播放时保持屏幕常亮（对齐旧 WakelockPlus）。
    val keepScreenOn = (videoUrl != null && playing) || (webUrl != null && !webLastPaused)
    DisposableEffect(keepScreenOn) {
        val w = activity?.window
        if (keepScreenOn) runCatching { w?.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
        onDispose {
            if (window != null) runCatching { w?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
        }
    }

    // 控制栏 3 秒自动隐藏（播放中且无面板/交互）；暂停与直播不自动隐藏? 直播播放中同样隐藏，对齐旧 _scheduleHide。
    LaunchedEffect(controlsVisible, playing, isLive, webUrl, webLastPaused, episodesOpen, playlistOpen, speedSheetOpen, danmakuSheetOpen, controlsInteraction) {
        if (!controlsVisible) return@LaunchedEffect
        if (episodesOpen || playlistOpen || speedSheetOpen || danmakuSheetOpen) return@LaunchedEffect
        val active = when {
            videoUrl != null -> playing || isLive
            webUrl != null -> !webLastPaused
            else -> false
        }
        if (!active) return@LaunchedEffect
        delay(3000)
        if (controlsVisible && !episodesOpen && !playlistOpen && !speedSheetOpen && !danmakuSheetOpen) {
            val stillActive = if (videoUrl != null) player.isPlaying || isLive else webUrl != null && !webLastPaused
            if (stillActive) controlsVisible = false
        }
    }

    LaunchedEffect(gestureHint) {
        if (gestureHint != null) {
            delay(1400)
            gestureHint = null
        }
    }

    LaunchedEffect(episodesOpen) {
        if (episodesOpen) {
            downloadInfo = withContext(Dispatchers.IO) {
                runCatching { runtime.store.downloadRowInfo(work.source, work.id) }.getOrNull()
            }
        }
    }

    LaunchedEffect(fullscreen) {
        runCatching { focusRequester.requestFocus() }
    }

    LaunchedEffect(webUrl, activeChapter) {
        webChallenge = false
        webReloadKey = 0
        val initial = webInitialState ?: return@LaunchedEffect
        webLastPosition = initial.first
        webLastPaused = initial.second
    }

    // 每秒向 Web 页面读取 video/audio 的 currentTime 与 paused，写回偏好与 chapters.position。
    LaunchedEffect(webUrl, activeChapter) {
        if (webUrl == null) return@LaunchedEffect
        var ticks = 0
        while (isActive && webUrl != null) {
            delay(1000)
            val view = webViewRef ?: continue
            view.evaluateJavascript(WebVideoState.READ_STATE_SCRIPT) { raw ->
                val parsed = WebVideoState.parseMediaState(raw) ?: return@evaluateJavascript
                val pausedChanged = parsed.second != webLastPaused
                webLastPosition = parsed.first
                webLastPaused = parsed.second
                ticks++
                if (pausedChanged) {
                    saveWebState(forceDb = true)
                } else if (ticks % 2 == 0) {
                    saveWebState(forceDb = true)
                } else {
                    saveWebState(forceDb = false)
                }
            }
        }
    }

    // 挑战页面周期检测（只读 DOM 特征，不绕过验证码；检测到即显示提示条，由用户手动完成并检测/刷新）。
    LaunchedEffect(webUrl, activeChapter) {
        if (webUrl == null) return@LaunchedEffect
        while (isActive) {
            delay(1800)
            val view = webViewRef ?: continue
            view.evaluateJavascript(WebVideoState.CHALLENGE_CHECK_SCRIPT) { raw ->
                if (WebVideoState.parseChallengeState(raw)) webChallenge = true
            }
        }
    }

    fun handleVideoKey(event: androidx.compose.ui.input.key.KeyEvent): Boolean {
        val native = event.nativeKeyEvent
        val action = VideoPlaybackLogic.keyAction(
            native.keyCode,
            native.action == android.view.KeyEvent.ACTION_DOWN,
            native.repeatCount > 0,
            native.isCtrlPressed || native.isAltPressed || native.isMetaPressed || native.isShiftPressed,
        )
        return when (action) {
            VideoPlaybackLogic.KeyAction.PLAY_PAUSE -> { togglePlayback(); true }
            VideoPlaybackLogic.KeyAction.SEEK_BACK -> {
                if (native.action == android.view.KeyEvent.ACTION_DOWN) seekVideoBySeconds(-10)
                true
            }
            VideoPlaybackLogic.KeyAction.SEEK_FORWARD -> {
                if (event.type == KeyEventType.KeyDown) {
                    if (!rightHeld) rightHeld = true
                } else if (event.type == KeyEventType.KeyUp) {
                    if (rightHeld) {
                        rightHeld = false
                        if (!rightSpeedActive) seekVideoBySeconds(10)
                    }
                }
                true
            }
            VideoPlaybackLogic.KeyAction.VOLUME_UP -> {
                if (native.action == android.view.KeyEvent.ACTION_DOWN) {
                    val next = (currentVolumeFraction() + 0.05f).coerceIn(0f, 1f)
                    setVolumeFraction(next)
                    gestureHint = "音量 ${(next * 100).roundToInt()}%"
                    controlsInteraction++
                }
                true
            }
            VideoPlaybackLogic.KeyAction.VOLUME_DOWN -> {
                if (native.action == android.view.KeyEvent.ACTION_DOWN) {
                    val next = (currentVolumeFraction() - 0.05f).coerceIn(0f, 1f)
                    setVolumeFraction(next)
                    gestureHint = "音量 ${(next * 100).roundToInt()}%"
                    controlsInteraction++
                }
                true
            }
            VideoPlaybackLogic.KeyAction.MUTE -> { toggleMute(); true }
            VideoPlaybackLogic.KeyAction.FULLSCREEN -> { toggleFullscreenPlayer(); true }
            VideoPlaybackLogic.KeyAction.EXIT_FULLSCREEN -> {
                if (event.type == KeyEventType.KeyDown && fullscreen) toggleFullscreenPlayer()
                fullscreen
            }
            VideoPlaybackLogic.KeyAction.NONE -> false
        }
    }

    LaunchedEffect(rightHeld) {
        if (rightHeld) {
            delay(300)
            if (rightHeld) {
                rightSpeedActive = true
                startTemporarySpeed()
            }
        } else if (rightSpeedActive) {
            rightSpeedActive = false
            endTemporarySpeed()
        }
    }

    val stage: @Composable (Modifier) -> Unit = { stageModifier ->
        Box(stageModifier.background(Color.Black)) {
            if (videoUrl == null && webUrl == null && work.cover.isNotBlank()) {
                ParkCover(work.cover, Modifier.fillMaxSize(), work.title, contentScale = ContentScale.Crop)
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.52f)))
            }
            if (videoUrl != null) {
                ExoSurface(player, Modifier.fillMaxSize())
            } else if (webUrl != null) {
                val targetUrl = webUrl.orEmpty()
                val playback = webPlayback
                val initial = webInitialState
                key(webReloadKey) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            val restored = java.util.concurrent.atomic.AtomicBoolean(false)
                            WebView(ctx).apply {
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                isFocusable = true
                                isFocusableInTouchMode = true
                                setOnKeyListener { _, keyCode, event ->
                                    val action = WebVideoState.mediaKeyAction(keyCode) ?: return@setOnKeyListener false
                                    if (event.action == android.view.KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                                        evaluateJavascript(WebVideoState.mediaKeyScript(action), null)
                                    }
                                    true
                                }
                                webViewClient = object : WebViewClient() {
                                    override fun shouldOverrideUrlLoading(v: WebView?, r: android.webkit.WebResourceRequest?): Boolean {
                                        val target = r?.url?.toString() ?: return false
                                        if (!target.startsWith("http://") && !target.startsWith("https://")) return true
                                        return playback?.allowsNavigation(target, r?.isForMainFrame == false)?.not() ?: false
                                    }

                                    override fun shouldInterceptRequest(v: WebView?, r: android.webkit.WebResourceRequest?): android.webkit.WebResourceResponse? {
                                        val target = r?.url?.toString() ?: return null
                                        if (playback != null && !playback.allowsResource(target)) {
                                            return android.webkit.WebResourceResponse(
                                                "text/plain", "utf-8", java.io.ByteArrayInputStream(ByteArray(0)),
                                            )
                                        }
                                        return null
                                    }

                                    override fun onReceivedHttpError(
                                        v: WebView?,
                                        request: android.webkit.WebResourceRequest?,
                                        errorResponse: android.webkit.WebResourceResponse?,
                                    ) {
                                        if (request?.isForMainFrame != true) return
                                        val status = errorResponse?.statusCode ?: return
                                        val headers = errorResponse.responseHeaders
                                        val mitigated = headers?.any { (name, value) ->
                                            name.equals("cf-mitigated", ignoreCase = true) && value.equals("challenge", ignoreCase = true)
                                        } == true
                                        if (mitigated || status == 403 || status == 429 || status == 503) {
                                            webChallenge = true
                                        }
                                    }

                                    override fun onPageFinished(v: WebView?, url: String?) {
                                        val page = v ?: return
                                        page.post {
                                            page.evaluateJavascript(WebVideoState.PAUSE_ON_HIDDEN_SCRIPT, null)
                                            if (restored.compareAndSet(false, true)) {
                                                val position = maxOf(webLastPosition, initial?.first ?: 0.0)
                                                val paused = webLastPaused || (initial?.second == true)
                                                if (position > 0.25 || paused) {
                                                    page.evaluateJavascript(WebVideoState.restoreScript(position, paused), null)
                                                }
                                            }
                                            page.evaluateJavascript(WebVideoState.CHALLENGE_CHECK_SCRIPT) { raw ->
                                                if (WebVideoState.parseChallengeState(raw)) webChallenge = true
                                            }
                                        }
                                    }

                                    override fun onRenderProcessGone(
                                        view: WebView?,
                                        detail: android.webkit.RenderProcessGoneDetail?,
                                    ): Boolean {
                                        // 渲染进程被回收：保存进度并重建 WebView，避免整页崩溃/白屏。
                                        saveWebState(forceDb = true)
                                        clearWebCustomView()
                                        webViewRef = null
                                        webChallenge = false
                                        webReloadKey++
                                        return true
                                    }
                                }
                                webChromeClient = object : WebChromeClient() {
                                    override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                                        if (view == null) return
                                        clearWebCustomView()
                                        webCustomView = view
                                        webCustomCallback = callback
                                        fullscreen = true
                                    }

                                    override fun onHideCustomView() {
                                        clearWebCustomView()
                                        fullscreen = false
                                    }
                                }
                                webViewRef = this
                                requestFocus()
                                loadUrl(targetUrl)
                            }
                        },
                        onRelease = { view ->
                            if (webViewRef === view) webViewRef = null
                            clearWebCustomView()
                            runCatching { view.stopLoading() }
                            runCatching { view.destroy() }
                        },
                    )
                }
                // 网站验证/挑战提示条（可见 WebView 页面，不自动绕过 CAPTCHA）。
                if (webChallenge) {
                    Row(
                        Modifier.align(Alignment.TopCenter)
                            .padding(top = 44.dp, start = 8.dp, end = 8.dp)
                            .clip(RoundedCornerShape(10.dp)).background(Color(0xE67A4B00))
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "站点要求人机验证/挑战，请先在页面中完成验证（本应用不会绕过 CAPTCHA）",
                            modifier = Modifier.weight(1f),
                            color = Color.White,
                            style = MiuixTheme.textStyles.footnote1,
                        )
                        ParkTextButton("检测刷新", {
                            val view = webViewRef
                            if (view == null) {
                                webChallenge = false
                                webReloadKey++
                            } else {
                                view.evaluateJavascript(WebVideoState.CHALLENGE_CHECK_SCRIPT) { raw ->
                                    val detected = WebVideoState.parseChallengeState(raw)
                                    if (detected) {
                                        // 仍处于挑战页：重新加载让最新验证状态生效，不注入/绕过验证码。
                                        webChallenge = false
                                        webReloadKey++
                                    } else {
                                        webChallenge = false
                                        android.widget.Toast.makeText(context, "未检测到挑战页面，已保留当前页面", android.widget.Toast.LENGTH_SHORT).show()
                                    }
                                }
                            }
                        }, color = Color.White)
                        ParkTextButton("仅刷新", {
                            webChallenge = false
                            webReloadKey++
                        }, color = Color.White)
                    }
                }
            }
            // 直播弹幕/聊天 overlay：区域与开关由 prefs.danmakuArea / danmakuOn 控制。
            if (prefs.danmakuOn && (isLive || webUrl != null && isLive)) {
                LiveChatOverlayView(
                    runtime = runtime,
                    source = work.source,
                    workId = work.id,
                    area = prefs.danmakuArea,
                    visible = true,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            if (loading) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("正在解析播放地址…", color = Color.White, style = MiuixTheme.textStyles.body2)
            }
            if (buffering && videoUrl != null && !loading && error == null) {
                Box(
                    Modifier.align(Alignment.TopCenter).padding(top = 54.dp).size(34.dp)
                        .clip(CircleShape).background(Color.Black.copy(alpha = 0.4f)),
                    contentAlignment = Alignment.Center,
                ) { CircularProgressIndicator(size = 20.dp) }
            }
            if (error != null) Column(
                Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)).padding(16.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(error ?: "", color = Color.White, style = MiuixTheme.textStyles.body2, textAlign = TextAlign.Center)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ParkButton("重试", { playerErrorRetries = 0; retry++ }, Modifier.height(40.dp))
                    if (chapterIndex < chapters.lastIndex || onPlaylistNext != null) {
                        ParkButton("跳过", { skipNext() }, Modifier.height(40.dp), primary = false)
                    }
                }
            }
            // 手势层：单击显隐控制栏，双击左右快退/快进 5s、中间播放/暂停，长按临时 2x，
            // 横向拖动快进、左/右三分之一上下拖动亮度/音量（与旧 video_gestures 对齐）。
            if ((videoUrl != null || webUrl != null) && error == null) {
                Box(
                    Modifier.fillMaxSize()
                        .pointerInput(videoUrl, webUrl, isLive) {
                            detectTapGestures(
                                onTap = {
                                    controlsVisible = !controlsVisible
                                    controlsInteraction++
                                    runCatching { focusRequester.requestFocus() }
                                },
                                onDoubleTap = { offset ->
                                    controlsInteraction++
                                    val fraction = offset.x / size.width.coerceAtLeast(1)
                                    val seek = VideoPlaybackLogic.doubleTapSeekMs(fraction, isLive)
                                    if (seek != null && videoUrl != null && duration > 0) {
                                        seekVideoBySeconds((seek / 1000L).toInt())
                                    } else {
                                        togglePlayback()
                                    }
                                },
                            )
                        }
                        .pointerInput(videoUrl, isLive, duration, options.size) {
                            if (videoUrl == null) return@pointerInput
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                val start = down.position
                                val width = size.width.toFloat().coerceAtLeast(1f)
                                val height = size.height.toFloat().coerceAtLeast(1f)
                                var session: VideoGestureSession? = null
                                var longActive = false
                                var dragging = false
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    if (!change.pressed) {
                                        if (longActive) {
                                            endTemporarySpeed()
                                            longActive = false
                                        }
                                        val s = session
                                        if (s != null) {
                                            when (s.action) {
                                                VideoGestureAction.SEEK -> if (!isLive && duration > 0) {
                                                    val target = s.positionMs.coerceIn(0L, duration)
                                                    runCatching { player.seekTo(target) }
                                                    position = target
                                                }
                                                VideoGestureAction.BRIGHTNESS -> {
                                                    val v = s.brightness.coerceIn(0.02f, 1f)
                                                    brightnessOverride = v
                                                    applyWindowBrightness(v)
                                                }
                                                VideoGestureAction.VOLUME -> setVolumeFraction(s.volume)
                                                null -> Unit
                                            }
                                        }
                                        scrubbingPreview = null
                                        gestureLevelKind = null
                                        gestureHint = null
                                        controlsInteraction++
                                        break
                                    }
                                    val dx = change.position.x - start.x
                                    val dy = change.position.y - start.y
                                    if (longActive) {
                                        change.consume()
                                        continue
                                    }
                                    if (!dragging && session == null &&
                                        kotlin.math.hypot(dx.toDouble(), dy.toDouble()) > 12.0
                                    ) {
                                        val startBrightness = brightnessOverride ?: runCatching {
                                            window?.attributes?.screenBrightness?.takeIf { it >= 0f } ?: 0.5f
                                        }.getOrDefault(0.5f)
                                        session = VideoGestureSession(
                                            start, width, height, position, duration,
                                            startBrightness, currentVolumeFraction(), isLive,
                                        )
                                        dragging = true
                                    }
                                    val s = session
                                    if (s == null) {
                                        if (!dragging && change.uptimeMillis - down.uptimeMillis >= 500L &&
                                            !isLive && !temporarySpeed
                                        ) {
                                            longActive = true
                                            startTemporarySpeed()
                                            change.consume()
                                        }
                                        continue
                                    }
                                    val action = s.update(change.position)
                                    if (action != null) {
                                        change.consume()
                                        controlsInteraction++
                                        when (action) {
                                            VideoGestureAction.SEEK -> {
                                                scrubbingPreview = s.positionMs
                                                gestureHint = "${formatDuration(s.positionMs)} / ${formatDuration(duration)}"
                                            }
                                            VideoGestureAction.BRIGHTNESS -> {
                                                val v = s.brightness.coerceIn(0.02f, 1f)
                                                brightnessOverride = v
                                                applyWindowBrightness(v)
                                                gestureLevelKind = "brightness"
                                                gestureLevelValue = s.brightness
                                                gestureHint = "亮度 ${(s.brightness * 100).roundToInt()}%"
                                            }
                                            VideoGestureAction.VOLUME -> {
                                                setVolumeFraction(s.volume)
                                                gestureLevelKind = "volume"
                                                gestureLevelValue = s.volume
                                                gestureHint = "音量 ${(s.volume * 100).roundToInt()}%"
                                            }
                                        }
                                    }
                                }
                            }
                        },
                )
            }
            gestureLevelKind?.let { kind ->
                Box(
                    Modifier.align(if (kind == "brightness") Alignment.CenterStart else Alignment.CenterEnd)
                        .padding(horizontal = 22.dp).width(42.dp).height(148.dp)
                        .clip(RoundedCornerShape(21.dp)).background(Color.Black.copy(alpha = 0.45f)),
                ) {
                    Box(
                        Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                            .fillMaxHeight(gestureLevelValue.coerceIn(0f, 1f))
                            .background(Color.White.copy(alpha = 0.35f)),
                    )
                    Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(if (kind == "brightness") "亮" else "音", color = Color.White, style = MiuixTheme.textStyles.body2)
                        Text("${(gestureLevelValue.coerceIn(0f, 1f) * 100).roundToInt()}%", color = Color.White, style = MiuixTheme.textStyles.footnote2)
                    }
                }
            }
            gestureHint?.let {
                Box(
                    Modifier.align(Alignment.Center).clip(RoundedCornerShape(12.dp)).background(Color.Black.copy(alpha = 0.65f)).padding(horizontal = 14.dp, vertical = 8.dp),
                ) { Text(it, color = Color.White, style = MiuixTheme.textStyles.body1) }
            }
            if ((videoUrl != null || webUrl != null) && controlsVisible && error == null) {
                val mediaPlaying = if (webUrl != null) !webLastPaused else (playing || isLive)
                val hasPrev = chapterIndex > 0 || onPlaylistPrevious != null
                val hasNext = chapterIndex < chapters.lastIndex || onPlaylistNext != null
                // 顶部控制条：返回 + 标题 + LIVE + 倍速/弹幕/区域/录制/清晰度/选集/播单/全屏
                Row(
                    Modifier.align(Alignment.TopCenter).fillMaxWidth().background(Color.Black.copy(alpha = 0.48f))
                        .statusBarsPadding().padding(horizontal = 2.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.size(42.dp).clip(CircleShape).clickable {
                            controlsInteraction++
                            if (fullscreen) toggleFullscreenPlayer() else onBack()
                        },
                        contentAlignment = Alignment.Center,
                    ) { ParkIcon("back", Color.White, Modifier.size(22.dp)) }
                    Text(
                        work.title,
                        modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
                        color = Color.White,
                        style = MiuixTheme.textStyles.body2,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (isLive) {
                        Box(Modifier.clip(RoundedCornerShape(6.dp)).background(Color(0xFFE53935)).padding(horizontal = 6.dp, vertical = 2.dp)) {
                            Text("LIVE", color = Color.White, style = MiuixTheme.textStyles.footnote2)
                        }
                    }
                    if (videoUrl != null) {
                        SpeedButton(
                            player, prefs, temporarySpeed,
                            { temporarySpeed = it; controlsInteraction++ },
                            onOpenSpeed = { speedSheetOpen = true; controlsInteraction++ },
                        )
                    }
                    if (fullscreen) {
                        if (isLive) {
                            StageAction("弹", if (prefs.danmakuOn) Color.White else Color.White.copy(alpha = 0.5f)) {
                                prefs.changeDanmaku(!prefs.danmakuOn)
                                gestureHint = "弹幕${if (!prefs.danmakuOn) "已关闭" else "已开启"}（区域：${VideoPlaybackLogic.danmakuAreaLabel(prefs.danmakuArea)}）"
                                controlsInteraction++
                            }
                            StageAction("区") { danmakuSheetOpen = true; controlsInteraction++ }
                            StageAction(
                                if (recording) "停止录制" else "录制",
                                color = if (recording) Color(0xFFFF6E6E) else Color.White,
                            ) {
                                controlsInteraction++
                                if (recording) ParkCaptureService.stop(context, work.source, work.id)
                                else {
                                    ParkCaptureService.start(context, work.source, work.id, work.title)
                                    Toast.makeText(context, "已开始录制，可在下载页查看录制与停止", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                        if (options.size > 1) StageAction("清晰度") { episodesOpen = true; controlsInteraction++ }
                        if (chapters.size > 1) StageAction("选集") { episodesOpen = true; controlsInteraction++ }
                        if (playlist.isNotEmpty()) StageAction("播单") { playlistOpen = true; controlsInteraction++ }
                    }
                    Box(
                        Modifier.size(42.dp).clip(CircleShape).clickable { toggleFullscreenPlayer() },
                        contentAlignment = Alignment.Center,
                    ) { ParkIcon("fullscreen", Color.White, Modifier.size(21.dp)) }
                }
                // 全屏上一集/下一集（非直播）
                if (fullscreen && !isLive) {
                    if (hasPrev) {
                        Box(
                            Modifier.align(Alignment.CenterStart).padding(start = 8.dp).size(46.dp)
                                .clip(CircleShape).background(Color.Black.copy(alpha = 0.42f))
                                .clickable {
                                    controlsInteraction++
                                    if (chapterIndex > 0) onSelectChapter(chapterIndex - 1) else onPlaylistPrevious?.invoke()
                                },
                            contentAlignment = Alignment.Center,
                        ) { Text("上一集", color = Color.White, style = MiuixTheme.textStyles.footnote2) }
                    }
                    if (hasNext) {
                        Box(
                            Modifier.align(Alignment.CenterEnd).padding(end = 8.dp).size(46.dp)
                                .clip(CircleShape).background(Color.Black.copy(alpha = 0.42f))
                                .clickable {
                                    controlsInteraction++
                                    if (chapterIndex < chapters.lastIndex) onSelectChapter(chapterIndex + 1) else onPlaylistNext?.invoke()
                                },
                            contentAlignment = Alignment.Center,
                        ) { Text("下一集", color = Color.White, style = MiuixTheme.textStyles.footnote2) }
                    }
                }
                // 中央播放/暂停
                Box(
                    Modifier.align(Alignment.Center).size(64.dp).clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.45f))
                        .clickable { togglePlayback() },
                    contentAlignment = Alignment.Center,
                ) { ParkIcon(if (mediaPlaying && !ended) "pause" else "play", Color.White, Modifier.size(32.dp)) }
                // 底部进度（直播只显示角标和 LIVE 文案，不提供拖动）
                Column(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color.Black.copy(alpha = 0.48f))
                        .navigationBarsPadding().padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    if (!isLive) {
                        ParkProgressBar(
                            position = scrubbingPreview ?: position,
                            duration = duration,
                            enabled = videoUrl != null,
                            buffered = bufferedPosition,
                            onScrubChanged = { fraction ->
                                if (fraction != null && duration > 0) {
                                    scrubbingPreview = (duration * fraction).toLong()
                                    controlsInteraction++
                                } else {
                                    scrubbingPreview = null
                                }
                            },
                        ) { fraction ->
                            if (duration > 0 && videoUrl != null) {
                                val target = (duration * fraction).toLong()
                                runCatching { player.seekTo(target) }
                                position = target
                            }
                            scrubbingPreview = null
                            controlsInteraction++
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(formatDuration(scrubbingPreview ?: position), color = Color.White, style = MiuixTheme.textStyles.footnote2)
                            Text(
                                " / ${formatDuration(duration)}",
                                color = Color.White.copy(alpha = 0.7f),
                                style = MiuixTheme.textStyles.footnote2,
                            )
                            Spacer(Modifier.weight(1f))
                            if (prefs.danmakuOn && isLive) {
                                Text(
                                    "弹幕 · ${VideoPlaybackLogic.danmakuAreaLabel(prefs.danmakuArea)}",
                                    color = Color.White.copy(alpha = 0.8f),
                                    style = MiuixTheme.textStyles.footnote2,
                                )
                            }
                        }
                    } else {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("直播中", color = Color.White, style = MiuixTheme.textStyles.footnote1)
                            Spacer(Modifier.weight(1f))
                            Text(
                                if (prefs.danmakuOn) "弹幕聊天 · ${VideoPlaybackLogic.danmakuAreaLabel(prefs.danmakuArea)}" else "弹幕已关闭",
                                color = Color.White.copy(alpha = 0.8f),
                                style = MiuixTheme.textStyles.footnote2,
                            )
                        }
                    }
                }
            }
        }
    }

    val keyModifier = Modifier.focusRequester(focusRequester).onPreviewKeyEvent { handleVideoKey(it) }.focusable()
    if (fullscreen) {
        Box(Modifier.fillMaxSize().background(Color.Black).then(keyModifier)) {
            stage(Modifier.fillMaxSize())
        }
    } else {
        Box(Modifier.fillMaxSize().background(colors.background).then(keyModifier)) {
            Column(Modifier.fillMaxSize().statusBarsPadding()) {
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val screenH = configuration.screenHeightDp.dp
                    // 保持现有约 16:9 非全屏布局，高度上限屏高 68%。
                    val height = minOf(maxWidth * 9f / 16f, screenH * 0.68f)
                    stage(Modifier.fillMaxWidth().height(height))
                }
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    item("title") {
                        Column {
                            Text(work.title, color = colors.onSurface, style = MiuixTheme.textStyles.title2, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(
                                listOf(
                                    work.source,
                                    parkDomainNames[work.mediaKind] ?: work.mediaKind,
                                    chapterTitle.takeIf { chapters.size > 1 }.orEmpty(),
                                ).filter { it.isNotBlank() }.joinToString(" · "),
                                modifier = Modifier.padding(top = 4.dp),
                                color = colors.onSurfaceVariantSummary,
                                style = MiuixTheme.textStyles.footnote1,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    item("actions") {
                        Row(
                            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (chapters.size > 1) {
                                ParkButton("上一集", { onSelectChapter(chapterIndex - 1) }, Modifier.height(42.dp), enabled = chapterIndex > 0, primary = false)
                                ParkButton("下一集", { onSelectChapter(chapterIndex + 1) }, Modifier.height(42.dp), enabled = chapterIndex < chapters.lastIndex, primary = false)
                                ParkButton("选集", { episodesOpen = true }, Modifier.height(42.dp), primary = false)
                            }
                            if (options.size > 1) ParkButton("清晰度", { episodesOpen = true }, Modifier.height(42.dp), primary = false)
                            if (videoUrl != null) ParkButton("倍速 ${prefs.playbackSpeed}x", { speedSheetOpen = true }, Modifier.height(42.dp), primary = false)
                            if (isLive) {
                                ParkButton(if (prefs.danmakuOn) "弹幕：开" else "弹幕：关", {
                                    prefs.changeDanmaku(!prefs.danmakuOn)
                                }, Modifier.height(42.dp), primary = false)
                                ParkButton("弹幕区域", { danmakuSheetOpen = true }, Modifier.height(42.dp), primary = false)
                                ParkButton(if (recording) "停止录制" else "录制", {
                                    if (recording) ParkCaptureService.stop(context, work.source, work.id)
                                    else ParkCaptureService.start(context, work.source, work.id, work.title)
                                }, Modifier.height(42.dp), primary = recording)
                            }
                            ParkButton("作者播单", { onPush(ParkScreen.AuthorPlaylist(work)) }, Modifier.height(42.dp), primary = false)
                            ParkButton("评论", { onPush(ParkScreen.Comments(work)) }, Modifier.height(42.dp), primary = false)
                            ParkButton(
                                if (prefs.voiceBackground) "后台播放：开" else "后台播放：关",
                                { prefs.changeVoiceBackground(!prefs.voiceBackground) },
                                Modifier.height(42.dp),
                                primary = prefs.voiceBackground,
                            )
                            ParkButton(
                                if (fullscreen && displayLandscape) "竖屏" else "横屏",
                                {
                                    if (!fullscreen) {
                                        fullscreen = true
                                        setDisplayLandscape(true)
                                        controlsInteraction++
                                    } else {
                                        displayLandscape = !displayLandscape
                                        setDisplayLandscape(displayLandscape)
                                    }
                                },
                                Modifier.height(42.dp),
                                primary = false,
                            )
                            if (playlist.isNotEmpty()) {
                                ParkButton("播单 ${playlistIndex + 1}/${playlist.size}", { playlistOpen = true }, Modifier.height(42.dp), primary = false)
                                if (onPlaylistPrevious != null) ParkButton("播单上一集", { onPlaylistPrevious() }, Modifier.height(42.dp), primary = false)
                                if (onPlaylistNext != null) ParkButton("播单下一集", { onPlaylistNext() }, Modifier.height(42.dp), primary = false)
                            }
                        }
                    }
                    if (isLive) item("live-note") {
                        ParkCard {
                            Text(
                                "直播源：已接入 Rust listenLiveChat 的弹幕/聊天滚动 overlay（来源消息、轨道调度、区域与开关）、直播录制（Rust createRecording/capture 前台服务，可在下载页停止与管理）。长按倍速按钮可临时 2x 快进，松手恢复默认倍速。",
                                modifier = Modifier.padding(14.dp),
                                color = colors.onSurfaceVariantSummary,
                                style = MiuixTheme.textStyles.footnote1,
                            )
                        }
                    }
                    item("summary") {
                        val summary = work.summary.ifBlank { runCatching { JSONObject(work.rawJson).optString("desc") }.getOrDefault("") }
                        if (summary.isNotBlank()) {
                            ParkCard {
                                Text(
                                    summary,
                                    modifier = Modifier.padding(14.dp),
                                    color = colors.onSurface,
                                    style = MiuixTheme.textStyles.body2,
                                    maxLines = 8,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    if (seriesWorks.isNotEmpty()) item("series") {
                        Column(Modifier.fillMaxWidth()) {
                            Text("同系列", color = colors.onSurface, style = MiuixTheme.textStyles.body1)
                            Row(
                                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                seriesWorks.distinctBy { "${it.source}:${it.id}" }.take(20).forEach { itemWork ->
                                    Column(
                                        Modifier.width(104.dp).clip(RoundedCornerShape(10.dp))
                                            .background(colors.surfaceContainer)
                                            .clickable { onPush(ParkScreen.Detail(itemWork)) }
                                            .padding(6.dp),
                                    ) {
                                        ParkCover(itemWork.cover, Modifier.fillMaxWidth().height(110.dp).clip(RoundedCornerShape(8.dp)), itemWork.title)
                                        Text(itemWork.title, modifier = Modifier.padding(top = 4.dp), color = colors.onSurface, style = MiuixTheme.textStyles.footnote2, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }
                    item("tip") {
                        Text(
                            "手势：单击显隐控制栏 · 双击左右 20% 快退/快进 5 秒、中间播放/暂停 · 左右拖动快进 · 左右三分之一上下拖动调亮度/音量 · 长按画面或倍速按钮临时 2x 并松手恢复（直播禁快进） · 硬件键盘支持空格/K、方向键、M 静音、F 全屏、Esc 退出全屏",
                            color = colors.onSurfaceVariantSummary,
                            style = MiuixTheme.textStyles.footnote2,
                        )
                    }
                }
            }
        }
    }

    ParkBottomSheet(playlistOpen, { playlistOpen = false }, title = "播放列表（${playlistIndex + 1}/${playlist.size}）") {
        if (playlistOpen) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                playlist.forEachIndexed { idx, item ->
                    val selected = idx == playlistIndex
                    ParkRow(
                        title = item.title,
                        summary = item.source + if (selected) " · 当前" else "",
                        enabled = !selected,
                        onClick = {
                            playlistOpen = false
                            onPlaylistSelect(idx)
                        },
                    )
                }
            }
        }
    }
    ParkBottomSheet(episodesOpen, { episodesOpen = false }, title = "选集与清晰度") {
        if (episodesOpen) {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (chapters.size > 1) {
                    Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ParkButton("上一集", {
                            if (chapterIndex > 0) { episodesOpen = false; onSelectChapter(chapterIndex - 1) }
                        }, Modifier.height(40.dp), enabled = chapterIndex > 0, primary = false)
                        ParkButton("下一集", {
                            if (chapterIndex < chapters.lastIndex) { episodesOpen = false; onSelectChapter(chapterIndex + 1) }
                        }, Modifier.height(40.dp), enabled = chapterIndex < chapters.lastIndex, primary = false)
                        Text(
                            "第 ${chapterIndex + 1}/${chapters.size} 集",
                            modifier = Modifier.weight(1f).align(Alignment.CenterVertically),
                            color = colors.onSurfaceVariantSummary,
                            style = MiuixTheme.textStyles.footnote1,
                        )
                    }
                }
                if (options.isNotEmpty()) {
                    Text("清晰度 / 线路（当前：${options.getOrNull(selectedLine)?.label ?: "默认"}）", color = MiuixTheme.colorScheme.onSurface, style = MiuixTheme.textStyles.body1)
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        options.forEachIndexed { index, line ->
                            ParkChip(line.label.ifBlank { "线路 ${index + 1}" }, selectedLine == index) {
                                playerErrorRetries = 0
                                lineInitialized = true
                                selectedLine = index
                                episodesOpen = false
                            }
                        }
                    }
                }
                if (chapters.isNotEmpty()) {
                    Text(
                        "章节（${chapters.size}）",
                        modifier = Modifier.padding(top = 14.dp),
                        color = MiuixTheme.colorScheme.onSurface,
                        style = MiuixTheme.textStyles.body1,
                    )
                    Column(Modifier.padding(top = 6.dp)) {
                        chapters.forEachIndexed { index, chapter ->
                            val selected = index == chapterIndex
                            ParkRow(
                                title = chapter.title,
                                summary = buildString {
                                    if (chapter.pageCount > 0) append("${chapter.lastPage + 1}/${chapter.pageCount} 页")
                                    else if (chapter.position > 0) append("看到 ${chapter.position} 秒")
                                    if (chapter.read) append(if (isNotEmpty()) " · " else "").append("已看完")
                                    val badge = VideoPlaybackLogic.itemDownloadBadge(
                                        chapter.id,
                                        downloadInfo?.completed.orEmpty(),
                                        downloadInfo?.chapters.orEmpty().map { it.id },
                                    )
                                    if (badge != null) append(if (isNotEmpty()) " · " else "").append(badge)
                                    if (selected) append(if (isNotEmpty()) " · " else "").append("当前播放")
                                }.ifBlank { null },
                                enabled = !selected,
                                onClick = {
                                    episodesOpen = false
                                    onSelectChapter(index)
                                },
                                trailing = if (selected) ({ ParkIcon("play", colors.primary, Modifier.size(18.dp)) }) else null,
                            )
                        }
                    }
                }
            }
        }
    }
    ParkBottomSheet(speedSheetOpen, { speedSheetOpen = false }, title = "播放速度") {
        if (speedSheetOpen) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f).forEach { speed ->
                    ParkRow(
                        title = "${speed}x",
                        summary = if (kotlin.math.abs(prefs.playbackSpeed - speed) < 0.01f) "当前默认速度" else null,
                        onClick = {
                            prefs.changePlaybackSpeed(speed)
                            if (!temporarySpeed) runCatching { player.setPlaybackSpeed(speed) }
                            speedSheetOpen = false
                            gestureHint = "播放速度 ${speed}x"
                            controlsInteraction++
                        },
                    )
                }
                ParkRow(
                    title = "按住画面/倍速按钮临时 2x",
                    summary = "松手恢复当前默认速度；直播不可用",
                    enabled = false,
                )
                ParkButton("关闭", { speedSheetOpen = false }, Modifier.fillMaxWidth().padding(top = 6.dp).height(40.dp), primary = false)
            }
        }
    }
    ParkBottomSheet(danmakuSheetOpen, { danmakuSheetOpen = false }, title = "弹幕显示区域") {
        if (danmakuSheetOpen) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                VideoPlaybackLogic.danmakuAreas.forEach { (key, label) ->
                    ParkRow(
                        title = label,
                        summary = if (prefs.danmakuArea == key) "当前区域" else null,
                        onClick = {
                            prefs.changeDanmakuArea(key)
                            danmakuSheetOpen = false
                            gestureHint = "弹幕区域：$label"
                            controlsInteraction++
                        },
                        trailing = if (prefs.danmakuArea == key) ({ ParkIcon("check", colors.primary, Modifier.size(18.dp)) }) else null,
                    )
                }
                ParkButton("关闭", { danmakuSheetOpen = false }, Modifier.fillMaxWidth().padding(top = 6.dp).height(40.dp), primary = false)
            }
        }
    }
    // 网页视频原生全屏（WebChromeClient.onShowCustomView）覆盖层。
    webCustomView?.let { customView ->
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx -> android.widget.FrameLayout(ctx).apply { setBackgroundColor(android.graphics.Color.BLACK) } },
                update = { container ->
                    if (customView.parent !== container) {
                        (customView.parent as? ViewGroup)?.removeView(customView)
                        container.removeAllViews()
                        container.addView(
                            customView,
                            android.widget.FrameLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                android.view.Gravity.CENTER,
                            ),
                        )
                    }
                },
            )
        }
    }
}


private const val TEMP_SPEED = 2.0f


@Composable
private fun StageAction(label: String, color: Color = Color.White, onClick: () -> Unit) {
    Box(
        Modifier.height(38.dp).padding(horizontal = 4.dp).clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick).padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = color, style = MiuixTheme.textStyles.footnote1, maxLines = 1)
    }
}

private data class LoadedVideo(
    val lines: VideoLines,
    val options: List<VideoLine>,
    val url: String?,
    val webUrl: String?,
    val session: PlaybackSession?,
    val webPlayback: WebPlayback?,
    val chosenIndex: Int = -1,
)

private fun danmakuAreaLabel(area: String): String = when (area) {
    "topQuarter" -> "上方四分之一"
    "topHalf" -> "上半屏"
    "bottomHalf" -> "下半屏"
    "full" -> "全屏"
    else -> "上半屏"
}

private fun nextDanmakuArea(area: String): String = when (area) {
    "topQuarter" -> "topHalf"
    "topHalf" -> "bottomHalf"
    "bottomHalf" -> "full"
    else -> "topQuarter"
}

@Composable
fun ShortVideoScreen(
    runtime: LeeParkRuntime,
    db: ParkDb,
    prefs: ParkPrefs,
    screen: ParkScreen.ShortVideo,
    onBack: () -> Unit,
    onOpenDetail: (ParkWork) -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onOpenSourceSettings: (String) -> Unit = {},
    onOpenSearch: (String) -> Unit = {},
) {
    val colors = MiuixTheme.colorScheme
    val context = LocalContext.current
    val view = LocalView.current
    val activity = context as? Activity
    val scope = rememberCoroutineScope()
    var showBlocked by remember { mutableStateOf(false) }
    var translateOn by remember { mutableStateOf(false) }
    var blockSettings by remember { mutableStateOf(JSONObject()) }
    var items by remember { mutableStateOf<List<ParkWork>>(emptyList()) }
    var sources by remember { mutableStateOf<List<SourceSite>>(emptyList()) }
    var selectedSource by remember(screen.source) { mutableStateOf(screen.source) }
    var loading by remember { mutableStateOf(true) }
    var loadingMore by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    var hasNext by remember { mutableStateOf(true) }
    var cursor by remember { mutableStateOf<String?>(null) }
    var page by remember { mutableIntStateOf(1) }
    var detailWork by remember { mutableStateOf<ParkWork?>(null) }
    val slots = remember { androidx.compose.runtime.mutableStateMapOf<Int, ShortSlot>() }
    val pagerState = rememberPagerState { items.size }

    DisposableEffect(Unit) {
        val controller = activity?.let { WindowCompat.getInsetsController(it.window, view) }
        controller?.isAppearanceLightStatusBars = false
        controller?.isAppearanceLightNavigationBars = false
        onDispose {
            controller?.isAppearanceLightStatusBars = isLightBackground(colors.background)
            controller?.isAppearanceLightNavigationBars = isLightBackground(colors.background)
        }
    }

    LaunchedEffect(Unit) {
        blockSettings = withContext(Dispatchers.IO) {
            runCatching { JSONObject(java.io.File(context.filesDir, "park/settings.json").readText()) }.getOrDefault(JSONObject())
        }
    }
    val canSearch = remember(selectedSource) {
        selectedSource != null && runCatching {
            JSONObject(runtime.sourceManifestJson(selectedSource!!)).optJSONObject("capabilities")?.optBoolean("search", false) == true
        }.getOrDefault(false)
    }

    fun releaseSlot(slot: ShortSlot) {
        runCatching { slot.player.release() }
        runCatching { slot.session?.revoke(); slot.session?.close(); slot.lines?.close() }
    }

    fun releaseAllSlots() {
        slots.values.forEach { releaseSlot(it) }
        slots.clear()
    }

    DisposableEffect(Unit) {
        onDispose { releaseAllSlots() }
    }

    fun applyPlaybackState() {
        val current = pagerState.currentPage
        for ((index, slot) in slots) {
            runCatching {
                slot.player.volume = if (prefs.shortMuted) 0f else 1f
                slot.player.playWhenReady = index == current && slot.url != null
            }
        }
    }

    fun ensureSlot(index: Int, retryAttempt: Int = 0) {
        if (index !in items.indices) return
        if (slots.containsKey(index)) return
        val work = items[index]
        val player = ExoPlayer.Builder(context).build()
        val slot = ShortSlot(work, player).also { it.retries = retryAttempt }
        slots[index] = slot
        scope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    val lines = runtime.videoLines(work.source, work.id, "_")
                    val opts = lines.options()
                    if (opts.isEmpty()) throw IllegalStateException("没有可播放的视频")
                    val optIndex = opts.indexOfFirst { it.preferred }.coerceAtLeast(0)
                    val route = runtime.withRequest { req -> lines.play(optIndex, req) }
                    Triple(lines, route, route.localUrl())
                }
            }
            result.onSuccess { (lines, route, url) ->
                if (slots[index] !== slot) {
                    runCatching { route.revoke(); route.close(); lines.close() }
                    return@onSuccess
                }
                slot.lines = lines
                slot.session = route
                slot.url = url
                slot.loading = false
                slot.error = null
                runCatching {
                    player.setMediaItem(MediaItem.fromUri(url))
                    player.volume = if (prefs.shortMuted) 0f else 1f
                    player.repeatMode = Player.REPEAT_MODE_ONE
                    player.prepare()
                }
                applyPlaybackState()
            }.onFailure { t ->
                slot.loading = false
                slot.error = sourceErrorText(t)
                runCatching { player.release() }
                if (slots[index] === slot) slots.remove(index)
                if (retryAttempt < 2) {
                    delay(1200L * (retryAttempt + 1))
                    val window = ShortVideoPoolLogic.window(
                        pagerState.currentPage, items.size, prefs.shortPreload, prefs.shortRetain,
                    )
                    if (index in window && items.getOrNull(index)?.let { "${it.source}:${it.id}" } == "${work.source}:${work.id}") {
                        ensureSlot(index, retryAttempt + 1)
                    }
                }
            }
        }
    }

    suspend fun loadFeed(reset: Boolean) {
        if (reset) {
            loading = true; error = null; items = emptyList()
            releaseAllSlots()
            page = 1; cursor = null; hasNext = true
        } else {
            if (loadingMore || !hasNext) return
            loadingMore = true
        }
        try {
            val loaded = withContext(Dispatchers.IO) {
                if (screen.work != null) return@withContext FeedSlice(listOf(screen.work), false, null)
                val key = selectedSource ?: run {
                    val sites = SourceSite.parseArray(runtime.discoverySourcesJson())
                    sites.firstOrNull {
                        it.enabled && !it.unavailable && (it.category == "shortvideo" || it.type == "shortVideo") && it.feed
                    }?.key
                }
                if (key == null) throw IllegalStateException("没有可用的短视频站点")
                selectedSource = key
                val manifest = runCatching { JSONObject(runtime.sourceManifestJson(key)) }.getOrDefault(JSONObject())
                val feed = manifest.optString("defaultFeed").ifBlank {
                    manifest.optJSONArray("feeds")?.optJSONObject(0)?.optString("key").orEmpty()
                }.ifBlank { "browse" }
                val option = JSONObject().apply {
                    put("page", page)
                    put("cursor", cursor ?: JSONObject.NULL)
                    put("options", JSONObject())
                    put("common", JSONObject())
                }
                val response = runtime.browse(key, BrowseMethod.FEED, JSONArray().put(feed).put(option).toString())
                val content = response.content.orEmpty()
                val root = runCatching { JSONObject(content) }.getOrNull()
                val nextCursor = root?.optString("cursor")?.takeIf { it.isNotBlank() && !root.isNull("cursor") }
                val next = root?.optBoolean("hasNext", false) ?: false
                FeedSlice(parseBrowseItems(key, content), next && nextCursor != null && nextCursor != cursor, nextCursor)
            }
            val visible = loaded.items.filter { item ->
                showBlocked || !ParkBlocklist.isBlocked(blockSettings, item)
            }
            items = if (reset) visible else (items + visible).distinctBy { "${it.source}:${it.id}" }
            hasNext = loaded.hasNext
            cursor = loaded.nextCursor
            if (loaded.items.isNotEmpty() || reset) page += 1
            if (items.isEmpty() && loading) error = if (loaded.items.isNotEmpty() && !showBlocked) "当前屏蔽规则隐藏了全部短视频" else "没有可播放的短视频"
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (t: Throwable) {
            error = sourceErrorText(t)
        } finally {
            loading = false
            loadingMore = false
        }
    }

    LaunchedEffect(Unit) {
        val sites = runCatching {
            withContext(Dispatchers.IO) {
                SourceSite.parseArray(runtime.discoverySourcesJson()).filter {
                    it.enabled && !it.unavailable && (it.category == "shortvideo" || it.type == "shortVideo")
                }
            }
        }.getOrDefault(emptyList())
        sources = sites
    }
    LaunchedEffect(selectedSource, retry, showBlocked, blockSettings) {
        loadFeed(true)
    }
    // 当前页/预加载数/保留数变化：预取后续项、释放远离当前页的播放器与 Rust 播放会话。
    LaunchedEffect(pagerState.currentPage, items.size, prefs.shortPreload, prefs.shortRetain, items) {
        if (items.isEmpty()) return@LaunchedEffect
        val current = pagerState.currentPage.coerceIn(0, items.lastIndex)
        val window = ShortVideoPoolLogic.window(
            current, items.size, prefs.shortPreload.coerceIn(0, 6), prefs.shortRetain.coerceIn(0, 5),
        )
        for (target in window) ensureSlot(target)
        val toRemove = slots.keys.filter { it !in window }
        for (index in toRemove) {
            slots.remove(index)?.let(::releaseSlot)
        }
        applyPlaybackState()
        if (current >= items.size - 3 && hasNext && !loadingMore && error == null) {
            scope.launch { loadFeed(false) }
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        when {
            loading && items.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("正在加载短视频…", color = Color.White, style = MiuixTheme.textStyles.body2)
            }
            error != null && items.isEmpty() -> Column(
                Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(error ?: "", color = Color.White, style = MiuixTheme.textStyles.body1, textAlign = TextAlign.Center)
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ParkButton("重试", { retry++ }, Modifier.height(44.dp))
                    ParkButton("返回", onBack, Modifier.height(44.dp), primary = false)
                }
            }
            items.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(if (loading) "正在加载短视频…" else "没有可播放的短视频", color = Color.White, style = MiuixTheme.textStyles.body2)
            }
            else -> {
                VerticalPager(
                    state = pagerState,
                    modifier = Modifier.fillMaxSize(),
                    beyondViewportPageCount = 0,
                ) { index ->
                    val work = items.getOrNull(index) ?: return@VerticalPager
                    ShortVideoItem(
                        work = work,
                        slot = slots[index],
                        active = pagerState.currentPage == index,
                        prefs = prefs,
                        db = db,
                        runtime = runtime,
                        translateOn = translateOn,
                        onToggleMute = {
                            prefs.changeShortMuted(!prefs.shortMuted)
                            applyPlaybackState()
                        },
                        onOpenDetail = { detailWork = work },
                        onOpenFullDetail = { onOpenDetail(work) },
                        onRefresh = { retry++ },
                        onRetry = {
                            slots.remove(index)?.let(::releaseSlot)
                            ensureSlot(index)
                        },
                        onOpenSettings = onOpenSettings,
                        onOpenSourceSettings = { onOpenSourceSettings(work.source) },
                    )
                }
            }
        }
        if (items.isNotEmpty()) {
            // 顶部：返回 + 多源切换
            Row(
                Modifier.align(Alignment.TopStart).fillMaxWidth().statusBarsPadding().padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(42.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.35f))
                        .clickable(onClick = onBack),
                    contentAlignment = Alignment.Center,
                ) { ParkIcon("back", Color.White, Modifier.size(22.dp)) }
                if (sources.size > 1) {
                    Row(
                        Modifier.weight(1f).horizontalScroll(rememberScrollState()).padding(start = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        sources.forEach { site ->
                            val selected = site.key == selectedSource
                            Box(
                                Modifier.clip(RoundedCornerShape(999.dp))
                                    .background(if (selected) Color.White.copy(alpha = 0.85f) else Color.Black.copy(alpha = 0.35f))
                                    .clickable {
                                        if (!selected && !loading) {
                                            selectedSource = site.key
                                            retry++
                                        }
                                    }
                                    .padding(horizontal = 10.dp, vertical = 5.dp),
                            ) {
                                Text(
                                    site.name,
                                    color = if (selected) Color.Black else Color.White,
                                    style = MiuixTheme.textStyles.footnote1,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                } else {
                    Spacer(Modifier.weight(1f))
                }
                if (canSearch) {
                    ParkTextButton("搜索", {
                        val key = selectedSource
                        if (key != null) onOpenSearch(key)
                    }, color = Color.White)
                }
                ParkTextButton(if (translateOn) "原文" else "翻译", { translateOn = !translateOn }, color = Color.White)
                ParkTextButton(if (showBlocked) "隐藏屏蔽" else "显示屏蔽", { showBlocked = !showBlocked }, color = Color.White)
            }
        }
    }

    val openedDetailWork = detailWork
    ShortDetailSheet(
        show = openedDetailWork != null,
        runtime = runtime,
        prefs = prefs,
        work = openedDetailWork,
        onDismiss = { detailWork = null },
        onOpenDetail = {
            val work = openedDetailWork
            detailWork = null
            if (work != null) onOpenDetail(work)
        },
    )
}

private data class FeedSlice(val items: List<ParkWork>, val hasNext: Boolean, val nextCursor: String?)

private class ShortSlot(val work: ParkWork, val player: ExoPlayer) {
    var retries: Int = 0
    var session: PlaybackSession? = null
    var lines: VideoLines? = null
    var url: String? = null
    var loading: Boolean = true
    var error: String? = null
}

@Composable
private fun ShortVideoItem(
    work: ParkWork,
    slot: ShortSlot?,
    active: Boolean,
    prefs: ParkPrefs,
    db: ParkDb,
    runtime: LeeParkRuntime,
    translateOn: Boolean,
    onToggleMute: () -> Unit,
    onOpenDetail: () -> Unit,
    onOpenFullDetail: () -> Unit,
    onRefresh: () -> Unit = {},
    onRetry: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onOpenSourceSettings: () -> Unit = {},
) {
    val context = LocalContext.current
    val colors = MiuixTheme.colorScheme
    var moreOpen by remember(work.source, work.id) { mutableStateOf(false) }
    var translatedTitle by remember(work.source, work.id) { mutableStateOf<String?>(null) }
    LaunchedEffect(translateOn, work.title) {
        if (!translateOn) {
            translatedTitle = null
        } else if (translatedTitle == null && work.title.isNotBlank()) {
            translatedTitle = withContext(Dispatchers.IO) {
                runCatching { ParkTranslate.translateLong(runtime, work.title, prefs.novelTranslateLocale) }.getOrNull()
            }
        }
    }
    var playing by remember(work.source, work.id) { mutableStateOf(false) }
    var position by remember(work.source, work.id) { mutableStateOf(0L) }
    var duration by remember(work.source, work.id) { mutableStateOf(0L) }
    var favorite by remember(work.source, work.id) { mutableStateOf(work.favorite) }
    var coverPath by remember(work.source, work.cover) { mutableStateOf<String?>(null) }

    LaunchedEffect(work.source, work.cover) {
        // 仅作占位封面，不阻塞播放地址加载
        coverPath = null
    }
    LaunchedEffect(slot?.url, active) {
        val player = slot?.player
        while (isActive && active && player != null) {
            playing = player.isPlaying
            position = player.currentPosition.coerceAtLeast(0L)
            val d = player.duration
            duration = if (d > 0) d else 0L
            delay(250)
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (slot?.url != null && slot.error == null) {
            ExoSurface(slot.player, Modifier.fillMaxSize())
            Box(
                Modifier.fillMaxSize().pointerInput(Unit) {
                    detectTapGestures(onTap = { onToggleMute() })
                },
            )
        } else if (slot?.error != null) {
            Column(
                Modifier.fillMaxSize().padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                ParkCover(coverPath ?: work.cover, Modifier.size(width = 150.dp, height = 200.dp).clip(RoundedCornerShape(16.dp)), work.title)
                Text(slot.error ?: "", modifier = Modifier.padding(top = 14.dp), color = Color.White, style = MiuixTheme.textStyles.body2, textAlign = TextAlign.Center)
                Spacer(Modifier.height(10.dp))
                ParkButton("重试播放", { onRetry() }, Modifier.height(42.dp))
            }
        } else {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(if (slot == null) "准备加载…" else "加载中…", color = Color.White.copy(alpha = 0.8f), style = MiuixTheme.textStyles.body2)
            }
        }
        // 右侧信息按钮列（避让状态栏/导航栏）
        Column(
            Modifier.align(Alignment.CenterEnd).statusBarsPadding().navigationBarsPadding().padding(end = 10.dp, bottom = 120.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Box(Modifier.size(44.dp).clip(CircleShape).background(colors.primary), contentAlignment = Alignment.Center) {
                Text(work.source.take(1).uppercase(), color = Color.White, style = MiuixTheme.textStyles.body1)
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    Modifier.size(46.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.35f))
                        .clickable {
                            val target = !favorite
                            if (db.toggleFavorite(work.copy(favorite = favorite), target)) favorite = target
                        },
                    contentAlignment = Alignment.Center,
                ) { ParkIcon("favorite", if (favorite) Color(0xFFFF4D6D) else Color.White, Modifier.size(24.dp), filled = favorite) }
                Text("收藏", color = Color.White, style = MiuixTheme.textStyles.footnote2)
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    Modifier.size(46.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.35f)).clickable(onClick = onOpenDetail),
                    contentAlignment = Alignment.Center,
                ) { ParkIcon("list", Color.White, Modifier.size(22.dp)) }
                Text("详情/评论", color = Color.White, style = MiuixTheme.textStyles.footnote2)
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    Modifier.size(46.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.35f))
                        .clickable { moreOpen = true },
                    contentAlignment = Alignment.Center,
                ) { ParkIcon("more", Color.White, Modifier.size(22.dp)) }
                Text("更多", color = Color.White, style = MiuixTheme.textStyles.footnote2)
            }
            Box(
                Modifier.size(38.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.35f))
                    .clickable { onToggleMute() },
                contentAlignment = Alignment.Center,
            ) { ParkIcon("audio", if (prefs.shortMuted) Color.White.copy(alpha = 0.45f) else Color.White, Modifier.size(20.dp)) }
        }
        // 简介紧邻进度条（避让安全区）
        Column(
            Modifier.align(Alignment.BottomStart).fillMaxWidth().navigationBarsPadding()
                .background(Color.Black.copy(alpha = 0.38f))
                .padding(start = 14.dp, end = 74.dp, top = 8.dp, bottom = 10.dp),
        ) {
            ParkProgressBar(
                position = position, duration = duration,
                modifier = Modifier.height(18.dp),
                enabled = duration > 0 && slot?.url != null,
            ) { fraction ->
                if (duration > 0) slot?.player?.seekTo((duration * fraction).toLong())
            }
            Text(
                translatedTitle?.takeIf { it.isNotBlank() } ?: work.title,
                color = Color.White,
                style = MiuixTheme.textStyles.body1,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (translatedTitle?.isNotBlank() == true) {
                Text(
                    "原文：${work.title}",
                    color = Color.White.copy(alpha = 0.72f),
                    style = MiuixTheme.textStyles.footnote2,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                "${work.source} · ${parkDomainNames[work.mediaKind] ?: work.mediaKind.ifBlank { "短视频" }} · " +
                    (if (playing) "播放中" else if (slot?.url != null) "已暂停/缓冲" else "预加载中") +
                    " · 预加载 ${prefs.shortPreload} / 保留 ${prefs.shortRetain}",
                modifier = Modifier.padding(top = 3.dp),
                color = Color.White.copy(alpha = 0.75f),
                style = MiuixTheme.textStyles.footnote2,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        ParkBottomSheet(moreOpen, { moreOpen = false }, title = "更多") {
            if (moreOpen) {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                    ParkButton("刷新短视频", {
                        moreOpen = false
                        onRefresh()
                    }, Modifier.fillMaxWidth().height(42.dp))
                    ParkButton("短视频设置", {
                        moreOpen = false
                        onOpenSettings()
                    }, Modifier.fillMaxWidth().padding(top = 6.dp).height(42.dp), primary = false)
                    ParkButton("站点设置 · ${work.source}", {
                        moreOpen = false
                        onOpenSourceSettings()
                    }, Modifier.fillMaxWidth().padding(top = 6.dp).height(42.dp), primary = false)
                    ParkButton("关闭", { moreOpen = false }, Modifier.fillMaxWidth().padding(top = 6.dp).height(40.dp), primary = false)
                }
            }
        }
    }
}

/** 短视频的详情与评论底部面板：查看作品简介，加载 Rust `browse COMMENTS` 评论并进入详情页。 */
@Composable
private fun ShortDetailSheet(
    show: Boolean,
    runtime: LeeParkRuntime,
    prefs: ParkPrefs,
    work: ParkWork?,
    onDismiss: () -> Unit,
    onOpenDetail: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val sheetContext = LocalContext.current
    val scope = rememberCoroutineScope()
    var comments by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    LaunchedEffect(work?.source, work?.id, retry) {
        val w = work ?: return@LaunchedEffect
        loading = true; error = null
        try {
            val rows = withContext(Dispatchers.IO) {
                val options = JSONObject().apply {
                    put("page", 1); put("cursor", JSONObject.NULL); put("sort", "default")
                    put("parentId", JSONObject.NULL)
                    put("context", JSONObject().put("url", runCatching { JSONObject(work.rawJson).optString("url") }.getOrDefault("")))
                }
                val result = runtime.browse(
                    w.source, BrowseMethod.COMMENTS,
                    JSONArray().put(w.id).put(options).toString(),
                )
                val obj = JSONObject(result.content.orEmpty())
                val items = obj.optJSONArray("items") ?: JSONArray()
                (0 until items.length()).mapNotNull { items.optJSONObject(it) }
            }
            comments = rows
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (t: Throwable) {
            error = sourceErrorText(t)
        } finally {
            loading = false
        }
    }
    ParkBottomSheet(show, onDismiss, title = "作品详情与评论") {
        val work = work
        if (work != null) Column(Modifier.verticalScroll(rememberScrollState())) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ParkCover(work.cover, Modifier.size(width = 56.dp, height = 76.dp).clip(RoundedCornerShape(10.dp)), work.title)
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(work.title, color = colors.onSurface, style = MiuixTheme.textStyles.body1, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(work.source, modifier = Modifier.padding(top = 2.dp), color = colors.primary, style = MiuixTheme.textStyles.footnote1)
                }
            }
            if (work.summary.isNotBlank()) {
                Text(
                    work.summary,
                    modifier = Modifier.padding(top = 8.dp),
                    color = colors.onSurfaceVariantSummary,
                    style = MiuixTheme.textStyles.footnote1,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ParkButton("进入详情页", onOpenDetail, Modifier.height(40.dp))
            }
            Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("评论（${comments.size}）", modifier = Modifier.weight(1f), color = colors.onSurface, style = MiuixTheme.textStyles.body1)
                ParkTextButton("重试", { retry++ })
            }
            when {
                loading -> Text("正在加载评论…", color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1, modifier = Modifier.padding(vertical = 8.dp))
                error != null -> Text(error ?: "", color = colors.error, style = MiuixTheme.textStyles.footnote1, modifier = Modifier.padding(vertical = 8.dp))
                comments.isEmpty() -> Text("还没有评论", color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1, modifier = Modifier.padding(vertical = 8.dp))
                else -> for (row in comments.take(8)) {
                    val author = row.optJSONObject("author")?.optString("name").orEmpty().ifBlank { row.optString("author") }
                    val parts = row.optJSONArray("body")
                    val text = if (parts != null && parts.length() > 0) {
                        (0 until parts.length()).joinToString(" ") { parts.optJSONObject(it)?.optString("text").orEmpty() }
                    } else row.optString("content").ifBlank { row.optString("text") }
                    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                        Text(author.ifBlank { "匿名" }, color = colors.primary, style = MiuixTheme.textStyles.footnote1)
                        Text(text.ifBlank { "（空评论）" }, color = colors.onSurface, style = MiuixTheme.textStyles.body2, maxLines = 4, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            if (comments.size > 8) {
                Text("仅展示前 8 条，完整评论请进入详情页评论区", color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote2)
            }
        }
    }
}


@Composable
fun NovelScreen(
    runtime: LeeParkRuntime,
    db: ParkDb,
    prefs: ParkPrefs,
    work: ParkWork,
    chapterId: String?,
    onBack: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val context = LocalContext.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val activity = remember(context) {
        var c: android.content.Context? = context
        while (c != null && c !is android.app.Activity) c = (c as? android.content.ContextWrapper)?.baseContext
        c as? android.app.Activity
    }
    var chapters by remember(work.source, work.id) { mutableStateOf<List<ParkChapter>>(emptyList()) }
    var activeChapter by remember(work.source, work.id, chapterId) { mutableStateOf(chapterId ?: "") }
    var document by remember { mutableStateOf<NovelDocument?>(null) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    var settingsOpen by remember { mutableStateOf(false) }
    var speaking by remember { mutableStateOf(false) }
    var tts by remember { mutableStateOf<TextToSpeech?>(null) }
    var autoScroll by remember { mutableStateOf(false) }
    val scrollState = rememberScrollState()
    val textMeasurer = rememberTextMeasurer()
    var viewportHeightPx by remember { mutableIntStateOf(1) }
    var contentHeightPx by remember { mutableIntStateOf(1) }
    var pages by remember(activeChapter) { mutableStateOf<List<String>>(emptyList()) }
    var savedPage by remember(activeChapter) { mutableIntStateOf(0) }
    var savedPageCount by remember(activeChapter) { mutableIntStateOf(0) }
    var restoredPaged by remember(activeChapter) { mutableStateOf(false) }
    var restoredScroll by remember(activeChapter) { mutableStateOf(false) }
    var notes by remember(work.source, work.id) { mutableStateOf<List<uniffi.park_ffi.NovelNote>>(emptyList()) }
    var notesOpen by remember { mutableStateOf(false) }
    var noteDraft by remember { mutableStateOf("") }
    var editingNote by remember { mutableStateOf<uniffi.park_ffi.NovelNote?>(null) }
    var noteError by remember { mutableStateOf<String?>(null) }
    var notesBusy by remember { mutableStateOf(false) }
    var lookupOpen by remember { mutableStateOf(false) }
    var lookupText by remember { mutableStateOf("") }
    var lookupResult by remember { mutableStateOf<String?>(null) }
    var lookupError by remember { mutableStateOf<String?>(null) }
    var lookupBusy by remember { mutableStateOf(false) }
    var trEngine by remember { mutableStateOf(prefs.novelTranslateEngine) }
    var trBase by remember { mutableStateOf(prefs.translateBase) }
    var trModel by remember { mutableStateOf(prefs.translateModel) }
    var trKey by remember { mutableStateOf("") }
    var translatingAll by remember { mutableStateOf(false) }
    var translateProgress by remember { mutableStateOf("") }
    var translateError by remember { mutableStateOf<String?>(null) }
    var pageBlocks by remember(activeChapter) { mutableStateOf<List<List<NovelBlock>>>(emptyList()) }
    var offlineBusy by remember { mutableStateOf(false) }
    var offlineMessage by remember { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { activity?.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
            runCatching {
                val window = activity?.window
                if (window != null) {
                    window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    window.attributes = window.attributes.apply {
                        screenBrightness = android.view.WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                    }
                }
            }
        }
    }
    LaunchedEffect(prefs.novelOrientation) {
        runCatching {
            activity?.requestedOrientation = when (prefs.novelOrientation) {
                "portrait" -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                "landscape" -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                else -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
    }
    LaunchedEffect(prefs.novelKeepScreenOn) {
        runCatching {
            val window = activity?.window ?: return@LaunchedEffect
            if (prefs.novelKeepScreenOn) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            else window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }
    LaunchedEffect(prefs.novelBrightness) {
        runCatching {
            val window = activity?.window ?: return@LaunchedEffect
            window.attributes = window.attributes.apply {
                screenBrightness = if (prefs.novelBrightness < 0f) android.view.WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                else prefs.novelBrightness.coerceIn(0.01f, 1f)
            }
        }
    }
    LaunchedEffect(prefs.novelSpeechRate) {
        runCatching { tts?.setSpeechRate(prefs.novelSpeechRate.coerceIn(0.2f, 0.8f)) }
    }

    DisposableEffect(Unit) {
        val engine = TextToSpeech(context) { }
        runCatching { engine.setSpeechRate(prefs.novelSpeechRate.coerceIn(0.2f, 0.8f)) }
        tts = engine
        onDispose {
            speaking = false
            runCatching { engine.stop(); engine.shutdown() }
            tts = null
        }
    }

    LaunchedEffect(work.source, work.id) {
        chapters = resolveChapters(runtime, db, work)
        if (activeChapter.isBlank()) activeChapter = chapters.firstOrNull()?.id ?: "_"
    }
    LaunchedEffect(settingsOpen) {
        if (settingsOpen) {
            trEngine = prefs.novelTranslateEngine
            trBase = prefs.translateBase
            trModel = prefs.translateModel
            trKey = ""
        }
    }

    LaunchedEffect(activeChapter, retry, prefs.novelTranslation, prefs.novelTranslateLocale, prefs.novelTranslateEngine) {
        if (activeChapter.isBlank()) return@LaunchedEffect
        loading = true
        error = null
        document = null
        speaking = false
        runCatching { tts?.stop() }
        try {
            val locale = if (prefs.novelTranslation) prefs.novelTranslateLocale else ""
            val engine = when {
                !prefs.novelTranslation -> ""
                prefs.novelTranslateEngine == "custom" -> "custom"
                else -> ""
            }
            val doc = withContext(Dispatchers.IO) {
                prefs.configureTranslator(runtime)
                runtime.withRequest { req ->
                    runtime.source.novelChapter(runtime.store, ChapterKey(work.source, work.id, activeChapter), locale, engine, req)
                }
            }
            document = doc
            val savedChapter = withContext(Dispatchers.IO) {
                runCatching { db.chapter(work.source, work.id, activeChapter) }.getOrNull()
            }
            savedPage = savedChapter?.lastPage ?: 0
            savedPageCount = savedChapter?.pageCount ?: 0
            restoredPaged = false
            restoredScroll = false
            runCatching { scrollState.scrollTo(0) }
        } catch (t: Throwable) {
            error = sourceErrorText(t)
        } finally {
            loading = false
        }
    }

    LaunchedEffect(document, notesOpen) {
        if (document != null) {
            notes = withContext(Dispatchers.IO) {
                runCatching { runtime.store.novelWorkNotes(work.source, work.id) }.getOrDefault(emptyList())
            }
        }
    }

    val (paper, ink) = when (prefs.novelTheme) {
        "paper" -> Color(0xFFF2E8D3) to Color(0xFF3E352B)
        "white" -> Color(0xFFFFFFFF) to Color(0xFF252525)
        "green" -> Color(0xFFCCE2CB) to Color(0xFF243429)
        "dark" -> Color(0xFF191919) to Color(0xFFBCB7AD)
        else -> colors.background to colors.onSurface
    }
    val accent = if (prefs.novelTheme == "dark" || prefs.novelTheme == "system") colors.primary else Color(0xFF8A5A2B)

    val displayText = remember(document, prefs.novelTranslation, prefs.novelIndent, prefs.novelParagraphGap) {
        val doc = document
        if (doc == null) "" else if (prefs.novelTranslation && doc.translation.isNotEmpty()) doc.text
        else NovelStyleLogic.formatParagraphs(doc.text, prefs.novelIndent, prefs.novelParagraphGap)
    }
    // 富文本图片（Markdown/HTML 图片标记经 NovelRichText 内联到 BasicText inlineContent）与内联译文。
    val novelImages = remember(displayText) { NovelRichText.findImages(displayText) }
    val inlineContent = remember(novelImages) {
        novelImages.mapIndexed { index, image ->
            "novel_img_$index" to InlineTextContent(
                Placeholder(176.sp, 120.sp, PlaceholderVerticalAlign.TextBottom),
            ) {
                Box(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    ParkCover(
                        image.url,
                        Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp)),
                        placeholder = image.alt.ifBlank { "插图" },
                    )
                }
            }
        }.toMap()
    }
    val annotatedBody = remember(displayText, document, prefs.novelTranslation, ink, accent, novelImages) {
        val doc = document ?: return@remember AnnotatedString("")
        NovelRichText.buildAnnotated(
            displayText, novelImages,
            if (displayText == doc.text) doc.translation else emptyList(),
            prefs.novelTranslation, accent,
        )
    }
    val paragraphText = remember(displayText, document, prefs.novelTranslation, novelImages) {
        val doc = document ?: return@remember ""
        NovelRichText.paragraphText(
            displayText, novelImages,
            if (displayText == doc.text) doc.translation else emptyList(),
            prefs.novelTranslation,
        )
    }

    val novelTextStyle = TextStyle(
        color = ink,
        fontSize = prefs.novelFontSize.sp,
        lineHeight = (prefs.novelFontSize * prefs.novelLineHeight).sp,
        letterSpacing = prefs.novelLetterSpacing.sp,
        fontFamily = when (prefs.novelFont) {
            "serif" -> FontFamily.Serif
            "monospace" -> FontFamily.Monospace
            else -> FontFamily.SansSerif
        },
        fontWeight = if (prefs.novelBold) FontWeight.Bold else FontWeight.Normal,
        textAlign = if (prefs.novelJustify) TextAlign.Justify else TextAlign.Start,
    )
    val paged = prefs.novelMode == "paged"
    val pagerState = rememberPagerState { pages.size.coerceAtLeast(1) }
    var lastSavedPage by remember(activeChapter) { mutableIntStateOf(-1) }
    var lastSavedScrollPage by remember(activeChapter) { mutableIntStateOf(-1) }

    // 精确分页：在分页内容区域用 TextMeasurer 逐段测量行尾，按实际可容纳行数切页。
    val currentNoteOffset: () -> Long = {
        if (prefs.novelMode == "paged") {
            val idx = pagerState.currentPage.coerceIn(0, (pages.size - 1).coerceAtLeast(0))
            var sum = 0L
            for (i in 0 until idx) sum += (pages.getOrNull(i)?.length ?: 0).toLong() + 1L
            sum
        } else {
            if (scrollState.maxValue > 0) {
                ((scrollState.value.toFloat() / scrollState.maxValue) * paragraphText.length).toLong().coerceAtLeast(0L)
            } else 0L
        }
    }
    fun noteQuoteAt(offset: Long): String {
        val text = paragraphText
        if (text.isEmpty()) return ""
        val start = offset.coerceIn(0L, text.length.toLong()).toInt()
        val from = (start - 16).coerceAtLeast(0)
        val to = (start + 40).coerceAtMost(text.length)
        return text.substring(from, to).replace('\n', ' ').trim()
    }
    fun reloadNovelNotes() {
        scope.launch {
            notes = withContext(Dispatchers.IO) {
                runCatching { runtime.store.novelWorkNotes(work.source, work.id) }.getOrDefault(emptyList())
            }
        }
    }
    fun addBookmark() {
        if (notesBusy) return
        notesBusy = true
        noteError = null
        val now = System.currentTimeMillis()
        val uid = "${work.source}:${work.id}"
        scope.launch {
            try {
                val offset = currentNoteOffset().coerceAtLeast(0L)
                val entry = uniffi.park_ffi.NovelNote(
                    java.util.UUID.randomUUID().toString(), uid, activeChapter, offset,
                    noteQuoteAt(offset), "书签", now,
                )
                notes = withContext(Dispatchers.IO) {
                    runtime.store.changeNovelNote(ChapterKey(work.source, work.id, activeChapter), entry, null, false)
                    runtime.store.novelWorkNotes(work.source, work.id)
                }
                notesOpen = true
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                noteError = "书签保存失败：${novelNoteError(t)}"
            } finally {
                notesBusy = false
            }
        }
    }

    fun writeNovelNote(existing: uniffi.park_ffi.NovelNote?, remove: Boolean) {
        if (notesBusy) return
        val content = noteDraft.trim()
        if (!remove && content.isEmpty()) {
            noteError = "请填写笔记内容"
            return
        }
        notesBusy = true
        noteError = null
        val now = System.currentTimeMillis()
        val uid = "${work.source}:${work.id}"
        val chapterKeyId = existing?.chapterId ?: activeChapter
        val entry: uniffi.park_ffi.NovelNote
        val expected: Long?
        when {
            existing == null -> {
                val offset = currentNoteOffset().coerceAtLeast(0L)
                entry = uniffi.park_ffi.NovelNote(
                    java.util.UUID.randomUUID().toString(), uid, activeChapter, offset,
                    noteQuoteAt(offset), content, now,
                )
                expected = null
            }
            remove -> {
                entry = existing
                expected = existing.time
            }
            else -> {
                entry = uniffi.park_ffi.NovelNote(
                    existing.id, existing.uid, existing.chapterId, existing.offset,
                    existing.quote, content, now,
                )
                expected = existing.time
            }
        }
        scope.launch {
            try {
                notes = withContext(Dispatchers.IO) {
                    runtime.store.changeNovelNote(
                        ChapterKey(work.source, work.id, chapterKeyId), entry, expected, remove,
                    )
                    runtime.store.novelWorkNotes(work.source, work.id)
                }
                noteDraft = ""
                editingNote = null
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                noteError = if (remove) "删除笔记失败：${novelNoteError(t)}" else "保存笔记失败：${novelNoteError(t)}"
                reloadNovelNotes()
            } finally {
                notesBusy = false
            }
        }
    }

    fun translateWholeChapter() {
        if (translatingAll) return
        val doc = document ?: return
        val text = doc.text
        val locale = prefs.novelTranslateLocale
        val engine = if (prefs.novelTranslateEngine == "custom") "custom" else ""
        translateError = null
        translatingAll = true
        translateProgress = "正在准备整章翻译…"
        scope.launch {
            try {
                val ranges = withContext(Dispatchers.Default) { uniffi.park_ffi.novelTranslationRanges(text) }
                val existing = LinkedHashMap<Pair<Long, Long>, uniffi.park_ffi.TranslatedPassage>()
                for (p in doc.translation) existing[p.start to p.end] = p
                val missing = ranges.filter { r -> (r.start.toLong() to r.end.toLong()) !in existing }
                if (missing.isEmpty()) {
                    translateProgress = "本章译文已完整缓存（${ranges.size} 段）"
                    prefs.changeNovelTranslation(true)
                    return@launch
                }
                withContext(Dispatchers.IO) { prefs.configureTranslator(runtime) }
                var done = 0
                for (r in missing) {
                    val start = r.start.coerceIn(0, text.length)
                    val end = r.end.coerceIn(start, text.length)
                    val segment = text.substring(start, end)
                    if (segment.isBlank()) {
                        done++
                        continue
                    }
                    val translated = withContext(Dispatchers.IO) {
                        runtime.withRequest { req -> runtime.source.translateText(segment, locale, req) }
                    }
                    existing[start.toLong() to end.toLong()] = uniffi.park_ffi.TranslatedPassage(start.toLong(), end.toLong(), translated)
                    done++
                    translateProgress = "整章翻译 $done/${missing.size}"
                    if (done % 4 == 0) {
                        withContext(Dispatchers.IO) {
                            runtime.store.saveNovelTranslation(text, locale, engine, existing.values.toList())
                        }
                    }
                }
                withContext(Dispatchers.IO) {
                    runtime.store.saveNovelTranslation(text, locale, engine, existing.values.toList())
                }
                prefs.changeNovelTranslation(true)
                translateProgress = "整章翻译完成并写入译文缓存（$done 段）"
                retry++
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                translateError = "整章翻译失败：${t.message ?: sourceErrorText(t)}"
                translateProgress = ""
            } finally {
                translatingAll = false
            }
        }
    }

    LaunchedEffect(paged, pages.size, savedPage, savedPageCount, activeChapter, document) {
        if (!paged || document == null || pages.isEmpty() || restoredPaged) return@LaunchedEffect
        val target = if (savedPage > 0) savedPage.coerceIn(0, pages.lastIndex) else 0
        restoredPaged = true
        lastSavedPage = target
        if (pagerState.currentPage != target) runCatching { pagerState.scrollToPage(target) }
    }
    LaunchedEffect(paged, pagerState.currentPage, pages.size, activeChapter, document) {
        if (!paged || document == null || pages.isEmpty() || !restoredPaged) return@LaunchedEffect
        val index = pagerState.currentPage.coerceIn(0, pages.lastIndex)
        if (index == lastSavedPage) return@LaunchedEffect
        lastSavedPage = index
        withContext(Dispatchers.IO) {
            db.saveProgress(
                work, activeChapter,
                chapters.firstOrNull { it.id == activeChapter }?.title ?: document?.title.orEmpty(),
                index, pages.size, read = index >= pages.lastIndex,
            )
        }
    }
    // 滚动模式进度恢复与保存（pageCount=1000 表示千分比；兼容旧版页/页数比例）。
    LaunchedEffect(paged, document, scrollState.maxValue, activeChapter) {
        if (paged || document == null || restoredScroll) return@LaunchedEffect
        if (savedPage > 0 && savedPageCount > 0 && scrollState.maxValue > 0) {
            val fraction = (savedPage.toFloat() / savedPageCount).coerceIn(0f, 1f)
            runCatching { scrollState.scrollTo((fraction * scrollState.maxValue).toInt().coerceIn(0, scrollState.maxValue)) }
            restoredScroll = true
        } else if (savedPage <= 0 || scrollState.maxValue > 0) {
            restoredScroll = true
        }
    }
    LaunchedEffect(paged, document, activeChapter) {
        val doc = document
        if (paged || doc == null) return@LaunchedEffect
        while (isActive) {
            delay(900)
            if (!restoredScroll || scrollState.isScrollInProgress || scrollState.maxValue <= 0) continue
            val page = (scrollState.value.toLong() * 1000L / scrollState.maxValue).toInt().coerceIn(0, 1000)
            if (page != lastSavedScrollPage) {
                lastSavedScrollPage = page
                withContext(Dispatchers.IO) {
                    db.saveProgress(
                        work, activeChapter,
                        chapters.firstOrNull { it.id == activeChapter }?.title ?: doc.title,
                        page, 1000, read = page >= 1000,
                    )
                }
            }
        }
    }

    fun turnPage(delta: Int, byKey: Boolean = false): Boolean {
        if (paged) {
            val target = (pagerState.currentPage + delta).coerceIn(0, (pages.size - 1).coerceAtLeast(0))
            if (target != pagerState.currentPage) scope.launch {
                if (prefs.novelAnimate) pagerState.animateScrollToPage(target) else pagerState.scrollToPage(target)
            }
            return true
        } else {
            val step = maxOf(120f, viewportHeightPx * 0.82f)
            scope.launch {
                val target = (scrollState.value + delta * step).coerceIn(0f, scrollState.maxValue.toFloat())
                if (prefs.novelAnimate) scrollState.animateScrollTo(target.toInt()) else scrollState.scrollTo(target.toInt())
            }
            return true
        }
    }

    // 音量键翻页（沿用旧版 novelVolumeKeys 语义）。
    RegisterVolumeKeys(prefs.novelVolumeKeys) { key ->
        when (key) {
            android.view.KeyEvent.KEYCODE_VOLUME_DOWN -> turnPage(1)
            android.view.KeyEvent.KEYCODE_VOLUME_UP -> turnPage(-1)
            else -> false
        }
    }

    // 自动滚动 / 自动翻页。
    LaunchedEffect(autoScroll, paged, pages.size, prefs.novelAutoScroll, document) {
        if (!autoScroll || document == null) return@LaunchedEffect
        if (paged) {
            while (isActive) {
                val delayMs = ((112f - prefs.novelAutoScroll) * 38f).toLong().coerceIn(350L, 4200L)
                delay(delayMs)
                if (pagerState.currentPage < pages.lastIndex) {
                    pagerState.animateScrollToPage(pagerState.currentPage + 1)
                } else break
            }
        } else {
            val pxPerSecond = with(density) { prefs.novelAutoScroll.dp.toPx() }
            var last = 0L
            while (isActive) {
                delay(32)
                withFrameNanos { now ->
                    if (last != 0L) {
                        val dt = ((now - last) / 1_000_000_000.0).toFloat()
                        val delta = (pxPerSecond * dt).roundToInt()
                        if (delta > 0 && scrollState.value < scrollState.maxValue) {
                            val target = (scrollState.value + delta).coerceAtMost(scrollState.maxValue)
                            scope.launch { scrollState.scrollTo(target) }
                        }
                    }
                    last = now
                }
                if (scrollState.value >= scrollState.maxValue) break
            }
        }
    }

    val novelGuideName = remember(work.source) {
        runCatching { JSONObject(runtime.sourceManifestJson(work.source)).optString("name") }.getOrDefault(work.source)
    }
    DictionaryGuideHost(
        runtime = runtime,
        prefs = prefs,
        source = work.source,
        sourceName = novelGuideName.ifBlank { work.source },
        active = !loading && document != null,
        localeKey = prefs.novelTranslateLocale,
    )
    Box(Modifier.fillMaxSize().background(paper)) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Row(
                Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(48.dp).clip(CircleShape).clickable(onClick = onBack), contentAlignment = Alignment.Center) {
                    ParkIcon("back", ink, Modifier.size(24.dp))
                }
                Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
                    Text(
                        document?.title?.ifBlank { work.title } ?: work.title,
                        color = ink,
                        style = MiuixTheme.textStyles.title3,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val chapterTitle = chapters.firstOrNull { it.id == activeChapter }?.title
                    if (!chapterTitle.isNullOrBlank()) {
                        Text(
                            chapterTitle + if (prefs.novelShowStatus) {
                                " · 已读 ${if (savedPageCount > 0) "${savedPage + 1}/$savedPageCount" else "${savedPage + 1}"}"
                            } else "",
                            color = ink.copy(alpha = 0.65f), style = MiuixTheme.textStyles.footnote2, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                ParkTextButton(if (speaking) "停止" else "朗读", {
                    val engine = tts
                    val text = document?.text
                    if (engine != null && !text.isNullOrBlank()) {
                        if (speaking) {
                            engine.stop(); speaking = false
                        } else {
                            engine.setLanguage(java.util.Locale.getDefault())
                            engine.speak(text.take(4000), TextToSpeech.QUEUE_FLUSH, null, "leepark-novel")
                            speaking = true
                        }
                    }
                }, color = if (speaking) colors.error else ink)
                ParkTextButton("查词", {
                    lookupOpen = true
                    lookupError = null
                }, color = ink)
                ParkTextButton("笔记" + if (notes.isNotEmpty()) "(${notes.size})" else "", {
                    notesOpen = true
                    noteError = null
                }, color = ink)
                ParkTextButton(if (paged) "分页" else "滚动", { prefs.changeNovelMode(if (paged) "scroll" else "paged") }, color = ink)
                ParkTextButton("设置", { settingsOpen = true }, color = ink)
            }
            when {
                loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("正在加载小说正文…", color = ink.copy(alpha = 0.7f), style = MiuixTheme.textStyles.body2)
                }
                error != null -> Column(
                    Modifier.fillMaxSize().padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(error ?: "", color = ink, style = MiuixTheme.textStyles.body1, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ParkButton("重试", { retry++ }, Modifier.height(42.dp))
                    }
                }
                paged -> Column(Modifier.fillMaxSize()) {
                    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                        val availableWidthPx = with(density) { (maxWidth - (prefs.novelMargin * 2f).dp).toPx().coerceAtLeast(1f) }
                        val availableHeightPx = with(density) { (maxHeight - 24.dp).toPx().coerceAtLeast(1f) }
                        val lineHeightPx = with(density) { (prefs.novelFontSize * prefs.novelLineHeight).sp.toPx() }.coerceAtLeast(1f)
                        val linesPerPage = (availableHeightPx / lineHeightPx).toInt().coerceAtLeast(1)
                        val imageHeightPx = (availableWidthPx * 0.62f).coerceAtMost(availableHeightPx * 0.52f).coerceAtLeast(lineHeightPx * 2)
                        val imageHeightDp = with(density) { imageHeightPx.toDp() }
                        val imageLines = kotlin.math.ceil(imageHeightPx / lineHeightPx).toInt().coerceAtLeast(1)
                        val novelBlocks = remember(document, prefs.novelTranslation, novelImages, textMeasurer) {
                            val doc = document
                            if (doc == null) emptyList() else buildNovelBlocks(
                                displayText, novelImages,
                                if (displayText == doc.text) doc.translation else emptyList(),
                                prefs.novelTranslation,
                            )
                        }
                        val measuredBlocks = remember(novelBlocks, novelTextStyle, availableWidthPx, linesPerPage, imageLines, density, textMeasurer) {
                            paginateBlocks(novelBlocks, linesPerPage, { chunk ->
                                if (chunk.isEmpty()) emptyList() else {
                                    val layout = textMeasurer.measure(
                                        androidx.compose.ui.text.AnnotatedString(chunk), novelTextStyle,
                                        constraints = androidx.compose.ui.unit.Constraints(maxWidth = availableWidthPx.toInt().coerceAtLeast(1)),
                                    )
                                    (0 until layout.lineCount).map { layout.getLineEnd(it) }
                                }
                            }, imageLines)
                        }
                        val measuredPages = remember(measuredBlocks) {
                            measuredBlocks.map { page ->
                                page.joinToString("\n") { block ->
                                    when (block.kind) {
                                        NovelBlockKind.IMAGE -> if (block.text.isBlank()) "[图片]" else "[图片：${block.text}]"
                                        else -> block.text
                                    }
                                }
                            }
                        }
                        SideEffect {
                            if (pages != measuredPages) pages = measuredPages
                            if (pageBlocks != measuredBlocks) pageBlocks = measuredBlocks
                        }
                        if (pages.size != measuredPages.size) pages = measuredPages
                        if (pageBlocks.size != measuredBlocks.size) pageBlocks = measuredBlocks
                        HorizontalPager(
                            state = pagerState,
                            modifier = Modifier.fillMaxSize(),
                            beyondViewportPageCount = 1,
                        ) { index ->
                            Box(
                                Modifier.fillMaxSize().pointerInput(index, pages) {
                                    detectTapGestures { offset ->
                                        val action = if (!prefs.novelTapToPage) ReaderTapAction.MENU else readerTapAction(
                                            offset.x / size.width.coerceAtLeast(1),
                                            offset.y / size.height.coerceAtLeast(1),
                                            vertical = false,
                                            layoutIndex = prefs.readerTapLayout,
                                        )
                                        when (action) {
                                            ReaderTapAction.PREV -> if (pagerState.currentPage > 0) scope.launch {
                                                if (prefs.novelAnimate) pagerState.animateScrollToPage(pagerState.currentPage - 1) else pagerState.scrollToPage(pagerState.currentPage - 1)
                                            }
                                            ReaderTapAction.NEXT -> if (pagerState.currentPage < pages.lastIndex) scope.launch {
                                                if (prefs.novelAnimate) pagerState.animateScrollToPage(pagerState.currentPage + 1) else pagerState.scrollToPage(pagerState.currentPage + 1)
                                            }
                                            ReaderTapAction.MENU -> settingsOpen = true
                                        }
                                    }
                                },
                            ) {
                                val blocks = pageBlocks.getOrNull(index).orEmpty()
                                if (blocks.isEmpty()) {
                                    BasicText(
                                        "（本章没有可显示的正文）",
                                        modifier = Modifier.fillMaxSize().navigationBarsPadding().padding(horizontal = prefs.novelMargin.dp, vertical = 12.dp),
                                        style = novelTextStyle,
                                    )
                                } else {
                                    Column(
                                        Modifier.fillMaxSize().navigationBarsPadding().padding(horizontal = prefs.novelMargin.dp, vertical = 12.dp),
                                    ) {
                                        blocks.forEach { block ->
                                            when (block.kind) {
                                                NovelBlockKind.IMAGE -> {
                                                    val img = novelImages.getOrNull(block.imageIndex)
                                                    if (img != null) {
                                                        Box(Modifier.fillMaxWidth().padding(vertical = 2.dp), contentAlignment = Alignment.Center) {
                                                            ParkCover(
                                                                img.url,
                                                                Modifier.fillMaxWidth().height(imageHeightDp).clip(RoundedCornerShape(8.dp)),
                                                                placeholder = img.alt.ifBlank { "插图" },
                                                                contentScale = ContentScale.Fit,
                                                            )
                                                        }
                                                    }
                                                }
                                                NovelBlockKind.TRANSLATION -> BasicText(block.text, style = novelTextStyle.copy(color = accent))
                                                else -> BasicText(block.text, style = novelTextStyle)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth().background(ink.copy(alpha = 0.06f)).navigationBarsPadding()
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ParkTextButton("上一页", { turnPage(-1) }, enabled = pagerState.currentPage > 0)
                        Text(
                            "${pagerState.currentPage + 1} / ${pages.size} 页" + if (autoScroll) " · 自动翻页" else "",
                            modifier = Modifier.weight(1f),
                            color = ink.copy(alpha = 0.7f),
                            style = MiuixTheme.textStyles.footnote1,
                            textAlign = TextAlign.Center,
                        )
                        ParkTextButton("下一页", { turnPage(1) }, enabled = pagerState.currentPage < pages.lastIndex)
                    }
                }
                else -> Column(Modifier.fillMaxSize()) {
                    Column(
                        Modifier.weight(1f).fillMaxWidth().onSizeChanged { viewportHeightPx = it.height.coerceAtLeast(1) }
                            .pointerInput(paged) {
                                detectTapGestures { offset ->
                                    val action = if (!prefs.novelTapToPage) ReaderTapAction.MENU else readerTapAction(
                                        offset.x / size.width.coerceAtLeast(1),
                                        offset.y / size.height.coerceAtLeast(1),
                                        vertical = true,
                                        layoutIndex = prefs.readerTapLayout,
                                    )
                                    when (action) {
                                        ReaderTapAction.PREV -> turnPage(-1)
                                        ReaderTapAction.NEXT -> turnPage(1)
                                        ReaderTapAction.MENU -> settingsOpen = true
                                    }
                                }
                            }
                            .verticalScroll(scrollState)
                            .navigationBarsPadding().padding(horizontal = prefs.novelMargin.dp, vertical = 12.dp),
                    ) {
                        Text(
                            if (document == null) "" else if (annotatedBody.isNotEmpty()) " " else "（本章没有可显示的正文）",
                            color = Color.Transparent,
                            style = TextStyle(fontSize = 1.sp),
                        )
                        if (annotatedBody.isNotEmpty()) {
                            BasicText(annotatedBody, style = novelTextStyle, inlineContent = inlineContent)
                        }
                        Spacer(Modifier.height(24.dp))
                    }
                    Row(
                        Modifier.fillMaxWidth().background(ink.copy(alpha = 0.06f)).navigationBarsPadding()
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val index = chapters.indexOfFirst { it.id == activeChapter }
                        ParkTextButton("上一章", {
                            if (index > 0) activeChapter = chapters[index - 1].id
                        }, enabled = index > 0)
                        val chapter = chapters.getOrNull(index)
                        val progress = if (chapter != null && chapter.pageCount > 0) " ${chapter.lastPage + 1}/${chapter.pageCount}" else ""
                        Text(
                            (if (chapters.isEmpty()) "单篇" else "${index + 1}/${chapters.size}$progress") + if (autoScroll) " · 自动滚动" else "",
                            modifier = Modifier.weight(1f),
                            color = ink.copy(alpha = 0.7f),
                            style = MiuixTheme.textStyles.footnote1,
                            textAlign = TextAlign.Center,
                        )
                        ParkTextButton("下一章", {
                            if (index in 0 until chapters.lastIndex) {
                                scope.launch {
                                    withContext(Dispatchers.IO) {
                                        db.saveProgress(work, activeChapter, chapters[index].title, 1, 1, read = true)
                                    }
                                    activeChapter = chapters[index + 1].id
                                }
                            }
                        }, enabled = index in 0 until chapters.lastIndex)
                    }
                }
            }
        }
        if (prefs.novelDim > 0f) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = prefs.novelDim.coerceIn(0f, 0.7f))))
        }
        ParkBottomSheet(settingsOpen, { settingsOpen = false }, title = "小说设置") {
            if (settingsOpen) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("阅读模式", color = colors.onSurface, style = MiuixTheme.textStyles.body1)
                    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ParkChip("上下滚动", !paged) { prefs.changeNovelMode("scroll") }
                        ParkChip("左右翻页", paged) { prefs.changeNovelMode("paged") }
                    }
                    ParkSwitchRow("内联译文", "在原文段落后显示 Rust 返回的译文段落（NovelDocument.translation）", prefs.novelTranslation) { prefs.changeNovelTranslation(it) }
                    Text("翻译目标语言", modifier = Modifier.padding(top = 8.dp), color = colors.onSurface, style = MiuixTheme.textStyles.body1)
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        translationLocales.forEach { locale ->
                            ParkChip(translationLocaleLabels[locale] ?: locale, prefs.novelTranslateLocale == locale) {
                                prefs.changeNovelTranslateLocale(locale)
                            }
                        }
                    }
                    Text("翻译引擎", modifier = Modifier.padding(top = 8.dp), color = colors.onSurface, style = MiuixTheme.textStyles.body1)
                    Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ParkChip("内置", trEngine != "custom") { trEngine = "" }
                        ParkChip("自定义 OpenAI 兼容", trEngine == "custom") { trEngine = "custom" }
                    }
                    if (trEngine == "custom") {
                        ParkTextField(trBase, { trBase = it }, Modifier.padding(top = 6.dp), label = "翻译 API Base URL（https）")
                        ParkTextField(trModel, { trModel = it }, Modifier.padding(top = 4.dp), label = "翻译模型")
                        ParkTextField(trKey, { trKey = it }, Modifier.padding(top = 4.dp), label = "API Key（加密存储，留空保持已存密钥）")
                    }
                    Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ParkButton("保存翻译配置", {
                            val base = trBase.trim(); val model = trModel.trim()
                            if (trEngine == "custom" && (base.isBlank() || model.isBlank())) {
                                android.widget.Toast.makeText(context, "自定义翻译需要填写 Base URL 与模型", android.widget.Toast.LENGTH_SHORT).show()
                            } else {
                                prefs.saveTranslateConfig(trEngine, base, model, trKey)
                                trKey = ""
                                scope.launch {
                                    withContext(Dispatchers.IO) { prefs.configureTranslator(runtime) }
                                    android.widget.Toast.makeText(context, "翻译配置已保存", android.widget.Toast.LENGTH_SHORT).show()
                                }
                            }
                        }, Modifier.height(36.dp))
                        ParkButton("打开查词面板", { settingsOpen = false; lookupOpen = true }, Modifier.height(36.dp), primary = false)
                        ParkButton(
                            if (translatingAll) "翻译中" else "整章翻译",
                            { translateWholeChapter() },
                            Modifier.height(36.dp),
                            enabled = !translatingAll && document != null,
                            primary = false,
                        )
                    }
                    if (translateProgress.isNotBlank()) {
                        Text(translateProgress, modifier = Modifier.padding(top = 4.dp), color = colors.primary, style = MiuixTheme.textStyles.footnote1)
                    }
                    translateError?.let {
                        Text(it, modifier = Modifier.padding(top = 4.dp), color = colors.error, style = MiuixTheme.textStyles.footnote1)
                    }
                    RockerRow("字号", "${"%.0f".format(prefs.novelFontSize)}sp", onMinus = { prefs.changeNovelFontSize(prefs.novelFontSize - 1f) }, onPlus = { prefs.changeNovelFontSize(prefs.novelFontSize + 1f) })
                    RockerRow("行距", "%.1f".format(prefs.novelLineHeight), onMinus = { prefs.changeNovelLineHeight(prefs.novelLineHeight - 0.1f) }, onPlus = { prefs.changeNovelLineHeight(prefs.novelLineHeight + 0.1f) })
                    Text("主题", modifier = Modifier.padding(top = 8.dp), color = colors.onSurface, style = MiuixTheme.textStyles.body1)
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("paper" to "纸张", "white" to "白色", "green" to "护眼绿", "dark" to "夜间", "system" to "跟随系统").forEach { (key, label) ->
                            ParkChip(label, prefs.novelTheme == key) { prefs.changeNovelTheme(key) }
                        }
                    }
                    ParkSwitchRow("自动滚动/翻页", "按速度自动推进；分页模式到页尾自动翻下一页", autoScroll) { autoScroll = it }
                    Text("自动滚动速度", modifier = Modifier.padding(top = 8.dp), color = colors.onSurface, style = MiuixTheme.textStyles.body1)
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(20f, 30f, 50f, 80f, 100f).forEach { speed ->
                            ParkChip("${speed.toInt()}", kotlin.math.abs(prefs.novelAutoScroll - speed) < 0.5f) { prefs.changeNovelAutoScroll(speed) }
                        }
                    }
                    ParkSwitchRow("音量键翻页", "音量上/下键翻页或滚动（设置中可关闭）", prefs.novelVolumeKeys) { prefs.changeNovelVolumeKeys(it) }
                    Text("字体", modifier = Modifier.padding(top = 8.dp), color = colors.onSurface, style = MiuixTheme.textStyles.body1)
                    Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("system" to "系统字体", "serif" to "衬线", "monospace" to "等宽").forEach { (key, label) ->
                            ParkChip(label, prefs.novelFont == key) { prefs.changeNovelFont(key) }
                        }
                    }
                    Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("字距 ${"%.1f".format(prefs.novelLetterSpacing)}", modifier = Modifier.weight(1f), color = colors.onSurface, style = MiuixTheme.textStyles.body2)
                        ParkSlider(value = prefs.novelLetterSpacing, onValueChange = { prefs.changeNovelLetterSpacing(it) }, valueRange = 0f..4f, modifier = Modifier.width(150.dp))
                    }
                    Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("页边距 ${"%.0f".format(prefs.novelMargin)}", modifier = Modifier.weight(1f), color = colors.onSurface, style = MiuixTheme.textStyles.body2)
                        ParkSlider(value = prefs.novelMargin, onValueChange = { prefs.changeNovelMargin(it) }, valueRange = 8f..48f, modifier = Modifier.width(150.dp))
                    }
                    Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("段间距 ${"%.0f".format(prefs.novelParagraphGap)}", modifier = Modifier.weight(1f), color = colors.onSurface, style = MiuixTheme.textStyles.body2)
                        ParkSlider(value = prefs.novelParagraphGap, onValueChange = { prefs.changeNovelParagraphGap(it) }, valueRange = 0f..36f, modifier = Modifier.width(150.dp))
                    }
                    Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("亮度遮罩 ${"%.0f".format(prefs.novelDim * 100)}%", modifier = Modifier.weight(1f), color = colors.onSurface, style = MiuixTheme.textStyles.body2)
                        ParkSlider(value = prefs.novelDim, onValueChange = { prefs.changeNovelDim(it) }, valueRange = 0f..0.7f, modifier = Modifier.width(150.dp))
                    }
                    ParkSwitchRow(
                        "亮度跟随系统",
                        if (prefs.novelBrightness < 0f) "使用系统亮度" else "当前亮度 ${(prefs.novelBrightness * 100).toInt()}%",
                        prefs.novelBrightness >= 0f,
                    ) { on -> prefs.changeNovelBrightness(if (on) 0.5f else -1f) }
                    if (prefs.novelBrightness >= 0f) {
                        Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("屏幕亮度 ${(prefs.novelBrightness * 100).toInt()}%", modifier = Modifier.weight(1f), color = colors.onSurface, style = MiuixTheme.textStyles.body2)
                            ParkSlider(value = prefs.novelBrightness, onValueChange = { prefs.changeNovelBrightness(it) }, valueRange = 0f..1f, modifier = Modifier.width(150.dp))
                        }
                    }
                    Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("朗读速度 ${"%.1f".format(prefs.novelSpeechRate)}", modifier = Modifier.weight(1f), color = colors.onSurface, style = MiuixTheme.textStyles.body2)
                        ParkSlider(value = prefs.novelSpeechRate, onValueChange = { prefs.changeNovelSpeechRate(it) }, valueRange = 0.2f..0.8f, modifier = Modifier.width(150.dp))
                    }
                    ParkSwitchRow("粗体", null, prefs.novelBold) { prefs.changeNovelBold(it) }
                    ParkSwitchRow("两端对齐", null, prefs.novelJustify) { prefs.changeNovelJustify(it) }
                    ParkSwitchRow("首行缩进", "无译文时对段落首行缩进", prefs.novelIndent) { prefs.changeNovelIndent(it) }
                    ParkSwitchRow("显示阅读状态", null, prefs.novelShowStatus) { prefs.changeNovelShowStatus(it) }
                    ParkSwitchRow("保持屏幕常亮", null, prefs.novelKeepScreenOn) { prefs.changeNovelKeepScreenOn(it) }
                    ParkSwitchRow("点击翻页", null, prefs.novelTapToPage) { prefs.changeNovelTapToPage(it) }
                    ParkSwitchRow("翻页动画", null, prefs.novelAnimate) { prefs.changeNovelAnimate(it) }
                    Text("屏幕方向", modifier = Modifier.padding(top = 8.dp), color = colors.onSurface, style = MiuixTheme.textStyles.body1)
                    Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ParkChip("自动", prefs.novelOrientation == "auto") { prefs.changeNovelOrientation("auto") }
                        ParkChip("竖屏", prefs.novelOrientation == "portrait") { prefs.changeNovelOrientation("portrait") }
                        ParkChip("横屏", prefs.novelOrientation == "landscape") { prefs.changeNovelOrientation("landscape") }
                    }
                    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ParkButton(if (offlineBusy) "离线中…" else "整本离线", {
                            if (!offlineBusy && chapters.isNotEmpty()) {
                                offlineBusy = true; offlineMessage = null
                                scope.launch {
                                    try {
                                        val detail = JSONObject().apply {
                                            put("id", work.id); put("title", work.title)
                                            put("contentDomain", work.category.ifBlank { "novel" })
                                            put("chapters", JSONArray().apply {
                                                chapters.forEach { ch ->
                                                    put(JSONObject().put("id", ch.id).put("title", ch.title))
                                                }
                                            })
                                        }
                                        offlineMessage = ParkWorkDownload.downloadWork(
                                            runtime, work, detail.toString(),
                                            ParkWorkDownload.downloadDirectory(context),
                                        )
                                    } catch (cancel: CancellationException) {
                                        throw cancel
                                    } catch (t: Throwable) {
                                        offlineMessage = "整本离线失败：${t.message ?: sourceErrorText(t)}"
                                    } finally {
                                        offlineBusy = false
                                    }
                                }
                            }
                        }, Modifier.height(38.dp), enabled = !offlineBusy && chapters.isNotEmpty(), primary = false)
                        ParkButton("添加书签", { addBookmark() }, Modifier.height(38.dp), enabled = !notesBusy, primary = false)
                    }
                    offlineMessage?.let {
                        Text(it, modifier = Modifier.padding(top = 4.dp), color = colors.primary, style = MiuixTheme.textStyles.footnote1)
                    }
                    if (chapters.size > 1) {
                        Text("章节", modifier = Modifier.padding(top = 12.dp), color = colors.onSurface, style = MiuixTheme.textStyles.body1)
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            chapters.take(100).forEach { chapter ->
                                ParkChip(chapter.title, chapter.id == activeChapter) {
                                    activeChapter = chapter.id
                                    lastSavedPage = -1
                                    settingsOpen = false
                                }
                            }
                        }
                    }
                }
            }
        }
        ParkBottomSheet(
            notesOpen,
            {
                notesOpen = false
                editingNote = null
                noteDraft = ""
                noteError = null
            },
            title = "小说笔记（${notes.size}）",
        ) {
            if (notesOpen) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    val chapterLabel = chapters.firstOrNull { it.id == activeChapter }?.title ?: activeChapter
                    Text(
                        "当前章节：$chapterLabel · 位置 ${currentNoteOffset()} 字符（添加时记录当前位置与摘录，保存在 Rust 小说笔记中）",
                        color = colors.onSurfaceVariantSummary,
                        style = MiuixTheme.textStyles.footnote2,
                    )
                    ParkTextField(
                        noteDraft, { noteDraft = it; noteError = null },
                        Modifier.padding(top = 6.dp),
                        label = if (editingNote != null) "编辑笔记" else "在当前阅读位置添加笔记",
                        singleLine = false, maxLines = 5,
                    )
                    noteError?.let {
                        Text(it, modifier = Modifier.padding(top = 4.dp), color = colors.error, style = MiuixTheme.textStyles.footnote1)
                    }
                    Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ParkButton(
                            if (notesBusy) "保存中…" else if (editingNote != null) "保存修改" else "添加笔记",
                            { writeNovelNote(editingNote, remove = false) },
                            Modifier.height(40.dp), enabled = !notesBusy && noteDraft.isNotBlank(),
                        )
                        if (editingNote != null) {
                            ParkButton("取消编辑", {
                                editingNote = null; noteDraft = ""; noteError = null
                            }, Modifier.height(40.dp), primary = false)
                        }
                        ParkTextButton("刷新", { reloadNovelNotes() }, enabled = !notesBusy)
                    }
                    if (notes.isEmpty()) {
                        Text(
                            "还没有笔记。阅读到想记录的位置时，在上方输入内容并添加。",
                            modifier = Modifier.padding(top = 10.dp),
                            color = colors.onSurfaceVariantSummary,
                            style = MiuixTheme.textStyles.footnote1,
                        )
                    } else {
                        notes.sortedByDescending { it.time }.forEach { note ->
                            Column(
                                Modifier.fillMaxWidth().padding(top = 8.dp)
                                    .clip(RoundedCornerShape(12.dp)).background(colors.surfaceContainer)
                                    .padding(10.dp),
                            ) {
                                val noteChapter = chapters.firstOrNull { it.id == note.chapterId }?.title ?: note.chapterId
                                Text(
                                    "$noteChapter · 偏移 ${note.offset} · ${formatTime(note.time)}",
                                    color = colors.primary,
                                    style = MiuixTheme.textStyles.footnote2,
                                )
                                if (note.quote.isNotBlank()) {
                                    Text(
                                        "“${note.quote.take(80)}”",
                                        modifier = Modifier.padding(top = 3.dp),
                                        color = colors.onSurfaceVariantSummary,
                                        style = MiuixTheme.textStyles.footnote2,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Text(note.note, modifier = Modifier.padding(top = 4.dp), color = colors.onSurface, style = MiuixTheme.textStyles.body2)
                                Row(Modifier.padding(top = 2.dp)) {
                                    ParkTextButton("编辑", {
                                        editingNote = note
                                        noteDraft = note.note
                                        noteError = null
                                    }, enabled = !notesBusy)
                                    ParkTextButton("删除", { writeNovelNote(note, remove = true) }, color = colors.error, enabled = !notesBusy)
                                }
                            }
                        }
                    }
                }
            }
        }
        ParkBottomSheet(lookupOpen, { lookupOpen = false }, title = "词典查词 / 翻译") {
            if (lookupOpen) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        "目标语言：${translationLocaleLabels[prefs.novelTranslateLocale] ?: prefs.novelTranslateLocale} · 引擎：${if (prefs.novelTranslateEngine == "custom") "自定义 OpenAI 兼容" else "内置"}（在小说设置中修改）",
                        color = colors.onSurfaceVariantSummary,
                        style = MiuixTheme.textStyles.footnote1,
                    )
                    ParkTextField(
                        lookupText,
                        { lookupText = it.take(1000); lookupError = null },
                        Modifier.padding(top = 6.dp),
                        label = "单词 / 短语 / 句子（最多 1000 字符）",
                        singleLine = false,
                        maxLines = 4,
                        enabled = !lookupBusy,
                    )
                    lookupError?.let {
                        Text(it, modifier = Modifier.padding(top = 4.dp), color = colors.error, style = MiuixTheme.textStyles.footnote1)
                    }
                    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ParkButton(
                            if (lookupBusy) "查询中…" else "查词 / 翻译",
                            {
                                if (!lookupBusy && lookupText.isNotBlank()) {
                                    lookupBusy = true
                                    lookupError = null
                                    lookupResult = null
                                    val target = prefs.novelTranslateLocale
                                    val query = lookupText.trim()
                                    scope.launch {
                                        try {
                                            val result = withContext(Dispatchers.IO) {
                                                prefs.configureTranslator(runtime)
                                                runtime.withRequest { req ->
                                                    runtime.source.translateText(query, target, req)
                                                }
                                            }
                                            lookupResult = result
                                        } catch (cancel: CancellationException) {
                                            throw cancel
                                        } catch (t: Throwable) {
                                            lookupError = "查询失败：${t.message ?: sourceErrorText(t)}"
                                        } finally {
                                            lookupBusy = false
                                        }
                                    }
                                }
                            },
                            Modifier.height(40.dp),
                            enabled = !lookupBusy && lookupText.isNotBlank(),
                        )
                        ParkButton(
                            if (translatingAll) "翻译中 $translateProgress" else "整章翻译并缓存",
                            { translateWholeChapter() },
                            Modifier.height(40.dp),
                            enabled = !translatingAll && document != null && !lookupBusy,
                            primary = false,
                        )
                        ParkButton("关闭", { lookupOpen = false }, Modifier.height(40.dp), primary = false)
                    }
                    translateProgress.takeIf { it.isNotBlank() }?.let {
                        Text(it, modifier = Modifier.padding(top = 4.dp), color = colors.primary, style = MiuixTheme.textStyles.footnote1)
                    }
                    translateError?.let {
                        Text(it, modifier = Modifier.padding(top = 4.dp), color = colors.error, style = MiuixTheme.textStyles.footnote1)
                    }
                    if (!prefs.novelTranslation) {
                        Text(
                            "当前未开启小说内联译文；查词/翻译仍可使用，章节内联译文需在设置中打开「内联译文」。",
                            modifier = Modifier.padding(top = 6.dp),
                            color = colors.onSurfaceVariantSummary,
                            style = MiuixTheme.textStyles.footnote2,
                        )
                    }
                    lookupResult?.let { result ->
                        Text(
                            "译词 / 译文",
                            modifier = Modifier.padding(top = 10.dp),
                            color = colors.onSurface,
                            style = MiuixTheme.textStyles.body2,
                        )
                        Text(
                            result,
                            modifier = Modifier.padding(top = 4.dp).fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                .background(colors.surfaceContainer).padding(10.dp),
                            color = colors.onSurface,
                            style = MiuixTheme.textStyles.body2,
                        )
                        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ParkTextButton("填入笔记", {
                                noteDraft = (noteDraft + "\n" + result).trim()
                                lookupOpen = false
                                notesOpen = true
                            })
                            ParkTextButton("关闭", { lookupOpen = false }, color = colors.onSurfaceVariantSummary)
                        }
                    }
                }
            }
        }
    }
}

private fun novelNoteError(t: Throwable): String = when (t) {
    is uniffi.park_ffi.StorageException.Conflict -> "笔记已被其他修改更新，已重新加载，请再试"
    is uniffi.park_ffi.StorageException.InvalidProgress -> "笔记参数无效"
    else -> sourceErrorText(t)
}

@Composable
private fun RockerRow(label: String, value: String, onMinus: () -> Unit, onPlus: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, modifier = Modifier.weight(1f), color = MiuixTheme.colorScheme.onSurface, style = MiuixTheme.textStyles.body1)
        ParkChip("−", false) { onMinus() }
        Text(value, modifier = Modifier.padding(horizontal = 8.dp), color = MiuixTheme.colorScheme.onSurface, style = MiuixTheme.textStyles.body2)
        ParkChip("+", false) { onPlus() }
    }
}


@Composable
fun VoiceScreen(
    runtime: LeeParkRuntime,
    db: ParkDb,
    prefs: ParkPrefs,
    screen: ParkScreen.Voice,
    onBack: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    var currentWork by remember(screen.work, screen.source) { mutableStateOf(screen.work) }
    Box(Modifier.fillMaxSize().background(colors.background)) {
        if (currentWork == null) {
            VoiceDirectoryScreen(runtime, prefs, onBack) { currentWork = it }
        } else {
            VoicePlayerScreen(runtime, db, prefs, currentWork!!, onBack = {
                if (screen.work == null) currentWork = null else onBack()
            })
        }
    }
}

@Composable
private fun VoiceDirectoryScreen(
    runtime: LeeParkRuntime,
    prefs: ParkPrefs,
    onBack: () -> Unit,
    onOpenWork: (ParkWork) -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val context = LocalContext.current
    var sources by remember { mutableStateOf<List<SourceSite>>(emptyList()) }
    var selected by remember { mutableStateOf<String?>(null) }
    var items by remember { mutableStateOf<List<ParkWork>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    var formFilter by remember { mutableStateOf("all") }
    var languageFilter by remember { mutableStateOf("all") }
    var formOptions by remember { mutableStateOf(listOf("all", "audioOnly", "videoOnly", "mixed", "unknown")) }
    var languageOptions by remember { mutableStateOf(listOf("all", "chineseSpoken", "chineseSubtitled", "foreignOriginal", "unknown")) }

    LaunchedEffect(retry) {
        try {
            sources = withContext(Dispatchers.IO) {
                SourceSite.parseArray(runtime.discoverySourcesJson()).filter {
                    it.enabled && !it.unavailable && (it.category == "asmr" || it.type == "voice")
                }
            }
            if (selected == null) selected = sources.firstOrNull()?.key
            if (sources.isEmpty()) { loading = false; error = "没有可用的音声站点" }
        } catch (t: Throwable) {
            error = sourceErrorText(t)
            loading = false
        }
    }
    LaunchedEffect(selected, retry) {
        val key = selected ?: return@LaunchedEffect
        loading = true
        error = null
        try {
            items = withContext(Dispatchers.IO) {
                val manifest = runCatching { JSONObject(runtime.sourceManifestJson(key)) }.getOrDefault(JSONObject())
                val feed = manifest.optString("defaultFeed").ifBlank {
                    manifest.optJSONArray("feeds")?.optJSONObject(0)?.optString("key").orEmpty()
                }.ifBlank { "browse" }
                val option = JSONObject().apply {
                    put("page", 1); put("cursor", JSONObject.NULL)
                    put("options", JSONObject()); put("common", JSONObject())
                }
                val response = runtime.browse(key, BrowseMethod.FEED, JSONArray().put(feed).put(option).toString())
                parseBrowseItems(key, response.content.orEmpty())
            }
        } catch (t: Throwable) {
            error = sourceErrorText(t)
        } finally {
            loading = false
        }
    }

    ParkPage("音声", onBack = onBack) {
        Column(Modifier.fillMaxSize()) {
            if (sources.isNotEmpty()) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    sources.forEach { site -> ParkChip(site.name, selected == site.key) { selected = site.key } }
                }
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val labels = mapOf(
                    "all" to "全部", "audioOnly" to "纯音频", "videoOnly" to "带视频", "mixed" to "音画混合", "unknown" to "未标注",
                )
                formOptions.forEach { value ->
                    ParkChip(labels[value] ?: value, formFilter == value) { formFilter = value }
                }
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val labels = mapOf(
                    "all" to "全部语言", "chineseSpoken" to "中文配音", "chineseSubtitled" to "中文字幕", "foreignOriginal" to "外语原版", "unknown" to "未标注",
                )
                languageOptions.forEach { value ->
                    ParkChip(labels[value] ?: value, languageFilter == value) { languageFilter = value }
                }
            }
            Text(
                "依据站点提供的标签筛选，未标注的作品可单独查看。目录层级：站点 → 作品 → 轨道（章节） / 字幕轨（详情页的 voiceSubtitles 声明）；播放页内可切换轨道与字幕。",
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                color = colors.onSurfaceVariantSummary,
                style = MiuixTheme.textStyles.footnote1,
            )
            val shownItems = remember(items, formFilter, languageFilter) {
                items.filter { work ->
                    val raw = runCatching { JSONObject(work.rawJson) }.getOrDefault(JSONObject())
                    VoiceWorkFilterLogic.included(raw, formFilter, languageFilter)
                }
            }
            when {
                loading -> ParkLoading("正在加载音声目录…")
                error != null -> ParkError(error ?: "", onRetry = { retry++ })
                items.isEmpty() -> ParkEmpty("这个站点暂时没有音声作品")
                shownItems.isEmpty() -> ParkEmpty("当前筛选条件下没有匹配的音声作品")
                else -> LazyColumn(
                    Modifier.fillMaxSize().navigationBarsPadding(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listItems(shownItems, key = { "${it.source}:${it.id}" }) { work ->
                        ParkCard(onClick = { onOpenWork(work) }) {
                            Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                ParkCover(work.cover, Modifier.size(width = 64.dp, height = 64.dp).clip(RoundedCornerShape(12.dp)), work.title)
                                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                    Text(work.title, color = colors.onSurface, style = MiuixTheme.textStyles.body1, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    val raw = remember(work.rawJson) { runCatching { JSONObject(work.rawJson) }.getOrDefault(JSONObject()) }
                                    val labels = listOfNotNull(
                                        VoiceWorkFilterLogic.formLabel(VoiceWorkFilterLogic.form(raw)),
                                        VoiceWorkFilterLogic.languageLabel(VoiceWorkFilterLogic.language(raw)),
                                    )
                                    if (labels.isNotEmpty()) {
                                        Text(labels.joinToString(" · "), modifier = Modifier.padding(top = 2.dp), color = colors.primary, style = MiuixTheme.textStyles.footnote2, maxLines = 1)
                                    }
                                    Text(
                                        work.summary.ifBlank { work.source }.take(80),
                                        modifier = Modifier.padding(top = 3.dp),
                                        color = colors.onSurfaceVariantSummary,
                                        style = MiuixTheme.textStyles.footnote1,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                ParkIcon("play", colors.primary, Modifier.size(22.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VoicePlayerScreen(
    runtime: LeeParkRuntime,
    db: ParkDb,
    prefs: ParkPrefs,
    work: ParkWork,
    onBack: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tracks by remember(work.source, work.id) { mutableStateOf<List<ParkChapter>>(emptyList()) }
    var detail by remember(work.source, work.id) { mutableStateOf<JSONObject?>(null) }
    var activeTrack by remember(work.source, work.id) { mutableStateOf("") }
    var url by remember { mutableStateOf<String?>(null) }
    var session by remember { mutableStateOf<PlaybackSession?>(null) }
    var offlineRequest by remember { mutableStateOf<Request?>(null) }
    var lines by remember { mutableStateOf<VideoLines?>(null) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    var playing by remember { mutableStateOf(false) }
    var position by remember { mutableStateOf(0L) }
    var duration by remember { mutableStateOf(0L) }
    var cues by remember { mutableStateOf<List<VoiceCue>>(emptyList()) }
    var subtitleChoice by remember(activeTrack) { mutableIntStateOf(-1) }
    var subtitleLoading by remember { mutableStateOf(false) }
    var subtitleError by remember { mutableStateOf<String?>(null) }
    var listOpen by remember { mutableStateOf(false) }
    var autoNext by remember { mutableStateOf(true) }
    var joined by remember { mutableStateOf(false) }
    var sequenceOpen by remember { mutableStateOf(false) }
    var pendingSeekMs by remember { mutableStateOf(0L) }
    val trackDurations = remember { androidx.compose.runtime.mutableStateMapOf<String, Long>() }
    var backgroundEnabled by remember { mutableStateOf(prefs.voiceBackground) }
    val player = remember { ExoPlayer.Builder(context).build() }
    val sessionId = "leepark-voice-${work.source}-${work.id}"

    val rawWork = remember(work.source, work.id, work.rawJson) { runCatching { JSONObject(work.rawJson) }.getOrDefault(JSONObject()) }
    val subtitleIds = remember(detail, rawWork, activeTrack) {
        val sourceObj = detail?.optJSONObject("voiceSubtitles") ?: rawWork.optJSONObject("voiceSubtitles")
        val array = sourceObj?.optJSONArray(activeTrack) ?: JSONArray()
        (0 until array.length()).mapNotNull { array.optString(it).takeIf { id -> id.isNotBlank() } }
    }
    var activeSubtitleIds by remember(work.source, work.id) { mutableStateOf<List<String>>(emptyList()) }
    val effectiveSubtitleIds = activeSubtitleIds.ifEmpty { subtitleIds }
    var folderNodes by remember(work.source, work.id) { mutableStateOf<Map<String, JSONObject>>(emptyMap()) }
    var folderStack by remember(work.source, work.id) { mutableStateOf<List<JSONObject>>(emptyList()) }
    var folderEntries by remember(work.source, work.id) { mutableStateOf<List<JSONObject>>(emptyList()) }
    var folderPage by remember(work.source, work.id) { mutableIntStateOf(1) }
    var folderHasNext by remember(work.source, work.id) { mutableStateOf(false) }
    var folderLoading by remember { mutableStateOf(false) }
    var folderError by remember { mutableStateOf<String?>(null) }
    var folderRetry by remember { mutableIntStateOf(0) }
    var offlineIds by remember(work.source, work.id) { mutableStateOf<Set<String>>(emptySet()) }
    var offlineNote by remember { mutableStateOf<String?>(null) }
    var offlineBusy by remember { mutableStateOf(false) }
    var offlineRev by remember { mutableIntStateOf(0) }

    fun releaseRoute() {
        runCatching { session?.revoke(); session?.close() }
        runCatching { lines?.close() }
        runCatching { offlineRequest?.close() }
        session = null; lines = null; offlineRequest = null
    }

    DisposableEffect(player) {
        onDispose {
            runCatching { VoicePlaybackService.stop(context, sessionId) }
            runCatching { player.release() }
            releaseRoute()
        }
    }

    LaunchedEffect(work.source, work.id, retry) {
        tracks = resolveChapters(runtime, db, work)
        if (tracks.isEmpty()) tracks = listOf(ParkChapter("_", "单篇", 0, false, 0, 0, 0, 0))
        tracks.forEach { ch -> if (ch.duration > 0) trackDurations[ch.id] = ch.duration * 1000L }
        detail = withContext(Dispatchers.IO) {
            runCatching {
                JSONObject(runtime.browse(work.source, BrowseMethod.DETAIL, JSONArray().put(work.id).toString()).content.orEmpty())
            }.getOrNull()
        }
        if (activeTrack.isBlank()) activeTrack = tracks.firstOrNull { !it.read }?.id ?: tracks.first().id
    }

    LaunchedEffect(detail) {
        val chapters = detail?.optJSONArray("chapters") ?: return@LaunchedEffect
        for (i in 0 until chapters.length()) {
            val c = chapters.optJSONObject(i) ?: continue
            val id = c.optString("id")
            val dur = c.optLong("duration", 0L)
            if (id.isNotBlank() && dur > 0L) trackDurations[id] = dur * 1000L
        }
    }
    LaunchedEffect(activeTrack, detail) {
        activeSubtitleIds = emptyList()
    }

    // 多级目录：优先 detail.voiceRoot；有完整 children 时本地展示，否则按页调用 VOICE_DIRECTORY 浏览。
    LaunchedEffect(detail, folderStack, folderNodes, folderPage, folderRetry) {
        val detailObj = detail ?: return@LaunchedEffect
        val folder = folderStack.lastOrNull()?.let { node -> folderNodes[node.optString("id")] ?: node }
            ?: detailObj.optJSONObject("voiceRoot")?.takeIf { it.optString("type") == "directory" }
        folderLoading = true
        folderError = null
        try {
            if (folder == null) {
                val chapters = detailObj.optJSONArray("chapters")?.let { arr ->
                    (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
                }.orEmpty().ifEmpty {
                    listOf(JSONObject().put("id", detailObj.optString("singleChapterId").ifBlank { "_" }).put("title", work.title))
                }
                val kinds = detailObj.optJSONObject("voiceTrackKinds")
                val subtitlesObj = detailObj.optJSONObject("voiceSubtitles")
                val playable = chapters.map { c ->
                    val id = c.optString("id")
                    val kind = kinds?.optString(id)?.takeIf { it == "video" || it == "audio" }
                        ?: if (detailObj.optString("voiceMediaForm") == "videoOnly") "video" else "audio"
                    JSONObject().put("id", id).put("name", c.optString("title").ifBlank { id })
                        .put("type", kind).put("subtitleIds", subtitlesObj?.optJSONArray(id) ?: JSONArray())
                }
                val subtitleRows = playable.flatMap { row ->
                    val arr = row.optJSONArray("subtitleIds")
                    (0 until (arr?.length() ?: 0)).mapNotNull { arr?.optString(it)?.takeIf { id -> id.isNotBlank() } }
                }.distinct().map { id -> JSONObject().put("id", id).put("name", id).put("type", "subtitle") }
                folderEntries = playable + subtitleRows
                folderHasNext = false
            } else {
                val complete = folder.has("children") && folder.optBoolean("childrenComplete", true)
                if (complete) {
                    folderEntries = folder.optJSONArray("children")?.let { arr ->
                        (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
                    }.orEmpty()
                    folderHasNext = false
                } else {
                    val page = folderPage.coerceAtLeast(1)
                    val args = JSONArray().put(work.id).put(folder.optString("id")).put(JSONObject().put("page", page))
                    val content = withContext(Dispatchers.IO) {
                        runtime.browse(work.source, BrowseMethod.VOICE_DIRECTORY, args.toString()).content.orEmpty()
                    }
                    val value = JSONObject(content)
                    val rows = value.optJSONArray("items")?.let { arr ->
                        (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
                    }.orEmpty()
                    if (page <= 1) folderEntries = rows else {
                        val existing = LinkedHashMap<String, JSONObject>()
                        folderEntries.forEach { existing.putIfAbsent(it.optString("id"), it) }
                        rows.forEach { existing.putIfAbsent(it.optString("id"), it) }
                        folderEntries = existing.values.toList()
                    }
                    folderHasNext = value.optBoolean("hasNext", false)
                }
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (t: Throwable) {
            folderError = sourceErrorText(t)
        } finally {
            folderLoading = false
        }
    }

    // 刷新离线命中集合：整作品 key "_"、根目录 id、当前目录 id、当前章节 id。
    LaunchedEffect(offlineRev, folderStack, detail, activeTrack) {
        val keys = buildList {
            add("_")
            detail?.optJSONObject("voiceRoot")?.optString("id")?.takeIf { it.isNotBlank() }?.let(::add)
            folderStack.forEach { it.optString("id").takeIf { id -> id.isNotBlank() }?.let(::add) }
            activeTrack.takeIf { it.isNotBlank() }?.let(::add)
        }.distinct()
        offlineIds = withContext(Dispatchers.IO) {
            val out = HashSet<String>()
            for (key in keys) {
                runCatching { runtime.store.offlineBundle(ChapterKey(work.source, work.id, key)) }
                    .getOrNull()?.entries?.forEach { out.add(it.id) }
            }
            out
        }
    }

    LaunchedEffect(activeTrack, retry) {
        if (activeTrack.isBlank()) return@LaunchedEffect
        loading = true
        error = null
        url = null
        playing = false
        runCatching { player.stop() }
        releaseRoute()
        cues = emptyList(); subtitleChoice = -1; subtitleError = null
        try {
            val key = ChapterKey(work.source, work.id, activeTrack)
            // 离线优先：已下载的音声使用 Rust 离线路由，不再访问站点。
            val offlineReq = Request()
            var offlineSession: PlaybackSession? = null
            var offlineLines: VideoLines? = null
            var targetUrl: String? = null
            val offline = runCatching {
                withContext(Dispatchers.IO) { runtime.store.offlineVideo(key, offlineReq) }
            }.getOrNull()
            if (offline != null) {
                offlineSession = offline
                targetUrl = offline.localUrl()
                offlineRequest = offlineReq
            } else {
                runCatching { offlineReq.close() }
                val loaded = withContext(Dispatchers.IO) {
                    val freshLines = runtime.videoLines(work.source, work.id, activeTrack)
                    val opts = freshLines.options()
                    if (opts.isEmpty()) throw IllegalStateException("没有可用的音声地址")
                    val index = opts.indexOfFirst { it.preferred }.coerceAtLeast(0)
                    val route = runtime.withRequest { req -> freshLines.play(index, req) }
                    Triple(freshLines, route, route.localUrl())
                }
                offlineLines = loaded.first
                offlineSession = loaded.second
                targetUrl = loaded.third
            }
            lines = offlineLines
            session = offlineSession
            url = targetUrl
            player.setMediaItem(MediaItem.fromUri(targetUrl!!))
            player.setPlaybackSpeed(prefs.playbackSpeed)
            player.prepare()
            if (pendingSeekMs > 0) {
                runCatching { player.seekTo(pendingSeekMs) }
                pendingSeekMs = 0L
            }
            player.playWhenReady = true
            if (backgroundEnabled) {
                VoicePlaybackService.start(
                    context, sessionId, work.title, "播放", "暂停", { },
                ) { action ->
                    when (action) {
                        "play" -> player.play()
                        "pause" -> player.pause()
                        "stop" -> player.pause()
                    }
                }
            }
        } catch (t: Throwable) {
            error = sourceErrorText(t)
        } finally {
            loading = false
        }
    }

    // 多字幕轨：详情 JSON 的 voiceSubtitles[trackId] 列出字幕节点 id，逐个向 Rust voiceSubtitles 解析。
    LaunchedEffect(activeTrack, subtitleChoice, effectiveSubtitleIds, offlineRev) {
        cues = emptyList()
        subtitleError = null
        val index = subtitleChoice
        if (index < 0 || index >= effectiveSubtitleIds.size) return@LaunchedEffect
        subtitleLoading = true
        try {
            val subId = effectiveSubtitleIds[index]
            cues = withContext(Dispatchers.IO) {
                val keys = buildList {
                    add(activeTrack)
                    detail?.optJSONObject("voiceRoot")?.optString("id")?.takeIf { it.isNotBlank() }?.let(::add)
                    folderStack.forEach { it.optString("id").takeIf { id -> id.isNotBlank() }?.let(::add) }
                    add("_")
                }.distinct()
                var cached: List<VoiceCue>? = null
                for (key in keys) {
                    cached = runCatching {
                        runtime.store.offlineSubtitles(ChapterKey(work.source, work.id, key), subId)
                    }.getOrNull()?.takeIf { it.isNotEmpty() }
                    if (cached != null) break
                }
                cached ?: runtime.withRequest { req ->
                    runtime.source.voiceSubtitles(work.source, work.id, subId, req)
                }
            }
            if (cues.isEmpty()) subtitleError = "该字幕轨没有可显示的字幕"
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (t: Throwable) {
            subtitleError = sourceErrorText(t)
        } finally {
            subtitleLoading = false
        }
    }

    LaunchedEffect(url) {
        while (isActive && url != null) {
            playing = player.isPlaying
            position = player.currentPosition.coerceAtLeast(0L)
            val d = player.duration
            duration = if (d > 0) d else 0L
            if (duration > 0) trackDurations[activeTrack] = duration
            runCatching {
                if (backgroundEnabled) VoicePlaybackService.setPlaying(sessionId, playing, true)
            }
            if (player.playbackState == Player.STATE_ENDED && (autoNext || joined)) {
                val index = tracks.indexOfFirst { it.id == activeTrack }
                if (index in 0 until tracks.lastIndex) {
                    activeTrack = tracks[index + 1].id
                    pendingSeekMs = 0L
                }
            }
            delay(500)
        }
    }

    fun attachmentExtension(kind: String): String = when (kind.lowercase()) {
        "subtitle" -> "vtt"
        "audio" -> "audio"
        "video" -> "mp4"
        "image" -> "img"
        "script" -> "txt"
        else -> "bin"
    }

    fun saveAttachment(node: String, kind: String = "") {
        if (node.isBlank()) return
        scope.launch {
            try {
                val bytes = withContext(Dispatchers.IO) {
                    val keys = buildList {
                        add(activeTrack)
                        folderStack.forEach { it.optString("id").takeIf { id -> id.isNotBlank() }?.let(::add) }
                        add("_")
                    }.distinct()
                    var local: ByteArray? = null
                    for (key in keys) {
                        local = runCatching { runtime.store.bundleFile(ChapterKey(work.source, work.id, key), node) }
                            .getOrNull()?.let { asset -> runCatching { java.io.File(asset.path).readBytes() }.getOrNull() }
                        if (local != null) break
                    }
                    local ?: runtime.withRequest { req -> runtime.source.voiceAttachment(work.source, work.id, node, req) }
                }
                val dir = java.io.File(context.getExternalFilesDir(null) ?: context.filesDir, "downloads").apply { mkdirs() }
                val safe = work.id.take(32).replace(Regex("[^A-Za-z0-9._-]"), "_")
                val suffix = node.takeLast(24).replace(Regex("[^A-Za-z0-9._-]"), "_")
                val ext = attachmentExtension(kind)
                val file = java.io.File(dir, "leepark-voice-$safe-$suffix.$ext")
                withContext(Dispatchers.IO) { file.writeBytes(bytes) }
                Toast.makeText(context, "已保存附件：${file.absolutePath}", Toast.LENGTH_LONG).show()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                Toast.makeText(context, "保存附件失败：${sourceErrorText(t)}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun enqueueOffline(node: JSONObject?) {
        if (offlineBusy) return
        offlineBusy = true
        offlineNote = null
        scope.launch {
            try {
                val payload = node?.let { n ->
                    JSONObject().apply {
                        val id = n.optString("id").ifBlank { n.optString("name") }
                        put("id", id)
                        put("name", n.optString("name").ifBlank { id })
                        put("type", n.optString("type").ifBlank { "audio" })
                        n.optJSONArray("subtitleIds")?.takeIf { it.length() > 0 }?.let { put("subtitleIds", it) }
                    }
                }?.toString()
                val domain = detail?.optString("contentDomain")?.ifBlank { "voice" } ?: "voice"
                val book = DownloadBook(
                    work.source, work.id, work.title, "voice", domain,
                    work.cover.takeIf { it.isNotBlank() }, null,
                )
                val downloads = java.io.File(context.getExternalFilesDir(null) ?: context.filesDir, "downloads").apply { mkdirs() }
                val info = withContext(Dispatchers.IO) {
                    runtime.store.enqueueAttachmentBundle(book, payload, null, downloads.path)
                    runCatching {
                        runtime.withRequest { req ->
                            runtime.source.runDownload(runtime.store, work.source, work.id, 3u, 1u, 3u, req)
                        }
                    }
                    runCatching { runtime.store.downloadRowInfo(work.source, work.id) }.getOrNull()
                }
                offlineNote = when {
                    info == null -> "已加入离线队列"
                    info.status == 3 -> "离线完成（${info.completed.size}/${info.total} 轨）"
                    info.error?.isNotBlank() == true -> "离线失败：${info.error}"
                    else -> "离线任务状态 ${info.status}（已完成 ${info.completed.size}/${info.total}）"
                }
                offlineRev++
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                offlineNote = "离线失败：${sourceErrorText(t)}"
            } finally {
                offlineBusy = false
            }
        }
    }

    val speeds = listOf(0.75f, 1f, 1.25f, 1.5f, 2f)
    var mediaFilter by remember { mutableStateOf("all") }
    var languageFilter by remember { mutableStateOf("all") }
    var attachmentPreview by remember { mutableStateOf<VoiceAttachmentPreview?>(null) }

    attachmentPreview?.let { preview ->
        VoiceAttachmentPreviewScreen(
            runtime = runtime,
            work = work,
            preview = preview,
            activeTrack = activeTrack,
            folderStackIds = folderStack.map { it.optString("id") },
            onSave = { saveAttachment(preview.id, preview.type) },
            onBack = { attachmentPreview = null },
        )
        return
    }

    val durationList = tracks.map { ch -> trackDurations[ch.id] ?: (ch.duration * 1000L).coerceAtLeast(0L) }
    val joinedTotal = VoiceTimelineLogic.total(durationList)
    val trackIndex = tracks.indexOfFirst { it.id == activeTrack }.coerceAtLeast(0)
    val joinedPosition = VoiceTimelineLogic.position(trackIndex, position, durationList)
    val timeline = VoiceTimelineLogic.effective(joined, durationList, trackIndex, position, duration)
    val useJoinedTimeline = timeline.joinedActive
    ParkPage(work.title, onBack = onBack, actions = {
        ParkTextButton("离线整轨", { enqueueOffline(folderStack.lastOrNull()?.let { folderNodes[it.optString("id")] ?: it }) }, enabled = !offlineBusy)
        ParkTextButton("目录", { listOpen = true })
        ParkTextButton("序列", { sequenceOpen = true })
    }) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            ParkCover(work.cover, Modifier.size(170.dp).clip(RoundedCornerShape(20.dp)), work.title)
            Spacer(Modifier.height(12.dp))
            Text(work.title, color = colors.onSurface, style = MiuixTheme.textStyles.title3, maxLines = 2, textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis)
            val track = tracks.firstOrNull { it.id == activeTrack }
            Text(
                track?.title.orEmpty() + if (session != null && lines == null) " · 离线播放" else "",
                modifier = Modifier.padding(top = 4.dp),
                color = colors.onSurfaceVariantSummary,
                style = MiuixTheme.textStyles.body2,
                maxLines = 2,
            )
            Spacer(Modifier.height(10.dp))
            // 字幕区
            Box(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(colors.surfaceContainer)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
            ) {
                val cue = cues.firstOrNull { position >= it.startMs && (it.endMs == null || position < it.endMs!!) }
                    ?: cues.lastOrNull { it.startMs <= position }
                Text(
                    when {
                        error != null -> error ?: ""
                        loading -> "正在解析音声地址…"
                        subtitleLoading -> "正在加载字幕…"
                        subtitleError != null -> subtitleError ?: ""
                        subtitleChoice < 0 -> "字幕已关闭（可在下方选择字幕轨）"
                        cue != null -> cue.text
                        cues.isNotEmpty() -> "（此时段无字幕）"
                        else -> "当前字幕轨没有字幕内容"
                    },
                    color = if (error != null) colors.error else colors.onSurface,
                    style = MiuixTheme.textStyles.body2,
                    textAlign = TextAlign.Center,
                )
            }
            Spacer(Modifier.height(8.dp))
            // 字幕轨选择 / 附件导出
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ParkChip("字幕关", subtitleChoice < 0) { subtitleChoice = -1 }
                if (effectiveSubtitleIds.isEmpty()) {
                    ParkChip("无字幕轨", false) {}
                } else {
                    effectiveSubtitleIds.forEachIndexed { index, id ->
                        ParkChip("字幕 ${index + 1}", subtitleChoice == index) {
                            subtitleChoice = if (subtitleChoice == index) -1 else index
                        }
                    }
                }
                ParkChip("保存附件", false) {
                    val node = if (subtitleChoice >= 0) effectiveSubtitleIds.getOrNull(subtitleChoice).orEmpty() else activeTrack
                    val kind = if (subtitleChoice >= 0) "subtitle" else "audio"
                    saveAttachment(node, kind)
                }
            }
            if (effectiveSubtitleIds.size > 1) {
                Text(
                    "当前字幕节点：${effectiveSubtitleIds.getOrNull(subtitleChoice)?.take(40) ?: "未选择"}（共 ${effectiveSubtitleIds.size} 轨）",
                    modifier = Modifier.padding(top = 4.dp),
                    color = colors.onSurfaceVariantSummary,
                    style = MiuixTheme.textStyles.footnote2,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(8.dp))
            ParkProgressBar(
                position = timeline.positionMs,
                duration = timeline.durationMs,
                modifier = Modifier.fillMaxWidth(),
                enabled = url != null && timeline.durationMs > 0,
            ) { fraction ->
                if (timeline.joinedActive && timeline.durationMs > 0) {
                    val target = VoiceTimelineLogic.locate((timeline.durationMs * fraction).toLong(), durationList)
                    val targetTrack = tracks.getOrNull(target.trackIndex)
                    if (targetTrack != null) {
                        if (target.trackIndex == trackIndex) {
                            runCatching { player.seekTo(target.trackOffsetMs) }
                        } else {
                            pendingSeekMs = target.trackOffsetMs
                            activeTrack = targetTrack.id
                        }
                    }
                } else if (duration > 0) {
                    runCatching { player.seekTo((duration * fraction).toLong()) }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    formatDuration(timeline.positionMs) +
                        if (joined) " · ${if (timeline.joinedActive) "拼接播放" else "拼接准备（回到当前轨）"}" else "",
                    color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote2,
                )
                Text(formatDuration(timeline.durationMs), color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote2)
            }
            Spacer(Modifier.height(6.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val index = tracks.indexOfFirst { it.id == activeTrack }
                ParkTextButton("上一首", { if (index > 0) activeTrack = tracks[index - 1].id }, enabled = index > 0)
                Spacer(Modifier.width(10.dp))
                Box(
                    Modifier.size(64.dp).clip(CircleShape).background(colors.primary)
                        .clickable(enabled = url != null) { if (player.isPlaying) player.pause() else player.play() },
                    contentAlignment = Alignment.Center,
                ) { ParkIcon(if (playing) "pause" else "play", Color.White, Modifier.size(30.dp)) }
                Spacer(Modifier.width(10.dp))
                ParkTextButton("下一首", {
                    if (index in 0 until tracks.lastIndex) activeTrack = tracks[index + 1].id
                }, enabled = index in 0 until tracks.lastIndex)
            }
            Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ParkChip("${prefs.playbackSpeed}x 倍速", false) {
                    val next = speeds[(speeds.indexOfFirst { kotlin.math.abs(it - prefs.playbackSpeed) < 0.01f }.coerceAtLeast(0) + 1) % speeds.size]
                    prefs.changePlaybackSpeed(next)
                    player.setPlaybackSpeed(next)
                }
                ParkChip("自动连播", autoNext) { autoNext = !autoNext }
                ParkChip("拼接播放", joined) { joined = !joined }
                ParkChip("序列面板", false) { sequenceOpen = true }
                ParkChip("后台播放", backgroundEnabled) {
                    backgroundEnabled = !backgroundEnabled
                    prefs.changeVoiceBackground(backgroundEnabled)
                    if (!backgroundEnabled) runCatching { VoicePlaybackService.stop(context, sessionId) }
                }
                ParkChip("重试", false) { retry++ }
            }
            offlineNote?.let {
                Text(
                    it, modifier = Modifier.padding(top = 8.dp).fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp)).background(colors.secondaryContainer).padding(8.dp),
                    color = colors.onSecondaryContainer, style = MiuixTheme.textStyles.footnote1,
                )
            }
            Text(
                "音声播放使用 Media3（优先 Rust 离线路由，未下载时走 videoLines/play 本地代理）；后台播放复用 :leepark 的 VoicePlaybackService 前台媒体会话。「目录」支持 detail.voiceRoot / VOICE_DIRECTORY 分页多级目录与节点整轨离线（enqueueAttachmentBundle + runDownload），离线命中优先本地字幕与附件。",
                modifier = Modifier.padding(top = 12.dp),
                color = colors.onSurfaceVariantSummary,
                style = MiuixTheme.textStyles.footnote2,
                textAlign = TextAlign.Center,
            )
        }
        val currentFolder = folderStack.lastOrNull()?.let { node -> folderNodes[node.optString("id")] ?: node }
            ?: detail?.optJSONObject("voiceRoot")?.takeIf { it.optString("type") == "directory" }
        val folderTitle = currentFolder?.optString("name")?.ifBlank { currentFolder.optString("id") } ?: work.title
        val inheritedLanguage = detail?.optString("voiceLanguageStatus")?.takeIf { it.isNotBlank() && it != "unknown" }
        val visibleEntries = remember(folderEntries, mediaFilter, languageFilter, detail) {
            if (mediaFilter == "all" && languageFilter == "all") folderEntries
            else folderEntries.filter { row ->
                VoiceFilterLogic.included(row, folderEntries, mediaFilter, languageFilter, inheritedLanguage)
            }
        }
        ParkBottomSheet(listOpen, { listOpen = false }, title = "目录 · $folderTitle（${visibleEntries.size}/${folderEntries.size}）") {
            if (listOpen) {
                Column(Modifier.fillMaxWidth()) {
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (folderStack.isNotEmpty()) {
                            ParkTextButton("上一级", {
                                folderStack = folderStack.dropLast(1)
                                folderPage = 1
                                folderEntries = emptyList()
                                folderHasNext = false
                            })
                        }
                        ParkTextButton(if (offlineBusy) "离线中…" else "离线整轨", {
                            enqueueOffline(currentFolder)
                        }, enabled = !offlineBusy)
                        ParkTextButton("刷新", { folderRetry++; offlineRev++ })
                    }
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        ParkChip("全部类型", mediaFilter == "all") { mediaFilter = "all" }
                        ParkChip("音频", mediaFilter == "audio") { mediaFilter = "audio" }
                        ParkChip("视频", mediaFilter == "video") { mediaFilter = "video" }
                        ParkChip("音画混合", mediaFilter == "mixed") { mediaFilter = "mixed" }
                    }
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        ParkChip("全部语言", languageFilter == "all") { languageFilter = "all" }
                        ParkChip("中文配音", languageFilter == "chineseSpoken") { languageFilter = "chineseSpoken" }
                        ParkChip("中文字幕", languageFilter == "chineseSubtitled") { languageFilter = "chineseSubtitled" }
                        ParkChip("外语原版", languageFilter == "foreignOriginal") { languageFilter = "foreignOriginal" }
                    }
                    offlineNote?.let {
                        Text(
                            it, modifier = Modifier.padding(top = 4.dp),
                            color = colors.primary, style = MiuixTheme.textStyles.footnote1,
                        )
                    }
                    when {
                        folderLoading -> Text(
                            "正在加载目录…", modifier = Modifier.padding(vertical = 10.dp),
                            color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.body2,
                        )
                        folderError != null -> Column(Modifier.padding(top = 6.dp)) {
                            Text(folderError ?: "", color = colors.error, style = MiuixTheme.textStyles.body2)
                            ParkButton("重试", { folderRetry++ }, Modifier.padding(top = 6.dp).height(40.dp), primary = false)
                        }
                        visibleEntries.isEmpty() -> Text(
                            if (folderEntries.isEmpty()) "当前目录为空" else "当前筛选条件下没有匹配节点",
                            modifier = Modifier.padding(vertical = 10.dp),
                            color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1,
                        )
                        else -> LazyColumn(Modifier.fillMaxWidth().heightIn(max = 400.dp)) {
                            items(visibleEntries.size, key = { "folder:${visibleEntries[it].optString("id")}:$it" }) { idx ->
                                val row = visibleEntries[idx]
                                val id = row.optString("id")
                                val type = row.optString("type").ifBlank { "audio" }
                                val name = row.optString("name").ifBlank { id }
                                val offlineHit = id in offlineIds
                                Row(
                                    Modifier.fillMaxWidth().padding(vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    if (type == "directory") {
                                        Box(Modifier.weight(1f)) {
                                            ParkRow(
                                                title = name,
                                                summary = "目录" + if (offlineHit) " · 已离线" else "",
                                                onClick = {
                                                    folderNodes = folderNodes + (id to row)
                                                    folderStack = folderStack + row
                                                    folderPage = 1
                                                    folderEntries = emptyList()
                                                    folderHasNext = false
                                                },
                                                trailing = { ParkIcon("chevron", colors.onSurfaceVariantSummary, Modifier.size(18.dp)) },
                                            )
                                        }
                                        ParkTextButton(if (offlineBusy) "…" else "离线", { enqueueOffline(row) }, enabled = !offlineBusy)
                                    } else {
                                        val label = when (type) {
                                            "audio" -> "音频"
                                            "video" -> "视频"
                                            "subtitle" -> "字幕"
                                            "image" -> "图片"
                                            "script" -> "文本"
                                            else -> type
                                        }
                                        val langLabel = if (type == "audio" || type == "video") {
                                            VoiceFilterLogic.languageLabel(
                                                VoiceFilterLogic.trackLanguage(row, folderEntries, inheritedLanguage)
                                            )
                                        } else null
                                        Box(Modifier.weight(1f)) {
                                            ParkRow(
                                                title = name,
                                                summary = label + (langLabel?.let { " · $it" }.orEmpty()) + (if (id == activeTrack) " · 正在播放" else "") + if (offlineHit) " · 已离线" else "",
                                                onClick = {
                                                    when (type) {
                                                        "audio", "video" -> {
                                                            if (tracks.none { it.id == id }) {
                                                                tracks = tracks + ParkChapter(id, name, tracks.size, false, 0, 0, 0, 0)
                                                            }
                                                            val arr = row.optJSONArray("subtitleIds")
                                                            activeSubtitleIds = if (arr != null) (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.isNotBlank() } } else emptyList()
                                                            activeTrack = id
                                                            listOpen = false
                                                        }
                                                        else -> {
                                                            attachmentPreview = VoiceAttachmentPreview(id, name, type)
                                                            listOpen = false
                                                        }
                                                    }
                                                },
                                                trailing = if (id == activeTrack) ({ ParkIcon("play", colors.primary, Modifier.size(18.dp)) }) else null,
                                            )
                                        }
                                        if (type == "audio" || type == "video") {
                                            ParkTextButton("预览", {
                                                attachmentPreview = VoiceAttachmentPreview(id, name, type)
                                                listOpen = false
                                            })
                                        }
                                        ParkTextButton(
                                            when {
                                                offlineHit -> "已离线"
                                                offlineBusy -> "…"
                                                else -> "离线"
                                            },
                                            { enqueueOffline(row) },
                                            enabled = !offlineBusy && !offlineHit,
                                        )
                                    }
                                }
                            }
                            if (folderHasNext) {
                                item("folder-more") {
                                    Box(Modifier.fillMaxWidth().padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
                                        ParkButton("加载更多", { folderPage = folderPage + 1 }, Modifier.width(150.dp).height(40.dp), primary = false)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        ParkBottomSheet(sequenceOpen, { sequenceOpen = false }, title = "播放序列") {
            if (sequenceOpen) {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ParkChip("分集播放", !joined) { joined = false }
                        ParkChip("拼接播放", joined) { joined = true }
                    }
                    Text(
                        if (joinedTotal > 0) "总时长 ${formatDuration(joinedTotal)} · 已播放 ${formatDuration(joinedPosition)}"
                        else "部分轨道时长未知：拼接时进度与时间退回当前轨（${formatDuration(position)} / ${formatDuration(duration)}）",
                        modifier = Modifier.padding(top = 6.dp),
                        color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote2,
                    )
                    tracks.forEachIndexed { idx, ch ->
                        val dur = trackDurations[ch.id] ?: (ch.duration * 1000L)
                        ParkRow(
                            title = ch.title,
                            summary = (if (dur > 0) formatDuration(dur) else "时长未知") + if (ch.id == activeTrack) " · 当前" else "",
                            enabled = ch.id != activeTrack,
                            onClick = {
                                pendingSeekMs = 0L
                                activeTrack = ch.id
                                sequenceOpen = false
                            },
                        )
                    }
                }
            }
        }
    }
}

private data class VoiceAttachmentPreview(val id: String, val name: String, val type: String)

private suspend fun loadVoiceAttachment(
    runtime: LeeParkRuntime,
    work: ParkWork,
    node: String,
    keys: List<String>,
): ByteArray {
    for (key in keys) {
        val asset = runCatching { runtime.store.bundleFile(ChapterKey(work.source, work.id, key), node) }.getOrNull() ?: continue
        val bytes = runCatching { java.io.File(asset.path).readBytes() }.getOrNull() ?: continue
        return bytes
    }
    return runtime.withRequest { req -> runtime.source.voiceAttachment(work.source, work.id, node, req) }
}

@Composable
private fun VoiceAttachmentPreviewScreen(
    runtime: LeeParkRuntime,
    work: ParkWork,
    preview: VoiceAttachmentPreview,
    activeTrack: String,
    folderStackIds: List<String>,
    onSave: () -> Unit,
    onBack: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val context = LocalContext.current
    var loading by remember(preview.id) { mutableStateOf(true) }
    var error by remember(preview.id) { mutableStateOf<String?>(null) }
    var retry by remember(preview.id) { mutableIntStateOf(0) }
    var text by remember(preview.id) { mutableStateOf<String?>(null) }
    var cues by remember(preview.id) { mutableStateOf<List<VoiceCue>>(emptyList()) }
    var bitmap by remember(preview.id) { mutableStateOf<android.graphics.Bitmap?>(null) }
    var mediaFile by remember(preview.id) { mutableStateOf<java.io.File?>(null) }
    var mediaPlayer by remember(preview.id) { mutableStateOf<ExoPlayer?>(null) }
    val keys = remember(activeTrack, folderStackIds) {
        buildList {
            activeTrack.takeIf { it.isNotBlank() }?.let(::add)
            folderStackIds.forEach { it.takeIf { id -> id.isNotBlank() }?.let(::add) }
            add("_")
        }.distinct()
    }
    LaunchedEffect(preview.id, retry) {
        loading = true; error = null; text = null; cues = emptyList(); bitmap = null
        runCatching { mediaPlayer?.stop(); mediaPlayer?.release() }
        mediaPlayer = null; mediaFile = null
        try {
            when (preview.type) {
                "audio", "video" -> {
                    val bytes = withContext(Dispatchers.IO) { loadVoiceAttachment(runtime, work, preview.id, keys) }
                    val dir = java.io.File(context.cacheDir, "leepark_voice_preview").apply { mkdirs() }
                    val safe = preview.id.takeLast(32).replace(Regex("[^A-Za-z0-9._-]"), "_")
                    val file = java.io.File(dir, "preview-$safe.${if (preview.type == "video") "mp4" else "audio"}")
                    withContext(Dispatchers.IO) { file.writeBytes(bytes) }
                    mediaFile = file
                }
                "subtitle" -> {
                    val offline = withContext(Dispatchers.IO) {
                        var found: List<VoiceCue>? = null
                        for (key in keys) {
                            found = runCatching {
                                runtime.store.offlineSubtitles(ChapterKey(work.source, work.id, key), preview.id)
                            }.getOrNull()?.takeIf { it.isNotEmpty() }
                            if (found != null) break
                        }
                        found
                    }
                    if (offline != null) {
                        cues = offline
                    } else {
                        val online = withContext(Dispatchers.IO) {
                            runCatching {
                                runtime.withRequest { req ->
                                    runtime.source.voiceSubtitles(work.source, work.id, preview.id, req)
                                }
                            }.getOrNull()
                        }
                        if (!online.isNullOrEmpty()) cues = online else {
                            val bytes = withContext(Dispatchers.IO) { loadVoiceAttachment(runtime, work, preview.id, keys) }
                            text = bytes.toString(Charsets.UTF_8)
                        }
                    }
                }
                "image" -> {
                    val bytes = withContext(Dispatchers.IO) { loadVoiceAttachment(runtime, work, preview.id, keys) }
                    bitmap = withContext(Dispatchers.Default) {
                        runCatching { android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()
                    }
                    if (bitmap == null) error = "图片解码失败"
                }
                else -> {
                    val bytes = withContext(Dispatchers.IO) { loadVoiceAttachment(runtime, work, preview.id, keys) }
                    text = bytes.toString(Charsets.UTF_8)
                }
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (t: Throwable) {
            error = sourceErrorText(t)
        } finally {
            loading = false
        }
    }
    ParkPage(
        preview.name,
        onBack = onBack,
        actions = {
            ParkTextButton("保存附件", onSave)
        },
    ) {
        when {
            loading -> ParkLoading("正在加载附件…")
            error != null -> ParkError(error ?: "", onRetry = { retry++ })
            mediaFile != null -> VoiceAttachmentMediaPlayer(
                file = mediaFile!!,
                video = preview.type == "video",
                modifier = Modifier.fillMaxSize(),
            )
            bitmap != null -> Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
                Image(
                    bitmap = bitmap!!.asImageBitmap(),
                    contentDescription = preview.name,
                    modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp),
                    contentScale = ContentScale.Fit,
                )
            }
            cues.isNotEmpty() -> LazyColumn(
                Modifier.fillMaxSize().navigationBarsPadding(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(cues.size, key = { "cue:$it" }) { idx ->
                    val cue = cues[idx]
                    Row(Modifier.fillMaxWidth()) {
                        Text(
                            formatDuration(cue.startMs), modifier = Modifier.width(64.dp),
                            color = colors.primary, style = MiuixTheme.textStyles.footnote2,
                        )
                        Text(
                            cue.text, modifier = Modifier.weight(1f),
                            color = colors.onSurface, style = MiuixTheme.textStyles.body2,
                        )
                    }
                }
            }
            else -> LazyColumn(
                Modifier.fillMaxSize().navigationBarsPadding(),
                contentPadding = PaddingValues(16.dp),
            ) {
                item("text") {
                    Text(
                        text?.ifBlank { "（空附件）" } ?: "（无内容）",
                        color = colors.onSurface,
                        style = MiuixTheme.textStyles.body2,
                    )
                }
            }
        }
    }
}

@Composable
private fun VoiceAttachmentMediaPlayer(file: java.io.File, video: Boolean, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val colors = MiuixTheme.colorScheme
    val player = remember(file.path) { ExoPlayer.Builder(context).build() }
    var playing by remember(file.path) { mutableStateOf(true) }
    var position by remember(file.path) { mutableStateOf(0L) }
    var duration by remember(file.path) { mutableStateOf(0L) }
    DisposableEffect(player, file.path) {
        player.setMediaItem(MediaItem.fromUri(android.net.Uri.fromFile(file)))
        player.prepare()
        player.playWhenReady = true
        onDispose { runCatching { player.release() } }
    }
    LaunchedEffect(player, file.path) {
        while (true) {
            playing = player.isPlaying
            position = player.currentPosition.coerceAtLeast(0L)
            duration = player.duration.coerceAtLeast(0L)
            kotlinx.coroutines.delay(400)
        }
    }
    Column(modifier.padding(12.dp)) {
        Box(
            Modifier.fillMaxWidth()
                .then(if (video) Modifier.weight(1f) else Modifier.height(180.dp))
                .background(Color.Black).clip(RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center,
        ) {
            if (video) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx -> SurfaceView(ctx).also { player.setVideoSurfaceView(it) } },
                    update = { player.setVideoSurfaceView(it) },
                )
                Box(Modifier.fillMaxSize().clickable { if (player.isPlaying) player.pause() else player.play() })
            } else {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    ParkIcon(if (playing) "audio" else "play", colors.primary, Modifier.size(56.dp))
                    Text(
                        if (playing) "音频附件播放中" else "已暂停",
                        modifier = Modifier.padding(top = 6.dp),
                        color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1,
                    )
                }
            }
        }
        if (video) Spacer(Modifier.height(8.dp))
        ParkProgressBar(position, duration, Modifier.fillMaxWidth(), enabled = duration > 0) { fraction ->
            if (duration > 0) player.seekTo((duration * fraction).toLong())
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text(formatDuration(position), color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote2)
            ParkButton(if (playing) "暂停" else "播放", {
                if (player.isPlaying) player.pause() else player.play()
            }, Modifier.height(36.dp), primary = false)
            Text(formatDuration(duration), color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote2)
        }
        Text(
            "附件已通过 Rust voiceAttachment / 离线 bundle 读取到应用缓存并内嵌播放（上限 20MB）；不写入作品缓存。",
            modifier = Modifier.padding(top = 4.dp),
            color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote2,
        )
    }
}

private val parkGameVirtualKeys = listOf(
    "←" to android.view.KeyEvent.KEYCODE_DPAD_LEFT,
    "↑" to android.view.KeyEvent.KEYCODE_DPAD_UP,
    "↓" to android.view.KeyEvent.KEYCODE_DPAD_DOWN,
    "→" to android.view.KeyEvent.KEYCODE_DPAD_RIGHT,
    "Z" to android.view.KeyEvent.KEYCODE_Z,
    "X" to android.view.KeyEvent.KEYCODE_X,
    "Ctrl" to android.view.KeyEvent.KEYCODE_CTRL_LEFT,
    "Shift" to android.view.KeyEvent.KEYCODE_SHIFT_LEFT,
    "Alt" to android.view.KeyEvent.KEYCODE_ALT_LEFT,
    "空格" to android.view.KeyEvent.KEYCODE_SPACE,
    "回车" to android.view.KeyEvent.KEYCODE_ENTER,
    "Esc" to android.view.KeyEvent.KEYCODE_ESCAPE,
)

private val parkGameScanCodes = mapOf(
    android.view.KeyEvent.KEYCODE_DPAD_LEFT to 105,
    android.view.KeyEvent.KEYCODE_DPAD_UP to 103,
    android.view.KeyEvent.KEYCODE_DPAD_DOWN to 108,
    android.view.KeyEvent.KEYCODE_DPAD_RIGHT to 106,
    android.view.KeyEvent.KEYCODE_Z to 44,
    android.view.KeyEvent.KEYCODE_X to 45,
    android.view.KeyEvent.KEYCODE_CTRL_LEFT to 29,
    android.view.KeyEvent.KEYCODE_SHIFT_LEFT to 42,
    android.view.KeyEvent.KEYCODE_ALT_LEFT to 56,
    android.view.KeyEvent.KEYCODE_SPACE to 57,
    android.view.KeyEvent.KEYCODE_ENTER to 28,
    android.view.KeyEvent.KEYCODE_ESCAPE to 1,
)

private fun sendParkGameKeyEvent(view: WebView?, keyCode: Int, action: Int) {
    val browser = view ?: return
    val now = android.os.SystemClock.uptimeMillis()
    val scan = parkGameScanCodes[keyCode] ?: 0
    runCatching {
        browser.requestFocus()
        browser.dispatchKeyEvent(
            android.view.KeyEvent(
                now, now, action, keyCode, 0, 0,
                android.view.KeyCharacterMap.VIRTUAL_KEYBOARD, scan, 0, android.view.InputDevice.SOURCE_KEYBOARD,
            )
        )
    }
}

private fun sendParkGameKey(view: WebView?, keyCode: Int) {
    sendParkGameKeyEvent(view, keyCode, android.view.KeyEvent.ACTION_DOWN)
    val now = android.os.SystemClock.uptimeMillis()
    runCatching {
        view?.dispatchKeyEvent(
            android.view.KeyEvent(
                now, now, android.view.KeyEvent.ACTION_UP, keyCode, 0, 0,
                android.view.KeyCharacterMap.VIRTUAL_KEYBOARD, parkGameScanCodes[keyCode] ?: 0, 0, android.view.InputDevice.SOURCE_KEYBOARD,
            )
        )
    }
}

/** 虚拟按键：按下发送 ACTION_DOWN 并保持，抬起/取消才发送 ACTION_UP；每个键独立 pointerInput，支持多指同时按住组合键。 */
@Composable
private fun ParkVirtualGameKey(label: String, keyCode: Int, webView: WebView?) {
    val colors = MiuixTheme.colorScheme
    var pressed by remember { mutableStateOf(false) }
    Box(
        Modifier.size(width = 46.dp, height = 44.dp).clip(RoundedCornerShape(8.dp))
            .background(Color.White.copy(alpha = if (pressed) 0.36f else 0.14f))
            .pointerInput(keyCode) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    pressed = true
                    sendParkGameKeyEvent(webView, keyCode, android.view.KeyEvent.ACTION_DOWN)
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            change.consume()
                            if (!change.pressed) break
                        }
                    } finally {
                        pressed = false
                        sendParkGameKeyEvent(webView, keyCode, android.view.KeyEvent.ACTION_UP)
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) { Text(label, color = Color.White, style = MiuixTheme.textStyles.footnote1, maxLines = 1) }
}

/** Flash/Ruffle 特殊游戏页（移植上游 OnlineGame.kt 的 rufflePage）：加载 ruffle 播放器并自动载入 movie。 */
private fun buildRufflePage(target: OnlineGame): String {
    fun literal(value: String) = JSONObject.quote(value).replace("<", "\\u003c")
    val playerUrl = target.player() ?: return ""
    val movie = target.movie()
    return """<!doctype html><html><head><meta name="viewport" content="width=device-width,initial-scale=1">
        <style>body{margin:0;overflow:hidden;background:black}ruffle-player{display:block;width:100%}</style>
        </head><body><script>
        const config={polyfills:false};
        const gl=document.createElement('canvas').getContext('webgl2');
        if(gl){
            if(gl.getParameter(gl.MAX_VERTEX_UNIFORM_VECTORS)<=256)config.preferredRenderer='webgl';
            gl.getExtension('WEBGL_lose_context')?.loseContext();
        }
        window.RufflePlayer={config};
        const script=document.createElement('script');script.src=${literal(playerUrl)};
        script.onload=()=>{
            const player=window.RufflePlayer.newest().createPlayer();
            const fit=()=>{player.style.height=window.innerHeight+'px';};
            fit();window.addEventListener('resize',fit);
            document.body.appendChild(player);player.load(${literal(movie)});
        };
        document.head.appendChild(script);</script></body></html>"""
}

@Composable
fun GameScreen(runtime: LeeParkRuntime, prefs: ParkPrefs, work: ParkWork, onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = MiuixTheme.colorScheme
    val scope = rememberCoroutineScope()
    var game by remember(work.source, work.id) { mutableStateOf<OnlineGame?>(null) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    var showBar by remember { mutableStateOf(true) }
    var resourceOpen by remember { mutableStateOf(false) }
    var offers by remember { mutableStateOf<uniffi.park_ffi.GameOffers?>(null) }
    var entries by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var entriesLoading by remember { mutableStateOf(false) }
    var entriesError by remember { mutableStateOf<String?>(null) }
    var selectedEntry by remember { mutableStateOf<JSONObject?>(null) }
    var selectedChannel by remember { mutableStateOf<JSONObject?>(null) }
    var resolvedLinks by remember { mutableStateOf<uniffi.park_ffi.GameLinks?>(null) }
    var resolvedDetails by remember { mutableStateOf<String?>(null) }
    var resolveError by remember { mutableStateOf<String?>(null) }
    var resolveLoading by remember { mutableStateOf(false) }
    var actionBusy by remember { mutableStateOf(false) }
    var actionMessage by remember { mutableStateOf<String?>(null) }
    var downloads by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var webReady by remember { mutableStateOf(false) }
    var saveMenu by remember { mutableStateOf(false) }
    var saveBusy by remember { mutableStateOf(false) }
    var saveStatus by remember { mutableStateOf<String?>(null) }
    var pendingSaveImport by remember { mutableStateOf<JSONObject?>(null) }
    var replyConfirm by remember { mutableStateOf<Pair<JSONObject, JSONObject>?>(null) }
    var replyRemember by remember { mutableStateOf(false) }
    var copiedField by remember { mutableStateOf<String?>(null) }
    var showVirtualKeys by remember { mutableStateOf(false) }
    var entriesFromCache by remember { mutableStateOf(false) }
    var versionNotice by remember { mutableStateOf<String?>(null) }
    var cachedResources by remember { mutableStateOf<Map<String, GameResourceCache.Entry>>(emptyMap()) }
    val downloadDir = remember { java.io.File(context.getExternalFilesDir(null) ?: context.filesDir, "downloads").apply { mkdirs() } }
    fun copyGameText(label: String, value: String) {
        if (value.isBlank()) return
        runCatching {
            val cm = context.getSystemService(android.content.ClipboardManager::class.java)
            cm?.setPrimaryClip(android.content.ClipData.newPlainText(label, value))
            copiedField = label
            android.widget.Toast.makeText(context, "已复制$label", android.widget.Toast.LENGTH_SHORT).show()
        }
    }
    fun openGameUrl(url: String) {
        if (!url.startsWith("http://") && !url.startsWith("https://")) return
        runCatching {
            context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure {
            android.widget.Toast.makeText(context, "无法打开链接，请复制后手动打开", android.widget.Toast.LENGTH_SHORT).show()
        }
    }
    val flashHtml = remember(game) {
        val current = game ?: return@remember null
        runCatching {
            if (current.movie().isNotBlank() && !current.player().isNullOrBlank()) buildRufflePage(current).takeIf { it.isNotBlank() } else null
        }.getOrNull()
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { resolvedLinks?.close(); offers?.close(); game?.close() }
        }
    }

    fun refreshDownloads() {
        scope.launch {
            val loaded = withContext(Dispatchers.IO) {
                runCatching { JSONArray(runtime.store.gameDownloads()) }.getOrNull()?.let { arr ->
                    (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
                } ?: emptyList()
            }
            downloads = loaded
        }
    }

    fun gameIdentity(row: JSONObject): List<String> {
        val item = row.optJSONObject("item") ?: JSONObject()
        return listOf(
            item.optString("source").ifBlank { work.source },
            item.optString("id").ifBlank { work.id },
            row.optString("resourceId"),
            row.optString("channelId"),
        )
    }

    fun changeGame(row: JSONObject, action: String) {
        if (actionBusy) return
        actionBusy = true; actionMessage = null; resolveError = null
        val identity = gameIdentity(row)
        scope.launch {
            try {
                val message = withContext(Dispatchers.IO) {
                    runtime.store.changeGameDownload(identity, action)
                    when (action) {
                        "resume" -> {
                            runCatching {
                                runtime.withRequest { req ->
                                    runtime.source.runGameDownload(runtime.store, identity, null, req)
                                }
                            }.onFailure { failed ->
                                throw IllegalStateException("重试失败：${failed.message ?: sourceErrorText(failed)}")
                            }
                            "已重试下载"
                        }
                        "pause" -> "已暂停下载"
                        "remove" -> "已移除下载记录"
                        else -> "操作完成"
                    }
                }
                actionMessage = message
                refreshDownloads()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                resolveError = t.message ?: sourceErrorText(t)
                refreshDownloads()
            } finally {
                actionBusy = false
            }
        }
    }

    fun exportGameRow(row: JSONObject) {
        if (actionBusy) return
        val status = row.optString("status")
        if (status != "done") { resolveError = "仅已完成的任务可导出文件"; return }
        val sourceFile = java.io.File(row.optString("file"))
        if (!sourceFile.isFile) { resolveError = "本地游戏文件不存在，可重试下载"; return }
        actionBusy = true; actionMessage = null; resolveError = null
        scope.launch {
            try {
                val saved = withContext(Dispatchers.IO) {
                    val name = row.optString("filename").ifBlank { sourceFile.name }
                        .replace(Regex("[^A-Za-z0-9._\\-\\u4e00-\\u9fa5]"), "_").take(80).ifBlank { "leepark-game.bin" }
                    val dest = java.io.File(downloadDir, name)
                    sourceFile.copyTo(dest, overwrite = true)
                    dest.absolutePath
                }
                actionMessage = "已导出文件：$saved"
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                resolveError = t.message ?: sourceErrorText(t)
            } finally {
                actionBusy = false
            }
        }
    }

    suspend fun captureGameSave(): JSONObject {
        val view = webViewRef ?: throw IllegalStateException("游戏网页尚未准备好")
        val gameObj = game ?: throw IllegalStateException("游戏尚未加载")
        val address = view.url ?: throw IllegalStateException("网页尚未加载完成")
        require(gameObj.allowsDocument(address)) { "当前页面不在允许的游戏站点域内" }
        val origin = GameSaveLogic.normalizedOrigin(address) ?: throw IllegalStateException("当前页面地址无效")
        val raw = view.evalJsValue(GameSaveLogic.snapshotScript(origin)) ?: throw IllegalStateException("读取存档失败")
        val snapshot = GameSaveLogic.parseSnapshot(raw) ?: throw IllegalStateException("读取存档失败")
        val localStorage = snapshot.optJSONObject("localStorage") ?: throw IllegalStateException("读取存档失败")
        val actualOrigin = snapshot.optString("origin").ifBlank { origin }
        val save = GameSaveLogic.buildSave(work.source, gameObj.storageId(), actualOrigin, localStorage)
        GameSaveLogic.validate(save, work.source, gameObj.storageId()) { gameObj.allowsDocument(it) }
        return save
    }

    suspend fun applyImportedSave(data: JSONObject) {
        val view = webViewRef ?: throw IllegalStateException("游戏网页尚未准备好")
        val gameObj = game ?: throw IllegalStateException("游戏尚未加载")
        GameSaveLogic.validate(data, work.source, gameObj.storageId()) { gameObj.allowsDocument(it) }
        val current = captureGameSave()
        val origin = current.getString("origin")
        require(data.optString("origin") == origin) { "存档站点与当前页面不一致" }
        withContext(Dispatchers.IO) {
            val dir = java.io.File(context.filesDir, "park/online_game_saves").apply { mkdirs() }
            val stem = gameObj.profileName().removePrefix("park_game_").ifBlank { "game" }
            java.io.File(dir, "${stem}_${System.currentTimeMillis()}.json").writeText(current.toString())
        }
        val currentJson = current.getJSONObject("localStorage").toString()
        val incomingJson = data.getJSONObject("localStorage").toString()
        val result = view.evalJsValue(GameSaveLogic.applyScript(origin, currentJson, incomingJson))
        require(result == "true") { "页面状态已变化，请重试" }
        view.reload()
    }

    val exportSaveLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri == null || saveBusy) return@rememberLauncherForActivityResult
        saveBusy = true; saveStatus = null; saveMenu = false
        scope.launch {
            try {
                val bytes = captureGameSave().toString().toByteArray()
                require(bytes.size <= GameSaveLogic.LIMIT) { "存档超过大小限制" }
                withContext(Dispatchers.IO) {
                    val output = context.contentResolver.openOutputStream(uri, "wt") ?: throw IllegalStateException("无法写入文件")
                    output.use { it.write(bytes) }
                }
                saveStatus = "已导出游戏存档（仅 localStorage）"
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                saveStatus = "导出失败：${t.message ?: sourceErrorText(t)}"
            } finally {
                saveBusy = false
            }
        }
    }

    val importSaveLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null || saveBusy) return@rememberLauncherForActivityResult
        saveBusy = true; saveStatus = null; saveMenu = false
        scope.launch {
            try {
                val data = withContext(Dispatchers.IO) {
                    val input = context.contentResolver.openInputStream(uri) ?: throw IllegalStateException("无法读取文件")
                    val bytes = input.use { stream ->
                        val out = java.io.ByteArrayOutputStream()
                        val buf = ByteArray(16384)
                        while (true) {
                            val n = stream.read(buf)
                            if (n < 0) break
                            require(out.size() + n <= GameSaveLogic.LIMIT) { "存档超过大小限制" }
                            out.write(buf, 0, n)
                        }
                        out.toByteArray()
                    }
                    JSONObject(bytes.toString(Charsets.UTF_8))
                }
                val gameObj = game ?: throw IllegalStateException("游戏尚未加载")
                GameSaveLogic.validate(data, work.source, gameObj.storageId()) { gameObj.allowsDocument(it) }
                pendingSaveImport = data
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                saveStatus = "读取存档失败：${t.message ?: sourceErrorText(t)}"
            } finally {
                saveBusy = false
            }
        }
    }

    fun loadResources() {
        if (entriesLoading) return
        entriesLoading = true; entriesError = null; actionMessage = null; resolveError = null
        scope.launch {
            try {
                val loaded: Triple<uniffi.park_ffi.GameOffers?, List<JSONObject>, List<String>> = withContext(Dispatchers.IO) {
                    val cachePrefs = context.getSharedPreferences("leepark_game_cache", Context.MODE_PRIVATE)
                    val cacheKey = "offers_${work.source}_${work.id}"
                    val versionKey = "versions_${work.source}_${work.id}"
                    val attempt = runCatching {
                        val fresh = runtime.withRequest { req -> runtime.source.gameOffers(work.source, work.id, req) }
                        val parsed = JSONArray(fresh.entries()).let { arr ->
                            (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
                        }
                        fresh to parsed
                    }
                    if (attempt.isSuccess) {
                        val (fresh, parsed) = attempt.getOrThrow()
                        val cacheJson = JSONArray().also { arr -> parsed.forEach { arr.put(JSONObject(it.toString())) } }
                        val previous = runCatching {
                            JSONObject(cachePrefs.getString(versionKey, "{}") ?: "{}")
                        }.getOrDefault(JSONObject())
                        val changes = ArrayList<String>()
                        val nextVersions = JSONObject()
                        for (item in parsed) {
                            val id = item.optString("id")
                            val version = item.optString("version")
                            if (id.isNotBlank()) {
                                nextVersions.put(id, version)
                                val old = previous.optString(id)
                                if (old.isNotBlank() && version.isNotBlank() && old != version) {
                                    changes.add("${item.optString("title").ifBlank { id.take(10) }}：$old → $version")
                                }
                            }
                        }
                        cachePrefs.edit().putString(cacheKey, cacheJson.toString()).putString(versionKey, nextVersions.toString()).apply()
                        Triple<uniffi.park_ffi.GameOffers?, List<JSONObject>, List<String>>(fresh, parsed, changes)
                    } else {
                        val cached = runCatching {
                            val raw = cachePrefs.getString(cacheKey, "[]") ?: "[]"
                            JSONArray(raw).let { arr -> (0 until arr.length()).mapNotNull { arr.optJSONObject(it) } }
                        }.getOrDefault(emptyList())
                        if (cached.isEmpty()) throw attempt.exceptionOrNull() ?: IllegalStateException("获取游戏资源失败")
                        Triple<uniffi.park_ffi.GameOffers?, List<JSONObject>, List<String>>(null, cached, emptyList())
                    }
                }
                runCatching { offers?.close(); resolvedLinks?.close() }
                offers = loaded.first
                entries = loaded.second
                entriesFromCache = loaded.first == null
                cachedResources = GameResourceCache.allForWork(context, work.source, work.id, loaded.second)
                versionNotice = when {
                    loaded.first == null -> "在线获取失败，当前显示上次缓存的资源列表（解析下载需联网重试）"
                    loaded.third.isNotEmpty() -> "检测到资源版本更新：" + loaded.third.joinToString("；")
                    else -> null
                }
                if (entries.isEmpty()) entriesError = "该站点没有提供游戏资源"
                refreshDownloads()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                entriesError = sourceErrorText(t)
            } finally {
                entriesLoading = false
            }
        }
    }

    fun resolveEntry(entry: JSONObject, channel: JSONObject, confirmedReply: String? = null) {
        val offer = offers
        if (offer == null) {
            if (entriesFromCache) resolveError = "当前显示的是缓存资源列表，请联网点「重试」刷新后再解析下载"
            return
        }
        if (resolveLoading) return
        val resourceId = entry.optString("id")
        val channelId = channel.optString("id")
        val requiresReply = channel.optBoolean("requiresReply", false)
        val reply = confirmedReply ?: if (requiresReply) channel.optString("replyText").takeIf { it.isNotBlank() } else null
        if (requiresReply) {
            if (reply.isNullOrBlank()) {
                resolveError = "该渠道需要原站回复确认，缺少回复文本"
                return
            }
            if (confirmedReply == null && work.source !in prefs.replyWithoutAsking) {
                // 需要原站回复确认：先展示将提交的回复文本，用户确认后再解析。
                replyRemember = false
                replyConfirm = entry to channel
                return
            }
        }
        resolveLoading = true; resolveError = null; actionMessage = null; resolvedDetails = null
        selectedEntry = entry; selectedChannel = channel
        scope.launch {
            try {
                val links = withContext(Dispatchers.IO) {
                    runtime.withRequest { req -> offer.resolve(resourceId, channelId, reply, req) }
                }
                runCatching { resolvedLinks?.close() }
                resolvedLinks = links
                resolvedDetails = runCatching { JSONObject(links.details()).toString(2) }.getOrElse { links.details() }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                resolveError = sourceErrorText(t)
            } finally {
                resolveLoading = false
            }
        }
    }

    fun queueDownload() {
        val offer = offers; val entry = selectedEntry; val channel = selectedChannel; val links = resolvedLinks
        if (offer == null || entry == null || channel == null || links == null || actionBusy) return
        val parsedLinks = GameLinkLogic.parse(resolvedDetails ?: "")
        if (!GameLinkLogic.canDownload(parsedLinks)) {
            resolveError = "该渠道不是直链，不能直接下载：请复制链接和密码后手动下载"
            return
        }
        actionBusy = true; actionMessage = null; resolveError = null
        val identity = listOf(work.source, work.id, entry.optString("id"), channel.optString("id"))
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    links.enqueueDownload(runtime.store, downloadDir.path, work.title)
                    runtime.withRequest { req ->
                        runtime.source.runGameDownload(runtime.store, identity, links, req)
                    }
                    "已加入并完成游戏资源下载：${entry.optString("title").ifBlank { entry.optString("id") }}"
                }
                actionMessage = result
                refreshDownloads()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                resolveError = sourceErrorText(t)
            } finally {
                actionBusy = false
            }
        }
    }

    fun exportDownload() {
        val entry = selectedEntry; val links = resolvedLinks; val channel = selectedChannel
        if (entry == null || links == null || actionBusy) return
        val parsedLinks = GameLinkLogic.parse(resolvedDetails ?: "")
        if (!GameLinkLogic.canDownload(parsedLinks)) {
            resolveError = "该渠道不是直链，不能直接下载：请复制链接和密码后手动下载"
            return
        }
        actionBusy = true; actionMessage = null; resolveError = null
        scope.launch {
            try {
                val saved = withContext(Dispatchers.IO) {
                    val file = runtime.withRequest { req -> links.download(req) }
                    try {
                        val sourceFile = java.io.File(file.path())
                        val name = (entry.optString("title").ifBlank { work.title })
                            .replace(Regex("[^A-Za-z0-9._\\-\\u4e00-\\u9fa5]"), "_").take(60)
                        val dest = java.io.File(downloadDir, name.ifBlank { "leepark-game" } + "-" + entry.optString("version").ifBlank { "resource" } + ".bin")
                        sourceFile.copyTo(dest, overwrite = true)
                        GameResourceCache.store(
                            context, work.source, work.id,
                            entry.optString("id"), entry.optString("version"), channel?.optString("id").orEmpty(),
                            dest, dest.name,
                        )
                        cachedResources = GameResourceCache.allForWork(context, work.source, work.id, entries)
                        dest.absolutePath
                    } finally {
                        runCatching { file.close() }
                    }
                }
                actionMessage = "已导出到：$saved"
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                resolveError = sourceErrorText(t)
            } finally {
                actionBusy = false
            }
        }
    }

    LaunchedEffect(work.source, work.id, retry) {
        loading = true; error = null
        try {
            game = withContext(Dispatchers.IO) { runtime.onlineGame(work.source, work.id) }
        } catch (t: Throwable) {
            error = sourceErrorText(t)
        } finally { loading = false }
    }

    LaunchedEffect(resourceOpen) {
        if (!resourceOpen) return@LaunchedEffect
        while (isActive) {
            val loaded = withContext(Dispatchers.IO) {
                runCatching { JSONArray(runtime.store.gameDownloads()) }.getOrNull()?.let { arr ->
                    (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
                } ?: emptyList()
            }
            downloads = loaded
            if (loaded.none { it.optString("status") in setOf("queued", "running") }) break
            delay(700)
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        when {
            loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("正在准备在线游戏…", color = Color.White, style = MiuixTheme.textStyles.body2)
            }
            error != null || game == null -> Column(
                Modifier.fillMaxSize().padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(error ?: "游戏加载失败", color = Color.White, style = MiuixTheme.textStyles.body1, textAlign = TextAlign.Center)
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ParkButton("重试", { retry++ }, Modifier.height(44.dp))
                    ParkButton("游戏资源", { resourceOpen = true; loadResources() }, Modifier.height(44.dp), primary = false)
                    ParkButton("返回", onBack, Modifier.height(44.dp), primary = false)
                }
            }
            else -> {
                val current = game!!
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        WebView(ctx).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.mediaPlaybackRequiresUserGesture = false
                            settings.useWideViewPort = true
                            settings.loadWithOverviewMode = true
                            settings.allowFileAccess = false
                            settings.allowContentAccess = false
                            runCatching {
                                if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
                                    WebViewCompat.setProfile(this, current.profileName())
                                }
                            }
                            webChromeClient = object : WebChromeClient() {
                                override fun onPermissionRequest(request: android.webkit.PermissionRequest?) {
                                    request?.deny()
                                }
                            }
                            val initialUrl = current.url()
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(view: WebView?, request: android.webkit.WebResourceRequest?): Boolean {
                                    val target = request?.url?.toString() ?: return false
                                    if (flashHtml != null && target == "about:blank") return false
                                    return !current.allowsDocument(target)
                                }
                                override fun shouldInterceptRequest(view: WebView?, request: android.webkit.WebResourceRequest?): android.webkit.WebResourceResponse? {
                                    val target = request?.url?.toString() ?: return null
                                    val html = flashHtml
                                    if (html != null && request?.isForMainFrame == true && target == initialUrl) {
                                        return android.webkit.WebResourceResponse(
                                            "text/html", "UTF-8", java.io.ByteArrayInputStream(html.toByteArray()),
                                        )
                                    }
                                    return null
                                }
                                override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                                    webReady = false
                                }
                                override fun onPageFinished(view: WebView?, url: String?) {
                                    val target = view?.url ?: return
                                    webReady = target == url && runCatching { current.allowsDocument(target) }.getOrDefault(false)
                                }
                            }
                            webViewRef = this
                            loadUrl(current.url())
                        }
                    },
                    onRelease = { view ->
                        if (webViewRef === view) {
                            webViewRef = null
                            webReady = false
                        }
                        runCatching { view.stopLoading() }
                        runCatching { view.destroy() }
                    },
                )
                if (showBar) {
                    Row(
                        Modifier.align(Alignment.TopStart).statusBarsPadding().padding(8.dp)
                            .clip(RoundedCornerShape(14.dp)).background(Color.Black.copy(alpha = 0.55f)),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(40.dp).clickable(onClick = onBack), contentAlignment = Alignment.Center) {
                            ParkIcon("back", Color.White, Modifier.size(22.dp))
                        }
                        Text(work.title, modifier = Modifier.padding(horizontal = 4.dp), color = Color.White, style = MiuixTheme.textStyles.footnote1, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        ParkTextButton("资源", { resourceOpen = true; loadResources() }, color = Color.White)
                        ParkTextButton("存档", { saveMenu = true }, enabled = webReady && !saveBusy, color = Color.White)
                        ParkTextButton("按键", { showVirtualKeys = !showVirtualKeys }, color = if (showVirtualKeys) colors.primary else Color.White)
                        ParkTextButton("隐藏", { showBar = false }, color = Color.White)
                    }
                } else {
                    Row(
                        Modifier.align(Alignment.TopStart).statusBarsPadding().padding(8.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            Modifier.size(36.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.35f))
                                .clickable { showBar = true },
                            contentAlignment = Alignment.Center,
                        ) { ParkIcon("more", Color.White, Modifier.size(18.dp)) }
                        Box(
                            Modifier.size(36.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.35f))
                                .clickable { resourceOpen = true; loadResources() },
                            contentAlignment = Alignment.Center,
                        ) { ParkIcon("download", Color.White, Modifier.size(18.dp)) }
                        Box(
                            Modifier.size(36.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.35f))
                                .clickable(enabled = webReady && !saveBusy) { saveMenu = true },
                            contentAlignment = Alignment.Center,
                        ) { Text("存", color = Color.White, style = MiuixTheme.textStyles.footnote1) }
                        Box(
                            Modifier.size(36.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.35f))
                                .clickable { showVirtualKeys = !showVirtualKeys },
                            contentAlignment = Alignment.Center,
                        ) { Text("键", color = Color.White, style = MiuixTheme.textStyles.footnote1) }
                    }
                }
                if (showVirtualKeys) {
                    Row(
                        Modifier.align(Alignment.BottomCenter).navigationBarsPadding()
                            .padding(start = 4.dp, end = 4.dp, bottom = 44.dp)
                            .horizontalScroll(rememberScrollState())
                            .clip(RoundedCornerShape(12.dp)).background(Color.Black.copy(alpha = 0.55f)).padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        parkGameVirtualKeys.forEach { (label, code) ->
                            ParkVirtualGameKey(label, code, webViewRef)
                        }
                    }
                }
                Text(
                    "游戏画面使用原生 WebView 与 Rust onlineGame 入口；支持 Ruffle/Flash 特殊页、虚拟按键（长按按住/多指组合）、资源列表与文件缓存/版本提示与 localStorage 存档；右上「资源」可解析、暂停/重试下载游戏资源",
                    modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(8.dp)
                        .clip(RoundedCornerShape(10.dp)).background(Color.Black.copy(alpha = 0.5f)).padding(horizontal = 10.dp, vertical = 4.dp),
                    color = Color.White.copy(alpha = 0.85f),
                    style = MiuixTheme.textStyles.footnote2,
                    textAlign = TextAlign.Center,
                )
            }
        }
        ParkBottomSheet(resourceOpen, { resourceOpen = false }, title = "游戏资源") {
            if (resourceOpen) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    when {
                        entriesLoading -> Text("正在解析资源列表…", color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.body2, modifier = Modifier.padding(vertical = 10.dp))
                        entriesError != null -> {
                            Text(entriesError ?: "", color = colors.error, style = MiuixTheme.textStyles.body2, modifier = Modifier.padding(vertical = 6.dp))
                            ParkButton("重试", { loadResources() }, Modifier.height(40.dp), primary = false)
                        }
                        entries.isEmpty() -> Text("暂无资源", color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1)
                        else -> {
                            versionNotice?.let { notice ->
                                Text(
                                    notice,
                                    modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)
                                        .clip(RoundedCornerShape(10.dp)).background(colors.secondaryContainer).padding(8.dp),
                                    color = colors.onSecondaryContainer,
                                    style = MiuixTheme.textStyles.footnote1,
                                )
                                if (entriesFromCache) {
                                    ParkButton("重试获取最新资源", { loadResources() }, Modifier.padding(bottom = 6.dp).height(38.dp), enabled = !entriesLoading, primary = false)
                                }
                            }
                            Text("版本列表（${entries.size}）" + if (entriesFromCache) " · 本地缓存" else "", color = colors.onSurface, style = MiuixTheme.textStyles.body1)
                            if (cachedResources.isNotEmpty()) {
                                Text(
                                    "已缓存 ${cachedResources.size} 个游戏资源文件（应用私有目录，可离线再次导出）",
                                    modifier = Modifier.padding(top = 2.dp),
                                    color = colors.primary, style = MiuixTheme.textStyles.footnote2,
                                )
                            }
                            entries.forEach { entry ->
                                val expired = entry.optBoolean("expired", false)
                                val channels = entry.optJSONArray("channels")?.let { arr ->
                                    (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
                                } ?: emptyList()
                                ParkCard(modifier = Modifier.padding(top = 6.dp)) {
                                    Column(Modifier.fillMaxWidth().padding(10.dp)) {
                                        Text(
                                            entry.optString("title").ifBlank { entry.optString("id") },
                                            color = colors.onSurface,
                                            style = MiuixTheme.textStyles.body2,
                                        )
                                        Text(
                                            listOf(
                                                "v" + entry.optString("version").ifBlank { "?" },
                                                entry.optString("size").takeIf { it.isNotBlank() }?.let { "大小 $it" } ?: "",
                                                if (expired) "已过期" else "可用",
                                            ).filter { it.isNotBlank() }.joinToString(" · "),
                                            modifier = Modifier.padding(top = 2.dp),
                                            color = if (expired) colors.error else colors.onSurfaceVariantSummary,
                                            style = MiuixTheme.textStyles.footnote2,
                                        )
                                        entry.optString("notes").takeIf { it.isNotBlank() }?.let {
                                            Text(it, modifier = Modifier.padding(top = 2.dp), color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote2, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        }
                                        if (entry.optJSONArray("platforms")?.length() ?: 0 > 0) {
                                            Text("平台：${entry.optJSONArray("platforms").let { a -> (0 until a.length()).joinToString(" ") { a.optString(it) } }}", modifier = Modifier.padding(top = 2.dp), color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote2)
                                        }
                                        if (!expired && channels.isNotEmpty()) {
                                            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                channels.forEachIndexed { ci, ch ->
                                                    val selected = selectedEntry?.optString("id") == entry.optString("id") && selectedChannel?.optString("id") == ch.optString("id")
                                                    ParkChip(
                                                        ch.optString("label").ifBlank { "渠道 ${ci + 1}" } + if (ch.optBoolean("requiresReply")) "（需确认）" else "",
                                                        selected,
                                                    ) { resolveEntry(entry, ch) }
                                                }
                                            }
                                            val cachedHere = channels.mapNotNull { ch ->
                                                cachedResources["${entry.optString("id")}|${entry.optString("version")}|${ch.optString("id")}"]
                                                    ?.let { ch to it }
                                            }
                                            if (cachedHere.isNotEmpty()) {
                                                Row(
                                                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 4.dp),
                                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                                ) {
                                                    cachedHere.forEach { (ch, cacheEntry) ->
                                                        ParkTextButton("导出本地缓存", {
                                                            val dest = GameResourceCache.exportTo(context, cacheEntry, downloadDir)
                                                            actionMessage = if (dest != null) "已导出本地缓存：${dest.absolutePath}" else "本地缓存文件不可用"
                                                        })
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (resolveLoading) Text("正在解析下载链接…", color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1, modifier = Modifier.padding(top = 8.dp))
                    resolveError?.let { Text(it, color = colors.error, style = MiuixTheme.textStyles.footnote1, modifier = Modifier.padding(top = 8.dp)) }
                    actionMessage?.let { Text("✓ $it", color = colors.primary, style = MiuixTheme.textStyles.footnote1, modifier = Modifier.padding(top = 8.dp)) }
                    val detailsText = resolvedDetails
                    if (detailsText != null) {
                        val parsed = remember(detailsText) { GameLinkLogic.parse(detailsText) }
                        Text("已解析资源详情", modifier = Modifier.padding(top = 10.dp), color = colors.onSurface, style = MiuixTheme.textStyles.body1)
                        if (parsed.urls.isNotEmpty()) {
                            parsed.urls.forEachIndexed { idx, url ->
                                Column(
                                    Modifier.fillMaxWidth().padding(top = 6.dp).clip(RoundedCornerShape(8.dp))
                                        .background(colors.secondaryContainer).padding(8.dp),
                                ) {
                                    Text("链接 ${idx + 1}" + if (parsed.direct) "（直链）" else "", color = colors.onSecondaryContainer, style = MiuixTheme.textStyles.footnote2)
                                    Text(url, modifier = Modifier.padding(top = 2.dp), color = colors.onSurface, style = MiuixTheme.textStyles.footnote2)
                                    val code = parsed.codeAt(idx)
                                    if (code.isNotBlank()) {
                                        Text("提取码：$code", modifier = Modifier.padding(top = 2.dp), color = colors.onSurface, style = MiuixTheme.textStyles.footnote2)
                                    }
                                    Row(Modifier.padding(top = 2.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        ParkTextButton("复制链接", { copyGameText("链接", url) })
                                        if (url.startsWith("http://") || url.startsWith("https://")) {
                                            ParkTextButton("打开链接", { openGameUrl(url) })
                                        }
                                        if (code.isNotBlank()) ParkTextButton("复制提取码", { copyGameText("提取码", code) })
                                    }
                                }
                            }
                            if (parsed.archivePassword.isNotBlank()) {
                                Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        "解压密码：${parsed.archivePassword}",
                                        modifier = Modifier.weight(1f), color = colors.onSurface, style = MiuixTheme.textStyles.footnote1,
                                    )
                                    ParkTextButton("复制解压密码", { copyGameText("解压密码", parsed.archivePassword) })
                                }
                            }
                            Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                ParkTextButton("复制全部链接与密码", {
                                    copyGameText("全部链接与密码", parsed.allText(selectedEntry?.optString("title").orEmpty().ifBlank { work.title }))
                                })
                                copiedField?.let { Text("已复制：$it", color = colors.primary, style = MiuixTheme.textStyles.footnote2) }
                            }
                            if (!parsed.direct) {
                                Text("该渠道为外部链接：复制链接和密码后可在电脑浏览器下载。", modifier = Modifier.padding(top = 4.dp), color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote2)
                            }
                        } else {
                            Text(
                                detailsText.take(2500),
                                modifier = Modifier.padding(top = 4.dp).fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(colors.secondaryContainer).padding(8.dp),
                                color = colors.onSecondaryContainer,
                                style = MiuixTheme.textStyles.footnote2,
                            )
                        }
                        if (GameLinkLogic.canDownload(parsed)) {
                            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                ParkButton(if (actionBusy) "处理中…" else "后台下载队列", { queueDownload() }, Modifier.height(42.dp), enabled = !actionBusy)
                                ParkButton("导出到本地", { exportDownload() }, Modifier.height(42.dp), enabled = !actionBusy, primary = false)
                            }
                        } else if (parsed.urls.isEmpty()) {
                            Text("未能解析出可下载直链：仅展示原始资源详情，不提供直接下载。", modifier = Modifier.padding(top = 6.dp), color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote2)
                        }
                    }
                    Text("已保存/下载中的游戏资源（${downloads.size}）", modifier = Modifier.padding(top = 12.dp), color = colors.onSurface, style = MiuixTheme.textStyles.body1)
                    if (downloads.isEmpty()) {
                        Text("暂无游戏下载记录", color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1, modifier = Modifier.padding(top = 4.dp))
                    } else {
                        downloads.take(12).forEach { row ->
                            val item = row.optJSONObject("item")
                            val status = row.optString("status")
                            val statusText = when (status) {
                                "done" -> "已完成"
                                "running" -> "下载中"
                                "queued" -> "等待中"
                                "paused" -> "已暂停"
                                "failed" -> "失败"
                                "cancelled" -> "已取消"
                                else -> status.ifBlank { "未知" }
                            }
                            val bytes = row.optLong("bytes", 0L)
                            val total = row.optLong("total", 0L)
                            val missing = row.optBoolean("missing", false)
                            val title = item?.optString("title").orEmpty().ifBlank {
                                row.optString("title").ifBlank { row.optString("name").ifBlank { "游戏资源" } }
                            }
                            Column(
                                Modifier.fillMaxWidth().padding(top = 6.dp).clip(RoundedCornerShape(10.dp))
                                    .background(colors.surfaceContainer).padding(10.dp),
                            ) {
                                Text(title, color = colors.onSurface, style = MiuixTheme.textStyles.body2, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(
                                    listOfNotNull(
                                        statusText,
                                        if (total > 0) "$bytes / $total 字节" else if (bytes > 0) "$bytes 字节" else "",
                                        row.optString("filename").takeIf { it.isNotBlank() },
                                    ).filter { it.isNotBlank() }.joinToString(" · "),
                                    modifier = Modifier.padding(top = 2.dp),
                                    color = if (status == "failed") colors.error else colors.onSurfaceVariantSummary,
                                    style = MiuixTheme.textStyles.footnote2,
                                )
                                if (status == "failed" || missing) {
                                    val err = row.optString("error").takeIf { it.isNotBlank() && it != "null" }
                                    Text(
                                        if (missing) "本地文件已被删除" else err ?: "下载失败，可重试或选择网盘渠道",
                                        modifier = Modifier.padding(top = 2.dp), color = colors.error, style = MiuixTheme.textStyles.footnote2,
                                    )
                                }
                                Row(
                                    Modifier.padding(top = 4.dp).horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    when (status) {
                                        "queued", "running" -> ParkTextButton("暂停", { changeGame(row, "pause") }, enabled = !actionBusy)
                                        "paused", "failed" -> ParkTextButton("继续/重试", { changeGame(row, "resume") }, enabled = !actionBusy)
                                        "done" -> ParkTextButton("导出文件", { exportGameRow(row) }, enabled = !actionBusy && !missing)
                                    }
                                    if (status != "queued" && status != "running") {
                                        ParkTextButton("移除", { changeGame(row, "remove") }, enabled = !actionBusy, color = colors.error)
                                    }
                                }
                            }
                        }
                    }
                    Text(
                        "缓存说明：资源列表（offers/版本）与已下载/导出的资源二进制会保存在本地；Ruffle/Flash 特殊页需要在线加载 Ruffle 外部脚本与游戏页面动态资源，受跨域/权限限制不做整站离线缓存。",
                        modifier = Modifier.padding(top = 8.dp),
                        color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote2,
                    )
                }
            }
        }
        ParkBottomSheet(saveMenu, { saveMenu = false }, title = "游戏存档（localStorage）") {
            if (saveMenu) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        "仅导出/导入当前游戏 origin 下的 localStorage 字符串键值（上限 8MB），不含 IndexedDB。导入前会校验来源、游戏与站点，并把当前数据备份到应用私有目录；校验通过才会替换页面数据并刷新。",
                        color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1,
                    )
                    saveStatus?.let {
                        Text(
                            it, modifier = Modifier.padding(top = 6.dp).fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp)).background(colors.secondaryContainer).padding(8.dp),
                            color = colors.onSecondaryContainer, style = MiuixTheme.textStyles.footnote1,
                        )
                    }
                    if (!webReady) {
                        Text("等待游戏页面加载完成后可用", modifier = Modifier.padding(top = 6.dp), color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote2)
                    }
                    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ParkButton(if (saveBusy) "处理中…" else "导出存档", {
                            saveMenu = false
                            exportSaveLauncher.launch("leepark-game-save.json")
                        }, Modifier.height(42.dp), enabled = webReady && !saveBusy)
                        ParkButton("导入存档", {
                            saveMenu = false
                            importSaveLauncher.launch(arrayOf("application/json", "text/plain"))
                        }, Modifier.height(42.dp), enabled = webReady && !saveBusy, primary = false)
                        ParkButton("关闭", { saveMenu = false }, Modifier.height(42.dp), primary = false)
                    }
                }
            }
        }
        val pendingData = pendingSaveImport
        ParkDialog(
            show = pendingData != null,
            title = "导入游戏存档",
            message = "将把 localStorage 替换为所选存档（来源 ${pendingData?.optString("source").orEmpty()} · 游戏 ${pendingData?.optString("game").orEmpty()}）。当前页面数据会先备份；IndexedDB 存档不包含在内。",
            confirm = "导入",
            onConfirm = {
                val data = pendingData
                if (data != null) {
                    pendingSaveImport = null
                    saveBusy = true; saveStatus = null
                    scope.launch {
                        try {
                            applyImportedSave(data)
                            saveStatus = "已导入游戏存档"
                        } catch (cancel: CancellationException) {
                            throw cancel
                        } catch (t: Throwable) {
                            saveStatus = "导入失败：${t.message ?: sourceErrorText(t)}"
                        } finally {
                            saveBusy = false
                        }
                    }
                }
            },
            onDismiss = { pendingSaveImport = null },
        )
        val replyPair = replyConfirm
        ParkBottomSheet(replyPair != null, { replyConfirm = null }, title = "需要原站回复确认") {
            if (replyPair != null) {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                    Text(
                        "该渠道要求先提交回复内容：\n${replyPair.second.optString("replyText").take(500)}\n\n确认后将携带此回复解析下载链接。",
                        color = colors.onSurface, style = MiuixTheme.textStyles.body2,
                    )
                    ParkCheckboxRow(
                        title = "这个站点不再询问",
                        summary = "仅记住本机偏好；仍会在点击渠道时公开回复",
                        checked = replyRemember,
                        onCheckedChange = { replyRemember = it },
                    )
                    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ParkButton("取消", { replyConfirm = null }, Modifier.weight(1f).height(40.dp), primary = false)
                        ParkButton("确认并解析", {
                            val pair = replyPair
                            replyConfirm = null
                            if (replyRemember) {
                                prefs.rememberReplyWithoutAsking(work.source)
                                scope.launch(Dispatchers.IO) {
                                    runCatching { runtime.store.rememberGameReply(work.source) }
                                }
                            }
                            resolveEntry(pair.first, pair.second, pair.second.optString("replyText"))
                        }, Modifier.weight(1f).height(40.dp))
                    }
                }
            }
        }
    }
}

internal data class AlbumMediaItem(
    val id: String,
    val kind: String,
    val previewUrl: String,
    val resourceJson: String?,
    val fallbackWorkResource: Boolean = false,
    val previewOnly: Boolean = false,
    val locked: Boolean = false,
)

internal fun parseAlbumMedia(work: ParkWork): List<AlbumMediaItem> {
    val obj = runCatching { JSONObject(work.rawJson) }.getOrDefault(JSONObject())
    val mediaArray = obj.optJSONArray("media")
    val rows = ArrayList<JSONObject>()
    if (mediaArray != null) {
        for (i in 0 until mediaArray.length()) mediaArray.optJSONObject(i)?.let(rows::add)
    }
    if (rows.isNotEmpty() && rows.all { it.has("order") }) {
        rows.sortBy { it.optInt("order", 0) }
    }
    val out = ArrayList<AlbumMediaItem>()
    rows.forEachIndexed { index, m ->
        val id = m.optString("id").ifBlank { "media-$index" }
        val type = m.optString("type").ifBlank { "image" }
        val preview = listOf("preview", "url", "thumbnail", "cover", "image")
            .mapNotNull { key -> m.optString(key).takeIf { it.startsWith("http://") || it.startsWith("https://") } }
            .firstOrNull().orEmpty()
        val resource = m.optJSONObject("previewResource")?.toString()
        if (preview.isNotBlank() || resource != null) {
            out.add(
                AlbumMediaItem(
                    id, type, preview, resource,
                    previewOnly = m.optBoolean("previewOnly", false) || obj.optBoolean("previewOnly", false),
                    locked = m.optBoolean("locked", false) || obj.optBoolean("locked", false),
                ),
            )
        }
    }
    if (out.isEmpty()) {
        if (work.cover.isNotBlank()) out.add(
            AlbumMediaItem("cover", "image", work.cover, null,
                previewOnly = obj.optBoolean("previewOnly", false),
                locked = obj.optBoolean("locked", false),
            ),
        ) else out.add(
            AlbumMediaItem("_", "image", "", null, fallbackWorkResource = true,
                previewOnly = obj.optBoolean("previewOnly", false),
                locked = obj.optBoolean("locked", false),
            ),
        )
    }
    return out
}

/** 解析相册作品时间戳（date/createdAt/updatedAt/ISO/秒或毫秒），用于日期范围筛选。 */
internal fun albumWorkTimestamp(work: ParkWork): Long? {
    val obj = runCatching { JSONObject(work.rawJson) }.getOrNull() ?: return null
    val raw = listOf("date", "createdAt", "updatedAt", "publishedAt", "timestamp", "time")
        .firstNotNullOfOrNull { key -> obj.opt(key)?.takeUnless { it == JSONObject.NULL } } ?: return null
    return when (raw) {
        is Number -> { val v = raw.toLong(); if (v in 1..99_999_999_999L) v * 1000 else v }
        is String -> {
            val text = raw.trim()
            text.toLongOrNull()?.let { v -> if (v in 1..99_999_999_999L) v * 1000 else v }
                ?: runCatching { java.time.Instant.parse(text).toEpochMilli() }.getOrNull()
                ?: runCatching { java.time.OffsetDateTime.parse(text).toInstant().toEpochMilli() }.getOrNull()
                ?: runCatching { java.time.LocalDate.parse(text).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli() }.getOrNull()
                ?: runCatching { java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).parse(text)?.time }.getOrNull()
        }
        else -> null
    }
}

/** 作品 rawJson.media 中的媒体类型（image/video/audio）；没有 media 数组时按 mediaKind 推断。 */
private fun albumWorkMediaTypes(work: ParkWork): Set<String> {
    val obj = runCatching { JSONObject(work.rawJson) }.getOrNull() ?: return emptySet()
    val out = HashSet<String>()
    obj.optJSONArray("media")?.let { arr ->
        for (i in 0 until arr.length()) {
            val t = arr.optJSONObject(i)?.optString("type")?.lowercase().orEmpty()
            if (t.isNotBlank()) out.add(t)
        }
    }
    val direct = obj.optString("type").lowercase()
    if (direct in setOf("image", "video", "audio")) out.add(direct)
    if (out.isEmpty()) {
        when (work.mediaKind.lowercase()) {
            "video", "shortvideo", "anime" -> out.add("video")
            "album", "gallery", "illustration", "image", "comic" -> out.add("image")
        }
    }
    return out
}

private data class AlbumCardItem(
    val work: ParkWork,
    val groupKey: String,
    val groupCount: Int,
    val expanded: Boolean,
)

/** 旧版相册折叠语义：按作品聚合同一作品的多条媒体（不是按作者/日期分组）。 */
private fun albumWorkGroupKey(work: ParkWork): String = "${work.source}:${work.id}"

private fun albumWorkMediaCount(work: ParkWork, mediaFilter: String): Int {
    val obj = runCatching { JSONObject(work.rawJson) }.getOrNull() ?: return 1
    val arr = obj.optJSONArray("media") ?: return 1
    var count = 0
    for (i in 0 until arr.length()) {
        val m = arr.optJSONObject(i) ?: continue
        val type = m.optString("type").ifBlank { "image" }.lowercase()
        if (type != "image" && type != "video") continue
        if (mediaFilter == "all" || mediaFilter == type) count++
    }
    return count.coerceAtLeast(1)
}

internal fun albumStartOfDay(year: Int, month0: Int, day: Int): Long =
    java.util.Calendar.getInstance().apply {
        set(year, month0, day, 0, 0, 0)
        set(java.util.Calendar.MILLISECOND, 0)
    }.timeInMillis

internal fun albumEndOfDay(year: Int, month0: Int, day: Int): Long =
    java.util.Calendar.getInstance().apply {
        set(year, month0, day, 23, 59, 59)
        set(java.util.Calendar.MILLISECOND, 999)
    }.timeInMillis

internal fun albumFormatDay(millis: Long?): String =
    if (millis == null) "未设置"
    else java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date(millis))

@Composable
fun AlbumScreen(
    runtime: LeeParkRuntime,
    db: ParkDb,
    prefs: ParkPrefs,
    screen: ParkScreen.Album,
    onBack: () -> Unit,
    onOpenWork: (ParkWork) -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selected by remember(screen.work, screen.source) { mutableStateOf(screen.work) }
    var selectedIndex by remember(screen.work, screen.source) { mutableIntStateOf(0) }
    var items by remember { mutableStateOf<List<ParkWork>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var loadingMore by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    var sourceKey by remember { mutableStateOf(screen.source) }
    var feedKey by remember(screen.source) { mutableStateOf("browse") }
    var page by remember { mutableIntStateOf(1) }
    var cursor by remember { mutableStateOf("") }
    var hasNext by remember { mutableStateOf(false) }
    var mediaFilter by remember { mutableStateOf("all") }
    var dateQuick by remember { mutableStateOf("all") }
    var dateFromMs by remember { mutableStateOf<Long?>(null) }
    var dateToMs by remember { mutableStateOf<Long?>(null) }
    var collapseGroups by remember { mutableStateOf(prefs.albumCollapsed) }
    var datePickerTarget by remember { mutableStateOf<String?>(null) }
    var showBlocked by remember { mutableStateOf(false) }
    var blockSettings by remember { mutableStateOf(JSONObject()) }
    val scrollKey = "album:${screen.source ?: ""}:${screen.work?.let { it.source + ":" + it.id } ?: ""}"
    val scrollStart = remember(scrollKey) { ParkAlbumScrollMemory.read(scrollKey) }
    val gridState = rememberLazyGridState(scrollStart.first, scrollStart.second)
    LaunchedEffect(Unit) {
        blockSettings = withContext(Dispatchers.IO) {
            runCatching { JSONObject(java.io.File(context.filesDir, "park/settings.json").readText()) }.getOrDefault(JSONObject())
        }
    }
    DisposableEffect(gridState, scrollKey) {
        onDispose {
            ParkAlbumScrollMemory.save(scrollKey, gridState.firstVisibleItemIndex, gridState.firstVisibleItemScrollOffset)
        }
    }

    fun parsePage(key: String, content: String): Triple<List<ParkWork>, String, Boolean> {
        val root = runCatching { JSONObject(content) }.getOrNull()
            ?: runCatching { JSONArray(content) }.getOrNull()?.let { JSONObject().put("items", it) }
        val list = parseBrowseItems(key, content)
        val nextCursor = root?.optString("nextCursor").orEmpty().ifBlank { root?.optString("cursor").orEmpty() }
        val next = root?.optBoolean("hasNext", false) ?: false
        return Triple(list, nextCursor, next)
    }

    LaunchedEffect(screen.work, screen.source, retry) {
        if (screen.work != null) return@LaunchedEffect
        loading = true
        error = null
        try {
            val loaded = withContext(Dispatchers.IO) {
                val key = sourceKey ?: run {
                    val sites = SourceSite.parseArray(runtime.discoverySourcesJson())
                    sites.firstOrNull {
                        it.enabled && !it.unavailable &&
                            (it.category == "gallery" || it.category == "illustration" || it.category == "album") && it.feed
                    }?.key
                } ?: return@withContext null
                sourceKey = key
                val manifest = runCatching { JSONObject(runtime.sourceManifestJson(key)) }.getOrDefault(JSONObject())
                val feed = manifest.optString("defaultFeed").ifBlank {
                    manifest.optJSONArray("feeds")?.optJSONObject(0)?.optString("key").orEmpty()
                }.ifBlank { "browse" }
                val option = JSONObject().apply {
                    put("page", 1); put("cursor", JSONObject.NULL)
                    put("options", JSONObject()); put("common", JSONObject())
                }
                val response = runtime.browse(key, BrowseMethod.FEED, JSONArray().put(feed).put(option).toString())
                val (list, nextCursor, next) = parsePage(key, response.content.orEmpty())
                feed to Triple(list, nextCursor, next)
            }
            if (loaded == null) {
                error = "没有找到可浏览的相册站点"
            } else {
                feedKey = loaded.first
                items = loaded.second.first
                cursor = loaded.second.second
                hasNext = loaded.second.third
                page = 1
                if (items.isEmpty()) error = "没有找到可浏览的相册作品"
            }
        } catch (t: Throwable) {
            error = sourceErrorText(t)
        } finally {
            loading = false
        }
    }

    fun loadMore() {
        if (loadingMore || loading) return
        val key = sourceKey ?: return
        loadingMore = true
        error = null
        scope.launch {
            try {
                val nextPage = page + 1
                val loaded = withContext(Dispatchers.IO) {
                    val option = JSONObject().apply {
                        put("page", nextPage)
                        put("cursor", cursor.ifBlank { null } ?: JSONObject.NULL)
                        put("options", JSONObject()); put("common", JSONObject())
                    }
                    val response = runtime.browse(key, BrowseMethod.FEED, JSONArray().put(feedKey).put(option).toString())
                    parsePage(key, response.content.orEmpty())
                }
                val before = items.size
                items = (items + loaded.first).distinctBy { "${it.source}:${it.id}" }
                page = nextPage
                cursor = loaded.second
                hasNext = loaded.third && items.size > before
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                error = "加载更多失败：${sourceErrorText(t)}"
            } finally {
                loadingMore = false
            }
        }
    }

    val visibleItems = remember(items, mediaFilter, dateFromMs, dateToMs) {
        val from = dateFromMs
        val to = dateToMs
        items.filter { work ->
            val types = albumWorkMediaTypes(work)
            val typeOk = when (mediaFilter) {
                "image" -> "image" in types || "comic" in types || "text" in types
                "video" -> "video" in types
                else -> true
            }
            val ts = albumWorkTimestamp(work)
            val rangeOk = (from == null || (ts != null && ts >= from)) && (to == null || (ts != null && ts <= to))
            typeOk && rangeOk
        }
    }

    val shownWorks = remember(visibleItems, showBlocked, blockSettings) {
        if (showBlocked || blockSettings.length() == 0) visibleItems
        else visibleItems.filter { !ParkBlocklist.isBlocked(blockSettings, it) }
    }
    val displayItems = remember(shownWorks, collapseGroups, mediaFilter) {
        buildAlbumEntries(shownWorks, mediaFilter, collapseGroups)
    }

    Box(Modifier.fillMaxSize().background(ParkSurfaces.page(colors))) {
        if (selected != null) {
            AlbumPreview(runtime, db, prefs, selected!!, initialIndex = selectedIndex, onBack = {
                if (screen.work != null) onBack() else { selected = null; selectedIndex = 0 }
            })
        } else {
            ParkPage(
                title = if (sourceKey != null) "相册 · $sourceKey" else "相册",
                onBack = onBack,
            ) {
                when {
                    loading -> ParkLoading("正在加载相册列表…")
                    error != null && items.isEmpty() -> ParkError(error ?: "", onRetry = { retry++ })
                    items.isEmpty() -> ParkEmpty("没有相册作品")
                    else -> Column(Modifier.fillMaxSize()) {
                        Row(
                            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ParkChip("全部类型", mediaFilter == "all") { mediaFilter = "all" }
                            ParkChip("图片", mediaFilter == "image") { mediaFilter = "image" }
                            ParkChip("视频", mediaFilter == "video") { mediaFilter = "video" }
                            ParkChip("折叠同组", collapseGroups) {
                                collapseGroups = !collapseGroups
                                prefs.changeAlbumCollapsed(collapseGroups)
                            }
                            ParkChip("每行 ${prefs.albumColumns} 个", false) {
                                prefs.changeAlbumColumns(if (prefs.albumColumns >= 6) 1 else prefs.albumColumns + 1)
                            }
                            ParkChip(if (showBlocked) "已显示屏蔽" else "显示屏蔽", showBlocked) { showBlocked = !showBlocked }
                        }
                        Row(
                            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 2.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val now = System.currentTimeMillis()
                            ParkChip("全部时间", dateQuick == "all") {
                                dateQuick = "all"; dateFromMs = null; dateToMs = null
                            }
                            ParkChip("近7天", dateQuick == "7d") {
                                dateQuick = "7d"; dateFromMs = now - 7L * 24 * 3600 * 1000; dateToMs = null
                            }
                            ParkChip("近30天", dateQuick == "30d") {
                                dateQuick = "30d"; dateFromMs = now - 30L * 24 * 3600 * 1000; dateToMs = null
                            }
                            ParkChip("近90天", dateQuick == "90d") {
                                dateQuick = "90d"; dateFromMs = now - 90L * 24 * 3600 * 1000; dateToMs = null
                            }
                            ParkChip("起始 ${albumFormatDay(dateFromMs)}", dateQuick == "custom" && dateFromMs != null) {
                                datePickerTarget = "from"
                            }
                            ParkChip("结束 ${albumFormatDay(dateToMs)}", dateQuick == "custom" && dateToMs != null) {
                                datePickerTarget = "to"
                            }
                            if (dateFromMs != null || dateToMs != null) {
                                ParkTextButton("清除范围", { dateFromMs = null; dateToMs = null; dateQuick = "all" })
                            }
                        }
                        Text(
                            "已加载 ${items.size} 项 · 匹配 ${shownWorks.size} 项" + 
                                if (dateQuick == "custom") " · 日期 ${albumFormatDay(dateFromMs)} ~ ${albumFormatDay(dateToMs)}" else "" +
                                if (hasNext) " · 还有下一页" else " · 已到末尾",
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                            color = colors.onSurfaceVariantSummary,
                            style = MiuixTheme.textStyles.footnote2,
                        )
                        error?.let {
                            Text(it, modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp), color = colors.error, style = MiuixTheme.textStyles.footnote2)
                        }
                        val columns = prefs.albumColumns.coerceIn(1, 6)
                        val gridLastIndex = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
                        LaunchedEffect(gridLastIndex, gridState.layoutInfo.totalItemsCount, hasNext, loadingMore, loading) {
                            if (gridLastIndex >= 0 && gridLastIndex >= gridState.layoutInfo.totalItemsCount - 6 && hasNext && !loadingMore && !loading) {
                                loadMore()
                            }
                        }
                        LazyVerticalGrid(
                            state = gridState,
                            columns = GridCells.Fixed(columns),
                            modifier = Modifier.fillMaxSize().navigationBarsPadding(),
                            contentPadding = PaddingValues(10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            if (displayItems.isEmpty()) {
                                item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                                    Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text("当前筛选条件下没有匹配内容", color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.body2)
                                        if (hasNext) {
                                            ParkButton(if (loadingMore) "加载中…" else "加载下一页", { loadMore() }, Modifier.padding(top = 8.dp).width(170.dp).height(40.dp), enabled = !loadingMore, primary = false)
                                        }
                                    }
                                }
                            }
                            gridItems(
                                displayItems,
                                key = { "${it.work.source}:${it.work.id}:${it.mediaIndex}:${it.media.id}:${it.count}:${collapseGroups}" },
                            ) { entry ->
                                AlbumGridTile(entry, collapseGroups, colors, runtime) {
                                    if (screen.work != null) {
                                        selected = entry.work
                                        selectedIndex = entry.mediaIndex
                                    } else {
                                        onOpenWork(entry.work)
                                    }
                                }
                            }
                            if (hasNext) {
                                item(key = "album-more", span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                                    Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                                        ParkButton(
                                            if (loadingMore) "加载中…" else "加载更多",
                                            { loadMore() },
                                            Modifier.width(170.dp),
                                            enabled = !loadingMore,
                                            primary = false,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        val dateTarget = datePickerTarget
        val calendar = remember { java.util.Calendar.getInstance() }
        val currentYear = calendar.get(java.util.Calendar.YEAR)
        var pickerYear by remember(dateTarget) { mutableIntStateOf(currentYear) }
        var pickerMonth by remember(dateTarget) {
            mutableIntStateOf(when (dateTarget) {
                "from" -> dateFromMs?.let { ms -> java.util.Calendar.getInstance().apply { timeInMillis = ms }.get(java.util.Calendar.MONTH) } ?: calendar.get(java.util.Calendar.MONTH)
                else -> dateToMs?.let { ms -> java.util.Calendar.getInstance().apply { timeInMillis = ms }.get(java.util.Calendar.MONTH) } ?: calendar.get(java.util.Calendar.MONTH)
            })
        }
        var pickerDay by remember(dateTarget) {
            mutableIntStateOf(when (dateTarget) {
                "from" -> dateFromMs?.let { ms -> java.util.Calendar.getInstance().apply { timeInMillis = ms }.get(java.util.Calendar.DAY_OF_MONTH) } ?: calendar.get(java.util.Calendar.DAY_OF_MONTH)
                else -> dateToMs?.let { ms -> java.util.Calendar.getInstance().apply { timeInMillis = ms }.get(java.util.Calendar.DAY_OF_MONTH) } ?: calendar.get(java.util.Calendar.DAY_OF_MONTH)
            })
        }
        val yearChoices = remember(currentYear) { (currentYear - 10..currentYear + 1).toList() }
        val monthChoices = remember { (1..12).toList() }
        val maxDay = remember(pickerYear, pickerMonth) {
            java.util.Calendar.getInstance().apply {
                set(pickerYear, pickerMonth, 1)
            }.getActualMaximum(java.util.Calendar.DAY_OF_MONTH).coerceAtLeast(1)
        }
        val dayChoices = remember(maxDay) { (1..maxDay).toList() }
        WindowDialog(
            show = dateTarget != null,
            title = if (dateTarget == "from") "选择起始日期" else "选择结束日期",
            onDismissRequest = { datePickerTarget = null },
        ) {
            if (dateTarget != null) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    ParkDropdownRow(
                        title = "年份",
                        items = yearChoices.map { "$it 年" },
                        selectedIndex = yearChoices.indexOf(pickerYear).coerceAtLeast(0),
                        onSelectedIndexChange = { pickerYear = yearChoices.getOrElse(it) { currentYear } },
                    )
                    ParkDropdownRow(
                        title = "月份",
                        items = monthChoices.map { "$it 月" },
                        selectedIndex = pickerMonth.coerceIn(0, 11),
                        onSelectedIndexChange = { pickerMonth = it },
                    )
                    ParkDropdownRow(
                        title = "日期",
                        items = dayChoices.map { "$it 日" },
                        selectedIndex = (pickerDay - 1).coerceIn(0, dayChoices.lastIndex),
                        onSelectedIndexChange = { pickerDay = it + 1 },
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ParkButton("取消", { datePickerTarget = null }, Modifier.weight(1f).height(40.dp), primary = false)
                        ParkButton("确定", {
                            val safeDay = pickerDay.coerceIn(1, maxDay)
                            if (dateTarget == "from") dateFromMs = albumStartOfDay(pickerYear, pickerMonth, safeDay)
                            else dateToMs = albumEndOfDay(pickerYear, pickerMonth, safeDay)
                            dateQuick = "custom"
                            datePickerTarget = null
                        }, Modifier.weight(1f).height(40.dp))
                    }
                }
            }
        }
    }
}

@Composable
internal fun AlbumGridTile(
    entry: AlbumDisplayEntry,
    collapsed: Boolean,
    colors: top.yukonga.miuix.kmp.theme.Colors,
    runtime: LeeParkRuntime? = null,
    onClick: () -> Unit,
) {
    val preview = albumEntryPreview(entry)
    val isVideo = entry.media.kind.equals("video", true)
    var resourcePath by remember(entry.work.source, entry.media.id, entry.media.resourceJson) { mutableStateOf<String?>(null) }
    LaunchedEffect(preview, entry.media.resourceJson, runtime) {
        if (preview.isBlank() && entry.media.resourceJson != null && runtime != null) {
            resourcePath = withContext(Dispatchers.IO) {
                runCatching { runtime.albumPreview(entry.work.source, entry.media.resourceJson).path() }.getOrNull()
            }
        }
    }
    Box(
        Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(10.dp))
            .background(colors.surfaceContainerHigh).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (preview.isNotBlank()) {
            ParkCover(preview, Modifier.fillMaxSize(), entry.work.title.ifBlank { if (isVideo) "视频" else "图片" })
        } else if (resourcePath != null) {
            ParkLocalImage(resourcePath, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                ParkIcon(if (isVideo) "play" else "image", colors.onSurfaceVariantSummary, Modifier.size(28.dp))
                Text(
                    entry.work.title.ifBlank { if (isVideo) "视频" else "照片" }.take(12),
                    modifier = Modifier.padding(top = 2.dp, start = 4.dp, end = 4.dp),
                    color = colors.onSurfaceVariantSummary,
                    style = MiuixTheme.textStyles.footnote2,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (isVideo) {
            Box(
                Modifier.size(38.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.42f)),
                contentAlignment = Alignment.Center,
            ) { ParkIcon("play", Color.White, Modifier.size(20.dp)) }
        }
        if (entry.media.previewOnly || entry.media.locked) {
            Box(
                Modifier.align(Alignment.TopStart).padding(6.dp).size(24.dp).clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.55f)),
                contentAlignment = Alignment.Center,
            ) { ParkIcon("lock", Color.White, Modifier.size(14.dp)) }
        }
        if (collapsed && entry.count > 1) {
            Box(
                Modifier.align(Alignment.TopEnd).padding(6.dp)
                    .clip(RoundedCornerShape(8.dp)).background(colors.primary)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            ) {
                Text(
                    "已收起 ${entry.count} 项",
                    color = colors.onPrimary,
                    style = MiuixTheme.textStyles.footnote2,
                    maxLines = 1,
                )
            }
        }
        Text(
            entry.work.title.ifBlank { if (isVideo) "视频" else "照片" },
            modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.45f)).padding(horizontal = 5.dp, vertical = 3.dp),
            color = Color.White,
            style = MiuixTheme.textStyles.footnote2,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun AlbumPreview(
    runtime: LeeParkRuntime,
    db: ParkDb,
    prefs: ParkPrefs,
    work: ParkWork,
    onBack: () -> Unit,
    initialIndex: Int = 0,
) {
    val colors = MiuixTheme.colorScheme
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val media = remember(work.source, work.id, work.rawJson) { parseAlbumMedia(work) }
    var mediaFilter by remember(work.source, work.id) { mutableStateOf("all") }
    val filteredMedia = remember(media, mediaFilter) {
        when (mediaFilter) {
            "image" -> media.filter { it.kind.equals("image", true) || it.kind.isBlank() }
            "video" -> media.filter { it.kind.equals("video", true) || it.kind.equals("audio", true) }
            "other" -> media.filter { !it.kind.equals("image", true) && !it.kind.equals("video", true) }
            else -> media
        }
    }
    val pagerState = rememberPagerState(initialPage = initialIndex.coerceIn(0, (filteredMedia.size - 1).coerceAtLeast(0))) { filteredMedia.size }
    val paths = remember(work.source, work.id) { androidx.compose.runtime.mutableStateMapOf<Int, String>() }
    val errors = remember(work.source, work.id) { androidx.compose.runtime.mutableStateMapOf<Int, String>() }
    val loadingIdx = remember(work.source, work.id) { androidx.compose.runtime.mutableStateMapOf<Int, Boolean>() }
    var index by remember { mutableIntStateOf(0) }
    var chrome by remember { mutableStateOf(true) }
    var retry by remember { mutableIntStateOf(0) }
    var selectOpen by remember { mutableStateOf(false) }
    var selectLimit by remember(work.source, work.id) { mutableIntStateOf(40) }
    val preload = prefs.preloadPages.coerceIn(0, 4).coerceAtLeast(1)

    LaunchedEffect(mediaFilter) {
        paths.clear(); errors.clear(); loadingIdx.clear()
        if (filteredMedia.isNotEmpty()) runCatching { pagerState.scrollToPage(0) }
    }
    LaunchedEffect(pagerState.currentPage, filteredMedia.size) {
        index = pagerState.currentPage.coerceIn(0, (filteredMedia.size - 1).coerceAtLeast(0))
    }
    fun isVideoItem(item: AlbumMediaItem): Boolean {
        val kind = item.kind.lowercase()
        val url = item.previewUrl.lowercase()
        return kind == "video" || kind == "audio" || url.endsWith(".mp4") || url.endsWith(".webm") || url.contains(".m3u8")
    }
    fun isGifItem(item: AlbumMediaItem): Boolean {
        val kind = item.kind.lowercase()
        val url = item.previewUrl.lowercase()
        return kind == "gif" || kind == "animated" || url.endsWith(".gif") || url.contains(".gif?")
    }
    LaunchedEffect(index, retry) {
        val targets = ((index - preload)..(index + preload)).filter { it in filteredMedia.indices }
        for (i in targets) {
            val item = filteredMedia[i]
            if (paths.containsKey(i) || loadingIdx[i] == true) continue
            if (isVideoItem(item)) continue
            if (isGifItem(item) && item.previewUrl.isNotBlank()) continue
            if (item.previewUrl.isNotBlank() && item.resourceJson == null && !item.fallbackWorkResource) continue
            loadingIdx[i] = true
            scope.launch {
                try {
                    val path = withContext(Dispatchers.IO) {
                        val resource = item.resourceJson ?: if (item.fallbackWorkResource || item.previewUrl.isBlank()) work.id else return@withContext null
                        runtime.albumPreview(work.source, resource).path()
                    }
                    if (path != null) {
                        paths[i] = path
                        errors.remove(i)
                    }
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (t: Throwable) {
                    errors[i] = sourceErrorText(t)
                } finally {
                    loadingIdx[i] = false
                }
            }
        }
    }

    // 离开页面时释放资源（PageImage 缓存文件沿用 Rust 池管理，不主动删除）。
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        HorizontalPager(state = pagerState, modifier = Modifier.fillMaxSize(), beyondViewportPageCount = 1) { page ->
            val item = filteredMedia[page]
            val path = paths[page]
            val err = errors[page]
            if (isVideoItem(item)) {
                AlbumPostVideoPlayer(runtime, work, item, Modifier.fillMaxSize())
            } else if (isGifItem(item) && item.previewUrl.startsWith("http")) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    ParkAnimatedGif(
                        item.previewUrl, Modifier.fillMaxSize(), contentScale = ContentScale.Fit,
                        runtime = runtime, sourceKey = work.source,
                    )
                }
            } else if (path != null) {
                AlbumZoomableImage(path = path, contentDescription = work.title)
            } else if (item.previewUrl.isNotBlank() && !item.fallbackWorkResource) {
                AlbumZoomableImage(url = item.previewUrl, contentDescription = work.title)
            } else if (err != null) {
                Column(
                    Modifier.fillMaxSize().padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(err, color = Color.White, style = MiuixTheme.textStyles.body1, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ParkButton("重试", { retry++ }, Modifier.height(42.dp))
                    }
                }
            } else {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("正在解析图片 ${page + 1}/${filteredMedia.size}…", color = Color.White.copy(alpha = 0.8f), style = MiuixTheme.textStyles.body2)
                }
            }
        }
        if (chrome) {
            Row(
                Modifier.align(Alignment.TopCenter).fillMaxWidth().background(Color.Black.copy(alpha = 0.55f))
                    .statusBarsPadding().padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(42.dp).clip(CircleShape).clickable(onClick = onBack), contentAlignment = Alignment.Center) {
                    ParkIcon("back", Color.White, Modifier.size(22.dp))
                }
                Text(
                    work.title + "  ${index + 1}/${filteredMedia.size}",
                    modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
                    color = Color.White,
                    style = MiuixTheme.textStyles.body2,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                ParkTextButton("选页", { selectLimit = 40; selectOpen = true }, color = Color.White)
                ParkTextButton("筛选", {
                    mediaFilter = when (mediaFilter) { "all" -> "image"; "image" -> "video"; else -> "all" }
                }, color = Color.White)
            }
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
                // 底部缩略图胶片/画廊条：已预加载的预览图或页码
                Row(
                    Modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.55f))
                        .horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    filteredMedia.forEachIndexed { i, item ->
                        Box(
                            Modifier.size(width = 36.dp, height = 46.dp).clip(RoundedCornerShape(6.dp))
                                .background(if (i == index) Color.White.copy(alpha = 0.28f) else Color.White.copy(alpha = 0.08f))
                                .clickable {
                                    scope.launch { pagerState.animateScrollToPage(i.coerceIn(0, filteredMedia.lastIndex)) }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            val thumb = paths[i] ?: item.previewUrl.takeIf { it.isNotBlank() }
                            if (thumb != null) {
                                if (thumb.startsWith("http")) {
                                    ParkCover(thumb, Modifier.fillMaxSize(), "缩略图", contentScale = ContentScale.Crop)
                                } else {
                                    ParkLocalThumb(thumb, Modifier.fillMaxSize(), reqSize = 120, contentScale = ContentScale.Crop)
                                }
                            } else {
                                Text("${i + 1}", color = Color.White.copy(alpha = 0.75f), style = MiuixTheme.textStyles.footnote2)
                            }
                        }
                    }
                }
                Row(
                    Modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.55f))
                        .navigationBarsPadding().padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ParkTextButton("上一张", {
                        if (index > 0) scope.launch { pagerState.animateScrollToPage(index - 1) }
                    }, enabled = index > 0, color = Color.White)
                    Text(
                        "${work.source} · " + when (mediaFilter) { "image" -> "仅图片"; "video" -> "视频/音频"; "other" -> "其他"; else -> "全部类型" } +
                            " · 预加载前后 $preload 张 · 双指缩放 / 双击还原",
                        modifier = Modifier.weight(1f),
                        color = Color.White.copy(alpha = 0.85f),
                        style = MiuixTheme.textStyles.footnote2,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                    )
                    ParkTextButton("下一张", {
                        if (index < filteredMedia.lastIndex) scope.launch { pagerState.animateScrollToPage(index + 1) }
                    }, enabled = index < filteredMedia.lastIndex, color = Color.White)
                }
            }
        }
    }
    ParkBottomSheet(selectOpen, { selectOpen = false }, title = "选择起始页（${filteredMedia.size}）") {
        if (selectOpen) {
            Column(Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ParkChip("全部", mediaFilter == "all") { mediaFilter = "all"; selectLimit = 40 }
                    ParkChip("图片", mediaFilter == "image") { mediaFilter = "image"; selectLimit = 40 }
                    ParkChip("视频/音频", mediaFilter == "video") { mediaFilter = "video"; selectLimit = 40 }
                    ParkChip("其他", mediaFilter == "other") { mediaFilter = "other"; selectLimit = 40 }
                }
                val shown = filteredMedia.take(selectLimit.coerceAtLeast(40))
                LazyVerticalGrid(
                    columns = GridCells.Fixed(4),
                    modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp).padding(top = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    gridItemsIndexed(shown, key = { idx, _ -> "pick:$idx" }) { i, item ->
                        val thumb = paths[i] ?: item.previewUrl.takeIf { it.isNotBlank() }
                        Box(
                            Modifier.height(70.dp).clip(RoundedCornerShape(8.dp))
                                .background(if (i == index) colors.primary.copy(alpha = 0.25f) else colors.surfaceContainer)
                                .clickable {
                                    selectOpen = false
                                    scope.launch { pagerState.animateScrollToPage(i.coerceIn(0, filteredMedia.lastIndex)) }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (thumb != null) {
                                ParkLocalThumb(thumb, Modifier.fillMaxSize(), reqSize = 120, contentScale = ContentScale.Crop)
                            } else {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text("${i + 1}", color = colors.onSurface, style = MiuixTheme.textStyles.body2)
                                    val kindText = when (item.kind.lowercase()) { "video" -> "视频"; "audio" -> "音频"; "image" -> "图片"; else -> item.kind.ifBlank { "媒体" } }
                                    Text(kindText, color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote2)
                                }
                            }
                        }
                    }
                }
                if (filteredMedia.size > shown.size) {
                    Box(Modifier.fillMaxWidth().padding(top = 6.dp), contentAlignment = Alignment.Center) {
                        ParkButton("按需加载更多（还有 ${filteredMedia.size - shown.size}）", {
                            selectLimit += 40
                        }, Modifier.height(40.dp), primary = false)
                    }
                }
            }
        }
    }
}

@Composable
private fun AlbumPostVideoPlayer(
    runtime: LeeParkRuntime,
    work: ParkWork,
    item: AlbumMediaItem,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var status by remember(item.id, item.resourceJson) { mutableStateOf("正在解析帖子视频…") }
    var location by remember(item.id, item.resourceJson) { mutableStateOf<String?>(null) }
    var postVideo by remember(item.id) { mutableStateOf<uniffi.park_ffi.PostVideo?>(null) }
    val directUrl = item.previewUrl.takeIf { it.startsWith("http://") || it.startsWith("https://") || it.startsWith("file://") }

    LaunchedEffect(item.id, item.resourceJson, item.previewUrl) {
        status = "正在解析帖子视频…"
        location = null
        val resource = item.resourceJson
        if (resource != null) {
            try {
                val resolved = withContext(Dispatchers.IO) {
                    val raw = runCatching { JSONObject(resource) }.getOrDefault(JSONObject())
                    val attachment = JSONObject().apply {
                        put("type", "video")
                        if (raw.has("resource") && raw.optJSONObject("resource") != null) {
                            put("resource", raw.optJSONObject("resource"))
                        } else {
                            put("resource", raw)
                        }
                        if (raw.optString("url").isNotBlank()) put("url", raw.optString("url"))
                        put("episodeId", raw.optString("episodeId").ifBlank { item.id })
                    }
                    val opened = runtime.withRequest { req ->
                        runtime.source.openPostVideo(work.source, work.id, item.id, attachment.toString(), req)
                    }
                    runCatching { postVideo?.close() }
                    postVideo = opened
                    opened.location()
                }
                if (resolved.isNotBlank()) {
                    location = resolved
                    return@LaunchedEffect
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                if (directUrl == null) status = "帖子视频解析失败：${t.message ?: sourceErrorText(t)}"
            }
        }
        if (directUrl != null) location = directUrl else if (location == null) status = "该媒体没有可播放的视频地址"
    }
    DisposableEffect(item.id) {
        onDispose {
            runCatching { postVideo?.close() }
            postVideo = null
        }
    }
    val loc = location
    if (loc == null) {
        Box(modifier.background(Color.Black), contentAlignment = Alignment.Center) {
            Text(status, modifier = Modifier.padding(16.dp), color = Color.White, style = MiuixTheme.textStyles.footnote1, textAlign = TextAlign.Center)
        }
        return
    }
    val player = remember(loc) { ExoPlayer.Builder(context).build() }
    var playing by remember(loc) { mutableStateOf(true) }
    var position by remember(loc) { mutableStateOf(0L) }
    var duration by remember(loc) { mutableStateOf(0L) }
    DisposableEffect(player, loc) {
        player.setMediaItem(MediaItem.fromUri(loc))
        player.repeatMode = Player.REPEAT_MODE_ONE
        player.prepare()
        player.playWhenReady = true
        onDispose { runCatching { player.release() } }
    }
    LaunchedEffect(player, loc) {
        while (true) {
            playing = player.isPlaying
            position = player.currentPosition.coerceAtLeast(0L)
            duration = player.duration.coerceAtLeast(0L)
            kotlinx.coroutines.delay(400)
        }
    }
    Box(modifier.background(Color.Black)) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                SurfaceView(ctx).also { surface ->
                    player.setVideoSurfaceView(surface)
                }
            },
        )
        // 轻点切换播放/暂停，底部显示状态
        Box(
            Modifier.fillMaxSize().pointerInput(player) {
                detectTapGestures(onTap = {
                    playing = !player.isPlaying
                    if (playing) player.play() else player.pause()
                })
            },
        )
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp)) {
            if (duration > 0) {
                ParkProgressBar(position, duration, Modifier.fillMaxWidth()) { fraction ->
                    player.seekTo((duration * fraction).toLong())
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text(formatDuration(position), color = Color.White.copy(alpha = 0.85f), style = MiuixTheme.textStyles.footnote2)
                Text(
                    if (playing) "帖子视频 · 循环播放 · 轻点暂停" else "已暂停 · 轻点播放",
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(Color.Black.copy(alpha = 0.5f)).padding(horizontal = 8.dp, vertical = 2.dp),
                    color = Color.White, style = MiuixTheme.textStyles.footnote2,
                )
                Text(formatDuration(duration), color = Color.White.copy(alpha = 0.85f), style = MiuixTheme.textStyles.footnote2)
            }
        }
    }
}

@Composable
private fun AlbumZoomableImage(path: String? = null, url: String? = null, contentDescription: String) {
    var scale by remember(path, url) { mutableFloatStateOf(1f) }
    var panX by remember(path, url) { mutableFloatStateOf(0f) }
    var panY by remember(path, url) { mutableFloatStateOf(0f) }
    Box(
        Modifier.fillMaxSize().clipToBounds()
            .pointerInput(path, url) {
                detectTransformGestures { _, pan, zoom, _ ->
                    scale = (scale * zoom).coerceIn(1f, 5f)
                    if (scale > 1f) {
                        panX = (panX + pan.x).coerceIn(-1200f, 1200f)
                        panY = (panY + pan.y).coerceIn(-1600f, 1600f)
                    } else { panX = 0f; panY = 0f }
                }
            }
            .pointerInput(path, url) {
                detectTapGestures(onDoubleTap = {
                    if (scale > 1f) { scale = 1f; panX = 0f; panY = 0f } else scale = 2f
                })
            },
    ) {
        val layer = Modifier.fillMaxSize().graphicsLayer {
            scaleX = scale; scaleY = scale; translationX = panX; translationY = panY
        }
        if (path != null) {
            ParkLocalImage(path, layer, contentScale = ContentScale.Fit)
        } else if (!url.isNullOrBlank()) {
            ParkCover(url, layer, placeholder = contentDescription, contentScale = ContentScale.Fit)
        }
    }
}

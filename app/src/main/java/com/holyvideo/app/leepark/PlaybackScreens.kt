@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.holyvideo.app.leepark

import android.app.Activity
import android.content.Context
import android.media.AudioManager
import android.speech.tts.TextToSpeech
import android.view.SurfaceView
import android.view.ViewGroup
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items as listItems
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.Leepark.Lee_park.VoicePlaybackService
import io.flutter.plugin.common.MethodChannel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import uniffi.park_ffi.BrowseMethod
import uniffi.park_ffi.ChapterKey
import uniffi.park_ffi.NovelDocument
import uniffi.park_ffi.OnlineGame
import uniffi.park_ffi.PlaybackSession
import uniffi.park_ffi.VideoLine
import uniffi.park_ffi.VideoLines
import uniffi.park_ffi.VoiceCue

private val noopChannelResult = object : MethodChannel.Result {
    override fun success(result: Any?) {}
    override fun error(errorCode: String, errorMessage: String?, errorDetails: Any?) {}
    override fun notImplemented() {}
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
private fun ParkProgressBar(
    position: Long,
    duration: Long,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onSeek: (Float) -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val fraction = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
    var widthPx by remember { mutableIntStateOf(1) }
    Box(
        modifier
            .height(28.dp)
            .fillMaxWidth()
            .onSizeChanged { widthPx = it.width.coerceAtLeast(1) }
            .pointerInput(enabled, duration) {
                if (!enabled || duration <= 0) return@pointerInput
                detectTapGestures { offset ->
                    onSeek((offset.x / size.width).coerceIn(0f, 1f))
                }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(Color.White.copy(alpha = 0.32f)))
        Box(Modifier.fillMaxWidth(fraction).height(4.dp).clip(RoundedCornerShape(2.dp)).background(colors.primary))
        Box(
            Modifier
                .offset { IntOffset((widthPx * fraction - 6.dp.toPx()).toInt(), 0) }
                .size(12.dp)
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
) {
    val colors = MiuixTheme.colorScheme
    val context = LocalContext.current
    val activity = context as? Activity
    val view = LocalView.current
    val configuration = LocalConfiguration.current
    var chapters by remember(work.source, work.id) { mutableStateOf<List<ParkChapter>>(emptyList()) }
    var activeChapter by remember(work.source, work.id, chapterId) { mutableStateOf(chapterId ?: "") }
    var selectedLine by remember { mutableIntStateOf(0) }
    var lines by remember { mutableStateOf<VideoLines?>(null) }
    var session by remember { mutableStateOf<PlaybackSession?>(null) }
    var options by remember { mutableStateOf<List<VideoLine>>(emptyList()) }
    var videoUrl by remember { mutableStateOf<String?>(null) }
    var webUrl by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    var fullscreen by remember { mutableStateOf(false) }
    var controlsVisible by remember { mutableStateOf(true) }
    var episodesOpen by remember { mutableStateOf(false) }
    var playlistOpen by remember { mutableStateOf(false) }
    var playing by remember { mutableStateOf(false) }
    var position by remember { mutableStateOf(0L) }
    var duration by remember { mutableStateOf(0L) }
    var isLive by remember { mutableStateOf(work.category == "live") }
    var gestureHint by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    val player = remember { ExoPlayer.Builder(context).build() }
    DisposableEffect(player) {
        onDispose {
            runCatching { player.release() }
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            runCatching { session?.revoke(); session?.close() }
            runCatching { lines?.close() }
        }
    }

    LaunchedEffect(work.source, work.id) {
        chapters = resolveChapters(runtime, db, work)
        if (activeChapter.isBlank()) activeChapter = chapters.firstOrNull()?.id ?: "_"
        isLive = runCatching {
            val manifest = JSONObject(runtime.sourceManifestJson(work.source))
            manifest.optString("category") == "live" || manifest.optString("type") == "live"
        }.getOrDefault(isLive)
    }

    LaunchedEffect(activeChapter, selectedLine, retry) {
        loading = true
        error = null
        webUrl = null
        videoUrl = null
        playing = false
        runCatching { player.stop() }
        try {
            val loaded = withContext(Dispatchers.IO) {
                val fresh = runtime.videoLines(work.source, work.id, activeChapter)
                val web = fresh.webPlayback()
                if (web != null) {
                    LoadedVideo(fresh, emptyList(), null, web.url(), null)
                } else {
                    val opts = fresh.options()
                    if (opts.isEmpty()) throw IllegalStateException("没有可用的播放线路")
                    val index = selectedLine.coerceIn(0, opts.size - 1)
                    val route = runtime.withRequest { req -> fresh.play(index, req) }
                    LoadedVideo(fresh, opts, route.localUrl(), null, route)
                }
            }
            runCatching { session?.revoke(); session?.close(); lines?.close() }
            lines = loaded.lines
            options = loaded.options
            session = loaded.session
            webUrl = loaded.webUrl
            videoUrl = loaded.url
            if (loaded.url != null) {
                player.setMediaItem(MediaItem.fromUri(loaded.url))
                player.setPlaybackSpeed(prefs.playbackSpeed)
                player.prepare()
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
            position = player.currentPosition.coerceAtLeast(0L)
            val d = player.duration
            duration = if (d > 0) d else 0L
            if (player.playbackState == Player.STATE_ENDED) {
                playing = false
                val next = chapters.getOrNull(chapters.indexOfFirst { it.id == activeChapter } + 1)
                if (next != null) activeChapter = next.id
            }
            delay(300)
        }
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

    BackHandler(enabled = fullscreen) { fullscreen = false }

    val stage: @Composable (Modifier) -> Unit = { stageModifier ->
        Box(stageModifier.background(Color.Black)) {
            if (videoUrl != null) {
                ExoSurface(player, Modifier.fillMaxSize())
            } else if (webUrl != null) {
                val targetUrl = webUrl.orEmpty()
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        WebView(ctx).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(v: WebView?, r: android.webkit.WebResourceRequest?): Boolean = false
                            }
                            loadUrl(targetUrl)
                        }
                    },
                )
            }
            if (loading) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("正在解析播放地址…", color = Color.White, style = MiuixTheme.textStyles.body2)
            }
            if (error != null) Column(
                Modifier.fillMaxSize().padding(16.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(error ?: "", color = Color.White, style = MiuixTheme.textStyles.body2, textAlign = TextAlign.Center)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ParkButton("重试", { retry++ }, Modifier.height(40.dp))
                    ParkButton("旧版播放", { LeeparkLegacyBridge.openLegacy(context) }, Modifier.height(40.dp), primary = false)
                }
            }
            // 手势：单击显隐控制栏，双击播放/暂停，拖动左右快进、上下调亮度/音量。
            Box(
                Modifier.fillMaxSize().pointerInput(videoUrl, duration) {
                    detectTapGestures(
                        onTap = { controlsVisible = !controlsVisible },
                        onDoubleTap = {
                            if (player.isPlaying) player.pause() else player.play()
                        },
                    )
                },
            )
            if (videoUrl != null) {
                var dragAccum by remember { mutableStateOf(0f) }
                var dragKind by remember { mutableStateOf("") }
                Box(
                    Modifier.fillMaxSize().pointerInput(duration, isLive) {
                        detectDragGestures(
                            onDragStart = { start ->
                                dragAccum = 0f
                                val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                                dragKind = if (isLive) {
                                    if (start.x < size.width / 2f) "brightness" else "volume"
                                } else if (start.x < size.width / 2f && kotlin.math.abs(start.y) > 0) {
                                    "seek-or-vertical"
                                } else "seek-or-vertical"
                            },
                            onDragEnd = {
                                if (dragKind == "seek" && duration > 0) {
                                    val target = (position + dragAccum / size.width * duration).toLong()
                                    player.seekTo(target.coerceIn(0L, duration))
                                }
                                gestureHint = null
                                dragKind = ""
                            },
                            onDragCancel = { gestureHint = null; dragKind = "" },
                            onDrag = { change, drag ->
                                change.consume()
                                val first = dragKind.isEmpty() || dragKind == "seek-or-vertical"
                                if (dragKind == "seek-or-vertical" && kotlin.math.abs(drag.x) > kotlin.math.abs(drag.y)) dragKind = "seek"
                                if (dragKind == "seek-or-vertical" && kotlin.math.abs(drag.y) >= kotlin.math.abs(drag.x)) {
                                    dragKind = if (change.position.x < size.width / 2f) "brightness" else "volume"
                                }
                                when (dragKind) {
                                    "seek" -> {
                                        dragAccum += drag.x
                                        val delta = dragAccum / size.width * duration
                                        gestureHint = "${formatDuration((position + delta).toLong())} / ${formatDuration(duration)}"
                                    }
                                    "brightness" -> {
                                        val window = activity?.window ?: return@detectDragGestures
                                        val current = window.attributes.screenBrightness.takeIf { it >= 0f } ?: 0.5f
                                        val next = (current - drag.y / size.height).coerceIn(0.02f, 1f)
                                        window.attributes = window.attributes.apply { screenBrightness = next }
                                        gestureHint = "亮度 ${(next * 100).toInt()}%"
                                    }
                                    "volume" -> {
                                        val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return@detectDragGestures
                                        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                                        val current = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
                                        val delta = (-drag.y / size.height * max).toInt()
                                        val next = (current + delta).coerceIn(0, max)
                                        audio.setStreamVolume(AudioManager.STREAM_MUSIC, next, 0)
                                        gestureHint = "音量 ${(next * 100 / max)}%"
                                    }
                                }
                                if (first) Unit
                            },
                        )
                    }.pointerInput(videoUrl) { detectTapGestures() },
                )
            }
            gestureHint?.let {
                Box(
                    Modifier.align(Alignment.Center).clip(RoundedCornerShape(12.dp)).background(Color.Black.copy(alpha = 0.65f)).padding(horizontal = 14.dp, vertical = 8.dp),
                ) { Text(it, color = Color.White, style = MiuixTheme.textStyles.body1) }
            }
            if ((videoUrl != null || webUrl != null) && controlsVisible) {
                // 顶部控制条：返回 + 标题 + 直播角标 + 弹幕开关/区域 + 倍速 + 选集 + 全屏
                Row(
                    Modifier.align(Alignment.TopCenter).fillMaxWidth().background(Color.Black.copy(alpha = 0.48f))
                        .statusBarsPadding().padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.size(42.dp).clip(CircleShape).clickable {
                            if (fullscreen) fullscreen = false else onBack()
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
                    StageAction("弹", if (prefs.danmakuOn) Color.White else Color.White.copy(alpha = 0.5f)) {
                        prefs.changeDanmaku(!prefs.danmakuOn)
                        gestureHint = "弹幕${if (!prefs.danmakuOn) "已关闭" else "已开启"}（区域：${danmakuAreaLabel(prefs.danmakuArea)}）"
                        scope.launch { delay(1200); gestureHint = null }
                    }
                    StageAction("区") {
                        val next = nextDanmakuArea(prefs.danmakuArea)
                        prefs.changeDanmakuArea(next)
                        gestureHint = "弹幕区域：${danmakuAreaLabel(next)}"
                        scope.launch { delay(1200); gestureHint = null }
                    }
                    StageAction("${prefs.playbackSpeed}x") {
                        val speeds = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
                        val next = speeds[(speeds.indexOfFirst { kotlin.math.abs(it - prefs.playbackSpeed) < 0.01f } + 1).mod(speeds.size)]
                        prefs.changePlaybackSpeed(next)
                        player.setPlaybackSpeed(next)
                    }
                    if (options.size > 1) {
                        StageAction("源") { episodesOpen = true }
                    }
                    StageAction("集") { episodesOpen = true }
                    Box(
                        Modifier.size(42.dp).clip(CircleShape).clickable { fullscreen = !fullscreen },
                        contentAlignment = Alignment.Center,
                    ) { ParkIcon("fullscreen", Color.White, Modifier.size(21.dp)) }
                }
                // 中央播放/暂停
                Box(
                    Modifier.align(Alignment.Center).size(64.dp).clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.45f))
                        .clickable { if (player.isPlaying) player.pause() else player.play() },
                    contentAlignment = Alignment.Center,
                ) { ParkIcon(if (playing) "pause" else "play", Color.White, Modifier.size(32.dp)) }
                // 底部进度（直播只显示角标和 LIVE 文案，不提供拖动）
                Column(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color.Black.copy(alpha = 0.48f))
                        .navigationBarsPadding().padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    if (!isLive) {
                        ParkProgressBar(position = position, duration = duration, enabled = videoUrl != null) { fraction ->
                            if (duration > 0) player.seekTo((duration * fraction).toLong())
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(formatDuration(position), color = Color.White, style = MiuixTheme.textStyles.footnote2)
                            Text(
                                " / ${formatDuration(duration)}",
                                color = Color.White.copy(alpha = 0.7f),
                                style = MiuixTheme.textStyles.footnote2,
                            )
                            Spacer(Modifier.weight(1f))
                            if (prefs.danmakuOn) {
                                Text(
                                    "弹幕 · ${danmakuAreaLabel(prefs.danmakuArea)}",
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
                                if (prefs.danmakuOn) "弹幕聊天 · ${danmakuAreaLabel(prefs.danmakuArea)}" else "弹幕已关闭",
                                color = Color.White.copy(alpha = 0.8f),
                                style = MiuixTheme.textStyles.footnote2,
                            )
                        }
                    }
                }
            }
        }
    }

    if (fullscreen) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            stage(Modifier.fillMaxSize())
        }
    } else {
        Box(Modifier.fillMaxSize().background(colors.background)) {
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
                            val chapterTitle = chapters.firstOrNull { it.id == activeChapter }?.title
                            Text(
                                listOf(work.source, parkDomainNames[work.mediaKind] ?: work.mediaKind, chapterTitle.orEmpty())
                                    .filter { it.isNotBlank() }.joinToString(" · "),
                                modifier = Modifier.padding(top = 4.dp),
                                color = colors.onSurfaceVariantSummary,
                                style = MiuixTheme.textStyles.footnote1,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    item("actions") {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (chapters.size > 1) ParkButton("选集", { episodesOpen = true }, Modifier.height(42.dp), primary = false)
                            if (options.size > 1) ParkButton("线路", { episodesOpen = true }, Modifier.height(42.dp), primary = false)
                            ParkButton("作者播单", { playlistOpen = true }, Modifier.height(42.dp), primary = false)
                            ParkButton("旧版", { LeeparkLegacyBridge.openLegacy(context) }, Modifier.height(42.dp), primary = false)
                        }
                    }
                    if (isLive) item("live-note") {
                        ParkCard {
                            Text(
                                "直播源：保留直播角标、弹幕开关/区域与直播聊天 overlay 的入口。原生首版视频轨可走 Rust 解析的播放地址；实时聊天与录制由 Rust 核心提供接口（listenLiveChat / createRecording），控制层尚未接入，请在旧版查看聊天与录制。",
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
                    item("tip") {
                        Text(
                            "手势：单击显隐控制栏 · 双击播放/暂停 · 左右拖动快进 · 上下拖动调亮度/音量（左半亮度、右半音量）",
                            color = colors.onSurfaceVariantSummary,
                            style = MiuixTheme.textStyles.footnote2,
                        )
                    }
                }
            }
        }
    }

    if (episodesOpen) {
        ParkBottomSheet(true, { episodesOpen = false }, title = "选集与线路") {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (options.isNotEmpty()) {
                    Text("播放线路", color = MiuixTheme.colorScheme.onSurface, style = MiuixTheme.textStyles.body1)
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        options.forEachIndexed { index, line ->
                            ParkChip(line.label.ifBlank { "线路 ${index + 1}" }, selectedLine == index) {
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
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        chapters.take(100).forEach { chapter ->
                            ParkChip(chapter.title, chapter.id == activeChapter) {
                                activeChapter = chapter.id
                                episodesOpen = false
                            }
                        }
                    }
                }
                if (chapters.isEmpty() && options.isEmpty()) {
                    Text("这个作品没有更多选集", color = MiuixTheme.colorScheme.onSurfaceVariantSummary, style = MiuixTheme.textStyles.body2)
                }
            }
        }
    }
    if (playlistOpen) {
        ParkBottomSheet(true, { playlistOpen = false }, title = "作者播单") {
            val author = runCatching {
                val obj = JSONObject(work.rawJson)
                obj.optJSONArray("authors")?.optString(0)?.takeIf { it.isNotBlank() }
                    ?: obj.optString("author").takeIf { it.isNotBlank() }
                    ?: obj.optString("uploader").takeIf { it.isNotBlank() }
            }.getOrNull()
            Text(
                if (author != null) "作者：$author\n作者播单页在原生首版只保留入口；可在旧版播放器中查看完整作者播单与自动连播。"
                else "未识别到作者信息；作者播单页在原生首版保留入口，完整页面请使用旧版播放器。",
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                style = MiuixTheme.textStyles.body2,
            )
            Spacer(Modifier.height(10.dp))
            ParkButton("在旧版打开播单", { LeeparkLegacyBridge.openLegacy(context) }, Modifier.fillMaxWidth().height(44.dp), primary = false)
        }
    }
}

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

/** 短视频：竖滑流、右侧信息按钮、底部进度条紧邻简介、避让安全区、黑底浅色导航图标。 */
@Composable
fun ShortVideoScreen(
    runtime: LeeParkRuntime,
    db: ParkDb,
    prefs: ParkPrefs,
    screen: ParkScreen.ShortVideo,
    onBack: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val context = LocalContext.current
    val view = LocalView.current
    val activity = context as? Activity
    var items by remember { mutableStateOf<List<ParkWork>>(emptyList()) }
    var sourceKey by remember { mutableStateOf(screen.source) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var retry by remember { mutableIntStateOf(0) }

    DisposableEffect(Unit) {
        val controller = activity?.let { WindowCompat.getInsetsController(it.window, view) }
        controller?.isAppearanceLightStatusBars = false
        controller?.isAppearanceLightNavigationBars = false
        onDispose {
            controller?.isAppearanceLightStatusBars = isLightBackground(colors.background)
            controller?.isAppearanceLightNavigationBars = isLightBackground(colors.background)
        }
    }

    LaunchedEffect(screen.work, screen.source, retry) {
        loading = true
        error = null
        try {
            val result = withContext(Dispatchers.IO) {
                if (screen.work != null) return@withContext listOf(screen.work)
                val candidates = sourceKey ?: run {
                    val sites = SourceSite.parseArray(runtime.discoverySourcesJson())
                    sites.firstOrNull {
                        it.enabled && !it.unavailable && (it.category == "shortvideo" || it.type == "shortVideo") && it.feed
                    }?.key
                }
                if (candidates == null) return@withContext emptyList()
                sourceKey = candidates
                val manifest = runCatching { JSONObject(runtime.sourceManifestJson(candidates)) }.getOrDefault(JSONObject())
                val feed = manifest.optString("defaultFeed").ifBlank {
                    manifest.optJSONArray("feeds")?.optJSONObject(0)?.optString("key").orEmpty()
                }.ifBlank { "browse" }
                val option = JSONObject().apply {
                    put("page", 1); put("cursor", JSONObject.NULL)
                    put("options", JSONObject()); put("common", JSONObject())
                }
                val response = runtime.browse(candidates, BrowseMethod.FEED, JSONArray().put(feed).put(option).toString())
                parseBrowseItems(candidates, response.content.orEmpty()).take(30)
            }
            items = result
            if (result.isEmpty()) error = "没有可播放的短视频"
        } catch (t: Throwable) {
            error = sourceErrorText(t)
        } finally {
            loading = false
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        when {
            loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("正在加载短视频…", color = Color.White, style = MiuixTheme.textStyles.body2)
            }
            error != null -> Column(
                Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(error ?: "", color = Color.White, style = MiuixTheme.textStyles.body1, textAlign = TextAlign.Center)
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ParkButton("重试", { retry++ }, Modifier.height(44.dp))
                    ParkButton("返回", onBack, Modifier.height(44.dp), primary = false)
                    ParkButton("旧版", { LeeparkLegacyBridge.openLegacy(context) }, Modifier.height(44.dp), primary = false)
                }
            }
            else -> {
                val pagerState = rememberPagerState { items.size }
                VerticalPager(state = pagerState, modifier = Modifier.fillMaxSize()) { index ->
                    val work = items[index]
                    ShortVideoItem(
                        work = work, runtime = runtime, db = db, prefs = prefs,
                        active = pagerState.currentPage == index,
                        onBack = onBack,
                        onOpenDetail = { /* 进入详情由信息按钮的“更多”在旧版打开，原生先保留入口 */ },
                    )
                }
            }
        }
        if (!loading && error == null && items.isNotEmpty()) {
            Box(
                Modifier.align(Alignment.TopStart).statusBarsPadding().padding(12.dp)
                    .size(42.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.35f))
                    .clickable(onClick = onBack),
                contentAlignment = Alignment.Center,
            ) { ParkIcon("back", Color.White, Modifier.size(22.dp)) }
        }
    }
}

@Composable
private fun ShortVideoItem(
    work: ParkWork,
    runtime: LeeParkRuntime,
    db: ParkDb,
    prefs: ParkPrefs,
    active: Boolean,
    onBack: () -> Unit,
    onOpenDetail: () -> Unit,
) {
    val context = LocalContext.current
    val colors = MiuixTheme.colorScheme
    var url by remember(work.source, work.id) { mutableStateOf<String?>(null) }
    var error by remember(work.source, work.id) { mutableStateOf<String?>(null) }
    var session by remember { mutableStateOf<PlaybackSession?>(null) }
    var lines by remember { mutableStateOf<VideoLines?>(null) }
    var playing by remember { mutableStateOf(false) }
    var position by remember { mutableStateOf(0L) }
    var duration by remember { mutableStateOf(0L) }
    var muted by remember { mutableStateOf(prefs.shortMuted) }
    var favorite by remember(work.source, work.id) { mutableStateOf(work.favorite) }
    val player = remember { ExoPlayer.Builder(context).build() }
    val scope = rememberCoroutineScope()

    DisposableEffect(player) {
        onDispose { runCatching { player.release() } }
    }
    DisposableEffect(Unit) {
        onDispose {
            runCatching { session?.revoke(); session?.close(); lines?.close() }
        }
    }

    LaunchedEffect(active, work.source, work.id) {
        if (!active) {
            runCatching { player.pause() }
            return@LaunchedEffect
        }
        if (url != null) {
            runCatching { player.play() }
            return@LaunchedEffect
        }
        error = null
        try {
            val loaded = withContext(Dispatchers.IO) {
                val freshLines = runtime.videoLines(work.source, work.id, "_")
                val opts = freshLines.options()
                if (opts.isEmpty()) throw IllegalStateException("没有可播放的视频")
                val index = opts.indexOfFirst { it.preferred }.coerceAtLeast(0)
                val route = runtime.withRequest { req -> freshLines.play(index, req) }
                Triple(freshLines, route, route.localUrl())
            }
            lines = loaded.first
            session = loaded.second
            url = loaded.third
            player.setMediaItem(MediaItem.fromUri(loaded.third))
            player.volume = if (muted) 0f else 1f
            player.prepare()
            player.playWhenReady = true
            player.repeatMode = Player.REPEAT_MODE_ONE
        } catch (t: Throwable) {
            error = sourceErrorText(t)
        }
    }

    LaunchedEffect(url, active) {
        while (isActive && active && url != null) {
            playing = player.isPlaying
            position = player.currentPosition.coerceAtLeast(0L)
            val d = player.duration
            duration = if (d > 0) d else 0L
            delay(250)
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (url != null) {
            ExoSurface(player, Modifier.fillMaxSize())
            Box(
                Modifier.fillMaxSize().pointerInput(Unit) {
                    detectTapGestures(onTap = {
                        muted = !muted
                        player.volume = if (muted) 0f else 1f
                        prefs.changeShortMuted(muted)
                    })
                },
            )
        } else if (error != null) {
            Column(
                Modifier.fillMaxSize().padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                ParkCover(work.cover, Modifier.size(width = 150.dp, height = 200.dp).clip(RoundedCornerShape(16.dp)), work.title)
                Text(error ?: "", modifier = Modifier.padding(top = 14.dp), color = Color.White, style = MiuixTheme.textStyles.body2, textAlign = TextAlign.Center)
                Spacer(Modifier.height(10.dp))
                ParkButton("旧版播放", { LeeparkLegacyBridge.openLegacy(context) }, Modifier.height(42.dp), primary = false)
            }
        } else {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("加载中…", color = Color.White.copy(alpha = 0.8f), style = MiuixTheme.textStyles.body2)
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
                Text("详情", color = Color.White, style = MiuixTheme.textStyles.footnote2)
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    Modifier.size(46.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.35f))
                        .clickable { LeeparkLegacyBridge.openLegacy(context) },
                    contentAlignment = Alignment.Center,
                ) { ParkIcon("more", Color.White, Modifier.size(22.dp)) }
                Text("更多", color = Color.White, style = MiuixTheme.textStyles.footnote2)
            }
            Box(
                Modifier.size(38.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.35f))
                    .clickable { muted = !muted; player.volume = if (muted) 0f else 1f },
                contentAlignment = Alignment.Center,
            ) { ParkIcon("audio", if (muted) Color.White.copy(alpha = 0.45f) else Color.White, Modifier.size(20.dp)) }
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
                enabled = duration > 0,
            ) { fraction -> if (duration > 0) player.seekTo((duration * fraction).toLong()) }
            Text(
                work.title,
                color = Color.White,
                style = MiuixTheme.textStyles.body1,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                "${work.source} · ${parkDomainNames[work.mediaKind] ?: work.mediaKind.ifBlank { "短视频" }} · 灰色竖滑切换",
                modifier = Modifier.padding(top = 3.dp),
                color = Color.White.copy(alpha = 0.75f),
                style = MiuixTheme.textStyles.footnote2,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 小说阅读器：滚动阅读、主题、字号/行距、章节切换与 TTS 朗读入口。 */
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
    var chapters by remember(work.source, work.id) { mutableStateOf<List<ParkChapter>>(emptyList()) }
    var activeChapter by remember(work.source, work.id, chapterId) { mutableStateOf(chapterId ?: "") }
    var document by remember { mutableStateOf<NovelDocument?>(null) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    var settingsOpen by remember { mutableStateOf(false) }
    var speaking by remember { mutableStateOf(false) }
    var tts by remember { mutableStateOf<TextToSpeech?>(null) }
    val scrollState = rememberScrollState()
    val scope = rememberCoroutineScope()

    DisposableEffect(Unit) {
        val engine = TextToSpeech(context) { }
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

    LaunchedEffect(activeChapter, retry) {
        if (activeChapter.isBlank()) return@LaunchedEffect
        loading = true
        error = null
        document = null
        speaking = false
        runCatching { tts?.stop() }
        try {
            val locale = java.util.Locale.getDefault().toLanguageTag()
            val doc = withContext(Dispatchers.IO) {
                runtime.withRequest { req ->
                    runtime.source.novelChapter(runtime.store, ChapterKey(work.source, work.id, activeChapter), locale, "", req)
                }
            }
            document = doc
            scrollState.scrollTo(0)
            withContext(Dispatchers.IO) {
                db.saveProgress(work, activeChapter, chapters.firstOrNull { it.id == activeChapter }?.title ?: doc.title, 0, 1, read = false)
            }
        } catch (t: Throwable) {
            error = sourceErrorText(t)
        } finally {
            loading = false
        }
    }

    val (paper, ink) = when (prefs.novelTheme) {
        "paper" -> Color(0xFFF2E8D3) to Color(0xFF3E352B)
        "white" -> Color(0xFFFFFFFF) to Color(0xFF252525)
        "green" -> Color(0xFFCCE2CB) to Color(0xFF243429)
        "dark" -> Color(0xFF191919) to Color(0xFFBCB7AD)
        else -> colors.background to colors.onSurface
    }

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
                        Text(chapterTitle, color = ink.copy(alpha = 0.65f), style = MiuixTheme.textStyles.footnote2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                ParkTextButton("朗读", {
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
                        ParkButton("旧版阅读", { LeeparkLegacyBridge.openLegacy(context) }, Modifier.height(42.dp), primary = false)
                    }
                }
                else -> Column(Modifier.fillMaxSize()) {
                    Column(
                        Modifier.weight(1f).fillMaxWidth().verticalScroll(scrollState)
                            .navigationBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp),
                    ) {
                        val text = document?.text.orEmpty()
                        Text(
                            text.ifBlank { "（本章没有可显示的正文）" },
                            color = ink,
                            style = TextStyle(
                                fontSize = prefs.novelFontSize.sp,
                                lineHeight = (prefs.novelFontSize * prefs.novelLineHeight).sp,
                            ),
                        )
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
                            if (chapters.isEmpty()) "单篇" else "${index + 1}/${chapters.size}$progress",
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
        if (settingsOpen) {
            ParkBottomSheet(true, { settingsOpen = false }, title = "小说设置") {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("字号 ${"%.0f".format(prefs.novelFontSize)}sp", color = colors.onSurface, style = MiuixTheme.textStyles.body1)
                    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ParkChip("A-", false) { prefs.changeNovelFontSize(prefs.novelFontSize - 1f) }
                        ParkChip("A+", false) { prefs.changeNovelFontSize(prefs.novelFontSize + 1f) }
                    }
                    Text("行距 ${"%.1f".format(prefs.novelLineHeight)}", modifier = Modifier.padding(top = 12.dp), color = colors.onSurface, style = MiuixTheme.textStyles.body1)
                    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ParkChip("紧凑", false) { prefs.changeNovelLineHeight(1.5f) }
                        ParkChip("标准", false) { prefs.changeNovelLineHeight(1.8f) }
                        ParkChip("宽松", false) { prefs.changeNovelLineHeight(2.2f) }
                    }
                    Text("主题", modifier = Modifier.padding(top = 12.dp), color = colors.onSurface, style = MiuixTheme.textStyles.body1)
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("paper" to "纸张", "white" to "白色", "green" to "护眼绿", "dark" to "夜间", "system" to "跟随系统").forEach { (key, label) ->
                            ParkChip(label, prefs.novelTheme == key) { prefs.changeNovelTheme(key) }
                        }
                    }
                    if (chapters.size > 1) {
                        Text("章节", modifier = Modifier.padding(top = 12.dp), color = colors.onSurface, style = MiuixTheme.textStyles.body1)
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            chapters.take(100).forEach { chapter ->
                                ParkChip(chapter.title, chapter.id == activeChapter) {
                                    activeChapter = chapter.id
                                    settingsOpen = false
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    ParkButton("旧版阅读器", { LeeparkLegacyBridge.openLegacy(context) }, Modifier.height(42.dp), primary = false)
                }
            }
        }
    }
}

/** 音声：目录、序列、字幕与后台播放。 */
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

    LaunchedEffect(retry) {
        try {
            sources = withContext(Dispatchers.IO) {
                SourceSite.parseArray(runtime.discoverySourcesJson()).filter {
                    it.enabled && !it.unavailable && (it.category == "asmr" || it.type == "voice")
                }
            }
            if (selected == null) selected = sources.firstOrNull()?.key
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

    ParkPage("音声", onBack = onBack, actions = {
        ParkTextButton("旧版", { LeeparkLegacyBridge.openLegacy(context) })
    }) {
        Column(Modifier.fillMaxSize()) {
            if (sources.isNotEmpty()) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    sources.forEach { site -> ParkChip(site.name, selected == site.key) { selected = site.key } }
                }
            }
            when {
                loading -> ParkLoading("正在加载音声目录…")
                error != null -> ParkError(error ?: "", onRetry = { retry++ })
                items.isEmpty() -> ParkEmpty("这个站点暂时没有音声作品")
                else -> LazyColumn(
                    Modifier.fillMaxSize().navigationBarsPadding(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listItems(items, key = { "${it.source}:${it.id}" }) { work ->
                        ParkCard(onClick = { onOpenWork(work) }) {
                            Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                ParkCover(work.cover, Modifier.size(width = 64.dp, height = 64.dp).clip(RoundedCornerShape(12.dp)), work.title)
                                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                    Text(work.title, color = colors.onSurface, style = MiuixTheme.textStyles.body1, maxLines = 2, overflow = TextOverflow.Ellipsis)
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
    var tracks by remember(work.source, work.id) { mutableStateOf<List<ParkChapter>>(emptyList()) }
    var activeTrack by remember(work.source, work.id) { mutableStateOf("") }
    var url by remember { mutableStateOf<String?>(null) }
    var session by remember { mutableStateOf<PlaybackSession?>(null) }
    var lines by remember { mutableStateOf<VideoLines?>(null) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    var playing by remember { mutableStateOf(false) }
    var position by remember { mutableStateOf(0L) }
    var duration by remember { mutableStateOf(0L) }
    var subtitleIndex by remember { mutableIntStateOf(0) }
    var subtitles by remember { mutableStateOf<List<VoiceCue>>(emptyList()) }
    var subtitleError by remember { mutableStateOf(false) }
    var listOpen by remember { mutableStateOf(false) }
    var autoNext by remember { mutableStateOf(true) }
    var backgroundEnabled by remember { mutableStateOf(true) }
    val player = remember { ExoPlayer.Builder(context).build() }
    val sessionId = "leepark-voice-${work.source}-${work.id}"

    DisposableEffect(player) {
        onDispose {
            runCatching { VoicePlaybackService.stop(context, sessionId) }
            runCatching { player.release() }
            runCatching { session?.revoke(); session?.close(); lines?.close() }
        }
    }

    LaunchedEffect(work.source, work.id) {
        tracks = resolveChapters(runtime, db, work)
        if (tracks.isEmpty()) tracks = listOf(ParkChapter("_", "单篇", 0, false, 0, 0, 0, 0))
        if (activeTrack.isBlank()) activeTrack = tracks.firstOrNull { !it.read }?.id ?: tracks.first().id
    }

    LaunchedEffect(activeTrack, retry) {
        if (activeTrack.isBlank()) return@LaunchedEffect
        loading = true
        error = null
        url = null
        playing = false
        runCatching { player.stop() }
        runCatching { session?.revoke(); session?.close(); lines?.close(); session = null; lines = null }
        subtitles = emptyList(); subtitleIndex = 0; subtitleError = false
        try {
            val loaded = withContext(Dispatchers.IO) {
                val freshLines = runtime.videoLines(work.source, work.id, activeTrack)
                val opts = freshLines.options()
                if (opts.isEmpty()) throw IllegalStateException("没有可用的音声地址")
                val index = opts.indexOfFirst { it.preferred }.coerceAtLeast(0)
                val route = runtime.withRequest { req -> freshLines.play(index, req) }
                Triple(freshLines, route, route.localUrl())
            }
            lines = loaded.first; session = loaded.second; url = loaded.third
            player.setMediaItem(MediaItem.fromUri(loaded.third))
            player.prepare()
            player.playWhenReady = true
            if (backgroundEnabled) {
                VoicePlaybackService.start(
                    context, sessionId, work.title, "播放", "暂停", noopChannelResult,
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

    // 字幕（当前轨道的第 subtitleIndex 条）
    LaunchedEffect(activeTrack, subtitleIndex) {
        if (activeTrack.isBlank() || subtitleIndex == 0) return@LaunchedEffect
        subtitleError = false
        runCatching {
            val id = "$activeTrack#captions$subtitleIndex"
            val cues = withContext(Dispatchers.IO) {
                runtime.withRequest { req -> runtime.source.voiceSubtitles(work.source, work.id, id, req) }
            }
            subtitles = cues
            if (cues.isEmpty()) subtitleError = true
        }.onFailure { subtitleError = true }
    }

    LaunchedEffect(url) {
        while (isActive && url != null) {
            playing = player.isPlaying
            position = player.currentPosition.coerceAtLeast(0L)
            val d = player.duration
            duration = if (d > 0) d else 0L
            runCatching { if (backgroundEnabled) VoicePlaybackService.setPlaying(sessionId, playing, true) }
            if (player.playbackState == Player.STATE_ENDED && autoNext) {
                val index = tracks.indexOfFirst { it.id == activeTrack }
                if (index in 0 until tracks.lastIndex) activeTrack = tracks[index + 1].id
            }
            delay(500)
        }
    }

    ParkPage(work.title, onBack = onBack, actions = {
        ParkTextButton("目录", { listOpen = true })
        ParkTextButton("旧版", { LeeparkLegacyBridge.openLegacy(context) })
    }) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            ParkCover(work.cover, Modifier.size(190.dp).clip(RoundedCornerShape(20.dp)), work.title)
            Spacer(Modifier.height(12.dp))
            Text(work.title, color = colors.onSurface, style = MiuixTheme.textStyles.title3, maxLines = 2, textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis)
            val track = tracks.firstOrNull { it.id == activeTrack }
            Text(
                track?.title.orEmpty(),
                modifier = Modifier.padding(top = 4.dp),
                color = colors.onSurfaceVariantSummary,
                style = MiuixTheme.textStyles.body2,
                maxLines = 2,
            )
            Spacer(Modifier.height(12.dp))
            // 字幕区
            Box(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(colors.surfaceContainer)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
            ) {
                val cue = subtitles.firstOrNull { position >= it.startMs && (it.endMs == null || position < it.endMs!!) }
                    ?: subtitles.lastOrNull { it.startMs <= position }
                Text(
                    when {
                        error != null -> error ?: ""
                        loading -> "正在解析音声地址…"
                        subtitleError -> "当前轨道字幕不可用"
                        subtitleIndex == 0 -> "点击「字幕」加载当前轨道字幕（原生首版先播放音频轨）"
                        cue != null -> cue.text
                        subtitles.isNotEmpty() -> "（此时段无字幕）"
                        else -> "无需字幕"
                    },
                    color = if (error != null) colors.error else colors.onSurface,
                    style = MiuixTheme.textStyles.body2,
                    textAlign = TextAlign.Center,
                )
            }
            Spacer(Modifier.height(10.dp))
            ParkProgressBar(
                position = position, duration = duration,
                modifier = Modifier.fillMaxWidth(),
                enabled = url != null && duration > 0,
            ) { fraction -> if (duration > 0) player.seekTo((duration * fraction).toLong()) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(formatDuration(position), color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote2)
                Text(formatDuration(duration), color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote2)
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
                ParkChip("字幕", subtitleIndex > 0) {
                    if (subtitleIndex == 0) subtitleIndex = 1 else subtitleIndex = 0
                }
                ParkChip("自动连播", autoNext) { autoNext = !autoNext }
                ParkChip("后台播放", backgroundEnabled) {
                    backgroundEnabled = !backgroundEnabled
                    if (!backgroundEnabled) runCatching { VoicePlaybackService.stop(context, sessionId) }
                }
                ParkChip("重试", false) { retry++ }
            }
            Text(
                "音声播放使用 Media3；后台播放复用 :leepark 的 VoicePlaybackService 前台媒体会话。序列自动连播、当前轨道字幕可切换；完整目录、章节记忆与导出请在旧版查看。",
                modifier = Modifier.padding(top = 12.dp),
                color = colors.onSurfaceVariantSummary,
                style = MiuixTheme.textStyles.footnote2,
                textAlign = TextAlign.Center,
            )
        }
        if (listOpen) {
            ParkBottomSheet(true, { listOpen = false }, title = "目录 / 序列（${tracks.size}）") {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    tracks.forEach { item ->
                        ParkRow(
                            title = item.title,
                            summary = if (item.read) "已听完" else if (item.id == activeTrack) "正在播放" else null,
                            onClick = {
                                activeTrack = item.id
                                listOpen = false
                            },
                            trailing = if (item.id == activeTrack) ({ ParkIcon("play", colors.primary, Modifier.size(18.dp)) }) else null,
                        )
                    }
                }
            }
        }
    }
}

/** 在线游戏：通过 Rust `onlineGame` 解析入口并在进程内 WebView 打开。 */
@Composable
fun GameScreen(runtime: LeeParkRuntime, prefs: ParkPrefs, work: ParkWork, onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = MiuixTheme.colorScheme
    var game by remember(work.source, work.id) { mutableStateOf<OnlineGame?>(null) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    var showBar by remember { mutableStateOf(true) }
    DisposableEffect(Unit) { onDispose { runCatching { game?.close() } } }
    LaunchedEffect(work.source, work.id, retry) {
        loading = true; error = null
        try {
            game = withContext(Dispatchers.IO) { runtime.onlineGame(work.source, work.id) }
        } catch (t: Throwable) {
            error = sourceErrorText(t)
        } finally { loading = false }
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
                    ParkButton("旧版", { LeeparkLegacyBridge.openLegacy(context) }, Modifier.height(44.dp), primary = false)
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
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(view: WebView?, request: android.webkit.WebResourceRequest?): Boolean {
                                    val target = request?.url?.toString() ?: return false
                                    return !current.allowsDocument(target)
                                }
                            }
                            loadUrl(current.url())
                        }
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
                        ParkTextButton("旧版", { LeeparkLegacyBridge.openLegacy(context) }, color = Color.White)
                        ParkTextButton("隐藏", { showBar = false }, color = Color.White)
                    }
                } else {
                    Box(
                        Modifier.align(Alignment.TopStart).statusBarsPadding().padding(8.dp)
                            .size(36.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.35f))
                            .clickable { showBar = true },
                        contentAlignment = Alignment.Center,
                    ) { ParkIcon("more", Color.White, Modifier.size(18.dp)) }
                }
                Text(
                    "游戏资源下载与存档由 Rust 核心提供（gameOffers / gameDownloads）；原生首版直接打开游戏页面。",
                    modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(8.dp)
                        .clip(RoundedCornerShape(10.dp)).background(Color.Black.copy(alpha = 0.5f)).padding(horizontal = 10.dp, vertical = 4.dp),
                    color = Color.White.copy(alpha = 0.85f),
                    style = MiuixTheme.textStyles.footnote2,
                )
            }
        }
    }
}

/** 相册：作品网格 + 单图预览（Rust `albumPreview` 解析/解密）。 */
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
    var selected by remember(screen.work, screen.source) { mutableStateOf(screen.work) }
    var items by remember { mutableStateOf<List<ParkWork>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    var sourceKey by remember { mutableStateOf(screen.source) }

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
                } ?: return@withContext emptyList<ParkWork>()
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
                parseBrowseItems(key, response.content.orEmpty()).take(120)
            }
            items = loaded
            if (loaded.isEmpty()) error = "没有找到可浏览的相册作品"
        } catch (t: Throwable) {
            error = sourceErrorText(t)
        } finally {
            loading = false
        }
    }

    Box(Modifier.fillMaxSize().background(colors.background)) {
        if (selected != null) {
            AlbumPreview(runtime, db, prefs, selected!!, onBack = {
                if (screen.work != null) onBack() else selected = null
            })
        } else {
            ParkPage(
                title = if (sourceKey != null) "相册 · $sourceKey" else "相册",
                onBack = onBack,
                actions = { ParkTextButton("旧版", { LeeparkLegacyBridge.openLegacy(context) }) },
            ) {
                when {
                    loading -> ParkLoading("正在加载相册列表…")
                    error != null -> ParkError(error ?: "", onRetry = { retry++ })
                    items.isEmpty() -> ParkEmpty("没有相册作品")
                    else -> {
                        val columns = if (prefs.gridColumns > 0) prefs.gridColumns
                        else if (context.resources.configuration.screenWidthDp >= 600) 4 else 3
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(columns),
                            modifier = Modifier.fillMaxSize().navigationBarsPadding(),
                            contentPadding = PaddingValues(10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            gridItems(items, key = { "${it.source}:${it.id}" }) { work ->
                                ParkWorkCard(work, prefs, runtime) { selected = work }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AlbumPreview(
    runtime: LeeParkRuntime,
    db: ParkDb,
    prefs: ParkPrefs,
    work: ParkWork,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    var path by remember(work.source, work.id) { mutableStateOf<String?>(null) }
    var loading by remember(work.source, work.id) { mutableStateOf(true) }
    var error by remember(work.source, work.id) { mutableStateOf<String?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    var scale by remember { mutableFloatStateOf(1f) }
    var panX by remember { mutableFloatStateOf(0f) }
    var panY by remember { mutableFloatStateOf(0f) }
    var chrome by remember { mutableStateOf(true) }

    LaunchedEffect(work.source, work.id, retry) {
        loading = true; error = null
        try {
            val loaded = withContext(Dispatchers.IO) {
                runtime.albumPreview(work.source, work.id).let { image ->
                    image.path()
                }
            }
            path = loaded
        } catch (t: Throwable) {
            error = sourceErrorText(t)
        } finally { loading = false }
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        when {
            loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("正在解析相册图片…", color = Color.White, style = MiuixTheme.textStyles.body2)
            }
            error != null -> Column(
                Modifier.fillMaxSize().padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(error ?: "", color = Color.White, style = MiuixTheme.textStyles.body1, textAlign = TextAlign.Center)
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ParkButton("重试", { retry++ }, Modifier.height(42.dp))
                    ParkButton("旧版", { LeeparkLegacyBridge.openLegacy(context) }, Modifier.height(42.dp), primary = false)
                    ParkButton("返回", onBack, Modifier.height(42.dp), primary = false)
                }
            }
            path != null -> {
                Box(
                    Modifier.fillMaxSize()
                        .pointerInput(Unit) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                scale = (scale * zoom).coerceIn(1f, 5f)
                                if (scale > 1f) {
                                    panX = (panX + pan.x).coerceIn(-1200f, 1200f)
                                    panY = (panY + pan.y).coerceIn(-1600f, 1600f)
                                } else { panX = 0f; panY = 0f }
                            }
                        }
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onTap = { chrome = !chrome },
                                onDoubleTap = {
                                    if (scale > 1f) { scale = 1f; panX = 0f; panY = 0f } else scale = 2f
                                },
                            )
                        },
                ) {
                    ParkLocalImage(
                        path,
                        Modifier.fillMaxSize().graphicsLayer {
                            scaleX = scale; scaleY = scale; translationX = panX; translationY = panY
                        },
                        contentScale = ContentScale.Fit,
                    )
                }
                if (chrome) {
                    Row(
                        Modifier.align(Alignment.TopCenter).fillMaxWidth().background(Color.Black.copy(alpha = 0.5f))
                            .statusBarsPadding().padding(horizontal = 4.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(42.dp).clip(CircleShape).clickable(onClick = onBack), contentAlignment = Alignment.Center) {
                            ParkIcon("back", Color.White, Modifier.size(22.dp))
                        }
                        Text(work.title, modifier = Modifier.weight(1f).padding(horizontal = 4.dp), color = Color.White, style = MiuixTheme.textStyles.body2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        ParkTextButton("旧版", { LeeparkLegacyBridge.openLegacy(context) }, color = Color.White)
                    }
                    Row(
                        Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color.Black.copy(alpha = 0.5f))
                            .navigationBarsPadding().padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "${work.source} · 双指缩放，双击还原，单击显隐栏 · 相册错误条目与多图画廊在旧版查看",
                            modifier = Modifier.weight(1f),
                            color = Color.White.copy(alpha = 0.85f),
                            style = MiuixTheme.textStyles.footnote2,
                        )
                    }
                }
            }
        }
    }
}

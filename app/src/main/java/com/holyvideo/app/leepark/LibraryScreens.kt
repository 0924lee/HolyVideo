package com.holyvideo.app.leepark

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items as listItems
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.runtime.mutableStateListOf
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.park_ffi.ComicFormat
import uniffi.park_ffi.DownloadRowInfo
import uniffi.park_ffi.PlaybackSession
import uniffi.park_ffi.Request
import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.Text
import uniffi.park_ffi.BrowseMethod
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val relativeTimeFormatter = java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault())

fun formatTime(millis: Long): String = if (millis <= 0) "" else relativeTimeFormatter.format(java.util.Date(millis))

data class SettingsChoice(val label: String, val value: Any)

/** 根页面通用顶部大标题：Miuix TopAppBar（自带顶部系统栏 insets）。 */
@Composable
private fun RootHeader(
    title: String,
    subtitle: String,
    actions: (@Composable () -> Unit)? = null,
    scrollBehavior: ScrollBehavior? = null,
) {
    val colors = MiuixTheme.colorScheme
    val behavior = scrollBehavior ?: MiuixScrollBehavior()
    top.yukonga.miuix.kmp.basic.TopAppBar(
        title = title,
        subtitle = subtitle,
        largeTitle = title,
        color = ParkSurfaces.page(colors),
        titleColor = colors.onSurface,
        largeTitleColor = colors.onSurface,
        subtitleColor = colors.onSurfaceVariantSummary,
        actions = { actions?.invoke() },
        scrollBehavior = behavior,
    )
}

@Composable
fun LibraryScreen(
    db: ParkDb,
    prefs: ParkPrefs,
    runtime: LeeParkRuntime,
    refreshTick: Int,
    onOpenDetail: (ParkWork) -> Unit,
    onOpenReader: (ParkWork, String?) -> Unit,
    onSearch: () -> Unit,
    onOpenPlaylists: () -> Unit = {},
) {
    val colors = MiuixTheme.colorScheme
    val context = LocalContext.current
    val scrollBehavior = MiuixScrollBehavior()
    var favorites by remember { mutableStateOf<List<ParkWork>>(emptyList()) }
    var categories by remember { mutableStateOf<List<ParkCategory>>(emptyList()) }
    var category by remember { mutableStateOf<Long?>(null) }
    var query by remember { mutableStateOf("") }
    var grid by remember { mutableStateOf(true) }
    var reload by remember { mutableIntStateOf(0) }

    LaunchedEffect(refreshTick, reload, category) {
        withContext(Dispatchers.IO) {
            favorites = db.favoritesInCategory(category)
            categories = db.categories()
        }
    }
    val shown = remember(favorites, query) {
        if (query.isBlank()) favorites
        else favorites.filter { it.title.contains(query.trim(), ignoreCase = true) }
    }
    val columns = when {
        prefs.gridColumns > 0 -> prefs.gridColumns
        context.resources.configuration.screenWidthDp >= 600 -> 4
        else -> 3
    }

    Box(Modifier.fillMaxSize().background(ParkSurfaces.page(colors))) {
        Column(Modifier.fillMaxSize().navigationBarsPadding()) {
            RootHeader("收藏", "本地书库 · ${favorites.size} 部收藏", actions = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(
                        Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(colors.surfaceContainer)
                            .clickable(onClick = onOpenPlaylists),
                        contentAlignment = Alignment.Center,
                    ) { ParkIcon("list", colors.onSurface, Modifier.size(22.dp)) }
                    Box(
                        Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(colors.surfaceContainer)
                            .clickable(onClick = onSearch),
                        contentAlignment = Alignment.Center,
                    ) { ParkIcon("search", colors.onSurface, Modifier.size(22.dp)) }
                }
            }, scrollBehavior = scrollBehavior)
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ParkChip("全部", category == null) { category = null }
                categories.forEach { cat ->
                    ParkChip("${cat.name} ${cat.count}", category == cat.id) { category = cat.id }
                }
            }
            Row(
                Modifier.padding(horizontal = 20.dp).fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ParkTextField(
                    value = query, onValueChange = { query = it },
                    modifier = Modifier.weight(1f), label = "筛选本地收藏",
                )
                Spacer(Modifier.width(8.dp))
                Box(
                    Modifier.size(48.dp).clip(RoundedCornerShape(14.dp)).background(colors.surfaceContainer)
                        .clickable { grid = !grid },
                    contentAlignment = Alignment.Center,
                ) { ParkIcon(if (grid) "list" else "image", colors.onSurface, Modifier.size(22.dp)) }
            }
            when {
                shown.isEmpty() && favorites.isEmpty() -> ParkEmpty(
                    if (category == null) "还没有收藏作品。在发现页打开站点，进入详情后点收藏。"
                    else "这个分类下还没有收藏作品",
                )
                shown.isEmpty() -> ParkEmpty("没有匹配“$query”的收藏")
                grid -> LazyVerticalGrid(
                    columns = GridCells.Fixed(columns),
                    modifier = Modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
                    contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 104.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    gridItems(shown, key = { "${it.source}:${it.id}" }) { work ->
                        ParkWorkCard(work, prefs, runtime) { onOpenDetail(work) }
                    }
                }
                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 104.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listItems(shown, key = { "${it.source}:${it.id}" }) { work ->
                        ParkCard(onClick = { onOpenDetail(work) }) {
                            Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                ParkCover(work.cover, Modifier.size(width = 54.dp, height = 72.dp).clip(RoundedCornerShape(10.dp)), work.title)
                                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                    Text(work.title, color = colors.onSurface, style = MiuixTheme.textStyles.body1, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        "${work.source} · ${parkDomainNames[work.mediaKind] ?: work.mediaKind.ifBlank { work.category }}",
                                        modifier = Modifier.padding(top = 4.dp),
                                        color = colors.onSurfaceVariantSummary,
                                        style = MiuixTheme.textStyles.footnote1,
                                        maxLines = 1,
                                    )
                                }
                                ParkTextButton("阅读", { onOpenReader(work, null) })
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun DownloadsScreen(
    runtime: LeeParkRuntime,
    db: ParkDb,
    prefs: ParkPrefs,
    onOpenLegacy: () -> Unit,
    onOpenMigration: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scrollBehavior = MiuixScrollBehavior()
    var downloads by remember { mutableStateOf<List<ParkDownloadEntry>>(emptyList()) }
    var infos by remember { mutableStateOf<Map<String, DownloadRowInfo>>(emptyMap()) }
    var lastExportFiles by remember { mutableStateOf<List<java.io.File>>(emptyList()) }
    var recordings by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var favorites by remember { mutableStateOf<List<ParkWork>>(emptyList()) }
    var picking by remember { mutableStateOf(false) }
    var busyLabel by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var confirmDelete by remember { mutableStateOf<ParkDownloadEntry?>(null) }
    var recordingPlayer by remember { mutableStateOf<ExoPlayer?>(null) }
    var recordingSession by remember { mutableStateOf<PlaybackSession?>(null) }
    var playingRecordingId by remember { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { recordingSession?.revoke(); recordingSession?.close() }
            runCatching { recordingPlayer?.release() }
        }
    }
    LaunchedEffect(reload) {
        withContext(Dispatchers.IO) {
            downloads = db.downloads()
            val loadedInfos = HashMap<String, DownloadRowInfo>()
            for (entry in downloads) {
                val workId = runCatching { JSONObject(entry.rawJson).optJSONObject("item")?.optString("id") }.getOrNull()
                    ?.takeIf { it.isNotBlank() } ?: entry.uid.removePrefix(entry.source + ":")
                runCatching { runtime.store.downloadRowInfo(entry.source, workId) }.getOrNull()?.let { loadedInfos[entry.uid] = it }
            }
            infos = loadedInfos
            recordings = runCatching { JSONArray(runtime.store.liveRecordings()) }.getOrNull()?.let { arr ->
                (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
            }.orEmpty()
        }
    }
    LaunchedEffect(picking) {
        if (picking) withContext(Dispatchers.IO) { favorites = db.favorites() }
    }

    fun stopRecordingPlayer() {
        runCatching { recordingPlayer?.stop() }
        runCatching { recordingSession?.revoke(); recordingSession?.close() }
        recordingSession = null
        playingRecordingId = null
    }

    fun playRecording(row: JSONObject) {
        val id = row.optString("id").ifBlank { row.optString("recordingId") }
        if (id.isBlank()) { status = "录制缺少 id"; return }
        stopRecordingPlayer()
        busyLabel = "正在打开录制…"
        scope.launch {
            try {
                val route = withContext(Dispatchers.IO) {
                    runtime.withRequest { req -> runtime.store.playRecordingVolume(id, 0u, req) }
                }
                recordingSession = route
                val player = recordingPlayer ?: ExoPlayer.Builder(context).build().also { recordingPlayer = it }
                player.setMediaItem(MediaItem.fromUri(route.localUrl()))
                player.prepare()
                player.play()
                playingRecordingId = id
                status = "正在播放录制：$id"
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                status = "播放录制失败：${sourceErrorText(t)}"
            } finally {
                busyLabel = null
            }
        }
    }

    fun deleteRecording(row: JSONObject) {
        val id = row.optString("id").ifBlank { row.optString("recordingId") }
        if (id.isBlank()) return
        busyLabel = "正在删除录制…"
        scope.launch {
            try {
                withContext(Dispatchers.IO) { runtime.store.deleteRecording(id) }
                if (playingRecordingId == id) stopRecordingPlayer()
                status = "已删除录制"
                reload++
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                status = "删除录制失败：${sourceErrorText(t)}"
            } finally { busyLabel = null }
        }
    }

    fun startDownload(work: ParkWork) {
        if (busyLabel != null) return
        if (prefs.wifiOnly && !ParkWorkDownload.isWifiConnected(context)) {
            status = "已开启仅 WiFi 下载，请连接 WiFi 后重试"
            return
        }
        busyLabel = "正在下载：${work.title.take(16)}"
        status = null
        scope.launch {
            try {
                val message = ParkWorkDownload.downloadWork(runtime, work, work.rawJson, ParkWorkDownload.downloadDirectory(context))
                status = message
                picking = false
                reload++
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                status = "下载失败：${sourceErrorText(t)}"
            } finally { busyLabel = null }
        }
    }

    fun workIdOf(entry: ParkDownloadEntry): String =
        runCatching { JSONObject(entry.rawJson).optJSONObject("item")?.optString("id") }.getOrNull()
            ?.takeIf { it.isNotBlank() } ?: entry.uid.removePrefix(entry.source + ":")

    fun statusLabel(status: Int): String = when (status) {
        0 -> "等待中"
        1 -> "下载中"
        2 -> "已暂停"
        3 -> "已完成"
        4 -> "失败"
        else -> "状态 $status"
    }

    fun formatBytes(value: ULong): String = when {
        value >= 1024uL * 1024uL * 1024uL -> String.format(java.util.Locale.US, "%.2f GB", value.toDouble() / (1024.0 * 1024.0 * 1024.0))
        value >= 1024uL * 1024uL -> String.format(java.util.Locale.US, "%.1f MB", value.toDouble() / (1024.0 * 1024.0))
        value >= 1024uL -> String.format(java.util.Locale.US, "%.1f KB", value.toDouble() / 1024.0)
        else -> "$value B"
    }

    fun pauseTask(entry: ParkDownloadEntry) {
        if (busyLabel != null) return
        val workId = workIdOf(entry)
        busyLabel = "正在暂停任务…"
        scope.launch {
            try {
                val changed = ParkWorkDownload.changeQueue(runtime, entry.source, workId, false)
                status = if (changed) "已暂停：${entry.title}" else "该任务当前不可暂停（可能已完成或不在队列中）"
                reload++
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                status = "暂停失败：${sourceErrorText(t)}"
            } finally { busyLabel = null }
        }
    }

    fun resumeTask(entry: ParkDownloadEntry) {
        if (busyLabel != null) return
        if (prefs.wifiOnly && !ParkWorkDownload.isWifiConnected(context)) {
            status = "已开启仅 WiFi 下载，请连接 WiFi 后重试"
            return
        }
        val workId = workIdOf(entry)
        busyLabel = "正在继续下载…"
        status = null
        scope.launch {
            try {
                val changed = ParkWorkDownload.changeQueue(runtime, entry.source, workId, true)
                if (!changed) {
                    status = "没有可恢复/重试的任务状态"
                    reload++
                    return@launch
                }
                val ok = ParkWorkDownload.runQueued(runtime, entry.source, workId)
                status = if (ok) "下载完成：${entry.title}" else "任务已暂停或失败，可稍后重试"
                reload++
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                status = "继续下载失败：${sourceErrorText(t)}"
                reload++
            } finally { busyLabel = null }
        }
    }

    fun exportTask(entry: ParkDownloadEntry, format: ComicFormat = ComicFormat.CBZ) {
        if (busyLabel != null) return
        val info = infos[entry.uid]
        if (info == null) {
            status = "暂时读不到任务状态，请刷新后重试"
            return
        }
        val workId = workIdOf(entry)
        val raw = runCatching { JSONObject(entry.rawJson) }.getOrDefault(JSONObject())
        val media = raw.optString("media")
        val title = raw.optJSONObject("item")?.optString("title").orEmpty().ifBlank { entry.title }
        busyLabel = "正在导出…"
        status = null
        scope.launch {
            try {
                val exports = java.io.File(ParkWorkDownload.downloadDirectory(context), "exports").apply { mkdirs() }
                val chapterIds = info.chapters.map { it.id }
                val (message, files) = withContext(Dispatchers.IO) {
                    when (media) {
                        "video" -> {
                            val completed = info.completed.distinct()
                            if (completed.isEmpty()) throw IllegalStateException("还没有已完成的视频章节")
                            val (paths, failed) = ParkWorkDownload.exportVideos(runtime, entry.source, workId, completed, exports)
                            if (paths.isEmpty()) throw IllegalStateException("全部视频章节导出失败")
                            val msg = "已导出 ${paths.size}/${completed.size} 个已完成视频章节" + if (failed > 0) "（$failed 个失败）" else "" + "：${paths.joinToString("，")}"
                            msg to paths.map { java.io.File(it) }.filter { it.isFile }
                        }
                        "comic" -> {
                            val locale = java.util.Locale.getDefault().toLanguageTag()
                            val paths = ParkWorkDownload.exportComic(runtime, entry.source, workId, format, exports, context.cacheDir, locale, prefs.pdfPages)
                            val existing = paths.map { java.io.File(it) }.filter { it.isFile }
                            if (existing.isEmpty()) throw IllegalStateException("漫画导出未产生文件")
                            "已导出漫画（$format，共 ${existing.size} 个文件）：${existing.joinToString("，") { it.name }}" to existing
                        }
                        "novel" -> {
                            val file = ParkWorkDownload.exportNovel(runtime, entry.source, workId, title, chapterIds, exports)
                            "已导出小说 TXT：${file.absolutePath}" to listOf(file)
                        }
                        "bundle", "voice" -> {
                            val file = ParkWorkDownload.exportBundle(runtime, entry.source, workId, title, chapterIds, exports)
                            "已导出音声 ZIP：${file.absolutePath}" to listOf(file)
                        }
                        else -> throw IllegalStateException("不支持的导出类型：$media")
                    }
                }
                lastExportFiles = files
                status = message
                reload++
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                status = "导出失败：${sourceErrorText(t)}"
            } finally { busyLabel = null }
        }
    }

    Box(Modifier.fillMaxSize().background(ParkSurfaces.page(colors))) {
        Column(Modifier.fillMaxSize().navigationBarsPadding()) {
            RootHeader("下载", "离线任务 ${downloads.size} · 直播录制 ${recordings.size}", actions = {
                ParkTextButton("刷新", { reload++ })
            }, scrollBehavior = scrollBehavior)
            LazyColumn(
                modifier = Modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 104.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item("notice") {
                    ParkCard {
                        Column(Modifier.padding(14.dp)) {
                            Text("离线下载与直播录制", color = colors.onSurface, style = MiuixTheme.textStyles.body1)
                            Text(
                                "下载任务表与旧 LeePark 共用（download_tasks）。原生通过 Rust enqueueDownload / runDownload 执行漫画、小说整部与视频全部章节下载（视频线路由 Rust 逐章解析），支持暂停/继续重试（changeDownloadQueue）、导出视频 ZIP、漫画 CBZ/PDF、小说 TXT 与音声离线 ZIP，并可经 LeeParkFileProvider 调起系统分享；仅 WiFi 下载设置会在开始/继续下载时强制检查。直播录制由 Rust createRecording/capture 写入应用下载目录，可在本页播放与删除。",
                                modifier = Modifier.padding(top = 6.dp),
                                color = colors.onSurfaceVariantSummary,
                                style = MiuixTheme.textStyles.footnote1,
                            )
                            Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                ParkButton(if (picking) "收起收藏列表" else "下载收藏作品", { picking = !picking }, Modifier.height(40.dp), primary = false, enabled = busyLabel == null)
                                ParkButton("旧版下载管理", onOpenLegacy, Modifier.height(40.dp), primary = false)
                                ParkButton("迁移与备份", onOpenMigration, Modifier.height(40.dp), primary = false)
                            }
                            busyLabel?.let {
                                Text(it, modifier = Modifier.padding(top = 8.dp), color = colors.primary, style = MiuixTheme.textStyles.footnote1)
                            }
                            status?.let {
                                Text(it, modifier = Modifier.padding(top = 6.dp), color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1)
                                val shareable = lastExportFiles.filter { it.isFile }
                                if (shareable.isNotEmpty()) {
                                    Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        ParkTextButton(if (shareable.size > 1) "分享全部导出文件（${shareable.size}）" else "分享导出文件", {
                                            if (!ParkWorkDownload.shareFiles(context, shareable)) status = "无法分享：文件不可用"
                                        })
                                        ParkTextButton("清除提示", { status = null; lastExportFiles = emptyList() }, color = colors.onSurfaceVariantSummary)
                                    }
                                }
                            }
                        }
                    }
                }
                if (picking) {
                    if (favorites.isEmpty()) item("fav-empty") {
                        Text("还没有收藏作品，先在详情页收藏再下载", modifier = Modifier.padding(8.dp), color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1)
                    } else {
                        item("fav-title") { ParkSectionTitle("选择要下载的收藏作品") }
                        listItems(favorites, key = { "pick:${it.source}:${it.id}" }) { work ->
                            ParkCard(onClick = { if (busyLabel == null) startDownload(work) }) {
                                Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                    ParkCover(work.cover, Modifier.size(width = 50.dp, height = 66.dp).clip(RoundedCornerShape(8.dp)), work.title)
                                    Column(Modifier.weight(1f).padding(start = 10.dp)) {
                                        Text(work.title, color = colors.onSurface, style = MiuixTheme.textStyles.body2, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        Text(
                                            "${work.source} · ${parkDomainNames[work.mediaKind] ?: work.mediaKind.ifBlank { work.category }}",
                                            modifier = Modifier.padding(top = 2.dp),
                                            color = colors.onSurfaceVariantSummary,
                                            style = MiuixTheme.textStyles.footnote2,
                                        )
                                    }
                                    ParkIcon("download", colors.primary, Modifier.size(20.dp))
                                }
                            }
                        }
                    }
                }
                item("downloads-title") { ParkSectionTitle("离线任务（${downloads.size}）") }
                if (downloads.isEmpty()) item("empty") {
                    Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                        Text("没有离线任务", color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.body2)
                    }
                } else {
                    listItems(downloads, key = { it.uid }) { entry ->
                        ParkCard {
                            Column(Modifier.fillMaxWidth().padding(14.dp)) {
                                Text(entry.title, color = colors.onSurface, style = MiuixTheme.textStyles.body1, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                val info = infos[entry.uid]
                                val stateText = if (info != null) {
                                    buildString {
                                        append("${entry.source} · ${statusLabel(info.status)}")
                                        if (info.total > 0uL) append(" · ${info.done}/${info.total}")
                                        if (info.bytes > 0uL) append(" · ${formatBytes(info.bytes)}")
                                        if (info.transferActive) append(" · 传输中")
                                        info.error?.takeIf { it.isNotBlank() }?.let { append(" · $it") }
                                    }
                                } else "${entry.source} · ${entry.stateText}"
                                Text(
                                    stateText,
                                    modifier = Modifier.padding(top = 4.dp),
                                    color = colors.primary,
                                    style = MiuixTheme.textStyles.footnote1,
                                )
                                Text(
                                    entry.dir,
                                    modifier = Modifier.padding(top = 2.dp),
                                    color = colors.onSurfaceVariantSummary,
                                    style = MiuixTheme.textStyles.footnote2,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Row(
                                    Modifier.padding(top = 6.dp).horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    val status = info?.status ?: -1
                                    if (status == 0 || status == 1) {
                                        ParkTextButton("暂停", { pauseTask(entry) }, enabled = busyLabel == null)
                                    }
                                    if (status == 2 || status == 4) {
                                        ParkTextButton("继续/重试", { resumeTask(entry) }, enabled = busyLabel == null)
                                    }
                                    if (status == 3) {
                                        val media = runCatching { JSONObject(entry.rawJson).optString("media") }.getOrDefault("")
                                        if (media == "comic") {
                                            ParkTextButton("导出 CBZ", { exportTask(entry, ComicFormat.CBZ) }, enabled = busyLabel == null)
                                            ParkTextButton("导出 PDF", { exportTask(entry, ComicFormat.PDF) }, enabled = busyLabel == null)
                                        } else {
                                            ParkTextButton("导出", { exportTask(entry) }, enabled = busyLabel == null)
                                        }
                                    }
                                    ParkTextButton("删除任务", { confirmDelete = entry }, color = colors.error)
                                }
                            }
                        }
                    }
                }
                item("recordings-title") { ParkSectionTitle("直播录制（${recordings.size}）") }
                if (recordings.isEmpty()) item("rec-empty") {
                    Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                        Text("还没有录制文件。播放直播视频时点击「录制」开始。", color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1)
                    }
                } else {
                    items(recordings.size, key = { "rec:" + recordings[it].optString("id").ifBlank { it.toString() } }) { idx ->
                        val row = recordings[idx]
                        val id = row.optString("id").ifBlank { row.optString("recordingId") }
                        val title = listOf("title", "name", "label").map { row.optString(it) }.firstOrNull { it.isNotBlank() && it != "null" } ?: id
                        val meta = listOf("source", "workId", "durationMs", "duration", "sizeBytes", "size", "createdAt", "savedAt")
                            .mapNotNull { key ->
                                if (row.has(key) && !row.isNull(key)) "$key=${row.opt(key)}" else null
                            }.joinToString(" · ")
                        ParkCard {
                            Column(Modifier.fillMaxWidth().padding(14.dp)) {
                                Text(title, color = colors.onSurface, style = MiuixTheme.textStyles.body1, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                if (meta.isNotBlank()) {
                                    Text(meta, modifier = Modifier.padding(top = 3.dp), color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote2, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                }
                                Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    ParkTextButton(if (playingRecordingId == id) "停止播放" else "播放", {
                                        if (playingRecordingId == id) stopRecordingPlayer() else playRecording(row)
                                    })
                                    ParkTextButton("删除", { deleteRecording(row) }, color = colors.error)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    val deleteDownloadEntry = confirmDelete
    ParkDialog(
        show = deleteDownloadEntry != null,
        title = "删除下载任务",
        message = "将停止并删除「${deleteDownloadEntry?.title.orEmpty()}」的离线任务记录；已导出的文件不受影响。",
        confirm = "删除",
        onConfirm = {
            val target = deleteDownloadEntry
            if (target != null) {
                confirmDelete = null
                busyLabel = "正在删除任务…"
                scope.launch {
                    try {
                        val workId = runCatching { JSONObject(target.rawJson).optJSONObject("item")?.optString("id") }.getOrNull()
                            ?.takeIf { it.isNotBlank() } ?: target.uid.removePrefix(target.source + ":")
                        withContext(Dispatchers.IO) { ParkWorkDownload.deleteWork(runtime, db, target.source, workId) }
                        status = "已删除下载任务：${target.title}"
                        reload++
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (t: Throwable) {
                        status = "删除失败：${sourceErrorText(t)}"
                    } finally { busyLabel = null }
                }
            }
        },
        onDismiss = { confirmDelete = null },
    )
}

@Composable
fun ProfileScreen(
    db: ParkDb,
    prefs: ParkPrefs,
    onOpenSettings: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenSubscriptions: () -> Unit,
    onOpenShortVideo: () -> Unit,
    onOpenVoice: () -> Unit,
    onOpenTavern: () -> Unit,
    onOpenMigration: () -> Unit,
    onOpenAuthorPlaylists: () -> Unit,
    onOpenLegacy: () -> Unit,
    onOpenWeb: () -> Unit,
    onRefresh: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val scrollBehavior = MiuixScrollBehavior()
    var counts by remember { mutableStateOf(Triple(0, 0, 0)) }
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { counts = db.counts() } }
    Box(Modifier.fillMaxSize().background(ParkSurfaces.page(colors))) {
        LazyColumn(
            Modifier.fillMaxSize().navigationBarsPadding().nestedScroll(scrollBehavior.nestedScrollConnection),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 0.dp, bottom = 104.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item("header") { RootHeader("我的", "LeePark 原生版 · Rust 核心", actions = {}, scrollBehavior = scrollBehavior) }
            item("stats") {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatTile("收藏", counts.first.toString(), Modifier.weight(1f))
                    StatTile("历史", counts.second.toString(), Modifier.weight(1f))
                    StatTile("下载", counts.third.toString(), Modifier.weight(1f))
                }
            }
            item("entries") {
                ParkCard {
                    ProfileRow("设置", "阅读、播放、弹幕与数据", "gear", onOpenSettings)
                    ParkDivider()
                    ProfileRow("历史记录", "最近阅读与观看", "history", onOpenHistory)
                    ParkDivider()
                    ProfileRow("订阅", "站点更新订阅与通知", "download", onOpenSubscriptions)
                    ParkDivider()
                    ProfileRow("短视频", "竖滑视频流", "play", onOpenShortVideo)
                    ParkDivider()
                    ProfileRow("音声", "目录、序列、字幕与后台播放", "audio", onOpenVoice)
                    ParkDivider()
                    ProfileRow("酒馆", "角色卡、世界书与会话", "tavern", onOpenTavern)
                    ParkDivider()
                    ProfileRow("内置网页", "WebView 浏览器", "web", onOpenWeb)
                    ParkDivider()
                    ProfileRow("播放列表总览", "已收集的作者播单、当前条目与观看时长", "list", onOpenAuthorPlaylists)
                    ParkDivider()
                    ProfileRow("迁移与兼容", "源标识映射、书库核对与备份", "migration", onOpenMigration)
                    ParkDivider()
                    ProfileRow("旧版界面（Flutter 回退）", "全局兜底：Flutter 引擎与旧版入口保留", "web", onOpenLegacy)
                }
            }
            item("about") {
                ParkCard {
                    Column(Modifier.padding(14.dp)) {
                        Text("关于与许可证", color = colors.onSurface, style = MiuixTheme.textStyles.body1)
                        Text(
                            "LeePark 为 HolyVideo 的独立 :leepark 进程模块。本版合入了 Hentai-Park 的 Rust 核心（AGPL-3.0），界面用 Compose + Miuix 0.9.5-rc06 重做；整体受 GPL-3.0 / AGPL-3.0 条款约束，详见应用内说明与交付报告。",
                            modifier = Modifier.padding(top = 6.dp),
                            color = colors.onSurfaceVariantSummary,
                            style = MiuixTheme.textStyles.footnote1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StatTile(label: String, value: String, modifier: Modifier = Modifier) {
    val colors = MiuixTheme.colorScheme
    Column(
        modifier.clip(RoundedCornerShape(16.dp)).background(colors.surfaceContainer).padding(vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(value, color = colors.onSurface, style = MiuixTheme.textStyles.title2)
        Text(label, modifier = Modifier.padding(top = 2.dp), color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1)
    }
}

@Composable
private fun ProfileRow(title: String, summary: String, icon: String, onClick: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    top.yukonga.miuix.kmp.preference.ArrowPreference(
        title = title,
        summary = summary,
        onClick = onClick,
        startAction = {
            Box(
                Modifier.padding(end = 12.dp).size(38.dp).clip(RoundedCornerShape(12.dp))
                    .background(colors.secondaryContainer),
                contentAlignment = Alignment.Center,
            ) { ParkIcon(icon, colors.primary, Modifier.size(20.dp)) }
        },
    )
}

/** 设置选择行：Miuix WindowDropdownPreference（窗口级选择菜单，不依赖列表 host）。 */
@Composable
private fun ChoiceRow(
    title: String,
    choices: List<SettingsChoice>,
    current: Any?,
    onSelect: (Any) -> Unit,
) {
    if (choices.isEmpty()) return
    val index = choices.indexOfFirst { it.value == current }.coerceAtLeast(0)
    top.yukonga.miuix.kmp.preference.WindowDropdownPreference(
        items = choices.map { it.label },
        selectedIndex = index,
        title = title,
        onSelectedIndexChange = { idx -> choices.getOrNull(idx)?.let { onSelect(it.value) } },
    )
}

@Composable
private fun SettingsSection(title: String, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        ParkSectionTitle(title)
        ParkCard { Column { content() } }
    }
}

@Composable
fun SettingsScreen(
    prefs: ParkPrefs,
    db: ParkDb,
    runtime: LeeParkRuntime,
    onBack: () -> Unit,
    onPush: (ParkScreen) -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val context = LocalContext.current
    var counts by remember { mutableStateOf(Triple(0, 0, 0)) }
    var appearance by remember { mutableStateOf(ParkAppearance.read(context)) }
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { counts = db.counts() } }
    ParkPage("设置", onBack = onBack) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 28.dp),
        ) {
            SettingsSection("外观") {
                ParkRow(
                    "跟随宿主主题",
                    "主题：${when (appearance.theme) { "light" -> "浅色"; "dark" -> "深色"; else -> "跟随系统" }} · 强调色 ${"%06X".format(appearance.accent and 0xFFFFFF)} · 毛玻璃${if (appearance.glass || appearance.blur) "开启" else "关闭"}。外观由主应用 HolyVideo 设置后同步到 leepark_theme 快照。",
                )
                ParkDivider()
                ParkRow("宿主 Miuix 组件", "页面、卡片、输入框、开关与底栏使用 Miuix 0.9.5-rc06 配色与圆角。")
            }
            SettingsSection("图片阅读器") {
                ChoiceRow(
                    "阅读模式",
                    listOf(
                        SettingsChoice("上下滚动（条漫）", 0),
                        SettingsChoice("左右翻页（左到右）", 1),
                        SettingsChoice("左右翻页（日漫右到左）", 2),
                    ),
                    prefs.readerMode,
                ) { prefs.changeReaderMode(it as Int) }
                ParkDivider()
                ChoiceRow(
                    "网格列数（收藏）",
                    listOf(0, 2, 3, 4).map { SettingsChoice(if (it == 0) "自动" else "$it 列", it) },
                    prefs.gridColumns,
                ) { prefs.changeGridColumns(it as Int) }
                ParkDivider()
                ChoiceRow(
                    "预加载页数",
                    listOf(0, 2, 4, 8, 10).map { SettingsChoice("$it 页", it) },
                    prefs.preloadPages,
                ) { prefs.changePreload(it as Int) }
                ParkDivider()
                ChoiceRow(
                    "点击分区",
                    ReaderTapLayout.entries.mapIndexed { idx, item -> SettingsChoice(item.label, idx) },
                    prefs.readerTapLayout,
                ) { prefs.changeReaderTapLayout(it as Int) }
                ParkDivider()
                ParkSwitchRow("裁切页面留白", "裁掉漫画页边空白后铺满宽度", prefs.readerCrop) { prefs.changeReaderCrop(it) }
                ParkDivider()
                ParkSwitchRow("保持屏幕常亮", "阅读时不让屏幕自动熄灭", prefs.keepScreenOn) { prefs.changeKeepScreenOn(it) }
                ParkDivider()
                ParkSwitchRow("音量键翻页", "阅读器内用音量键翻页", prefs.volumeKeyPaging) { prefs.changeVolumeKeyPaging(it) }
                ParkDivider()
                ParkSwitchRow("点击翻页", "点屏幕左右区域翻页", prefs.tapToPage) { prefs.changeTapToPage(it) }
            }
            SettingsSection("视频与短视频") {
                ParkSwitchRow("弹幕开关", "直播聊天弹幕渲染与区域开关（已核查旧 LeePark 点播视频无独立弹幕数据源，仅直播页挂载 LiveChatOverlay）", prefs.danmakuOn) { prefs.changeDanmaku(it) }
                ParkDivider()
                ChoiceRow(
                    "弹幕区域",
                    listOf(
                        SettingsChoice("上方四分之一", "topQuarter"),
                        SettingsChoice("上半屏", "topHalf"),
                        SettingsChoice("下半屏", "bottomHalf"),
                        SettingsChoice("全屏", "full"),
                    ),
                    prefs.danmakuArea,
                ) { prefs.changeDanmakuArea(it as String) }
                ParkDivider()
                ChoiceRow(
                    "默认倍速",
                    listOf(0.5f, 1f, 1.25f, 1.5f, 2f).map { SettingsChoice("${it}x", it) },
                    prefs.playbackSpeed,
                ) { prefs.changePlaybackSpeed(it as Float) }
                ParkDivider()
                ParkSwitchRow("短视频默认静音", "进入竖滑视频流时先静音播放", prefs.shortMuted) { prefs.changeShortMuted(it) }
                ParkDivider()
                ChoiceRow(
                    "短视频预加载数",
                    listOf(0, 1, 2, 4, 8).map { SettingsChoice("$it", it) },
                    prefs.shortPreload,
                ) { prefs.changeShortPreload(it as Int) }
            }
            SettingsSection("下载与存储") {
                ParkSwitchRow("仅 WiFi 下载", "移动网络下不开始新的离线任务", prefs.wifiOnly) { prefs.changeWifiOnly(it) }
                ParkDivider()
                ParkRow("书库统计", "收藏 ${counts.first} · 历史 ${counts.second} · 下载 ${counts.third}；数据库与旧版共用 park/park.db（schema 10）")
                ParkDivider()
                ParkRow("下载执行", "下载页已支持章节勾选/线路选择、暂停/继续、视频/漫画(CBZ/PDF)/小说 TXT/音声 ZIP 导出与系统分享；直播录制可在下载页播放与删除")
                ParkDivider()
                val backupHours = listOf(0, 12, 24, 72, 168)
                ParkDropdownRow(
                    title = "自动备份间隔",
                    items = listOf("关闭", "每 12 小时", "每 24 小时", "每 72 小时", "每 7 天"),
                    selectedIndex = backupHours.indexOf(prefs.autoBackupHours).coerceAtLeast(0),
                    summary = "启动时由 Rust automaticBackupIfDue 按空闲检查并自动创建（无凭据）；立刻检查可在迁移与备份页进行",
                    onSelectedIndexChange = { idx ->
                        val hours = backupHours.getOrElse(idx) { 24 }
                        prefs.changeAutoBackupHours(hours)
                        runCatching { com.Leepark.Lee_park.SubscriptionJob.scheduleBackup(context, hours) }
                    },
                )
                ParkDivider()
                val backupKeep = listOf(1, 2, 3, 5, 10)
                ParkDropdownRow(
                    title = "自动备份保留份数",
                    items = backupKeep.map { "保留 $it 份" },
                    selectedIndex = backupKeep.indexOf(prefs.autoBackupKeep).coerceAtLeast(0),
                    onSelectedIndexChange = { idx -> prefs.changeAutoBackupKeep(backupKeep.getOrElse(idx) { 3 }) },
                )
            }
            SettingsSection("订阅与通知") {
                val intervalChoices = listOf(0, 1, 3, 6, 12, 24)
                ParkDropdownRow(
                    title = "后台检查周期",
                    items = listOf("关闭", "每 1 小时", "每 3 小时", "每 6 小时", "每 12 小时", "每 24 小时"),
                    selectedIndex = intervalChoices.indexOf(prefs.subscriptionUpdateHours).coerceAtLeast(0),
                    summary = "调度现有 SubscriptionJob（JobScheduler，无窗口后台线程）",
                    onSelectedIndexChange = { idx ->
                        val hours = intervalChoices.getOrElse(idx) { 6 }
                        prefs.changeSubscriptionUpdateHours(hours)
                        runCatching { com.Leepark.Lee_park.SubscriptionJob.schedule(context, hours) }
                    },
                )
                ParkDivider()
                ParkSwitchRow("订阅更新通知", "检查到新订阅事件时调用 SubscriptionNotifications 发通知（需系统通知权限）", prefs.subscriptionNotifications) { prefs.changeSubscriptionNotifications(it) }
                ParkDivider()
                ParkSwitchRow("通知显示更新标题预览", "关闭时只显示更新条数，保护隐私", prefs.subscriptionNotificationPreview) { prefs.changeSubscriptionNotificationPreview(it) }
            }
            SettingsSection("小说阅读") {
                ParkRow(
                    "翻译词库 / 官方词典",
                    "官方词典索引下载/更新/删除（Rust officialDictionaries / officialDictionary / installDictionary）与目标语言 ${translationLocaleLabels[prefs.novelTranslateLocale] ?: prefs.novelTranslateLocale}",
                    onClick = { onPush(ParkScreen.Dictionary) },
                )
                ParkDivider()
                ParkSwitchRow("词典提醒", "进入站点/小说时可提醒下载当前语言词库（可忽略单个站点）", prefs.dictionaryReminders) { prefs.changeDictionaryReminders(it) }
                ParkDivider()
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                    Text("字号 ${"%.0f".format(prefs.novelFontSize)}sp", color = colors.onSurface, style = MiuixTheme.textStyles.body1)
                    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ParkChip("减小", false) { prefs.changeNovelFontSize(prefs.novelFontSize - 1f) }
                        ParkChip("${"%.0f".format(prefs.novelFontSize)}", true) {}
                        ParkChip("增大", false) { prefs.changeNovelFontSize(prefs.novelFontSize + 1f) }
                    }
                    ParkSlider(
                        value = prefs.novelFontSize,
                        onValueChange = { prefs.changeNovelFontSize(it) },
                        modifier = Modifier.padding(top = 4.dp),
                        valueRange = 12f..42f,
                    )
                }
                ParkDivider()
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                    Text("行距 ${"%.1f".format(prefs.novelLineHeight)}", color = colors.onSurface, style = MiuixTheme.textStyles.body1)
                    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ParkChip("紧凑", prefs.novelLineHeight <= 1.55f) { prefs.changeNovelLineHeight(1.5f) }
                        ParkChip("标准", prefs.novelLineHeight > 1.55f && prefs.novelLineHeight < 2.05f) { prefs.changeNovelLineHeight(1.8f) }
                        ParkChip("宽松", prefs.novelLineHeight >= 2.05f) { prefs.changeNovelLineHeight(2.2f) }
                    }
                    ParkSlider(
                        value = prefs.novelLineHeight,
                        onValueChange = { prefs.changeNovelLineHeight(it) },
                        modifier = Modifier.padding(top = 4.dp),
                        valueRange = 1.2f..2.8f,
                    )
                }
                ParkDivider()
                ChoiceRow(
                    "阅读主题",
                    listOf(
                        SettingsChoice("纸张", "paper"), SettingsChoice("白色", "white"),
                        SettingsChoice("护眼绿", "green"), SettingsChoice("夜间", "dark"),
                        SettingsChoice("跟随系统", "system"),
                    ),
                    prefs.novelTheme,
                ) { prefs.changeNovelTheme(it as String) }
            }
            SettingsSection("兼容与回退") {
                ParkRow("插件与站点管理", "启用/停用、排序、分类、恢复内置、本地/URL/仓库安装与卸载", onClick = { onPush(ParkScreen.PluginManager) })
                ParkDivider()
                ParkRow("站点与插件更新", "检查官方仓库更新并逐个预览确认安装", onClick = { onPush(ParkScreen.PluginUpdates) })
                ParkDivider()
                ParkRow("迁移与兼容", "源标识映射、数据库逐表核对说明、备份与逐站恢复确认", onClick = { onPush(ParkScreen.Migration()) })
                ParkDivider()
                ParkRow("旧版 Flutter 界面（全局兜底）", "保留 Flutter 引擎与旧版入口用于兜底排障；常规功能已原生可用", onClick = { LeeparkLegacyBridge.openLegacy(context) })
            }
            SettingsSection("关于") {
                ParkRow("版本", runCatching {
                    val info = context.packageManager.getPackageInfo(context.packageName, 0)
                    "${info.versionName} (${info.versionCode}) · Rust 核心 park-ffi 0.1.0"
                }.getOrDefault("未知"))
                ParkDivider()
                ParkRow("许可与版权", "LeePark 原生界面来自 HolyVideo（GPL-3.0）；业务核心移植自 Hentai-Park（AGPL-3.0）。再分发须遵守 AGPL-3.0 第 13 条等条款，详见报告与 NOTICE。")
            }
        }
    }
}

@Composable
fun HistoryScreen(db: ParkDb, prefs: ParkPrefs, onBack: () -> Unit, onOpenWork: (ParkWork) -> Unit) {
    val colors = MiuixTheme.colorScheme
    var entries by remember { mutableStateOf<List<ParkHistoryEntry>>(emptyList()) }
    var confirmClear by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(reload) { withContext(Dispatchers.IO) { entries = db.history() } }
    ParkPage("历史记录", onBack = onBack, actions = {
        if (entries.isNotEmpty()) ParkTextButton("清空", { confirmClear = true })
    }) {
        if (entries.isEmpty()) ParkEmpty("还没有阅读或观看记录")
        else LazyColumn(
            Modifier.fillMaxSize().navigationBarsPadding(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listItems(entries, key = { "${it.work.source}:${it.work.id}" }) { entry ->
                val work = entry.work
                ParkCard(onClick = { onOpenWork(work) }) {
                    Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        ParkCover(work.cover, Modifier.size(width = 54.dp, height = 72.dp).clip(RoundedCornerShape(10.dp)), work.title)
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Text(work.title, color = colors.onSurface, style = MiuixTheme.textStyles.body1, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            val chapter = entry.chapterTitle?.takeIf { it.isNotBlank() }
                            if (chapter != null) Text(chapter, modifier = Modifier.padding(top = 2.dp), color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val progress = when {
                                entry.pageCount > 0 -> "第 ${entry.page + 1}/${entry.pageCount} 页"
                                entry.position != null && entry.position > 0 -> "看到 ${entry.position} 秒"
                                else -> ""
                            }
                            Text(
                                listOf(progress, formatTime(entry.time)).filter { it.isNotBlank() }.joinToString(" · "),
                                modifier = Modifier.padding(top = 2.dp),
                                color = colors.primary,
                                style = MiuixTheme.textStyles.footnote2,
                            )
                        }
                    }
                }
            }
        }
        ParkDialog(
            show = confirmClear,
            title = "清空历史记录",
            message = "只会删除阅读/观看历史记录，不会删除收藏和下载文件。",
            confirm = "清空",
            onConfirm = {
                confirmClear = false
                scope.launch {
                    withContext(Dispatchers.IO) { db.clearHistory() }
                    reload++
                }
            },
            onDismiss = { confirmClear = false },
        )
    }
}

@Composable
fun SubscriptionsScreen(
    runtime: LeeParkRuntime,
    db: ParkDb,
    prefs: ParkPrefs,
    onBack: () -> Unit,
    onOpenWork: (ParkWork) -> Unit = {},
) {
    val colors = MiuixTheme.colorScheme
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var rows by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var sites by remember { mutableStateOf<List<uniffi.park_ffi.SubscriptionSite>>(emptyList()) }
    var events by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var eventCursor by remember { mutableStateOf<JSONObject?>(null) }
    var eventsHasNext by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var addOpen by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<JSONObject?>(null) }
    var contentTarget by remember { mutableStateOf<JSONObject?>(null) }
    var confirmRemove by remember { mutableStateOf<JSONObject?>(null) }
    var editTarget by remember { mutableStateOf("") }
    var editLabel by remember { mutableStateOf("") }
    var editEnabled by remember { mutableStateOf(true) }
    var editNotify by remember { mutableStateOf(true) }
    var eventsOnly by remember { mutableStateOf(false) }
    var pendingSettingsSource by remember { mutableStateOf<String?>(null) }

    val notifyPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        message = if (granted) "已允许订阅通知" else "通知权限被拒绝，更新仍会记录在事件列表"
    }

    fun deliverNewEvents(all: List<JSONObject>) {
        if (!prefs.subscriptionNotifications) return
        val sp = context.getSharedPreferences("leepark_native_prefs", Context.MODE_PRIVATE)
        val known = sp.getStringSet("notified_subscription_events", emptySet()) ?: emptySet()
        val unread = all.filter { it.optBoolean("unread", false) }
        val fresh = unread.filter { it.optString("key").isNotBlank() && it.optString("key") !in known }
        if (fresh.isEmpty()) return
        val text = if (prefs.subscriptionNotificationPreview) {
            fresh.take(3).joinToString("；") { it.optString("title") }.ifBlank { "有 ${fresh.size} 条订阅更新" }
        } else "有 ${fresh.size} 条订阅更新"
        val ok = runCatching {
            com.Leepark.Lee_park.SubscriptionNotifications.send(context, mapOf(
                "id" to (System.currentTimeMillis() % Int.MAX_VALUE).toInt(),
                "title" to "订阅内容有更新",
                "text" to text,
                "channelName" to "订阅更新",
            ))
        }.getOrDefault(false)
        val merged = (known + fresh.map { it.optString("key") }).toList().takeLast(500).toSet()
        sp.edit().putStringSet("notified_subscription_events", merged).apply()
        if (!ok) message = ((message ?: "") + "（通知未投递：请检查通知权限）").trim()
    }

    fun refresh() {
        scope.launch {
            val loaded = withContext(Dispatchers.IO) {
                val targets = runCatching {
                    JSONArray(runtime.store.subscriptionTargets()).let { arr ->
                        (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
                    }
                }.getOrDefault(emptyList())
                val ev = runCatching {
                    JSONArray(runtime.store.subscriptionEventPage(null, "", 100u)).let { arr ->
                        (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
                    }
                }.getOrDefault(emptyList())
                targets to ev
            }
            rows = loaded.first
            events = loaded.second
            eventsHasNext = loaded.second.size >= 100
            eventCursor = loaded.second.lastOrNull()?.let { JSONObject().put("createdAt", it.optLong("createdAt")).put("key", it.optString("key")) }
        }
    }
    LaunchedEffect(reload) { refresh() }
    LaunchedEffect(Unit) {
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                runtime.withRequest { req ->
                    runtime.source.subscriptionSites(java.util.Locale.getDefault().toLanguageTag(), req)
                }
            }.getOrDefault(emptyList())
        }
        sites = loaded
    }

    fun runCheck() {
        if (busy != null) return
        busy = "正在检查订阅更新（Rust checkSubscriptions，最多 180 秒）…"
        message = null
        scope.launch {
            try {
                val (result, allEvents) = withContext(Dispatchers.IO) {
                    val res = runtime.withRequest { req -> runtime.source.checkSubscriptions(runtime.store, true, req) }
                    val list = runCatching {
                        JSONArray(runtime.store.subscriptionEventPage(null, "", 100u)).let { arr ->
                            (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
                        }
                    }.getOrDefault(emptyList())
                    res to list
                }
                message = "检查完成：${result.take(300)}"
                deliverNewEvents(allEvents)
                reload++
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                message = "检查失败：${sourceErrorText(t)}"
            } finally { busy = null }
        }
    }

    fun loadMoreEvents() {
        val cursor = eventCursor ?: return
        if (busy != null) return
        busy = "正在加载更多事件…"
        scope.launch {
            try {
                val next = withContext(Dispatchers.IO) {
                    JSONArray(runtime.store.subscriptionEventPage(cursor.optLong("createdAt"), cursor.optString("key"), 100u))
                        .let { arr -> (0 until arr.length()).mapNotNull { arr.optJSONObject(it) } }
                }
                events = (events + next).distinctBy { it.optString("key") }
                eventsHasNext = next.size >= 100
                eventCursor = next.lastOrNull()?.let { JSONObject().put("createdAt", it.optLong("createdAt")).put("key", it.optString("key")) } ?: eventCursor
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                message = "加载事件失败：${sourceErrorText(t)}"
            } finally { busy = null }
        }
    }

    fun openContent(row: JSONObject) {
        contentTarget = JSONObject().apply {
            put("id", row.optString("id"))
            put("source", row.optString("source"))
            put("dimension", row.optString("dimension"))
            put("target", row.optString("target"))
            put("label", row.optString("label").ifBlank { row.optString("target") })
        }
    }

    contentTarget?.let { target ->
        SubscriptionContentScreen(
            runtime = runtime, db = db, prefs = prefs, target = target,
            onBack = { contentTarget = null; reload++ },
            onOpenWork = onOpenWork,
        )
        return
    }
    pendingSettingsSource?.let { sourceKey ->
        SourceOptionsScreen(
            runtime = runtime, prefs = prefs, source = sourceKey,
            onBack = { pendingSettingsSource = null; reload++ },
            onSourceChanged = { reload++ },
        )
        return
    }

    ParkPage("订阅", onBack = onBack, actions = {
        ParkTextButton("新增", { addOpen = true }, enabled = busy == null)
        ParkTextButton("立即检查", { runCheck() }, enabled = busy == null)
        ParkTextButton("事件", { eventsOnly = !eventsOnly })
    }) {
        Column(Modifier.fillMaxSize()) {
            Text(
                "订阅由 Rust 核心保存与检查（subscriptions / subscription_checks / subscription_events）。新增通过站点 normalize/resolve 解析目标；「立即检查」调用 checkSubscriptions；后台由原生 JobScheduler 任务执行，不启动 FlutterEngine。",
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                color = colors.onSurfaceVariantSummary,
                style = MiuixTheme.textStyles.footnote1,
            )
            ParkCard(modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp)) {
                ParkSwitchRow("订阅系统通知", "总开关；关闭后仅记录事件不投递通知", prefs.subscriptionNotifications) { prefs.changeSubscriptionNotifications(it) }
                ParkSwitchRow("通知中显示内容标题", "关闭时仅提示有更新", prefs.subscriptionNotificationPreview, enabled = prefs.subscriptionNotifications) { prefs.changeSubscriptionNotificationPreview(it) }
            }
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ParkChip("订阅列表", !eventsOnly) { eventsOnly = false }
                ParkChip("更新事件（${events.size}${if (eventsHasNext) "+" else ""}）", eventsOnly) { eventsOnly = true }
                listOf(0, 1, 3, 6, 12, 24).forEach { hours ->
                    ParkChip(if (hours == 0) "后台关" else "每${hours}h", prefs.subscriptionUpdateHours == hours) {
                        prefs.changeSubscriptionUpdateHours(hours)
                        runCatching { com.Leepark.Lee_park.SubscriptionJob.schedule(context, hours) }
                        message = if (hours == 0) "已关闭后台订阅检查" else "后台订阅检查已设为每 $hours 小时"
                    }
                }
            }
            if (prefs.subscriptionNotifications && android.os.Build.VERSION.SDK_INT >= 33 &&
                context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("通知权限未授予，订阅更新通知无法显示", modifier = Modifier.weight(1f), color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1)
                    ParkTextButton("授予通知权限", { notifyPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS) })
                }
            }
            busy?.let {
                Text(it, modifier = Modifier.padding(horizontal = 20.dp, vertical = 3.dp), color = colors.primary, style = MiuixTheme.textStyles.footnote1)
            }
            message?.let {
                Text(it, modifier = Modifier.padding(horizontal = 20.dp, vertical = 3.dp), color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1)
            }
            when {
                !eventsOnly && rows.isEmpty() -> ParkEmpty("还没有订阅。点击「新增」选择站点与维度，输入或解析订阅目标。")
                !eventsOnly -> LazyColumn(
                    Modifier.fillMaxSize().navigationBarsPadding(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(rows.size, key = { rows[it].optString("id") + rows[it].optString("source") + rows[it].optString("target") }) { index ->
                        val row = rows[index]
                        ParkCard {
                            Column(Modifier.fillMaxWidth().padding(12.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f).clickable { openContent(row) }) {
                                        Text(
                                            row.optString("label").ifBlank { row.optString("target") },
                                            color = colors.onSurface, style = MiuixTheme.textStyles.body1, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                        )
                                        val error = row.optString("error")
                                        Text(
                                            listOfNotNull(
                                                row.optString("source"),
                                                row.optString("dimension"),
                                                row.optString("target").take(48),
                                                if (row.optBoolean("baseline", false)) "基线已建立" else "待建立基线",
                                                if (row.optBoolean("enabled", true)) "检查开启" else "已暂停",
                                                if (row.optBoolean("notify", true)) "通知开" else "通知关",
                                                row.optLong("lastSuccess", 0L).takeIf { it > 0 }?.let { "上次成功 ${formatTime(it)}" },
                                                if (error.isNotBlank()) "失败：$error" else null,
                                            ).joinToString(" · "),
                                            modifier = Modifier.padding(top = 2.dp),
                                            color = if (error.isNotBlank()) colors.error else colors.onSurfaceVariantSummary,
                                            style = MiuixTheme.textStyles.footnote2,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    ParkSwitch(row.optBoolean("enabled", true), { enabled ->
                                        scope.launch {
                                            runCatching {
                                                withContext(Dispatchers.IO) {
                                                    runtime.store.setSubscriptionOption(row.optString("id"), enabled, null)
                                                }
                                            }.onFailure { message = "更新失败：${sourceErrorText(it)}" }
                                            reload++
                                        }
                                    })
                                }
                                Row(
                                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    ParkTextButton("阅读内容", { openContent(row) })
                                    ParkTextButton("编辑", {
                                        editing = row
                                        editTarget = row.optString("target")
                                        editLabel = row.optString("label")
                                        editEnabled = row.optBoolean("enabled", true)
                                        editNotify = row.optBoolean("notify", true)
                                    })
                                    ParkTextButton(if (row.optBoolean("notify", true)) "关闭通知" else "开启通知", {
                                        scope.launch {
                                            withContext(Dispatchers.IO) {
                                                runCatching { runtime.store.setSubscriptionOption(row.optString("id"), null, !row.optBoolean("notify", true)) }
                                            }
                                            reload++
                                        }
                                    })
                                    ParkTextButton(
                                        if (row.optString("dimension") == "posts") "账号与站点设置" else "站点设置",
                                        { pendingSettingsSource = row.optString("source") },
                                    )
                                    ParkTextButton("移除", { confirmRemove = row }, color = colors.error)
                                }
                            }
                        }
                    }
                }
                else -> Column(Modifier.fillMaxSize()) {
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ParkButton("全部标为已读", {
                            scope.launch {
                                withContext(Dispatchers.IO) { runtime.store.readAllSubscriptionEvents() }
                                reload++
                            }
                        }, Modifier.height(38.dp), primary = false)
                        ParkButton("清空事件", {
                            scope.launch {
                                withContext(Dispatchers.IO) { runtime.store.removeSubscriptionEvents(null) }
                                reload++
                            }
                        }, Modifier.height(38.dp), primary = false)
                    }
                    if (events.isEmpty()) ParkEmpty("暂无订阅更新事件。点击「立即检查」或等待后台任务发现新内容。")
                    else LazyColumn(
                        Modifier.fillMaxSize().navigationBarsPadding(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(events.size, key = { events[it].optString("key") + it }) { idx ->
                            val ev = events[idx]
                            val evKey = ev.optString("key")
                            val unread = ev.optBoolean("unread", false)
                            val route = ev.optJSONObject("route") ?: JSONObject()
                            ParkCard(onClick = {
                                val post = route.optString("kind") == "post"
                                val workId = if (post) route.optString("id") else route.optString("workId").ifBlank { route.optString("id") }
                                if (post) {
                                    val target = runCatching {
                                        runtime.store.subscriptionPostTarget(evKey, ev.optString("source"))
                                    }.getOrNull()
                                    contentTarget = JSONObject().apply {
                                        put("id", "")
                                        put("source", ev.optString("source"))
                                        put("dimension", "posts")
                                        put("target", target.orEmpty())
                                        put("label", ev.optString("title"))
                                    }
                                } else if (workId.isNotBlank()) {
                                    onOpenWork(ParkWork(ev.optString("source"), workId, ev.optString("title"), "", rawJson = JSONObject().put("id", workId).put("title", ev.optString("title")).toString()))
                                }
                                if (unread && evKey.isNotBlank()) {
                                    scope.launch {
                                        withContext(Dispatchers.IO) { runCatching { runtime.store.readSubscriptionEvent(evKey) } }
                                        reload++
                                    }
                                }
                            }) {
                                Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(ev.optString("title").ifBlank { route.optString("title") }, color = colors.onSurface, style = MiuixTheme.textStyles.body2, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        val created = runCatching {
                                            java.text.DateFormat.getDateTimeInstance().format(java.util.Date(ev.optLong("createdAt")))
                                        }.getOrDefault(ev.optLong("createdAt").toString())
                                        Text(
                                            listOf(ev.optString("source"), created, if (unread) "未读" else "已读").filter { it.isNotBlank() }.joinToString(" · "),
                                            modifier = Modifier.padding(top = 2.dp),
                                            color = if (unread) colors.primary else colors.onSurfaceVariantSummary,
                                            style = MiuixTheme.textStyles.footnote2,
                                        )
                                    }
                                    if (unread && evKey.isNotBlank()) {
                                        ParkTextButton("标为已读", {
                                            scope.launch {
                                                withContext(Dispatchers.IO) { runtime.store.readSubscriptionEvent(evKey) }
                                                reload++
                                            }
                                        })
                                    }
                                    ParkTextButton("删除", {
                                        scope.launch {
                                            withContext(Dispatchers.IO) { runtime.store.removeSubscriptionEvents(evKey) }
                                            reload++
                                        }
                                    }, color = colors.error)
                                }
                            }
                        }
                        if (eventsHasNext) {
                            item("more-events") {
                                Box(Modifier.fillMaxWidth().padding(6.dp), contentAlignment = Alignment.Center) {
                                    ParkButton("加载更多事件", { loadMoreEvents() }, Modifier.width(170.dp).height(40.dp), enabled = busy == null, primary = false)
                                }
                            }
                        }
                    }
                }
            }
        }
        SubscriptionAddSheet(
            show = addOpen,
            runtime = runtime, db = db, prefs = prefs, sites = sites,
            onDismiss = { addOpen = false },
            onSaved = { reload++ },
            onOpenContent = { contentTarget = it },
        )
        val subEditRow = editing
        ParkBottomSheet(subEditRow != null, { if (busy == null) editing = null }, title = "编辑订阅") {
            if (subEditRow != null) {
                val row = subEditRow
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                    Text("${row.optString("source")} · ${row.optString("dimension")}", color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1)
                    ParkTextField(editTarget, { editTarget = it }, Modifier.padding(top = 8.dp), label = "目标标识")
                    ParkTextField(editLabel, { editLabel = it }, Modifier.padding(top = 8.dp), label = "显示名称")
                    ParkSwitchRow("启用检查", null, editEnabled) { editEnabled = it }
                    ParkSwitchRow("更新时通知", "检查到新事件后按全局通知设置投递", editNotify) { editNotify = it }
                    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ParkButton(if (busy != null) "保存中…" else "保存", {
                            val newTarget = editTarget.trim()
                            if (newTarget.isEmpty() || busy != null) {
                                message = "目标标识不能为空"
                            } else {
                                busy = "正在保存订阅…"
                                scope.launch {
                                    try {
                                        val newRow = withContext(Dispatchers.IO) {
                                            val accepted = runtime.withRequest { req ->
                                                runtime.source.saveSubscription(runtime.store, row.optString("id"), row.optString("source"), row.optString("dimension"), newTarget, editLabel.trim(), req)
                                            }
                                            if (!accepted) throw IllegalStateException("该订阅目标已存在")
                                            val saved = JSONArray(runtime.store.subscriptionTargets()).let { arr ->
                                                (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
                                                    .firstOrNull { it.optString("source") == row.optString("source") && it.optString("dimension") == row.optString("dimension") && it.optString("target") == newTarget }
                                            } ?: throw IllegalStateException("保存后未找到订阅")
                                            runtime.store.setSubscriptionOption(saved.optString("id"), editEnabled, editNotify)
                                            saved
                                        }
                                        if (newRow.optString("id") != row.optString("id")) {
                                            withContext(Dispatchers.IO) { runCatching { runtime.store.removeSubscription(row.optString("id")) } }
                                        }
                                        editing = null
                                        message = "订阅已更新"
                                        reload++
                                    } catch (cancel: CancellationException) {
                                        throw cancel
                                    } catch (t: Throwable) {
                                        message = "更新订阅失败：${t.message ?: sourceErrorText(t)}"
                                    } finally { busy = null }
                                }
                            }
                        }, Modifier.height(42.dp), enabled = busy == null)
                        ParkButton("删除", {
                            if (busy == null) {
                                confirmRemove = row
                                editing = null
                            }
                        }, Modifier.height(42.dp), primary = false)
                        ParkButton("取消", { if (busy == null) editing = null }, Modifier.height(42.dp), primary = false)
                    }
                }
            }
        }
        val removeSubRow = confirmRemove
        ParkDialog(
            show = removeSubRow != null,
            title = "移除订阅",
            message = "将移除订阅「${removeSubRow?.let { it.optString("label").ifBlank { it.optString("target") } }.orEmpty()}」及其检查状态，已记录的更新事件保留。",
            confirm = "移除",
            onConfirm = {
                val row = removeSubRow
                if (row != null) {
                    val id = row.optString("id")
                    confirmRemove = null
                    scope.launch {
                        runCatching {
                            withContext(Dispatchers.IO) {
                                runtime.store.removeSubscription(id)
                            }
                        }.onFailure { message = "移除失败：${sourceErrorText(it)}" }
                        message = "订阅已移除"
                        reload++
                    }
                }
            },
            onDismiss = { confirmRemove = null },
        )
    }
}

private fun dimName(key: String): String = when (key) {
    "search" -> "搜索关键词"
    "favorites" -> "收藏夹"
    "feed", "category", "board" -> "分类/目录"
    "detail", "work", "target" -> "作品/目标"
    else -> key.ifBlank { "目标" }
}

@Composable
fun MigrationScreen(
    db: ParkDb,
    runtime: LeeParkRuntime,
    prefs: ParkPrefs,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    initialSeed: ParkWork? = null,
) {
    val colors = MiuixTheme.colorScheme
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf<String?>(null) }
    var counts by remember { mutableStateOf(Triple(0, 0, 0)) }
    var password by remember { mutableStateOf("") }
    var includeCredentials by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf<String?>(null) }
    var backupMessage by remember { mutableStateOf<String?>(null) }
    var backups by remember { mutableStateOf<List<File>>(emptyList()) }
    var reload by remember { mutableIntStateOf(0) }
    var lastBackupFile by remember { mutableStateOf<File?>(null) }
    var restoredSites by remember { mutableStateOf<List<uniffi.park_ffi.RestoredSource>>(emptyList()) }
    var restoredInstalled by remember { mutableStateOf<Set<String>>(emptySet()) }
    var verifyingSite by remember { mutableStateOf<uniffi.park_ffi.RestoredSource?>(null) }
    var siteActionMessage by remember { mutableStateOf<String?>(null) }
    var confirmDeleteBackup by remember { mutableStateOf<File?>(null) }
    var favorites by remember { mutableStateOf<List<ParkWork>>(emptyList()) }
    var migrationQueue by remember { mutableStateOf(if (initialSeed != null) listOf(initialSeed) else emptyList()) }
    var migrationIndex by remember { mutableIntStateOf(0) }
    var migrationKeyword by remember { mutableStateOf(initialSeed?.title.orEmpty()) }
    var migrationTargets by remember { mutableStateOf<List<Pair<SourceSite, List<ParkWork>>>>(emptyList()) }
    var migrationSearching by remember { mutableStateOf(false) }
    var migrationError by remember { mutableStateOf<String?>(null) }
    var migrationPick by remember { mutableStateOf<Pair<SourceSite, ParkWork>?>(null) }
    var migrationCopyCategories by remember { mutableStateOf(true) }
    var migrationCopyRead by remember { mutableStateOf(true) }
    var migrationPickerOpen by remember { mutableStateOf(false) }
    var migrationPickerQuery by remember { mutableStateOf("") }
    var migrationPickerSelected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var migrationCompleted by remember { mutableStateOf<String?>(null) }
    val backupLibrary = prefs.backupLibrary
    val backupSettings = prefs.backupSettings
    val backupSources = prefs.backupSources
    val backupCredentials = prefs.backupCredentials && backupSources
    val backupEncrypted = prefs.backupEncrypted
    val backupDir = remember {
        File(context.getExternalFilesDir(null) ?: context.filesDir, "backups").apply { mkdirs() }
    }

    fun loadBackups() {
        scope.launch {
            backups = withContext(Dispatchers.IO) {
                backupDir.listFiles()?.filter { it.isFile }?.sortedByDescending { it.lastModified() }?.take(30).orEmpty()
            }
        }
    }
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { counts = db.counts() } }
    LaunchedEffect(reload) {
        loadBackups()
        favorites = withContext(Dispatchers.IO) { db.favorites() }
    }

    fun currentMigrationWork(): ParkWork? = migrationQueue.getOrNull(migrationIndex)
    fun workKey(work: ParkWork): String = "${work.source}:${work.id}"

    fun resetMigrationSearch(work: ParkWork?) {
        migrationTargets = emptyList()
        migrationError = null
        migrationPick = null
        migrationKeyword = work?.title.orEmpty()
    }

    fun advanceMigrationQueue() {
        migrationPick = null
        if (migrationIndex + 1 < migrationQueue.size) {
            migrationIndex++
            resetMigrationSearch(currentMigrationWork())
        } else {
            migrationQueue = emptyList()
            migrationIndex = 0
            resetMigrationSearch(null)
        }
    }

    fun searchMigrationTargets() {
        val sourceWork = currentMigrationWork()
        if (sourceWork == null) {
            migrationError = "请先选择至少一个要迁移的收藏"
            return
        }
        if (migrationSearching || busy != null) return
        migrationSearching = true; migrationError = null; migrationTargets = emptyList(); migrationCompleted = null
        scope.launch {
            try {
                val keyword = migrationKeyword.trim().ifBlank { sourceWork.title }
                val results = withContext(Dispatchers.IO) {
                    val srcManifest = runCatching { JSONObject(runtime.sourceManifestJson(sourceWork.source)) }.getOrDefault(JSONObject())
                    val srcCategory = srcManifest.optString("category").ifBlank {
                        runCatching { JSONObject(sourceWork.rawJson).optString("category") }.getOrDefault("")
                    }
                    val srcType = srcManifest.optString("type")
                    val sites = SourceSite.parseArray(runtime.discoverySourcesJson()).filter { site ->
                        site.enabled && !site.unavailable && site.search && site.detail && !site.rankingOnly &&
                            site.key != sourceWork.source &&
                            ((srcType.isNotBlank() && site.type == srcType) ||
                                (srcCategory.isNotBlank() && site.category == srcCategory))
                    }.take(6)
                    if (sites.isEmpty()) throw IllegalStateException("没有可迁移的目标站点：需要其他已启用、支持搜索和详情的同类站点")
                    sites.map { site ->
                        val outcome = runCatching {
                            val opt = JSONObject().apply {
                                put("page", 1); put("cursor", JSONObject.NULL)
                                put("options", JSONObject()); put("common", JSONObject())
                                put("keyword", keyword); put("filters", JSONObject())
                            }
                            parseBrowseItems(site.key, runtime.browse(site.key, BrowseMethod.SEARCH, JSONArray().put(opt).toString()).content.orEmpty())
                        }
                        site to outcome.getOrDefault(emptyList())
                    }
                }
                migrationTargets = results
                if (results.all { it.second.isEmpty() }) migrationError = "目标站点没有找到匹配作品"
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                migrationError = t.message ?: sourceErrorText(t)
            } finally {
                migrationSearching = false
            }
        }
    }

    fun runMigration(site: SourceSite, targetWork: ParkWork, removeOld: Boolean) {
        val sourceWork = currentMigrationWork() ?: return
        if (busy != null) return
        busy = "正在迁移收藏到 ${site.name}…"
        migrationError = null
        scope.launch {
            try {
                val removed = withContext(Dispatchers.IO) {
                    val raw = runtime.browse(site.key, BrowseMethod.DETAIL, JSONArray().put(targetWork.id).toString()).content.orEmpty()
                    val detail = JSONObject(raw)
                    if (!detail.has("id")) detail.put("id", targetWork.id)
                    if (detail.optString("title").isBlank()) detail.put("title", targetWork.title)
                    if (detail.optString("cover").isBlank()) detail.put("cover", targetWork.cover)
                    runtime.store.migrateFavorite(
                        sourceWork.source, sourceWork.id, site.key, detail.toString(),
                        migrationCopyCategories, migrationCopyRead, removeOld,
                    )
                }
                val label = sourceWork.title
                val remaining = migrationQueue.size - migrationIndex - 1
                message = when {
                    removeOld && removed -> "已迁移「$label」到 ${site.name}" + if (remaining > 0) "，队列剩余 $remaining 项" else ""
                    removeOld -> "已复制「$label」到 ${site.name}；未匹配进度保留在原收藏" + if (remaining > 0) "，队列剩余 $remaining 项" else ""
                    else -> "已复制「$label」到 ${site.name}" + if (remaining > 0) "，队列剩余 $remaining 项" else ""
                }
                if (remaining <= 0) migrationCompleted = "迁移队列已完成"
                advanceMigrationQueue()
                reload++; onRefresh()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                migrationError = "迁移失败：${t.message ?: sourceErrorText(t)}"
            } finally {
                busy = null
            }
        }
    }

    fun restoreFile(file: File) {
        if (busy != null) return
        busy = "正在恢复备份…"
        backupMessage = null
        scope.launch {
            try {
                val restored = withContext(Dispatchers.IO) {
                    runtime.withRequest { req ->
                        runtime.store.restoreBackup(
                            file.path, runtime.polyfills, ParkRecoveryBrowser,
                            password.takeIf { it.isNotBlank() }, req,
                        )
                    }
                }
                restoredSites = restored
                restoredInstalled = emptySet()
                runCatching { ParkCookieBridge.flush() }
                backupMessage = "恢复完成（涉及 ${restored.size} 个待确认/已恢复站点；已写回隔离会话与 Cookie 并 flush）。请逐个确认站点并打开站点页面验证浏览器会话，完成后重启 LeePark 让书库与源重新加载。"
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                backupMessage = "恢复失败：${sourceErrorText(t)}"
            } finally {
                busy = null
            }
        }
    }

    val restoreLauncher = rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && busy == null) {
            busy = "正在读取备份文件…"
            scope.launch {
                val temp = withContext(Dispatchers.IO) {
                    runCatching {
                        val file = File(context.cacheDir, "restore-${System.currentTimeMillis()}.parkbak")
                        context.contentResolver.openInputStream(uri)?.use { input ->
                            file.outputStream().use { output -> input.copyTo(output) }
                        } ?: throw IllegalStateException("无法读取所选文件")
                        file
                    }.getOrNull()
                }
                busy = null
                if (temp == null) backupMessage = "无法读取所选备份文件" else restoreFile(temp)
            }
        }
    }

    val saveBackupLauncher = rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val src = lastBackupFile
        if (uri != null && src != null && src.isFile) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        val output = context.contentResolver.openOutputStream(uri, "wt")
                            ?: throw IllegalStateException("无法写入所选位置")
                        output.use { out -> src.inputStream().use { it.copyTo(out) } }
                    }.isSuccess
                }
                backupMessage = if (ok) "已通过系统文件选择器保存备份：${src.name}" else "保存备份失败"
            }
        }
    }

    fun installRestoredSite(site: uniffi.park_ffi.RestoredSource) {
        if (busy != null) return
        busy = "正在安装站点：${site.key}"
        siteActionMessage = null
        scope.launch {
            try {
                val version = runCatching {
                    context.packageManager.getPackageInfo(context.packageName, 0).versionName
                }.getOrNull().orEmpty()
                withContext(Dispatchers.IO) {
                    val offer = runtime.withRequest { req ->
                        runtime.source.previewPluginUrl(site.url, null, version, req)
                    }
                    try {
                        runtime.withRequest { req ->
                            runtime.source.confirmPlugin(offer, ParkRecoveryBrowser, req)
                        }
                    } finally {
                        runCatching { offer.close() }
                    }
                }
                restoredInstalled = restoredInstalled + site.key
                siteActionMessage = "已安装站点：${site.key}，请点「验证浏览器会话」打开站点页面确认登录/Cookie 可用"
                onRefresh()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                siteActionMessage = "安装 ${site.key} 失败：${t.message ?: sourceErrorText(t)}"
            } finally {
                busy = null
            }
        }
    }

    val verifyTarget = verifyingSite
    if (verifyTarget != null) {
        val manifest = remember(verifyTarget.key) { runCatching { JSONObject(runtime.sourceManifestJson(verifyTarget.key)) }.getOrNull() }
        val address = remember(verifyTarget, manifest) {
            manifest?.optString("homepage").orEmpty().ifBlank {
                manifest?.optJSONObject("account")?.optString("loginUrl").orEmpty()
            }.ifBlank { verifyTarget.url }
        }
        SiteDocumentScreen(
            runtime = runtime,
            source = verifyTarget.key,
            address = address,
            login = false,
            title = "验证 ${verifyTarget.key} 会话",
            onBack = {
                runCatching { ParkCookieBridge.flush() }
                verifyingSite = null
                siteActionMessage = "已关闭 ${verifyTarget.key} 会话验证页（Cookie 已 flush；如页面提示登录请重新登录后再试）"
            },
            onCompleted = {
                runCatching { ParkCookieBridge.flush() }
                restoredSites = restoredSites.filter { it.key != verifyTarget.key }
                restoredInstalled = restoredInstalled - verifyTarget.key
                verifyingSite = null
                siteActionMessage = "已完成站点浏览器会话验证：${verifyTarget.key}"
            },
        )
        return
    }

    ParkPage("迁移与兼容", onBack = onBack) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ParkCard {
                Column(Modifier.padding(14.dp)) {
                    Text("书库数据库逐表核对", color = colors.onSurface, style = MiuixTheme.textStyles.title4)
                    Text(
                        "旧 LeePark Drift schema v10 与 Rust park-storage schema（PRAGMA user_version = 10）逐表核对一致：\n" +
                            "works / categories / work_categories / chapters / history / download_tasks / restore_checkpoints / " +
                            "subscriptions / subscription_checks / subscription_seen / subscription_events / subscription_event_targets / subscription_meta / " +
                            "tavern_drafts / tavern_resources / tavern_edits / tavern_sessions，以及 idx_works_favorite、idx_chapters_fetch、idx_subscription_events_pending、idx_tavern_edits、idx_tavern_sessions_updated 索引与酒馆触发器。\n" +
                            "当前书库：收藏 ${counts.first} · 历史 ${counts.second} · 下载 ${counts.third}。",
                        modifier = Modifier.padding(top = 6.dp),
                        color = colors.onSurfaceVariantSummary,
                        style = MiuixTheme.textStyles.footnote1,
                    )
                }
            }
            ParkCard {
                Column(Modifier.padding(14.dp)) {
                    Text("站点标识映射", color = colors.onSurface, style = MiuixTheme.textStyles.title4)
                    Text(
                        "Leeasmr → hentaiasmr\nLeehaven → hentaihaven\neLee → ehentai\neLee_reverse → ehentai_reverse\nnLee → nhentai\n\n" +
                            "映射在原生核心打开书库前自动执行一次（marker：leepark_native_source_map_v1.done）：更新 works/chapters/history/download_tasks/work_categories/subscriptions/subscription_events 的 source 列；sources.json 与设置引用同步迁移；映射站点的旧脚本与 state 归档到 park/legacy_*。上游独有的 shuishi（水市）随内置脚本提供。",
                        modifier = Modifier.padding(top = 6.dp),
                        color = colors.onSurfaceVariantSummary,
                        style = MiuixTheme.textStyles.footnote1,
                    )
                    Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ParkButton("再次执行映射（幂等）", {
                            val changed = SourceAliases.forceMigrate(context)
                            message = if (changed) "发现并迁移了旧标识数据" else "没有需要迁移的旧标识"
                            onRefresh()
                        }, Modifier.height(42.dp), primary = false)
                    }
                    message?.let {
                        Text(it, modifier = Modifier.padding(top = 8.dp), color = colors.primary, style = MiuixTheme.textStyles.footnote1)
                    }
                }
            }
            ParkCard {
                Column(Modifier.padding(14.dp)) {
                    Text("收藏跨站迁移", color = colors.onSurface, style = MiuixTheme.textStyles.title4)
                    Text(
                        "选择一个或多个本地收藏组成队列，在每个同类站点按标题查找作品并逐个迁移；每项可复制分类与已读章节，并选择复制或迁移（移除旧收藏）。",
                        modifier = Modifier.padding(top = 6.dp),
                        color = colors.onSurfaceVariantSummary,
                        style = MiuixTheme.textStyles.footnote1,
                    )
                    if (favorites.isEmpty() && migrationQueue.isEmpty()) {
                        Text("还没有收藏作品，无法迁移。", modifier = Modifier.padding(top = 6.dp), color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1)
                    } else {
                        Row(
                            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ParkButton(if (migrationQueue.isEmpty()) "选择收藏（多选）" else "编辑迁移队列", {
                                migrationPickerQuery = ""
                                migrationPickerSelected = migrationQueue.map(::workKey).toSet()
                                migrationCompleted = null
                                migrationPickerOpen = true
                            }, Modifier.height(40.dp), enabled = busy == null, primary = migrationQueue.isEmpty())
                            if (migrationQueue.isNotEmpty()) {
                                ParkButton("跳过当前", {
                                    if (busy == null) {
                                        val skipped = currentMigrationWork()
                                        val remaining = migrationQueue.size - migrationIndex - 1
                                        message = "已跳过「${skipped?.title.orEmpty()}」" + if (remaining > 0) "，队列剩余 $remaining 项" else ""
                                        if (remaining <= 0) migrationCompleted = "迁移队列已完成"
                                        advanceMigrationQueue()
                                    }
                                }, Modifier.height(40.dp), enabled = busy == null, primary = false)
                                ParkButton("清空队列", {
                                    migrationQueue = emptyList()
                                    migrationIndex = 0
                                    migrationCompleted = null
                                    resetMigrationSearch(null)
                                }, Modifier.height(40.dp), enabled = busy == null, primary = false)
                            }
                        }
                        if (migrationQueue.isNotEmpty()) {
                            val current = currentMigrationWork()
                            Text(
                                "迁移队列 ${migrationIndex + 1}/${migrationQueue.size}：${current?.title.orEmpty()}（${current?.source.orEmpty()}）",
                                modifier = Modifier.padding(top = 8.dp),
                                color = colors.primary,
                                style = MiuixTheme.textStyles.body2,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Row(
                                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                migrationQueue.forEachIndexed { idx, item ->
                                    ParkChip("${idx + 1}. ${item.title.take(16)}", idx == migrationIndex) {
                                        if (busy == null) {
                                            migrationIndex = idx
                                            migrationCompleted = null
                                            resetMigrationSearch(item)
                                        }
                                    }
                                }
                            }
                        }
                        if (migrationPick != null) {
                            // 迁移选项面板负责确认。
                        } else if (currentMigrationWork() != null) {
                            ParkTextField(
                                migrationKeyword, { migrationKeyword = it },
                                Modifier.padding(top = 6.dp),
                                label = "搜索标题（默认使用当前收藏标题）",
                                enabled = busy == null,
                            )
                            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                ParkButton(
                                    if (migrationSearching) "正在搜索…" else "搜索同类站点",
                                    { searchMigrationTargets() },
                                    Modifier.height(40.dp),
                                    enabled = !migrationSearching && busy == null,
                                )
                                if (migrationTargets.isNotEmpty()) {
                                    ParkButton("清空结果", { migrationTargets = emptyList(); migrationPick = null }, Modifier.height(40.dp), primary = false)
                                }
                            }
                        }
                        migrationError?.let {
                            Text(it, modifier = Modifier.padding(top = 6.dp), color = colors.error, style = MiuixTheme.textStyles.footnote1)
                        }
                        migrationCompleted?.let {
                            Text(it, modifier = Modifier.padding(top = 6.dp), color = colors.primary, style = MiuixTheme.textStyles.footnote1)
                        }
                        migrationTargets.forEach { (site, works) ->
                            Text(
                                "${site.name} · ${works.size} 个结果",
                                modifier = Modifier.padding(top = 8.dp),
                                color = colors.onSurface, style = MiuixTheme.textStyles.body2,
                            )
                            if (works.isEmpty()) {
                                Text("没有找到", color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote2)
                            } else {
                                Row(
                                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    works.take(12).forEach { item ->
                                        Column(
                                            Modifier.width(112.dp).clip(RoundedCornerShape(10.dp))
                                                .background(colors.surfaceContainer).clickable {
                                                    migrationPick = site to item
                                                    migrationCopyCategories = true
                                                    migrationCopyRead = !runCatching { JSONObject(item.rawJson).optBoolean("isGame", false) }.getOrDefault(false)
                                                }.padding(6.dp),
                                        ) {
                                            ParkCover(item.cover, Modifier.fillMaxWidth().height(120.dp).clip(RoundedCornerShape(8.dp)), item.title)
                                            Text(item.title, modifier = Modifier.padding(top = 4.dp), color = colors.onSurface, style = MiuixTheme.textStyles.footnote2, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                }
                            }
                        }
                        if (favorites.isNotEmpty()) {
                            Row(
                                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                favorites.take(8).forEach { item ->
                                    val inQueue = migrationQueue.any { workKey(it) == workKey(item) }
                                    ParkChip("${item.title.take(12)}${if (inQueue) " ✓" else ""}", inQueue) {
                                        val key = workKey(item)
                                        val next = if (inQueue) migrationQueue.filterNot { workKey(it) == key } else migrationQueue + item
                                        migrationQueue = next
                                        migrationCompleted = null
                                        if (migrationIndex >= next.size) migrationIndex = (next.size - 1).coerceAtLeast(0)
                                        resetMigrationSearch(currentMigrationWork())
                                    }
                                }
                            }
                        }
                    }
                }
            }
            ParkCard {
                Column(Modifier.padding(14.dp)) {
                    Text("本地备份与恢复", color = colors.onSurface, style = MiuixTheme.textStyles.title4)
                    Text(
                        "备份目录：${backupDir.absolutePath}\n通过 Rust createBackup / restoreBackup 写入与恢复；旧版备份（含密码加密的 .parkbak）同样可在此恢复。",
                        modifier = Modifier.padding(top = 6.dp),
                        color = colors.onSurfaceVariantSummary,
                        style = MiuixTheme.textStyles.footnote1,
                    )
                    Text(
                        "备份范围配置（写入原生偏好；恢复时密码留空可读取未加密/本机密钥加密备份）：\n" +
                            "自动备份固定使用 Rust AUTOMATIC 范围（书库+设置+站点，不含登录凭据）；手动备份按以下选择。",
                        modifier = Modifier.padding(top = 6.dp),
                        color = colors.onSurfaceVariantSummary,
                        style = MiuixTheme.textStyles.footnote1,
                    )
                    ParkSwitchRow("书库（收藏/分类/进度/历史/下载）", null, backupLibrary) { prefs.changeBackupLibrary(it) }
                    ParkSwitchRow("应用设置", null, backupSettings) { prefs.changeBackupSettings(it) }
                    ParkSwitchRow("站点列表与站点设置", "关闭时不包含任何站点/Cookie", backupSources) { prefs.changeBackupSources(it) }
                    ParkSwitchRow("站点登录与确认凭据", "包含 Cookie、令牌、私有数据与敏感请求头（WITH_CREDENTIALS）；部分站点恢复后需重新验证会话", backupCredentials, enabled = backupSources) { prefs.changeBackupCredentials(it) }
                    ParkSwitchRow("密码加密备份", "关闭则写未加密备份（本机密钥密钥库仍可用）；开启时必须输入密码", backupEncrypted) { prefs.changeBackupEncrypted(it) }
                    ParkTextField(password, { password = it }, Modifier.padding(top = 8.dp), label = if (backupEncrypted) "备份/恢复密码（加密备份必填；恢复未加密或本机密钥备份可留空）" else "恢复密码（当前备份不加密；恢复旧加密备份时填写）")
                    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ParkButton(if (busy != null) "处理中…" else "创建备份", {
                            if (busy == null) {
                                if (!backupLibrary && !backupSettings && !backupSources) {
                                    backupMessage = "请至少选择书库、应用设置或站点之一"
                                } else if (backupEncrypted && password.isBlank()) {
                                    backupMessage = "已选择密码加密备份，请填写备份密码"
                                } else {
                                busy = "正在创建备份…"
                                backupMessage = null
                                scope.launch {
                                    try {
                                        val dir = backupDir
                                        dir.mkdirs()
                                        val stamp = java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.ROOT).format(java.util.Date())
                                        val scopeValue = if (backupCredentials && backupSources) uniffi.park_ffi.BackupScope.WITH_CREDENTIALS else uniffi.park_ffi.BackupScope.MANUAL
                                        val secret = if (backupEncrypted) password else null
                                        val path = withContext(Dispatchers.IO) {
                                            runtime.withRequest { req ->
                                                runtime.store.createBackup(
                                                    dir.path, stamp,
                                                    scopeValue,
                                                    backupLibrary, backupSettings, backupSources,
                                                    secret, req,
                                                )
                                            }
                                        }
                                        lastBackupFile = File(path)
                                        backupMessage = "备份已创建：$path（范围：${if (backupCredentials) "凭据" else "常规"}${if (backupEncrypted) "，密码加密" else "，未加密"}）"
                                        reload++
                                    } catch (cancel: CancellationException) {
                                        throw cancel
                                    } catch (t: Throwable) {
                                        backupMessage = "创建备份失败：${sourceErrorText(t)}"
                                    } finally {
                                        busy = null
                                    }
                                }
                                }
                            }
                        }, Modifier.height(42.dp), enabled = busy == null)
                        ParkButton("选择备份文件恢复", {
                            runCatching { restoreLauncher.launch(arrayOf("*/*")) }.onFailure { backupMessage = "无法打开文件选择器" }
                        }, Modifier.height(42.dp), primary = false, enabled = busy == null)
                    }
                    Row(Modifier.padding(top = 6.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ParkButton("检查自动备份", {
                            if (busy == null) {
                                busy = "正在检查自动备份…"
                                backupMessage = null
                                scope.launch {
                                    try {
                                        val stamp = java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.ROOT).format(java.util.Date())
                                        val path = withContext(Dispatchers.IO) {
                                            runtime.withRequest { req ->
                                                runtime.store.automaticBackupIfDue(backupDir.path, stamp, req)
                                            }
                                        }
                                        if (path != null) {
                                            lastBackupFile = File(path)
                                            backupMessage = "自动备份已创建：$path"
                                            reload++
                                        } else {
                                            backupMessage = "自动备份尚未到期（间隔 ${prefs.autoBackupHours} 小时，保留 ${prefs.autoBackupKeep} 份；0 表示关闭）"
                                        }
                                    } catch (cancel: CancellationException) {
                                        throw cancel
                                    } catch (t: Throwable) {
                                        backupMessage = "自动备份失败：${sourceErrorText(t)}"
                                    } finally { busy = null }
                                }
                            }
                        }, Modifier.height(40.dp), enabled = busy == null, primary = false)
                        lastBackupFile?.let { file ->
                            ParkButton("通过系统保存备份", {
                                runCatching { saveBackupLauncher.launch(file.name) }.onFailure { backupMessage = "无法打开保存对话框" }
                            }, Modifier.height(40.dp), enabled = busy == null && file.isFile, primary = false)
                            ParkButton("分享备份文件", {
                                if (!ParkWorkDownload.shareFile(context, file, "分享备份")) backupMessage = "无法分享：文件不可用"
                            }, Modifier.height(40.dp), enabled = busy == null && file.isFile, primary = false)
                        }
                    }
                    busy?.let {
                        Text(it, modifier = Modifier.padding(top = 8.dp), color = colors.primary, style = MiuixTheme.textStyles.footnote1)
                    }
                    backupMessage?.let {
                        Text(it, modifier = Modifier.padding(top = 8.dp), color = colors.onSurface, style = MiuixTheme.textStyles.footnote1)
                    }
                    if (backupMessage?.startsWith("恢复完成") == true) {
                        Row(Modifier.padding(top = 8.dp)) {
                            ParkButton("重启 LeePark", {
                                (context as? android.app.Activity)?.recreate()
                            }, Modifier.height(42.dp))
                        }
                    }
                    siteActionMessage?.let {
                        Text(it, modifier = Modifier.padding(top = 8.dp), color = colors.primary, style = MiuixTheme.textStyles.footnote1)
                    }
                    if (restoredSites.isNotEmpty()) {
                        ParkSectionTitle("逐站恢复确认（${restoredSites.size}）")
                        Text(
                            "备份中的以下站点尚未安装或需要重新确认，可逐个用原站链接安装脚本，或跳过继续。",
                            color = colors.onSurfaceVariantSummary,
                            style = MiuixTheme.textStyles.footnote1,
                        )
                        restoredSites.forEach { site ->
                            ParkCard(modifier = Modifier.padding(top = 6.dp)) {
                                Column(Modifier.fillMaxWidth().padding(12.dp)) {
                                    Text(site.key, color = colors.onSurface, style = MiuixTheme.textStyles.body1)
                                    Text(
                                        site.url,
                                        modifier = Modifier.padding(top = 2.dp),
                                        color = colors.onSurfaceVariantSummary,
                                        style = MiuixTheme.textStyles.footnote2,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (site.key in restoredInstalled) {
                                        Text("已安装，等待验证浏览器会话", modifier = Modifier.padding(top = 2.dp), color = colors.primary, style = MiuixTheme.textStyles.footnote2)
                                    }
                                    Row(
                                        Modifier.padding(top = 6.dp).horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        if (site.key in restoredInstalled) {
                                            ParkButton("验证浏览器会话", { verifyingSite = site }, Modifier.height(38.dp), enabled = busy == null)
                                            ParkButton("完成/移除", {
                                                restoredSites = restoredSites.filter { it.key != site.key }
                                                restoredInstalled = restoredInstalled - site.key
                                            }, Modifier.height(38.dp), enabled = busy == null, primary = false)
                                        } else {
                                            ParkButton("安装站点", { installRestoredSite(site) }, Modifier.height(38.dp), enabled = busy == null)
                                            ParkButton("跳过", { restoredSites = restoredSites.filter { it.key != site.key } }, Modifier.height(38.dp), enabled = busy == null, primary = false)
                                        }
                                    }
                                }
                            }
                        }
                        Row(Modifier.padding(top = 6.dp)) {
                            ParkButton("全部跳过", { restoredSites = emptyList() }, Modifier.height(40.dp), enabled = busy == null, primary = false)
                        }
                    }
                    if (backups.isNotEmpty()) {
                        Text("备份文件（${backups.size}）", modifier = Modifier.padding(top = 12.dp), color = colors.onSurface, style = MiuixTheme.textStyles.body1)
                        backups.forEach { file ->
                            Row(
                                Modifier.fillMaxWidth().padding(top = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(file.name, color = colors.onSurface, style = MiuixTheme.textStyles.footnote1, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        "${file.length() / 1024} KB · ${formatTime(file.lastModified())}",
                                        color = colors.onSurfaceVariantSummary,
                                        style = MiuixTheme.textStyles.footnote2,
                                    )
                                }
                                ParkTextButton("分享", {
                                    lastBackupFile = file
                                    if (!ParkWorkDownload.shareFile(context, file, "分享备份")) backupMessage = "无法分享：文件不可用"
                                }, enabled = busy == null)
                                ParkTextButton("恢复", { restoreFile(file) }, enabled = busy == null)
                                ParkTextButton("删除", { confirmDeleteBackup = file }, enabled = busy == null, color = colors.error)
                            }
                        }
                    }
                }
            }
        }
    }
    val deleteBackup = confirmDeleteBackup
    ParkDialog(
        show = deleteBackup != null,
        title = "删除备份？",
        message = "将删除本地备份文件 ${deleteBackup?.name.orEmpty()}，无法恢复。是否继续？",
        confirm = "删除",
        onConfirm = {
            val file = deleteBackup
            if (file != null && file.isFile && file.delete()) {
                if (lastBackupFile == file) lastBackupFile = null
                backupMessage = "已删除备份：${file.name}"
                reload++
            } else {
                backupMessage = "删除备份失败"
            }
            confirmDeleteBackup = null
        },
        onDismiss = { confirmDeleteBackup = null },
    )
    val pick = migrationPick
    ParkBottomSheet(pick != null, { if (busy == null) migrationPick = null }, title = "迁移选项") {
        if (pick != null) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                Text(
                    "目标：${pick.first.name} · ${pick.second.title}",
                    color = colors.onSurface,
                    style = MiuixTheme.textStyles.body2,
                )
                ParkCheckboxRow(
                    title = "复制分类",
                    checked = migrationCopyCategories,
                    onCheckedChange = { migrationCopyCategories = it },
                    enabled = busy == null,
                )
                ParkCheckboxRow(
                    title = "复制已读章节",
                    summary = "按章节号匹配",
                    checked = migrationCopyRead,
                    onCheckedChange = { migrationCopyRead = it },
                    enabled = busy == null,
                )
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ParkButton("取消", { if (busy == null) migrationPick = null }, Modifier.weight(1f).height(40.dp), primary = false, enabled = busy == null)
                    ParkButton("复制", { runMigration(pick.first, pick.second, false) }, Modifier.weight(1f).height(40.dp), primary = false, enabled = busy == null)
                    ParkButton("迁移", { runMigration(pick.first, pick.second, true) }, Modifier.weight(1f).height(40.dp), enabled = busy == null)
                }
            }
        }
    }
    ParkBottomSheet(migrationPickerOpen, { if (busy == null) migrationPickerOpen = false }, title = "选择迁移收藏（多选）") {
        if (migrationPickerOpen) {
            val shown = favorites.filter {
                migrationPickerQuery.isBlank() || it.title.contains(migrationPickerQuery.trim(), ignoreCase = true) || it.source.contains(migrationPickerQuery.trim(), ignoreCase = true)
            }
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    ParkTextField(
                        migrationPickerQuery, { migrationPickerQuery = it },
                        Modifier.weight(1f), label = "筛选收藏标题或站点",
                    )
                }
                Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ParkTextButton("全选当前", { migrationPickerSelected = migrationPickerSelected + shown.map(::workKey) })
                    ParkTextButton("清空选择", { migrationPickerSelected = emptySet() })
                    Text("已选 ${migrationPickerSelected.size}", modifier = Modifier.padding(top = 8.dp), color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote2)
                }
                if (shown.isEmpty()) {
                    Text("没有匹配的收藏", modifier = Modifier.padding(top = 8.dp), color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1)
                } else {
                    shown.take(200).forEach { item ->
                        val key = workKey(item)
                        ParkCheckboxRow(
                            title = item.title,
                            summary = "${item.source} / ${item.id}",
                            checked = key in migrationPickerSelected,
                            onCheckedChange = { on ->
                                migrationPickerSelected = if (on) migrationPickerSelected + key else migrationPickerSelected - key
                            },
                        )
                    }
                }
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ParkButton("取消", { if (busy == null) migrationPickerOpen = false }, Modifier.weight(1f).height(40.dp), primary = false)
                    ParkButton("确定队列（${migrationPickerSelected.size}）", {
                        val selectedFromFavorites = favorites.filter { workKey(it) in migrationPickerSelected }
                        val seedsOutside = migrationQueue.filter { seed -> favorites.none { workKey(it) == workKey(seed) } && workKey(seed) in migrationPickerSelected }
                        val next = (seedsOutside + selectedFromFavorites).distinctBy(::workKey)
                        migrationQueue = next
                        migrationIndex = 0
                        migrationCompleted = null
                        migrationPickerOpen = false
                        resetMigrationSearch(currentMigrationWork())
                    }, Modifier.weight(1f).height(40.dp))
                }
            }
        }
    }
}

/**
 * 来源插件酒馆资源详情（对应旧 TavernDetailPage）：经 Rust `SourceTavernResource`
 * 解析 `tavernAsset`（角色卡/世界书），支持保存、内嵌世界书导入/查看、原文件导出/分享、
 * 开场白与开始对话、编辑；本地已保存资源走同一页面（从本地 JSON 读取）。
 */
@Composable
fun TavernResourceDetailScreen(
    runtime: LeeParkRuntime,
    db: ParkDb,
    prefs: ParkPrefs,
    source: String,
    workId: String,
    title: String,
    cover: String = "",
    summaryJson: String = "",
    localUid: String? = null,
    localKind: String? = null,
    onBack: () -> Unit,
    onOpenWork: (ParkWork) -> Unit = {},
) {
    val colors = MiuixTheme.colorScheme
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isLocal = localUid != null
    var resource by remember(source, workId, localUid) { mutableStateOf<uniffi.park_ffi.SourceTavernResource?>(null) }
    var loading by remember(source, workId, localUid) { mutableStateOf(true) }
    var error by remember(source, workId, localUid) { mutableStateOf<String?>(null) }
    var retry by remember(source, workId, localUid) { mutableIntStateOf(0) }
    var kind by remember(source, workId, localUid) { mutableStateOf(localKind ?: "character") }
    var format by remember(source, workId, localUid) { mutableStateOf("json") }
    var saved by remember(source, workId, localUid) { mutableStateOf(isLocal) }
    var cardJson by remember(source, workId, localUid) { mutableStateOf("{}") }
    var itemJson by remember(source, workId, localUid) { mutableStateOf(summaryJson) }
    var exportPath by remember(source, workId, localUid) { mutableStateOf<String?>(null) }
    var greeting by remember(source, workId, localUid) { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var relatedOpen by remember { mutableStateOf(false) }
    var editOpen by remember { mutableStateOf(false) }
    var editKey by remember { mutableStateOf("") }
    var editText by remember { mutableStateOf("") }
    var editSaving by remember { mutableStateOf(false) }
    var activeChatSession by remember { mutableStateOf<ParkDb.TavernSessionRow?>(null) }
    var activeChat by remember { mutableStateOf<uniffi.park_ffi.TavernChat?>(null) }
    var activeChatPrivate by remember { mutableStateOf(false) }
    var favorite by remember(source, workId) {
        mutableStateOf(runCatching { db.work(source, workId)?.favorite }.getOrNull() ?: false)
    }
    val latestResource = androidx.compose.runtime.rememberUpdatedState(resource)
    DisposableEffect(Unit) {
        onDispose { runCatching { latestResource.value?.close() } }
    }

    LaunchedEffect(source, workId, localUid, retry) {
        loading = true; error = null
        try {
            var localFormatLoaded = "json"
            val loaded = withContext(Dispatchers.IO) {
                if (isLocal) {
                    val editor = runtime.store.tavernEditor(localUid, localKind ?: "character", false)
                    val original = db.tavernResourceOriginal(localUid)
                    val fmt = original?.format?.takeIf { it == "png" || it == "json" } ?: "json"
                    localFormatLoaded = fmt
                    val ext = if (fmt == "png") "png" else "json"
                    val file = File(context.cacheDir, "tavern_local_${localUid.hashCode()}.$ext")
                    val bytes = original?.bytes?.takeIf { it.isNotEmpty() }
                    if (bytes != null) file.writeBytes(bytes) else file.writeText(editor.content)
                    Triple(editor.content, localKind ?: "character", file.absolutePath)
                } else {
                    val summary = summaryJson.ifBlank {
                        JSONObject().put("id", workId).put("title", title).toString()
                    }
                    val res = runtime.withRequest { req ->
                        runtime.source.tavernResource(runtime.store, source, workId, summary, req)
                    }
                    val fmt = res.format()
                    val original = res.originalFile(context.cacheDir.path)
                    val path = try {
                        val origPath = original.path()
                        val ext = if (fmt == "png") "png" else "json"
                        val safe = "${source}_${workId}".replace(Regex("[^A-Za-z0-9._-]"), "_").take(80)
                        val file = File(context.cacheDir, "tavern_source_$safe.$ext")
                        File(origPath).copyTo(file, overwrite = true)
                        file.absolutePath
                    } finally {
                        runCatching { original.close() }
                    }
                    Triple(res, fmt, path)
                }
            }
            if (isLocal) {
                cardJson = loaded.first as String
                kind = loaded.second
                format = localFormatLoaded
                saved = true
                exportPath = loaded.third
                itemJson = JSONObject().put("id", localUid).put("title", title).toString()
            } else {
                val res = loaded.first as uniffi.park_ffi.SourceTavernResource
                val old = resource
                resource = res
                if (old != null && old !== res) runCatching { old.close() }
                cardJson = res.content()
                itemJson = res.summary()
                kind = res.kind()
                format = loaded.second
                saved = res.saved()
                exportPath = loaded.third
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (t: Throwable) {
            error = sourceErrorText(t)
        } finally {
            loading = false
        }
    }

    val cardObj = remember(cardJson) { runCatching { JSONObject(cardJson) }.getOrDefault(JSONObject()) }
    val resourceTitle = remember(cardJson, title) {
        TavernRelatedLogic.cardTitle(cardJson, title.ifBlank { workId })
    }
    val greetings = remember(cardJson) { TavernRelatedLogic.cardGreetings(cardJson) }
    val entryCount = remember(cardJson, kind) { TavernRelatedLogic.lorebookEntryCount(cardJson, kind) }
    val embeddedBook = remember(cardJson, kind) {
        if (kind == "character") TavernRelatedLogic.embeddedBook(cardJson) else null
    }
    val loreEntries = remember(cardJson, kind) {
        val json = if (kind == "lorebook") cardJson else embeddedBook?.json ?: ""
        if (json.isBlank()) emptyList() else TavernLoreLogic.parse(json).second
    }
    val coverUrl = remember(itemJson, cover) {
        runCatching { JSONObject(itemJson).optString("cover") }.getOrDefault("").ifBlank { cover }
    }
    val originalUrl = remember(itemJson, coverUrl) {
        runCatching { JSONObject(itemJson).optString("url") }.getOrDefault("").trim()
            .takeIf { it.startsWith("http://") || it.startsWith("https://") }.orEmpty()
    }
    val exportMime = if (format == "png") "image/png" else "application/json"
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(exportMime)) { uri ->
        val path = exportPath
        if (uri == null || path == null) return@rememberLauncherForActivityResult
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val output = context.contentResolver.openOutputStream(uri, "wt") ?: throw IllegalStateException("无法写入目标文件")
                    output.use { out -> File(path).inputStream().use { input -> input.copyTo(out) } }
                }.isSuccess
            }
            message = if (ok) "已导出原文件" else "导出失败，请重试"
        }
    }

    fun startChat() {
        if (busy != null) return
        busy = "正在创建酒馆会话…"; message = null
        scope.launch {
            try {
                val (row, chatHandle) = withContext(Dispatchers.IO) {
                    val chat = if (isLocal) {
                        runtime.store.createTavernChat(localUid!!, prefs.incognito)
                    } else {
                        val res = resource ?: throw IllegalStateException("酒馆资源尚未加载")
                        res.startChat(runtime.store, prefs.incognito, greeting.coerceAtLeast(0).toUInt())
                    }
                    val doc = chat.document()
                    val obj = runCatching { JSONObject(doc) }.getOrDefault(JSONObject())
                    val id = obj.optString("id")
                    require(id.isNotBlank()) { "新会话缺少 id" }
                    ParkDb.TavernSessionRow(
                        id = id,
                        resourceUid = if (isLocal) localUid!! else "$source:$workId",
                        title = obj.optString("title").ifBlank { resourceTitle },
                        dataJson = doc,
                        updatedAt = obj.optLong("updatedAt", System.currentTimeMillis()),
                    ) to chat
                }
                activeChatSession = row
                activeChat = chatHandle
                activeChatPrivate = prefs.incognito
                if (!isLocal && !prefs.incognito) saved = true
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                message = "开始对话失败：${t.message ?: sourceErrorText(t)}"
            } finally {
                busy = null
            }
        }
    }

    fun saveResource() {
        if (busy != null || isLocal) return
        busy = "正在保存到本地…"; message = null
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val res = resource ?: throw IllegalStateException("酒馆资源尚未加载")
                    res.save(runtime.store)
                }
                saved = true
                message = "已保存到本地酒馆资源"
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                message = "保存失败：${t.message ?: sourceErrorText(t)}"
            } finally {
                busy = null
            }
        }
    }

    fun importRelatedBook() {
        if (busy != null || embeddedBook == null) return
        busy = "正在导入关联世界书…"; message = null
        scope.launch {
            try {
                val uid = withContext(Dispatchers.IO) {
                    if (isLocal) {
                        val editor = runtime.store.tavernEditor(null, "lorebook", false)
                        runtime.store.writeTavernDraft(editor.key, embeddedBook.json, null)
                        runtime.store.saveTavernCard(null, "lorebook", editor.key, embeddedBook.json, false)
                    } else {
                        val res = resource ?: throw IllegalStateException("酒馆资源尚未加载")
                        res.importRelatedBook(runtime.store, resourceTitle)
                    }
                }
                if (!isLocal) saved = true
                relatedOpen = false
                message = "已导入关联世界书（${embeddedBook.entryCount} 条）：$uid"
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                message = "导入关联世界书失败：${t.message ?: sourceErrorText(t)}"
            } finally {
                busy = null
            }
        }
    }

    fun openEditor() {
        if (busy != null) return
        busy = "正在准备编辑…"; message = null
        scope.launch {
            try {
                val editor = withContext(Dispatchers.IO) {
                    if (isLocal) runtime.store.tavernEditor(localUid, kind, false)
                    else (resource ?: throw IllegalStateException("酒馆资源尚未加载")).editor(runtime.store, false)
                }
                editKey = editor.key
                editText = runCatching { JSONObject(editor.content).toString(2) }.getOrDefault(editor.content)
                editOpen = true
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                message = "打开编辑失败：${t.message ?: sourceErrorText(t)}"
            } finally {
                busy = null
            }
        }
    }

    fun saveEdit() {
        if (editSaving) return
        val parsed = runCatching { JSONObject(editText) }.getOrNull()
        if (parsed == null) {
            message = "不是有效的 JSON 对象"
            return
        }
        val text = parsed.toString()
        editSaving = true; message = null
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    runCatching { runtime.store.writeTavernDraft(editKey, text, null) }
                    if (isLocal) {
                        runtime.store.saveTavernCard(localUid, kind, editKey, text, false)
                    } else {
                        val res = resource ?: throw IllegalStateException("酒馆资源尚未加载")
                        res.saveEdit(runtime.store, editKey, text, prefs.incognito, false, null)
                    }
                }
                editOpen = false
                message = "已保存修改"
                retry++
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                message = "保存修改失败：${t.message ?: sourceErrorText(t)}"
            } finally {
                editSaving = false
            }
        }
    }

    val openSession = activeChatSession
    if (openSession != null) {
        TavernChatView(
            runtime = runtime, db = db, prefs = prefs, session = openSession,
            initialChat = activeChat, privateSession = activeChatPrivate,
            onBack = {
                activeChatSession = null
                activeChat = null
                if (!isLocal) retry++
            },
            onSwitchSession = { row ->
                activeChatSession = row
                activeChat = null
                activeChatPrivate = prefs.incognito
            },
        )
        return
    }

    ParkPage(
        title = if (loading) "酒馆资源" else resourceTitle,
        onBack = onBack,
        actions = {
            if (!loading && error == null) {
                if (!isLocal) {
                    ParkTextButton(if (favorite) "已收藏" else "收藏", {
                        val work = ParkWork(source, workId, resourceTitle, coverUrl, rawJson = itemJson)
                        val target = !favorite
                        if (db.toggleFavorite(work, target)) favorite = target
                    })
                }
                ParkTextButton("编辑", { openEditor() }, enabled = busy == null)
                ParkTextButton("导出", {
                    val path = exportPath ?: return@ParkTextButton
                    val ext = if (format == "png") "png" else "json"
                    runCatching { exportLauncher.launch("${resourceTitle.replace(Regex("[^A-Za-z0-9._\\-\\u4e00-\\u9fa5]"), "_").take(48)}.$ext") }
                        .onFailure { message = "无法打开文件保存位置" }
                    if (path.isBlank()) message = "原文件不可用"
                }, enabled = busy == null && exportPath != null)
            }
        },
    ) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when {
                loading -> ParkLoading("正在读取酒馆资源…")
                error != null -> Column(
                    Modifier.fillMaxWidth().padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("酒馆资源加载失败：$error", color = colors.error, style = MiuixTheme.textStyles.body2, textAlign = TextAlign.Center)
                    ParkButton("重试", { retry++ }, Modifier.padding(top = 8.dp).height(42.dp))
                }
                else -> {
                    ParkCard {
                        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (format == "png" && exportPath != null) {
                                ParkLocalImage(exportPath, Modifier.width(96.dp).height(132.dp).clip(RoundedCornerShape(12.dp)), contentScale = androidx.compose.ui.layout.ContentScale.Fit)
                            } else {
                                ParkCover(coverUrl.takeIf { it.isNotBlank() }, Modifier.width(96.dp).height(132.dp).clip(RoundedCornerShape(12.dp)), resourceTitle)
                            }
                            Column(Modifier.weight(1f).padding(start = 14.dp)) {
                                Text(resourceTitle, color = colors.onSurface, style = MiuixTheme.textStyles.title3, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                Text(
                                    (if (kind == "character") "角色卡" else "世界书") + " · $entryCount 条词条" +
                                        if (isLocal) " · 本地资源" else if (saved) " · 已保存到本地" else " · 来源 $source",
                                    modifier = Modifier.padding(top = 4.dp),
                                    color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1,
                                )
                                Text(
                                    "格式：${format.uppercase()} · 标识：${if (isLocal) localUid else "$source:$workId"}",
                                    modifier = Modifier.padding(top = 2.dp),
                                    color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote2,
                                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    message?.let {
                        Text(
                            it,
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                .background(colors.secondaryContainer).padding(10.dp),
                            color = colors.onSecondaryContainer, style = MiuixTheme.textStyles.footnote1,
                        )
                    }
                    if (kind == "character") {
                        ParkCard {
                            Column(Modifier.fillMaxWidth().padding(12.dp)) {
                                Text("角色卡", color = colors.onSurface, style = MiuixTheme.textStyles.body1)
                                if (greetings.size > 1) {
                                    ParkDropdownRow(
                                        title = "开场白",
                                        items = greetings.indices.map { "开场白 ${it + 1}" },
                                        selectedIndex = greeting.coerceIn(0, greetings.lastIndex),
                                        summary = "从角色卡内置开场白中选择",
                                        onSelectedIndexChange = { greeting = it },
                                    )
                                } else if (greetings.isEmpty()) {
                                    Text("角色卡未提供开场白", modifier = Modifier.padding(top = 2.dp), color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote2)
                                }
                                Row(
                                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    ParkButton(if (busy == "正在创建酒馆会话…") "正在创建会话…" else "开始对话", { startChat() }, Modifier.height(42.dp), enabled = busy == null)
                                    if (!isLocal && !saved) {
                                        ParkButton("保存到本地", { saveResource() }, Modifier.height(42.dp), enabled = busy == null, primary = false)
                                    }
                                    if (embeddedBook != null) {
                                        ParkButton("查看关联资源", { relatedOpen = true }, Modifier.height(42.dp), enabled = busy == null, primary = false)
                                        ParkButton("导入关联世界书", { importRelatedBook() }, Modifier.height(42.dp), enabled = busy == null, primary = false)
                                    }
                                    ParkButton("分享原文件", {
                                        val path = exportPath
                                        if (path != null && ParkWorkDownload.shareFile(context, File(path), "分享酒馆资源")) {
                                            message = "已准备分享原文件"
                                        } else {
                                            message = "分享失败：原文件不可用"
                                        }
                                    }, Modifier.height(42.dp), enabled = busy == null, primary = false)
                                    if (originalUrl.isNotBlank()) {
                                        ParkButton("原站", {
                                            runCatching {
                                                context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(originalUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                            }.onFailure { message = "无法打开原站，请稍后重试" }
                                        }, Modifier.height(42.dp), enabled = busy == null, primary = false)
                                        ParkButton("分享链接", {
                                            runCatching {
                                                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "$resourceTitle\n$originalUrl")
                                                context.startActivity(Intent.createChooser(send, "分享链接").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                            }.onFailure { message = "分享失败，请重试" }
                                        }, Modifier.height(42.dp), enabled = busy == null, primary = false)
                                    }
                                }
                                if (embeddedBook != null) {
                                    Text(
                                        "已绑定世界书：${embeddedBook.title}（${embeddedBook.entryCount} 条）",
                                        modifier = Modifier.padding(top = 8.dp),
                                        color = colors.primary, style = MiuixTheme.textStyles.footnote1,
                                    )
                                }
                            }
                        }
                        val desc = cardObj.optJSONObject("data")?.optString("description").orEmpty()
                        val personality = cardObj.optJSONObject("data")?.optString("personality").orEmpty()
                        val scenario = cardObj.optJSONObject("data")?.optString("scenario").orEmpty()
                        val creatorNotes = cardObj.optJSONObject("data")?.optString("creator_notes").orEmpty()
                        val firstMes = cardObj.optJSONObject("data")?.optString("first_mes").orEmpty()
                        listOf(
                            "作者说明" to creatorNotes,
                            "角色设定" to desc,
                            "性格" to personality,
                            "场景" to scenario,
                            "开场白" to (greetings.getOrNull(greeting.coerceIn(0, (greetings.size - 1).coerceAtLeast(0))) ?: firstMes),
                        ).filter { it.second.isNotBlank() }.forEach { (label, content) ->
                            ParkCard {
                                Column(Modifier.fillMaxWidth().padding(12.dp)) {
                                    Text(label, color = colors.onSurface, style = MiuixTheme.textStyles.body2)
                                    Text(content, modifier = Modifier.padding(top = 4.dp), color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1, maxLines = 12, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    } else {
                        ParkCard {
                            Column(Modifier.fillMaxWidth().padding(12.dp)) {
                                Text("世界书", color = colors.onSurface, style = MiuixTheme.textStyles.body1)
                                Row(
                                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    if (!isLocal && !saved) {
                                        ParkButton("保存到本地", { saveResource() }, Modifier.height(42.dp), enabled = busy == null)
                                    }
                                    ParkButton("分享原文件", {
                                        val path = exportPath
                                        if (path != null && ParkWorkDownload.shareFile(context, File(path), "分享酒馆资源")) {
                                            message = "已准备分享原文件"
                                        } else {
                                            message = "分享失败：原文件不可用"
                                        }
                                    }, Modifier.height(42.dp), enabled = busy == null, primary = false)
                                }
                            }
                        }
                        ParkSectionTitle("世界书词条（${loreEntries.size}）")
                        if (loreEntries.isEmpty()) {
                            Text("没有世界书词条", color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1)
                        } else {
                            loreEntries.take(200).forEach { ref ->
                                ParkCard {
                                    Column(Modifier.fillMaxWidth().padding(12.dp)) {
                                        Text(TavernLoreLogic.entryLabel(ref.entry), color = colors.onSurface, style = MiuixTheme.textStyles.body2, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        val body = ref.entry.optString("content")
                                        if (body.isNotBlank()) {
                                            Text(body, modifier = Modifier.padding(top = 4.dp), color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1, maxLines = 6, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    ParkBottomSheet(relatedOpen, { relatedOpen = false }, title = "关联资源") {
        if (relatedOpen) {
            val book = embeddedBook
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                if (book == null) {
                    Text("当前资源没有关联资源", color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1)
                } else {
                    Text(
                        "内嵌世界书：${book.title}（${book.entryCount} 条词条，无独立来源标识）",
                        color = colors.onSurface, style = MiuixTheme.textStyles.body2,
                    )
                    loreEntries.forEach { ref ->
                        Column(
                            Modifier.fillMaxWidth().padding(top = 6.dp).clip(RoundedCornerShape(8.dp))
                                .background(colors.surfaceContainer).padding(8.dp),
                        ) {
                            Text(TavernLoreLogic.entryLabel(ref.entry), color = colors.onSurface, style = MiuixTheme.textStyles.footnote1, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            val content = ref.entry.optString("content")
                            if (content.isNotBlank()) {
                                Text(content, modifier = Modifier.padding(top = 2.dp), color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote2, maxLines = 4, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ParkButton(if (busy == "正在导入关联世界书…") "正在导入…" else "导入关联世界书", { importRelatedBook() }, Modifier.height(40.dp), enabled = busy == null)
                        ParkButton("关闭", { relatedOpen = false }, Modifier.height(40.dp), primary = false)
                    }
                }
            }
        }
    }

    ParkBottomSheet(editOpen, { if (!editSaving) editOpen = false }, title = "编辑${if (kind == "lorebook") "世界书" else "角色卡"}") {
        if (editOpen) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                Text("保存经 Rust save 校验并保留文本版本历史", color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote2)
                ParkTextField(
                    editText, { editText = it },
                    Modifier.padding(top = 6.dp), label = "card_json", singleLine = false, maxLines = 14,
                    enabled = !editSaving,
                )
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ParkButton(if (editSaving) "保存中…" else "保存", { saveEdit() }, Modifier.height(42.dp), enabled = !editSaving)
                    ParkButton("取消", { editOpen = false }, Modifier.height(42.dp), enabled = !editSaving, primary = false)
                }
            }
        }
    }
}

@Composable
fun TavernScreen(runtime: LeeParkRuntime, db: ParkDb, prefs: ParkPrefs, onBack: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var catalog by remember { mutableStateOf<List<uniffi.park_ffi.TavernEntry>>(emptyList()) }
    var sessions by remember { mutableStateOf<List<ParkDb.TavernSessionRow>>(emptyList()) }
    var reload by remember { mutableIntStateOf(0) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var activeSession by remember { mutableStateOf<ParkDb.TavernSessionRow?>(null) }
    var editing by remember { mutableStateOf<TavernEditTarget?>(null) }
    var editText by remember { mutableStateOf("") }
    var editError by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var editRevisions by remember { mutableStateOf<List<uniffi.park_ffi.TavernTextRevision>>(emptyList()) }
    var revisionPreview by remember { mutableStateOf<uniffi.park_ffi.TavernTextRevision?>(null) }
    var deleteResource by remember { mutableStateOf<uniffi.park_ffi.TavernEntry?>(null) }
    var deleteSessionTarget by remember { mutableStateOf<ParkDb.TavernSessionRow?>(null) }
    var createWizard by remember { mutableStateOf(false) }
    var aiDraftOpen by remember { mutableStateOf(false) }
    var aiProposalOpen by remember { mutableStateOf(false) }
    var aiTextOpen by remember { mutableStateOf(false) }
    var loreEdit by remember { mutableStateOf<Pair<List<String>, JSONObject>?>(null) }
    var lorePreviewOpen by remember { mutableStateOf(false) }
    var loreImportError by remember { mutableStateOf<String?>(null) }
    var privateChatHandle by remember { mutableStateOf<uniffi.park_ffi.TavernChat?>(null) }
    var onlineBooksOpen by remember { mutableStateOf(false) }
    var localDetailEntry by remember { mutableStateOf<uniffi.park_ffi.TavernEntry?>(null) }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null || busy) return@rememberLauncherForActivityResult
        busy = true; statusMessage = null
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val bytes = (context.contentResolver.openInputStream(uri) ?: throw IllegalStateException("无法读取所选文件")).use { input ->
                        val out = java.io.ByteArrayOutputStream()
                        val buf = ByteArray(16384)
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            require(out.size() + n <= 12 * 1024 * 1024) { "文件超过 12MB 限制" }
                            out.write(buf, 0, n)
                        }
                        out.toByteArray()
                    }
                    runtime.store.importTavernFile(bytes)
                }
                statusMessage = "已导入酒馆资源"
                reload++
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                statusMessage = "导入失败：${t.message ?: sourceErrorText(t)}"
            } finally {
                busy = false
            }
        }
    }

    val portraitLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val target = editing
        if (uri == null || target == null || saving) return@rememberLauncherForActivityResult
        saving = true; editError = null
        scope.launch {
            try {
                val bytes = withContext(Dispatchers.IO) {
                    (context.contentResolver.openInputStream(uri) ?: throw IllegalStateException("无法读取头像文件")).use { input ->
                        val out = java.io.ByteArrayOutputStream()
                        val buf = ByteArray(16384)
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            require(out.size() + n <= 4 * 1024 * 1024) { "头像文件超过 4MB" }
                            out.write(buf, 0, n)
                        }
                        out.toByteArray()
                    }
                }
                val parsed = runCatching { JSONObject(editText) }.getOrNull()?.toString()
                    ?: throw IllegalStateException("请先把卡片内容修正为合法 JSON")
                val refreshed = withContext(Dispatchers.IO) {
                    val digest = target.portrait?.let { data ->
                        java.security.MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }
                    }
                    runtime.store.writeTavernPortrait(
                        target.uid, target.key, parsed,
                        if (target.recovered) target.initialContent else null,
                        digest, bytes,
                    )
                    runtime.store.saveTavernCard(target.uid, target.kind, target.key, parsed, false)
                    runtime.store.tavernEditor(target.uid, target.kind, false)
                }
                editing = TavernEditTarget(target.uid, target.kind, refreshed.key, target.title, refreshed.content, refreshed.recovered, refreshed.portrait)
                editText = runCatching { JSONObject(refreshed.content).toString(2) }.getOrDefault(refreshed.content)
                if (target.uid != null) {
                    editRevisions = withContext(Dispatchers.IO) {
                        runCatching { runtime.store.tavernTextRevisions(target.uid) }.getOrDefault(emptyList())
                    }
                }
                statusMessage = "已更新头像并保存"
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                editError = "头像保存失败：${t.message ?: sourceErrorText(t)}"
            } finally {
                saving = false
            }
        }
    }

    val loreImportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null || saving) return@rememberLauncherForActivityResult
        val target = editing
        if (target == null || target.kind != "lorebook") return@rememberLauncherForActivityResult
        saving = true; loreImportError = null; editError = null
        scope.launch {
            try {
                val bytes = withContext(Dispatchers.IO) {
                    (context.contentResolver.openInputStream(uri) ?: throw IllegalStateException("无法读取所选文件")).use { input ->
                        val out = java.io.ByteArrayOutputStream()
                        val buf = ByteArray(16384)
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            require(out.size() + n <= 12 * 1024 * 1024) { "词条文件超过 12MB 限制" }
                            out.write(buf, 0, n)
                        }
                        out.toByteArray()
                    }
                }
                val next = withContext(Dispatchers.Default) {
                    uniffi.park_ffi.importTavernEntries(editText, bytes)
                }
                editText = runCatching { JSONObject(next).toString(2) }.getOrDefault(next)
                statusMessage = "已导入世界书词条"
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                loreImportError = "导入词条失败：${t.message ?: sourceErrorText(t)}"
            } finally {
                saving = false
            }
        }
    }

    fun duplicateResource(row: uniffi.park_ffi.TavernEntry) {
        if (busy) return
        busy = true; statusMessage = null
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val editor = runtime.store.tavernEditor(row.id, row.kind, false)
                    runtime.store.copyTavernCard(row.id, row.kind, editor.key, editor.content, false)
                }
                statusMessage = "已创建副本：${row.title}"
                reload++
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                statusMessage = "复制失败：${t.message ?: sourceErrorText(t)}"
            } finally {
                busy = false
            }
        }
    }

    LaunchedEffect(reload) {
        loadError = null
        try {
            val loaded = withContext(Dispatchers.IO) {
                val entries = runtime.store.tavernCatalog().filter { it.kind != "session" }
                    .sortedWith(compareByDescending<uniffi.park_ffi.TavernEntry> { it.pinned }.thenByDescending { it.updatedMs })
                val sessionRows = db.tavernSessionsFull()
                entries to sessionRows
            }
            catalog = loaded.first
            sessions = loaded.second
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (t: Throwable) {
            loadError = "读取酒馆数据失败：${t.message ?: sourceErrorText(t)}"
        }
    }

    fun openEditorWithContent(kind: String, key: String, title: String, content: String) {
        editing = TavernEditTarget(null, kind, key, title, content, false, null)
        editText = runCatching { JSONObject(content).toString(2) }.getOrDefault(content)
        editRevisions = emptyList()
        revisionPreview = null
        editError = null
    }

    fun openEditor(uid: String?, kind: String, title: String) {
        if (busy) return
        busy = true; statusMessage = null; editError = null
        scope.launch {
            try {
                val editor = withContext(Dispatchers.IO) {
                    runtime.store.tavernEditor(uid, kind, false)
                }
                val revisions = if (uid != null) {
                    withContext(Dispatchers.IO) {
                        runCatching { runtime.store.tavernTextRevisions(uid) }.getOrDefault(emptyList())
                    }
                } else emptyList()
                editing = TavernEditTarget(uid, kind, editor.key, title, editor.content, editor.recovered, editor.portrait)
                editText = runCatching { JSONObject(editor.content).toString(2) }.getOrDefault(editor.content)
                editRevisions = revisions
                revisionPreview = null
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                statusMessage = "打开编辑器失败：${t.message ?: sourceErrorText(t)}"
            } finally {
                busy = false
            }
        }
    }

    fun startChat(entry: uniffi.park_ffi.TavernEntry) {
        if (busy) return
        busy = true; statusMessage = null
        val incognito = prefs.incognito
        scope.launch {
            try {
                val pair = withContext(Dispatchers.IO) {
                    val chat = runtime.store.createTavernChat(entry.id, incognito)
                    val doc = chat.document()
                    val obj = runCatching { JSONObject(doc) }.getOrDefault(JSONObject())
                    val id = obj.optString("id")
                    require(id.isNotBlank()) { "新会话缺少 id" }
                    val row = ParkDb.TavernSessionRow(
                        id = id,
                        resourceUid = entry.id,
                        title = obj.optString("title").ifBlank { entry.title },
                        dataJson = obj.toString(),
                        updatedAt = obj.optLong("updatedAt", System.currentTimeMillis()),
                    )
                    if (incognito) row to chat else {
                        runCatching { chat.close() }
                        row to null
                    }
                }
                privateChatHandle = pair.second
                activeSession = pair.first
                if (!incognito) reload++
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                statusMessage = "新建会话失败：${t.message ?: sourceErrorText(t)}"
            } finally {
                busy = false
            }
        }
    }

    fun togglePin(entry: uniffi.park_ffi.TavernEntry) {
        if (busy) return
        busy = true; statusMessage = null
        scope.launch {
            try {
                withContext(Dispatchers.IO) { runtime.store.pinTavernResource(entry.id, !entry.pinned) }
                reload++
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                statusMessage = "置顶失败：${t.message ?: sourceErrorText(t)}"
            } finally {
                busy = false
            }
        }
    }

    val detailEntry = localDetailEntry
    if (detailEntry != null) {
        TavernResourceDetailScreen(
            runtime = runtime, db = db, prefs = prefs,
            source = "", workId = detailEntry.id, title = detailEntry.title,
            onBack = { localDetailEntry = null; reload++ },
            localUid = detailEntry.id, localKind = detailEntry.kind,
        )
        return
    }
    if (onlineBooksOpen) {
        TavernOnlineBooksScreen(runtime, prefs, onBack = { onlineBooksOpen = false; reload++ }, onImported = { reload++ })
        return
    }
    val current = activeSession
    if (current != null) {
        TavernChatView(runtime, db, prefs, current, initialChat = privateChatHandle, onBack = {
            activeSession = null
            privateChatHandle = null
            if (!prefs.incognito) reload++
        }, onSwitchSession = { row ->
            privateChatHandle = null
            activeSession = row
        })
        return
    }
    if (aiDraftOpen) {
        TavernAiDraftScreen(
            runtime = runtime, prefs = prefs, initialKind = "character",
            onBack = { aiDraftOpen = false },
            onOpenEditor = { kind, key, title, content ->
                aiDraftOpen = false
                openEditorWithContent(kind, key, title, content)
            },
        )
        return
    }
    if (aiProposalOpen) {
        val proposalKind = editing?.kind ?: "character"
        TavernAiProposalScreen(
            runtime = runtime, prefs = prefs, kind = proposalKind, baseContent = editText,
            onBack = { aiProposalOpen = false },
            onApply = { card ->
                editText = runCatching { JSONObject(card).toString(2) }.getOrDefault(card)
                editError = null
                aiProposalOpen = false
            },
        )
        return
    }
    if (aiTextOpen) {
        TavernAiTextScreen(
            runtime = runtime,
            initialText = editText,
            task = "Revise this tavern resource JSON while keeping its schema valid.",
            requireGeneration = false,
            onBack = { aiTextOpen = false },
            onApply = { text ->
                editText = runCatching { JSONObject(text).toString(2) }.getOrDefault(text)
                editError = null
                aiTextOpen = false
            },
        )
        return
    }

    ParkPage("酒馆", onBack = onBack) {
        LazyColumn(
            Modifier.fillMaxSize().navigationBarsPadding(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item("notice") {
                ParkCard {
                    Column(Modifier.padding(14.dp)) {
                        Text("酒馆本地数据", color = colors.onSurface, style = MiuixTheme.textStyles.body1)
                        Text(
                            "通过 Rust 酒馆目录（tavernCatalog）管理角色卡/世界书（character/lorebook）与 tavern_sessions 会话；新建、编辑、置顶、删除、导入与新建角色会话均已接入原生。会话生成使用原生加密 API 配置（旧版 API Key 存于 flutter_secure_storage 无法解密，需在会话页点「配置」重新输入一次）。",
                            modifier = Modifier.padding(top = 6.dp),
                            color = colors.onSurfaceVariantSummary,
                            style = MiuixTheme.textStyles.footnote1,
                        )
                        Row(
                            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            ParkButton("新建向导", { createWizard = true }, Modifier.height(40.dp))
                            ParkButton("AI 创作", { aiDraftOpen = true }, Modifier.height(40.dp), primary = false)
                            ParkButton("新建角色卡", { openEditor(null, "character", "新角色卡") }, Modifier.height(40.dp), primary = false)
                            ParkButton("新建世界书", { openEditor(null, "lorebook", "新世界书") }, Modifier.height(40.dp), primary = false)
                            ParkButton("导入文件", {
                                importLauncher.launch(arrayOf("application/json", "image/png", "text/plain", "application/octet-stream"))
                            }, Modifier.height(40.dp), enabled = !busy, primary = false)
                            ParkButton("在线世界书", { onlineBooksOpen = true }, Modifier.height(40.dp), primary = false)
                        }
                        ParkSwitchRow(
                            "无痕会话",
                            "开启后新会话和后续会话只在内存中运行，不写入 tavern_sessions 会话历史；关闭页面即丢弃。",
                            prefs.incognito,
                        ) { prefs.changeIncognito(it) }
                    }
                }
            }
            statusMessage?.let { msg ->
                item("status") {
                    Text(
                        msg,
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                            .background(colors.secondaryContainer).padding(10.dp),
                        color = colors.onSecondaryContainer,
                        style = MiuixTheme.textStyles.footnote1,
                    )
                }
            }
            loadError?.let { msg ->
                item("load-error") {
                    Column(Modifier.fillMaxWidth().padding(8.dp)) {
                        Text(msg, color = colors.error, style = MiuixTheme.textStyles.footnote1)
                        ParkButton("重试", { reload++ }, Modifier.padding(top = 6.dp).height(40.dp), primary = false)
                    }
                }
            }
            item("res-title") { ParkSectionTitle("角色卡与世界书（${catalog.size}）") }
            if (catalog.isEmpty()) item("res-empty") {
                Text(
                    "本地还没有酒馆资源。可点击上方「导入文件」导入角色卡/世界书，或新建后编辑 JSON。",
                    modifier = Modifier.padding(8.dp),
                    color = colors.onSurfaceVariantSummary,
                    style = MiuixTheme.textStyles.footnote1,
                )
            } else {
                items(catalog.size, key = { "res:${catalog[it].id}" }) { idx ->
                    val res = catalog[idx]
                    ParkCard {
                        Column(Modifier.fillMaxWidth().padding(12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                ParkIcon("tavern", colors.primary, Modifier.size(22.dp))
                                Column(Modifier.weight(1f).padding(start = 10.dp)) {
                                    Text(res.title, color = colors.onSurface, style = MiuixTheme.textStyles.body1, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        res.kind + (if (res.pinned) " · 置顶" else "") + " · " + res.id.take(18) +
                                            if (res.updatedMs > 0) " · ${formatTime(res.updatedMs)}" else "",
                                        modifier = Modifier.padding(top = 2.dp),
                                        color = colors.onSurfaceVariantSummary,
                                        style = MiuixTheme.textStyles.footnote2,
                                    )
                                }
                            }
                            Row(
                                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                if (res.kind == "character") {
                                    ParkTextButton("开始对话", { startChat(res) }, enabled = !busy)
                                }
                                ParkTextButton("详情", { localDetailEntry = res }, enabled = !busy)
                                ParkTextButton("编辑", { openEditor(res.id, res.kind, res.title) }, enabled = !busy)
                                ParkTextButton("复制", { duplicateResource(res) }, enabled = !busy)
                                ParkTextButton(if (res.pinned) "取消置顶" else "置顶", { togglePin(res) }, enabled = !busy)
                                ParkTextButton("删除", { deleteResource = res }, enabled = !busy, color = colors.error)
                            }
                        }
                    }
                }
            }
            item("ses-title") { ParkSectionTitle("会话（${sessions.size}）") }
            if (sessions.isEmpty()) item("ses-empty") {
                Text(
                    "本地还没有酒馆会话。在角色卡上点「开始对话」即可新建会话；也可继续旧版会话流式对话。",
                    modifier = Modifier.padding(8.dp),
                    color = colors.onSurfaceVariantSummary,
                    style = MiuixTheme.textStyles.footnote1,
                )
            } else {
                listItems(sessions, key = { "ses:${it.id}" }) { row ->
                    ParkCard {
                        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Row(
                                Modifier.weight(1f).clickable { activeSession = row },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(row.title, color = colors.onSurface, style = MiuixTheme.textStyles.body1, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    val count = runCatching { JSONObject(row.dataJson).optJSONArray("messages")?.length() ?: 0 }.getOrDefault(0)
                                    Text("$count 条消息 · ${formatTime(row.updatedAt)}", modifier = Modifier.padding(top = 2.dp), color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote2)
                                }
                                ParkIcon("chevron", colors.onSurfaceVariantSummary, Modifier.size(18.dp))
                            }
                            ParkTextButton("删除", { deleteSessionTarget = row }, color = colors.error)
                        }
                    }
                }
            }
        }
        val editingTarget = editing
        ParkBottomSheet(
            editingTarget != null,
            { if (!saving) { editing = null; editText = ""; editError = null } },
            title = editingTarget?.let { "编辑${if (it.kind == "lorebook") "世界书" else "角色卡"}：${it.title}" },
        ) {
            if (editingTarget != null) {
                val target = editingTarget
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    val portraitBitmap = remember(target.portrait) {
                        target.portrait?.let { bytes ->
                            runCatching { android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()
                        }
                    }
                    Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (portraitBitmap != null) {
                            androidx.compose.foundation.Image(
                                bitmap = portraitBitmap.asImageBitmap(),
                                contentDescription = "角色头像",
                                modifier = Modifier.size(64.dp).clip(RoundedCornerShape(12.dp)),
                                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                            )
                        } else {
                            Box(
                                Modifier.size(64.dp).clip(RoundedCornerShape(12.dp)).background(colors.surfaceContainerHigh),
                                contentAlignment = Alignment.Center,
                            ) { Text("无头像", color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote2) }
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                "角色卡头像（选择图片后经 Rust writeTavernPortrait 写入 png 资源并保存）",
                                color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote2,
                            )
                            ParkButton("选择头像", {
                                runCatching { portraitLauncher.launch(arrayOf("image/*")) }
                                    .onFailure { editError = "无法打开图片选择器" }
                            }, Modifier.padding(top = 4.dp).height(36.dp), enabled = !saving, primary = false)
                        }
                    }
                    Text(
                        "JSON 文本（保存经 Rust saveTavernCard 校验并触发旧版同款 tavern_edits 历史）" +
                            if (target.uid == null) " · 新建" else "",
                        color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote2,
                    )
                    ParkTextField(
                        editText, { editText = it; editError = null },
                        Modifier.padding(top = 6.dp), label = "card_json",
                        singleLine = false, maxLines = 14, enabled = !saving,
                    )
                    editError?.let { Text(it, modifier = Modifier.padding(top = 4.dp), color = colors.error, style = MiuixTheme.textStyles.footnote1) }
                    if (target.uid != null) {
                        Text(
                            "文本版本历史（${editRevisions.size}）",
                            modifier = Modifier.padding(top = 10.dp),
                            color = colors.onSurface,
                            style = MiuixTheme.textStyles.body2,
                        )
                        if (editRevisions.isEmpty()) {
                            Text(
                                "暂无历史版本（保存修改后自动保留最近 8 个版本）",
                                color = colors.onSurfaceVariantSummary,
                                style = MiuixTheme.textStyles.footnote2,
                            )
                        } else {
                            editRevisions.take(8).forEach { rev ->
                                Row(
                                    Modifier.fillMaxWidth().padding(top = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        formatTime(rev.savedAt),
                                        modifier = Modifier.weight(1f),
                                        color = colors.onSurfaceVariantSummary,
                                        style = MiuixTheme.textStyles.footnote2,
                                    )
                                    ParkTextButton("查看", {
                                        revisionPreview = if (revisionPreview === rev) null else rev
                                    }, enabled = !saving)
                                    ParkTextButton("恢复", {
                                        if (!saving) {
                                            val currentParsed = runCatching { JSONObject(editText) }.getOrNull()?.toString()
                                            if (currentParsed == null) {
                                                editError = "请先把当前 JSON 修正为合法对象，再恢复历史版本"
                                            } else {
                                                saving = true; editError = null
                                                val targetUid = target.uid
                                                scope.launch {
                                                    try {
                                                        withContext(Dispatchers.IO) {
                                                            if (currentParsed != target.initialContent) {
                                                                runtime.store.writeTavernDraft(
                                                                    target.key, currentParsed,
                                                                    if (target.recovered) target.initialContent else null,
                                                                )
                                                            }
                                                            runtime.store.restoreTavernCard(
                                                                targetUid, target.kind, target.key, rev.content, currentParsed,
                                                            )
                                                        }
                                                        editing = null
                                                        editText = ""
                                                        revisionPreview = null
                                                        statusMessage = "已恢复历史版本（${formatTime(rev.savedAt)}）"
                                                        reload++
                                                    } catch (cancel: CancellationException) {
                                                        throw cancel
                                                    } catch (t: Throwable) {
                                                        editError = "恢复失败：${t.message ?: sourceErrorText(t)}"
                                                    } finally {
                                                        saving = false
                                                    }
                                                }
                                            }
                                        }
                                    }, enabled = !saving)
                                }
                            }
                            revisionPreview?.let { rev ->
                                Text(
                                    rev.content.take(4000),
                                    modifier = Modifier.padding(top = 4.dp).fillMaxWidth().clip(RoundedCornerShape(8.dp))
                                        .background(colors.surfaceContainerHigh).padding(8.dp),
                                    color = colors.onSurface,
                                    style = MiuixTheme.textStyles.footnote2,
                                    maxLines = 12,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    if (target.kind == "lorebook") {
                        val parsedLore = remember(editText, target.key) { TavernLoreLogic.parse(editText) }
                        Text(
                            "世界书词条（${parsedLore.second.size}）· ${when (parsedLore.first) { "array" -> "数组格式"; "object" -> "对象映射格式"; else -> "缺少 entries" }}",
                            modifier = Modifier.padding(top = 10.dp),
                            color = colors.onSurface,
                            style = MiuixTheme.textStyles.body2,
                        )
                        Row(
                            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            ParkTextButton("新增词条", {
                                loreEdit = emptyList<String>() to TavernLoreLogic.newEntry()
                            }, enabled = !saving)
                            ParkTextButton("导入词条", {
                                loreImportError = null
                                runCatching { loreImportLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }
                                    .onFailure { loreImportError = "无法打开文件选择器" }
                            }, enabled = !saving)
                            ParkTextButton("测试触发", { lorePreviewOpen = true }, enabled = !saving)
                        }
                        loreImportError?.let {
                            Text(it, modifier = Modifier.padding(top = 2.dp), color = colors.error, style = MiuixTheme.textStyles.footnote1)
                        }
                        parsedLore.second.forEach { ref ->
                            Row(
                                Modifier.fillMaxWidth().padding(top = 3.dp).clip(RoundedCornerShape(8.dp))
                                    .background(colors.surfaceContainerHigh).padding(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(TavernLoreLogic.entryLabel(ref.entry), color = colors.onSurface, style = MiuixTheme.textStyles.footnote1, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(ref.entry.optString("content").take(80), color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote2, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                                ParkTextButton("编辑", { loreEdit = ref.path to ref.entry }, enabled = !saving)
                                ParkTextButton("移除", {
                                    if (!saving) {
                                        val removed = runCatching { TavernLoreLogic.removeEntry(editText, ref.path) }.getOrNull()
                                        if (removed == null) {
                                            editError = "移除词条失败：JSON 结构无效"
                                        } else {
                                            editText = runCatching { JSONObject(removed).toString(2) }.getOrDefault(removed)
                                            editError = null
                                            if (loreEdit?.first == ref.path) loreEdit = null
                                        }
                                    }
                                }, enabled = !saving, color = colors.error)
                            }
                        }
                    }
                    val relatedBook = remember(editText, target.kind) {
                        if (target.kind == "character") TavernRelatedLogic.extractEmbeddedLorebook(editText) else null
                    }
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        ParkTextButton("AI 提案", { if (!saving) aiProposalOpen = true }, enabled = !saving)
                        ParkTextButton("AI 文本", { if (!saving) aiTextOpen = true }, enabled = !saving)
                        if (relatedBook != null) {
                            ParkTextButton("导入关联世界书", {
                                if (saving || relatedBook.isBlank()) return@ParkTextButton
                                saving = true; editError = null
                                scope.launch {
                                    try {
                                        withContext(Dispatchers.IO) {
                                            val editor = runtime.store.tavernEditor(null, "lorebook", false)
                                            runtime.store.writeTavernDraft(editor.key, relatedBook, null)
                                            runtime.store.saveTavernCard(null, "lorebook", editor.key, relatedBook, false)
                                        }
                                        statusMessage = "已导入关联世界书"
                                        reload++
                                    } catch (cancel: CancellationException) {
                                        throw cancel
                                    } catch (t: Throwable) {
                                        editError = "导入关联世界书失败：${t.message ?: sourceErrorText(t)}"
                                    } finally { saving = false }
                                }
                            }, enabled = !saving)
                        }
                    }
                    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (target.uid != null && target.key.isNotBlank()) {
                            ParkButton("另存副本", {
                                if (saving) return@ParkButton
                                val parsed = runCatching { JSONObject(editText) }.getOrNull()
                                if (parsed == null) {
                                    editError = "不是有效的 JSON 对象"
                                } else {
                                    val text = parsed.toString()
                                    saving = true; editError = null
                                    scope.launch {
                                        try {
                                            withContext(Dispatchers.IO) {
                                                if (text != target.initialContent) {
                                                    runtime.store.writeTavernDraft(target.key, text, if (target.recovered) target.initialContent else null)
                                                }
                                                runtime.store.copyTavernCard(target.uid ?: "", target.kind, target.key, text, false)
                                            }
                                            statusMessage = "已创建副本：${target.title.ifBlank { target.key }}"
                                            reload++
                                        } catch (cancel: CancellationException) {
                                            throw cancel
                                        } catch (t: Throwable) {
                                            editError = "复制失败：${t.message ?: sourceErrorText(t)}"
                                        } finally { saving = false }
                                    }
                                }
                            }, Modifier.height(42.dp), enabled = !saving, primary = false)
                        }
                        ParkButton(if (saving) "保存中…" else "保存", {
                            if (saving) return@ParkButton
                            val parsed = runCatching { JSONObject(editText) }.getOrNull()
                            if (parsed == null) {
                                editError = "不是有效的 JSON 对象"
                            } else {
                                val text = parsed.toString()
                                saving = true; editError = null
                                scope.launch {
                                    try {
                                        withContext(Dispatchers.IO) {
                                            // 先同步草稿内容（Rust saveTavernCard 会校验 tavern_drafts 与保存内容一致）。
                                            if (text != target.initialContent) {
                                                runtime.store.writeTavernDraft(
                                                    target.key, text,
                                                    if (target.recovered) target.initialContent else null,
                                                )
                                            }
                                            runtime.store.saveTavernCard(target.uid, target.kind, target.key, text, false)
                                        }
                                        editing = null
                                        editText = ""
                                        statusMessage = "已保存：${target.title.ifBlank { target.kind }}"
                                        reload++
                                    } catch (cancel: CancellationException) {
                                        throw cancel
                                    } catch (t: Throwable) {
                                        editError = "保存失败：${t.message ?: sourceErrorText(t)}"
                                    } finally {
                                        saving = false
                                    }
                                }
                            }
                        }, Modifier.height(42.dp), enabled = !saving)
                        ParkButton("取消", { editing = null; editText = ""; editError = null }, Modifier.height(42.dp), enabled = !saving, primary = false)
                    }
                }
            }
        }

    val deleteResEntry = deleteResource
    ParkDialog(
        show = deleteResEntry != null,
        title = "删除已保存的资源？",
        message = "将删除「${deleteResEntry?.title.orEmpty()}」（${deleteResEntry?.kind.orEmpty()}）。使用此资源的会话需先删除，否则会提示冲突。",
        confirm = "删除",
        onConfirm = {
            val entry = deleteResEntry
            if (entry != null) {
                deleteResource = null
                busy = true; statusMessage = null
                scope.launch {
                    try {
                        withContext(Dispatchers.IO) { runtime.store.deleteTavernResource(entry.id) }
                        statusMessage = "已删除：${entry.title}"
                        reload++
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (e: uniffi.park_ffi.StorageException.Conflict) {
                        statusMessage = "该资源仍被会话引用，请先删除使用它的会话"
                    } catch (t: Throwable) {
                        statusMessage = "删除失败：${t.message ?: sourceErrorText(t)}"
                    } finally {
                        busy = false
                    }
                }
            }
        },
        onDismiss = { deleteResource = null },
    )
    val deleteSessionRow = deleteSessionTarget
    ParkDialog(
        show = deleteSessionRow != null,
        title = "删除会话？",
        message = "将删除会话「${deleteSessionRow?.title.orEmpty()}」及其消息记录，不会删除角色卡/世界书资源。",
        confirm = "删除",
        onConfirm = {
            val row = deleteSessionRow
            if (row != null) {
                deleteSessionTarget = null
                busy = true; statusMessage = null
                scope.launch {
                    try {
                        withContext(Dispatchers.IO) { runtime.store.deleteTavernSession(row.id) }
                        statusMessage = "已删除会话：${row.title}"
                        reload++
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (t: Throwable) {
                        statusMessage = "删除会话失败：${t.message ?: sourceErrorText(t)}"
                    } finally {
                        busy = false
                    }
                }
            }
        },
        onDismiss = { deleteSessionTarget = null },
    )
    TavernLoreEntryEditor(
        show = loreEdit != null,
        source = loreEdit?.second,
        onDismiss = { loreEdit = null },
    ) { entry ->
        val current = loreEdit
        loreEdit = null
        if (current != null) {
            val next = runCatching {
                if (current.first.isEmpty()) TavernLoreLogic.addEntry(editText, entry)
                else TavernLoreLogic.replaceEntry(editText, current.first, entry)
            }.getOrNull()
            if (next == null) {
                editError = "词条保存失败：JSON 结构无效"
            } else {
                editText = runCatching { JSONObject(next).toString(2) }.getOrDefault(next)
                editError = null
            }
        }
    }
    TavernLorePreview(show = lorePreviewOpen, content = editText, onDismiss = { lorePreviewOpen = false })
    TavernCreateWizard(
        show = createWizard,
        runtime = runtime,
        onDismiss = { createWizard = false },
    ) { uid, kind ->
        statusMessage = "已创建${if (kind == "character") "角色卡" else "世界书"}：$uid"
        reload++
    }
    }
}

private data class TavernEditTarget(
    val uid: String?,
    val kind: String,
    val key: String,
    val title: String,
    val initialContent: String,
    val recovered: Boolean,
    val portrait: ByteArray? = null,
)

private data class TavernBranchFrame(
    val chat: uniffi.park_ffi.TavernChat,
    val doc: JSONObject,
    val input: String,
    val inputSaved: String,
)

@Composable
private fun TavernChatAvatar(name: String, user: Boolean, portrait: android.graphics.Bitmap?) {
    val colors = MiuixTheme.colorScheme
    Box(
        Modifier.size(38.dp).clip(RoundedCornerShape(if (user) 12.dp else 10.dp))
            .background(if (user) colors.secondaryContainer else colors.surfaceContainerHigh),
        contentAlignment = Alignment.Center,
    ) {
        if (!user && portrait != null) {
            Image(
                bitmap = portrait.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
            )
        } else if (user && name.trim().isNotEmpty()) {
            Text(
                name.trim().take(1),
                color = colors.onSecondaryContainer,
                style = MiuixTheme.textStyles.title4,
            )
        } else {
            ParkIcon("profile", colors.onSurfaceVariantSummary, Modifier.size(20.dp))
        }
    }
}

@Composable
private fun TavernChatMessageText(text: String) {
    val colors = MiuixTheme.colorScheme
    val rendered = remember(text, colors.primary) { renderTavernMarkdown(text, colors.primary) }
    SelectionContainer {
        Text(
            rendered,
            color = colors.onSurface,
            style = MiuixTheme.textStyles.body2,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun TavernChatView(
    runtime: LeeParkRuntime,
    db: ParkDb,
    prefs: ParkPrefs,
    session: ParkDb.TavernSessionRow,
    initialChat: uniffi.park_ffi.TavernChat? = null,
    privateSession: Boolean? = null,
    onBack: () -> Unit,
    onSwitchSession: ((ParkDb.TavernSessionRow) -> Unit)? = null,
) {
    val colors = MiuixTheme.colorScheme
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var chat by remember(session.id) { mutableStateOf(initialChat) }
    var doc by remember(session.id) { mutableStateOf(JSONObject()) }
    var loadError by remember(session.id) { mutableStateOf<String?>(null) }
    var reload by remember(session.id) { mutableIntStateOf(0) }
    var notice by remember { mutableStateOf<String?>(null) }
    var input by remember(session.id) { mutableStateOf("") }
    var lastInputSaved by remember(session.id) { mutableStateOf("") }
    var inputInitialized by remember(session.id) { mutableStateOf(false) }
    var generating by remember { mutableStateOf(false) }
    var streaming by remember { mutableStateOf("") }
    var generateJob by remember { mutableStateOf<TavernAiJob?>(null) }
    var leaveConfirmOpen by remember { mutableStateOf(false) }
    var leaveAfterStop by remember { mutableStateOf<String?>(null) }
    var branchStack by remember(session.id) { mutableStateOf<List<TavernBranchFrame>>(emptyList()) }
    var configOpen by remember { mutableStateOf(false) }
    var detailsOpen by remember { mutableStateOf(false) }
    var actionBusy by remember { mutableStateOf(false) }
    var retryOp by remember(session.id) { mutableStateOf<JSONObject?>(null) }
    var retryLabel by remember(session.id) { mutableStateOf("") }
    var notesDraft by remember(session.id) { mutableStateOf("") }
    var tagsDraft by remember(session.id) { mutableStateOf("") }
    var memoryDraft by remember(session.id) { mutableStateOf("") }
    var summaryOpen by remember(session.id) { mutableStateOf(false) }
    var promptOpen by remember(session.id) { mutableStateOf(false) }
    var lastPrompt by remember(session.id) { mutableStateOf("") }
    var failureCode by remember { mutableStateOf<String?>(null) }
    var failureStatus by remember { mutableStateOf<Int?>(null) }
    var totalTokens by remember { mutableStateOf<Int?>(null) }
    var matchedCount by remember { mutableIntStateOf(0) }
    var trimmedHistory by remember { mutableStateOf(false) }
    var unsupportedLore by remember { mutableStateOf(false) }
    var historyOpen by remember { mutableStateOf(false) }
    var sessions by remember { mutableStateOf<List<ParkDb.TavernSessionRow>>(emptyList()) }
    var messageMenuIndex by remember { mutableStateOf<Int?>(null) }
    var confirmTruncate by remember { mutableStateOf<Triple<Int, Boolean, JSONObject>?>(null) }
    var pendingExportBytes by remember { mutableStateOf<ByteArray?>(null) }
    var portrait by remember(session.id) { mutableStateOf<android.graphics.Bitmap?>(null) }
    val privateMode = privateSession ?: (initialChat != null || prefs.incognito)
    var cfgBase by remember { mutableStateOf("") }
    var cfgModel by remember { mutableStateOf("") }
    var cfgKey by remember { mutableStateOf("") }
    var cfgTemp by remember { mutableStateOf("0.7") }
    var cfgMax by remember { mutableStateOf("4096") }
    var cfgPrompt by remember { mutableStateOf("") }
    var titleDraft by remember { mutableStateOf("") }
    var userNameDraft by remember { mutableStateOf("") }
    var personaDraft by remember { mutableStateOf("") }
    var bookUids by remember { mutableStateOf<Set<String>>(emptySet()) }
    var bookChoices by remember { mutableStateOf<List<uniffi.park_ffi.TavernEntry>>(emptyList()) }
    var speakerUid by remember { mutableStateOf("") }
    var characterChoices by remember { mutableStateOf<List<uniffi.park_ffi.TavernEntry>>(emptyList()) }
    var editingIndex by remember { mutableStateOf<Int?>(null) }
    var editDraft by remember { mutableStateOf("") }

    val listState = rememberLazyListState()
    var following by remember(session.id) { mutableStateOf(true) }

    fun openConfig() {
        val cfg = TavernNativeConfig.read(context)
        cfgBase = cfg?.baseUrl.orEmpty()
        cfgModel = cfg?.model.orEmpty()
        cfgKey = ""
        cfgTemp = (cfg?.temperature ?: 0.7).toString()
        cfgMax = (cfg?.maxTokens ?: 4096).toString()
        cfgPrompt = cfg?.systemPrompt.orEmpty()
        configOpen = true
    }

    DisposableEffect(session.id) {
        onDispose {
            generateJob?.cancel()
            val current = chat
            chat = null
            runCatching { current?.close() }
            branchStack.forEach { runCatching { it.chat.close() } }
            branchStack = emptyList()
        }
    }

    LaunchedEffect(session.id, reload) {
        loadError = null
        try {
            val active = chat ?: withContext(Dispatchers.IO) {
                runtime.store.openTavernChat(session.id, privateMode)
            }.also { chat = it }
            val loadedDoc = withContext(Dispatchers.IO) { JSONObject(active.document()) }
            doc = loadedDoc
            if (!inputInitialized) {
                val draft = loadedDoc.optString("inputDraft")
                input = draft
                lastInputSaved = draft
                inputInitialized = true
            }
            val pending = loadedDoc.optJSONObject("pendingReply")
            if (pending != null) {
                notice = "检测到上次未完成的回复，已恢复为已取消"
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (t: Throwable) {
            loadError = "打开酒馆会话失败：${t.message ?: sourceErrorText(t)}"
        }
    }

    LaunchedEffect(session.id, privateMode) {
        val uid = session.resourceUid.ifBlank { doc.optString("resourceUid") }
        if (uid.isBlank()) return@LaunchedEffect
        portrait = withContext(Dispatchers.IO) {
            runCatching {
                val editor = runtime.store.tavernEditor(uid, "character", privateMode)
                val bytes = editor.portrait
                if (bytes == null || bytes.isEmpty()) null
                else android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            }.getOrNull()
        }
    }

    val messages = remember(doc) {
        doc.optJSONArray("messages")?.let { arr -> (0 until arr.length()).mapNotNull { arr.optJSONObject(it) } } ?: emptyList()
    }
    val alternatives = remember(doc) { doc.optJSONObject("alternatives") ?: JSONObject() }
    val books = remember(doc) {
        doc.optJSONArray("books")?.let { arr ->
            (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { id -> id.isNotBlank() } }
        } ?: emptyList()
    }
    val currentUserName = doc.optString("userName").ifBlank { "User" }
    val speakerLabel = remember(doc) {
        runCatching {
            val id = doc.optString("speaker")
            if (id.isBlank()) {
                val card = doc.optJSONObject("card")
                (card?.optJSONObject("data") ?: card)?.optString("name").orEmpty().ifBlank { "主角色" }
            } else {
                (doc.optJSONObject("cast")?.optJSONObject(id) ?: doc.optJSONObject("card"))?.let { card ->
                    val fields = card.optJSONObject("data") ?: card
                    fields.optString("name").ifBlank { id.take(12) }
                } ?: id.take(12)
            }
        }.getOrDefault("主角色")
    }
    val currentTitle = doc.optString("title").ifBlank { session.title }
    val totalMessageItems = messages.size + if (generating) 1 else 0

    suspend fun flushInputDraft() {
        val current = chat ?: return
        if (!inputInitialized || generating || input == lastInputSaved) return
        val expected = lastInputSaved
        val target = input
        val op = JSONObject().put("action", "input").put("expected", expected).put("text", target)
        runCatching { withContext(Dispatchers.IO) { JSONObject(current.change(op.toString())) } }
            .onSuccess {
                lastInputSaved = target
                if (retryOp?.optString("action") == "input") {
                    retryOp = null; retryLabel = ""
                }
            }
    }

    LaunchedEffect(input, inputInitialized, generating, actionBusy) {
        if (!inputInitialized || generating || actionBusy || chat == null) return@LaunchedEffect
        if (input == lastInputSaved) return@LaunchedEffect
        delay(350)
        val expected = lastInputSaved
        val target = input
        val current = chat ?: return@LaunchedEffect
        val op = JSONObject().put("action", "input").put("expected", expected).put("text", target)
        runCatching { withContext(Dispatchers.IO) { JSONObject(current.change(op.toString())) } }
            .onSuccess { lastInputSaved = target }
            .onFailure { if (retryOp == null) { retryOp = op; retryLabel = "保存输入草稿" } }
    }

    fun perform(label: String, op: JSONObject, onDone: (() -> Unit)? = null) {
        val current = chat ?: return
        if (actionBusy || generating) return
        actionBusy = true
        notice = null
        scope.launch {
            try {
                doc = withContext(Dispatchers.IO) { JSONObject(current.change(op.toString())) }
                retryOp = null
                retryLabel = ""
                onDone?.invoke()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                retryOp = op
                retryLabel = label
                notice = "$label 失败：${t.message ?: sourceErrorText(t)}"
            } finally {
                actionBusy = false
            }
        }
    }

    fun retrySave() {
        val op = retryOp ?: return
        val label = retryLabel.ifBlank { "重试保存" }
        perform(label, op) {
            if (op.optString("action") == "input") lastInputSaved = op.optString("text")
        }
    }

    fun restoreBranchInternal(): Boolean {
        val frame = branchStack.lastOrNull() ?: return false
        branchStack = branchStack.dropLast(1)
        val current = chat
        chat = frame.chat
        doc = frame.doc
        input = frame.input
        lastInputSaved = frame.inputSaved
        inputInitialized = true
        failureCode = null
        failureStatus = null
        totalTokens = null
        matchedCount = 0
        trimmedHistory = false
        unsupportedLore = false
        lastPrompt = ""
        notice = "已返回原会话"
        runCatching { current?.close() }
        return true
    }

    fun exitOrRestoreBranch() {
        if (!restoreBranchInternal()) onBack()
    }

    fun requestLeave() {
        if (actionBusy) return
        if (generating) {
            leaveConfirmOpen = true
        } else {
            scope.launch {
                flushInputDraft()
                exitOrRestoreBranch()
            }
        }
    }

    fun confirmLeave() {
        leaveConfirmOpen = false
        if (generating) {
            leaveAfterStop = if (branchStack.isNotEmpty()) "restore" else "back"
            generateJob?.cancel()
        } else {
            scope.launch {
                flushInputDraft()
                exitOrRestoreBranch()
            }
        }
    }

    fun branchFrom(index: Int) {
        val current = chat ?: return
        if (actionBusy || generating) return
        actionBusy = true
        notice = null
        scope.launch {
            try {
                val branched = withContext(Dispatchers.IO) { current.branch(index.toUInt()) }
                val newDoc = withContext(Dispatchers.IO) { JSONObject(branched.document()) }
                branchStack = branchStack + TavernBranchFrame(current, doc, input, lastInputSaved)
                chat = branched
                doc = newDoc
                input = newDoc.optString("inputDraft")
                lastInputSaved = input
                inputInitialized = true
                failureCode = null
                failureStatus = null
                totalTokens = null
                matchedCount = 0
                trimmedHistory = false
                unsupportedLore = false
                lastPrompt = ""
                notice = "已从第 ${index + 1} 条消息创建分支会话（返回可回到原会话）"
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                notice = "分支失败：${t.message ?: sourceErrorText(t)}"
            } finally {
                actionBusy = false
            }
        }
    }

    fun generate(mode: String, userText: String? = null) {
        if (generating || actionBusy) return
        val current = chat ?: return
        if (mode == "reply" && userText.isNullOrBlank()) return
        val api = TavernNativeConfig.read(context)
        if (api == null || api.baseUrl.isBlank() || api.model.isBlank() || api.apiKey.isBlank()) {
            notice = "请先配置酒馆 API（Base URL / 模型 / API Key）"
            openConfig()
            return
        }
        val endpointCheck = TavernChatLogic.validateEndpoint(api.baseUrl, api.apiKey)
        if (endpointCheck.failureCode != null) {
            failureCode = endpointCheck.failureCode
            failureStatus = null
            notice = null
            return
        }
        val messagesArr = doc.optJSONArray("messages") ?: JSONArray()
        val lastMessage = if (messagesArr.length() > 0) messagesArr.optJSONObject(messagesArr.length() - 1) else null
        val lastRole = lastMessage?.optString("role").orEmpty()
        val startMode = when (mode) {
            "reply" -> "reply"
            "regenerate" -> when (lastRole) {
                "assistant" -> "regenerate"
                "user" -> "reply_for_last_user"
                else -> return
            }
            "continuation" -> if (lastRole == "assistant") "continuation" else return
            else -> return
        }
        val inputBefore = input
        val savedBefore = lastInputSaved
        val replyText = if (mode == "reply") userText!!.trim() else null
        generating = true
        streaming = ""
        notice = null
        failureCode = null
        failureStatus = null
        totalTokens = null
        matchedCount = 0
        trimmedHistory = false
        unsupportedLore = false
        lastPrompt = ""
        retryOp = null
        retryLabel = ""
        if (mode == "reply") input = ""
        val job = TavernAiJob()
        generateJob = job
        scope.launch {
            var pendingCreated = false
            var beginMode = if (startMode == "reply_for_last_user") "reply" else startMode
            suspend fun persistFinish(status: String, text: String) {
                val op = JSONObject().put("action", "finish").put("text", text).put("status", status)
                try {
                    doc = withContext(Dispatchers.IO) { JSONObject(current.change(op.toString())) }
                    retryOp = null
                    retryLabel = ""
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (t: Throwable) {
                    retryOp = op
                    retryLabel = "保存回复"
                    notice = "保存回复失败：${t.message ?: sourceErrorText(t)}"
                }
            }
            try {
                var beginText = replyText
                if (startMode == "reply_for_last_user") {
                    val oldContent = lastMessage?.optString("content").orEmpty()
                    if (oldContent.isBlank()) throw IllegalStateException("上一条用户消息为空")
                    val truncOp = JSONObject().put("action", "truncate").put("index", messagesArr.length() - 1)
                        .put("expected", lastMessage).put("keep", false)
                    doc = withContext(Dispatchers.IO) { JSONObject(current.change(truncOp.toString())) }
                    beginMode = "reply"
                    beginText = oldContent
                }
                val beginOp = JSONObject().put("action", "begin").put("mode", beginMode)
                if (beginMode == "reply") beginOp.put("text", beginText.orEmpty().trim())
                doc = withContext(Dispatchers.IO) { JSONObject(current.change(beginOp.toString())) }
                pendingCreated = true
                if (beginMode == "reply") lastInputSaved = ""
                val promptConfig = TavernChatLogic.buildPromptConfig(api)
                val promptRaw = withContext(Dispatchers.IO) {
                    current.prompt(promptConfig.toString(), JSONObject().toString(), if (beginMode == "reply") "reply" else beginMode)
                }
                val info = TavernChatLogic.parsePromptInfo(promptRaw)
                matchedCount = info.matchedEntries
                trimmedHistory = info.trimmed
                unsupportedLore = info.unsupportedLore
                lastPrompt = TavernChatLogic.formatLastPrompt(api.model.trim(), promptRaw)
                val promptObj = runCatching { JSONObject(promptRaw) }.getOrNull()
                    ?: throw IllegalStateException("prompt 返回无效")
                val promptMessages = promptObj.optJSONArray("messages") ?: JSONArray()
                val channel = Channel<String>(Channel.UNLIMITED)
                val consumer = launch { for (delta in channel) streaming += delta }
                val outcome = try {
                    streamTavernReply(context, api, promptMessages, job) { delta -> channel.trySend(delta) }
                } finally {
                    channel.close()
                    consumer.join()
                }
                totalTokens = outcome.totalTokens
                failureCode = outcome.failureCode
                failureStatus = outcome.httpStatus
                val text = outcome.text.trim()
                if (outcome.failureCode != null) {
                    notice = if (outcome.failureCode == "cancelled") null else "生成失败：${TavernChatLogic.failureMessage(outcome.failureCode, outcome.httpStatus)}"
                    val keepPartial = text.isNotEmpty() && startMode != "regenerate"
                    if (keepPartial) {
                        persistFinish(outcome.failureCode, text)
                    } else {
                        val clearOp = JSONObject().put("action", "finish").put("text", "").put("status", outcome.failureCode)
                        try {
                            doc = withContext(Dispatchers.IO) { JSONObject(current.change(clearOp.toString())) }
                        } catch (cancel: CancellationException) {
                            throw cancel
                        } catch (t: Throwable) {
                            retryOp = clearOp
                            retryLabel = "清理未完成回复"
                        }
                    }
                } else {
                    val status = if (outcome.finishReason == "length") "length" else "complete"
                    if (text.isEmpty()) {
                        failureCode = if (outcome.finishReason == "length") "length" else "empty"
                        notice = if (outcome.finishReason == "length") TavernChatLogic.failureMessage("length") else "模型没有返回内容"
                    }
                    persistFinish(status, text)
                }
            } catch (cancel: CancellationException) {
                val partial = streaming.trim()
                val op = JSONObject().put("action", "finish").put("text", partial).put("status", "cancelled")
                val saved = withContext(NonCancellable) {
                    withContext(Dispatchers.IO) {
                        runCatching { JSONObject(current.change(op.toString())) }.getOrNull()
                    }
                }
                if (saved != null) doc = saved
                throw cancel
            } catch (t: Throwable) {
                failureCode = "network"
                notice = "生成失败：${t.message ?: sourceErrorText(t)}"
                if (!pendingCreated) {
                    if (startMode == "reply") {
                        input = inputBefore
                        lastInputSaved = savedBefore
                    }
                } else {
                    val partial = streaming.trim()
                    val op = JSONObject().put("action", "finish").put("text", partial).put("status", "network")
                    val saved = withContext(NonCancellable) {
                        withContext(Dispatchers.IO) {
                            runCatching { JSONObject(current.change(op.toString())) }.getOrNull()
                        }
                    }
                    if (saved != null) doc = saved
                }
            } finally {
                generating = false
                streaming = ""
                generateJob = null
                val action = leaveAfterStop
                leaveAfterStop = null
                if (action == "restore") {
                    if (!restoreBranchInternal()) onBack()
                } else if (action == "back") {
                    onBack()
                }
            }
        }
    }

    LaunchedEffect(generating) {
        if (!generating) return@LaunchedEffect
        while (generating) {
            delay(2000)
            val current = chat ?: continue
            val partial = streaming
            if (generating && partial.isNotEmpty()) {
                withContext(Dispatchers.IO) {
                    runCatching {
                        current.change(JSONObject().put("action", "checkpoint").put("text", partial).toString())
                    }
                }
            }
        }
    }

    LaunchedEffect(listState) {
        snapshotFlow {
            val info = listState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()
            info.totalItemsCount > 0 && last != null &&
                last.index >= info.totalItemsCount - 1 &&
                last.offset + last.size <= info.viewportEndOffset + 48
        }.distinctUntilChanged().collect { following = it }
    }
    LaunchedEffect(totalMessageItems, streaming.length / 24) {
        if (following && totalMessageItems > 0) {
            runCatching { listState.scrollToItem(totalMessageItems - 1) }
        }
    }

    fun openDetails() {
        titleDraft = doc.optString("title")
        userNameDraft = doc.optString("userName")
        personaDraft = doc.optString("persona")
        notesDraft = doc.optString("notes")
        tagsDraft = doc.optString("tags")
        memoryDraft = doc.optString("memory")
        bookUids = books.toSet()
        speakerUid = doc.optString("speaker")
        detailsOpen = true
        scope.launch {
            val catalog = withContext(Dispatchers.IO) {
                runCatching { runtime.store.tavernCatalog() }.getOrDefault(emptyList())
            }
            bookChoices = catalog.filter { it.kind == "lorebook" && it.id.isNotBlank() }
            characterChoices = catalog.filter { it.kind == "character" && it.id.isNotBlank() }
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val bytes = pendingExportBytes
        pendingExportBytes = null
        if (uri == null || bytes == null) return@rememberLauncherForActivityResult
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val out = context.contentResolver.openOutputStream(uri, "wt") ?: throw IllegalStateException("无法写入目标文件")
                    out.use { it.write(bytes) }
                }.isSuccess
            }
            notice = if (ok) "已导出会话" else "导出失败，请重试"
        }
    }

    BackHandler { requestLeave() }

    if (summaryOpen) {
        TavernAiTextScreen(
            runtime = runtime,
            initialText = TavernRelatedLogic.buildSummarySource(doc),
            task = "Summarize established events, characters, relationships and unresolved goals into concise story memory. Do not invent events.",
            requireGeneration = true,
            onBack = { summaryOpen = false },
            onApply = { text ->
                summaryOpen = false
                memoryDraft = text
                perform("保存会话摘要", JSONObject().put("action", "details").put("memory", text))
            },
        )
        return
    }

    ParkPage(
        currentTitle,
        onBack = { requestLeave() },
        actions = {
            ParkTextButton("历史", {
                if (!generating && !actionBusy) {
                    scope.launch {
                        flushInputDraft()
                        sessions = withContext(Dispatchers.IO) { db.tavernSessionsFull() }
                        historyOpen = true
                    }
                }
            }, enabled = !generating && !actionBusy)
            ParkTextButton("配置", { openConfig() }, enabled = !generating)
            ParkTextButton("设定/世界书", { openDetails() }, enabled = !generating && chat != null)
        },
    ) {
        Column(Modifier.fillMaxSize().navigationBarsPadding().imePadding()) {
            val sendEnabled = !generating && !actionBusy
            loadError?.let {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(it, modifier = Modifier.weight(1f), color = colors.error, style = MiuixTheme.textStyles.footnote1)
                    ParkTextButton("重试", { reload++ })
                }
            }
            notice?.let {
                Text(
                    it,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
                        .clip(RoundedCornerShape(10.dp)).background(colors.secondaryContainer).padding(8.dp),
                    color = colors.onSecondaryContainer,
                    style = MiuixTheme.textStyles.footnote1,
                )
            }
            Text(
                (if (privateMode) "无痕模式：本会话不会保存。" else "自动保存到会话历史") +
                    " · 说话角色：$speakerLabel · 消息 ${messages.size} 条 · 世界书 ${books.size} 本" +
                    if (doc.opt("pendingReply") != null && !doc.isNull("pendingReply")) " · 有未完成回复（重新打开会恢复为已取消）" else "",
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                color = colors.onSurfaceVariantSummary,
                style = MiuixTheme.textStyles.footnote2,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val statusNotices = buildList {
                if (trimmedHistory) add("较早的消息已从本次请求中省略。")
                if (unsupportedLore) add("部分世界书扩展尚不支持，已保留原始数据。")
                if (matchedCount > 0) add("本轮匹配 $matchedCount 条世界书")
                totalTokens?.let { add("本轮用量 $it Token") }
                failureCode?.let { add(TavernChatLogic.failureMessage(it, failureStatus)) }
                if (generating) add("正在生成回复…")
            }
            if (statusNotices.isNotEmpty() || retryOp != null) {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 3.dp)
                        .clip(RoundedCornerShape(10.dp)).background(colors.surfaceContainer)
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    statusNotices.forEach { line ->
                        Text(
                            "• $line",
                            color = if (line.startsWith("HTTP") || line.startsWith("AI 服务") || line.startsWith("角色设定") || line.startsWith("关联") || line.startsWith("回复达到")) colors.error else colors.onSurfaceVariantSummary,
                            style = MiuixTheme.textStyles.footnote2,
                        )
                    }
                    if (retryOp != null) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("内容尚未保存。", modifier = Modifier.weight(1f), color = colors.error, style = MiuixTheme.textStyles.footnote2)
                            ParkTextButton("重试保存", { retrySave() }, enabled = !actionBusy && !generating)
                        }
                    }
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (messages.isEmpty() && !generating) item("empty") {
                        Text(
                            "还没有消息。输入内容后经 Rust TavernChat（begin → prompt → finish）流式生成；世界书与角色卡由 prompt 按动态规则注入。",
                            modifier = Modifier.padding(12.dp),
                            color = colors.onSurfaceVariantSummary,
                            style = MiuixTheme.textStyles.footnote1,
                        )
                    }
                    items(messages.size, key = { "msg:$it" }) { index ->
                        val m = messages[index]
                        val role = m.optString("role")
                        val content = m.optString("content")
                        val isUser = role == "user"
                        val msgName = m.optString("name").ifBlank { if (isUser) currentUserName else speakerLabel }
                        val altCount = alternatives.optJSONArray(index.toString())?.length() ?: 0
                        val statusNote = TavernChatLogic.messageStatusNote(m.optString("status").takeIf { it.isNotBlank() })
                        val isLast = index == messages.lastIndex
                        val prevIsUser = index > 0 && messages[index - 1].optString("role") == "user"
                        Column(
                            Modifier.fillMaxWidth(),
                            horizontalAlignment = if (isUser) Alignment.End else Alignment.Start,
                        ) {
                            Box(
                                Modifier.fillMaxWidth(0.92f).clip(RoundedCornerShape(14.dp))
                                    .background(if (isUser) colors.surfaceContainerHigh else colors.surfaceContainer)
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                            ) {
                                Column(Modifier.fillMaxWidth()) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        TavernChatAvatar(msgName, isUser, if (!isUser && msgName == speakerLabel) portrait else null)
                                        Text(
                                            msgName,
                                            modifier = Modifier.weight(1f).padding(start = 8.dp),
                                            color = colors.onSurface,
                                            style = MiuixTheme.textStyles.footnote1,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        ParkTextButton("操作", {
                                            if (sendEnabled) messageMenuIndex = index
                                        }, enabled = sendEnabled)
                                    }
                                    Spacer(Modifier.height(6.dp))
                                    TavernChatMessageText(content.ifBlank { if (m.optString("status") == "cancelled") "（回复已取消）" else "" })
                                    statusNote?.let {
                                        Text(
                                            it,
                                            modifier = Modifier.padding(top = 4.dp),
                                            color = colors.onSurfaceVariantSummary,
                                            style = MiuixTheme.textStyles.footnote2,
                                        )
                                    }
                                    if (sendEnabled) {
                                        Row(
                                            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 4.dp),
                                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            if (isLast && !isUser) {
                                                ParkTextButton("续写", { generate("continuation") }, enabled = sendEnabled)
                                            }
                                            if (isLast && (isUser || prevIsUser)) {
                                                ParkTextButton("重新生成", { generate("regenerate") }, enabled = sendEnabled)
                                            }
                                            if (altCount > 0) {
                                                ParkTextButton("切换备选 $altCount", {
                                                    perform("切换备选回复", JSONObject().put("action", "alternative").put("index", index))
                                                }, enabled = sendEnabled)
                                            }
                                            if (isLast) {
                                                ParkTextButton("从此处分支", { branchFrom(index) }, enabled = sendEnabled)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (generating) item("streaming") {
                        val pendingName = doc.optJSONObject("pendingReply")?.optString("name").orEmpty().ifBlank { speakerLabel }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
                            Box(
                                Modifier.fillMaxWidth(0.92f).clip(RoundedCornerShape(14.dp))
                                    .background(colors.surfaceContainer).padding(horizontal = 10.dp, vertical = 8.dp),
                            ) {
                                Column(Modifier.fillMaxWidth()) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        TavernChatAvatar(pendingName, false, if (pendingName == speakerLabel) portrait else null)
                                        Text(
                                            pendingName,
                                            modifier = Modifier.weight(1f).padding(start = 8.dp),
                                            color = colors.onSurface,
                                            style = MiuixTheme.textStyles.footnote1,
                                        )
                                    }
                                    Spacer(Modifier.height(6.dp))
                                    if (streaming.isNotBlank()) TavernChatMessageText(streaming)
                                    else Text("正在生成…", color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.body2)
                                }
                            }
                        }
                    }
                }
                if (!following && !generating && messages.isNotEmpty()) {
                    ParkButton(
                        "回到底部",
                        {
                            following = true
                            scope.launch {
                                runCatching { listState.animateScrollToItem((totalMessageItems - 1).coerceAtLeast(0)) }
                            }
                        },
                        Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp).height(36.dp),
                        primary = false,
                    )
                }
            }
            if (generating) {
                Box(Modifier.fillMaxWidth().height(2.dp).background(colors.primary.copy(alpha = 0.28f))) {
                    Box(Modifier.fillMaxWidth(0.35f).height(2.dp).background(colors.primary))
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                ParkTextField(
                    input, { input = it },
                    modifier = Modifier.weight(1f),
                    label = "输入消息",
                    enabled = chat != null,
                    singleLine = false,
                    maxLines = 5,
                )
                Spacer(Modifier.width(8.dp))
                if (generating) {
                    ParkButton(
                        "停止生成",
                        { generateJob?.cancel() },
                        Modifier.height(48.dp),
                        enabled = generateJob != null,
                        primary = false,
                    )
                } else {
                    ParkButton(
                        "发送",
                        { generate("reply", input) },
                        Modifier.height(48.dp),
                        enabled = !actionBusy && input.isNotBlank() && chat != null,
                    )
                }
            }
        }
        ParkBottomSheet(configOpen, { configOpen = false }, title = "酒馆 API 配置") {
            if (configOpen) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        "支持 OpenAI 兼容 /chat/completions 接口（Base URL 需为 http(s) 域名，例如 https://api.example.com/v1）。配置保存在原生文件，密钥写入原生加密存储；不会修改旧版 tavern_api.json 与旧 secretRef。",
                        color = colors.onSurfaceVariantSummary,
                        style = MiuixTheme.textStyles.footnote2,
                    )
                    ParkTextField(cfgBase, { cfgBase = it }, Modifier.padding(top = 6.dp), label = "Base URL")
                    ParkTextField(cfgModel, { cfgModel = it }, Modifier.padding(top = 6.dp), label = "模型名")
                    ParkTextField(cfgKey, { cfgKey = it }, Modifier.padding(top = 6.dp), label = "API Key（留空则保持已存密钥）")
                    Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ParkTextField(cfgTemp, { cfgTemp = it }, Modifier.weight(1f), label = "温度 0-2")
                        ParkTextField(cfgMax, { cfgMax = it }, Modifier.weight(1f), label = "最大 tokens")
                    }
                    ParkTextField(
                        cfgPrompt, { cfgPrompt = it }, Modifier.padding(top = 6.dp),
                        label = "系统提示词（留空使用默认：${TavernChatLogic.DEFAULT_SYSTEM_PROMPT}）",
                        singleLine = false, maxLines = 5,
                    )
                    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ParkButton("保存", {
                            val base = cfgBase.trim().trimEnd('/')
                            val check = TavernChatLogic.validateEndpoint(base, cfgKey)
                            if (base.isBlank() || cfgModel.isBlank() || check.failureCode != null) {
                                notice = "请填写有效的 Base URL（https 或本机 http）与模型名"
                            } else {
                                TavernNativeConfig.save(
                                    context, base, cfgModel, cfgKey,
                                    cfgTemp.toDoubleOrNull()?.coerceIn(0.0, 2.0) ?: 0.7,
                                    cfgMax.toIntOrNull()?.coerceIn(1, 32768) ?: 4096,
                                    cfgPrompt,
                                )
                                configOpen = false
                                notice = null
                            }
                        }, Modifier.height(42.dp))
                        ParkButton("取消", { configOpen = false }, Modifier.height(42.dp), primary = false)
                    }
                }
            }
        }
        ParkBottomSheet(detailsOpen, { if (!actionBusy && !generating) detailsOpen = false }, title = "会话设定、世界书与导出") {
            if (detailsOpen) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("会话标题", color = colors.onSurface, style = MiuixTheme.textStyles.body2)
                    Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        ParkTextField(titleDraft, { titleDraft = it }, Modifier.weight(1f), label = "标题", enabled = !actionBusy)
                        Spacer(Modifier.width(6.dp))
                        ParkButton("重命名", {
                            val t = titleDraft.trim()
                            if (t.isNotEmpty()) perform("重命名", JSONObject().put("action", "rename").put("title", t))
                        }, Modifier.height(40.dp), enabled = !actionBusy && !generating && titleDraft.isNotBlank())
                    }
                    Text("用户设定（prompt 中替换 {{user}} 与 persona 注入）", modifier = Modifier.padding(top = 10.dp), color = colors.onSurface, style = MiuixTheme.textStyles.body2)
                    ParkTextField(userNameDraft, { userNameDraft = it }, Modifier.padding(top = 4.dp), label = "用户名", enabled = !actionBusy)
                    ParkTextField(personaDraft, { personaDraft = it }, Modifier.padding(top = 6.dp), label = "用户人设", enabled = !actionBusy, singleLine = false, maxLines = 4)
                    ParkButton("保存设定", {
                        perform(
                            "保存设定",
                            JSONObject().put("action", "details").put("userName", userNameDraft).put("persona", personaDraft),
                        )
                    }, Modifier.padding(top = 6.dp).height(40.dp), enabled = !actionBusy && !generating)
                    Text("会话笔记、标签与会话记忆", modifier = Modifier.padding(top = 10.dp), color = colors.onSurface, style = MiuixTheme.textStyles.body2)
                    ParkTextField(notesDraft, { notesDraft = it }, Modifier.padding(top = 4.dp), label = "会话笔记", enabled = !actionBusy, singleLine = false, maxLines = 3)
                    ParkTextField(tagsDraft, { tagsDraft = it }, Modifier.padding(top = 6.dp), label = "标签", enabled = !actionBusy)
                    ParkTextField(memoryDraft, { memoryDraft = it }, Modifier.padding(top = 6.dp), label = "会话记忆（prompt 注入）", enabled = !actionBusy, singleLine = false, maxLines = 4)
                    Row(Modifier.padding(top = 6.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ParkButton("保存笔记/记忆", {
                            perform(
                                "保存会话信息",
                                JSONObject().put("action", "details")
                                    .put("notes", notesDraft).put("tags", tagsDraft).put("memory", memoryDraft),
                            )
                        }, Modifier.height(40.dp), enabled = !actionBusy && !generating)
                        ParkButton("生成会话摘要", { summaryOpen = true }, Modifier.height(40.dp), enabled = !actionBusy && !generating && messages.isNotEmpty(), primary = false)
                        ParkButton("本轮提示词", { promptOpen = true }, Modifier.height(40.dp), enabled = lastPrompt.isNotBlank(), primary = false)
                    }

                    Text("说话角色（切换后 prompt 使用对应角色卡）", modifier = Modifier.padding(top = 12.dp), color = colors.onSurface, style = MiuixTheme.textStyles.body2)
                    ParkRow(
                        title = "主角色（默认）",
                        summary = if (speakerUid.isBlank()) "当前" else null,
                        onClick = {
                            speakerUid = ""
                            perform("切换角色", JSONObject().put("action", "speaker").put("uid", ""))
                        },
                        enabled = !actionBusy && !generating,
                    )
                    characterChoices.take(20).forEach { res ->
                        ParkRow(
                            title = res.title,
                            summary = if (res.id == speakerUid) "当前角色" else res.kind,
                            onClick = {
                                speakerUid = res.id
                                perform("切换角色", JSONObject().put("action", "speaker").put("uid", res.id))
                            },
                            enabled = !actionBusy && !generating,
                        )
                    }

                    Text("世界书（动态注入 prompt）", modifier = Modifier.padding(top = 12.dp), color = colors.onSurface, style = MiuixTheme.textStyles.body2)
                    if (bookChoices.isEmpty()) {
                        Text("没有可用世界书资源（可在酒馆页新建或导入世界书）", color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1)
                    } else {
                        bookChoices.take(20).forEach { b ->
                            ParkCheckboxRow(
                                title = b.title,
                                checked = b.id in bookUids,
                                onCheckedChange = { on ->
                                    bookUids = if (on) bookUids + b.id else bookUids - b.id
                                },
                                summary = if (b.id in books) "已关联" else null,
                                enabled = !actionBusy && !generating,
                            )
                        }
                        ParkButton("保存世界书关联", {
                            perform(
                                "保存世界书",
                                JSONObject().put("action", "books")
                                    .put("expected", doc.optJSONArray("books") ?: JSONArray())
                                    .put("uids", JSONArray(bookUids.toList())),
                            ) { detailsOpen = false }
                        }, Modifier.padding(top = 6.dp).height(40.dp), enabled = !actionBusy && !generating)
                    }
                    Row(
                        Modifier.padding(top = 10.dp).horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ParkButton("导出会话（保存 JSON）", {
                            val current = chat
                            val title = doc.optString("title").ifBlank { "tavern" }
                                .replace(Regex("[^A-Za-z0-9._\\-\\u4e00-\\u9fa5]"), "_").take(40).ifBlank { "tavern" }
                            if (current != null && !actionBusy) {
                                actionBusy = true
                                scope.launch {
                                    try {
                                        val bytes = withContext(Dispatchers.IO) { current.exportSession() }
                                        pendingExportBytes = bytes
                                        exportLauncher.launch("$title.json")
                                    } catch (cancel: CancellationException) {
                                        throw cancel
                                    } catch (t: Throwable) {
                                        notice = "导出会话失败：${t.message ?: sourceErrorText(t)}"
                                    } finally {
                                        actionBusy = false
                                    }
                                }
                            }
                        }, Modifier.height(40.dp), enabled = !actionBusy && !generating && chat != null, primary = false)
                        ParkButton("分享会话文件", {
                            val current = chat
                            val title = doc.optString("title").ifBlank { "tavern" }
                                .replace(Regex("[^A-Za-z0-9._\\-\\u4e00-\\u9fa5]"), "_").take(40).ifBlank { "tavern" }
                            if (current != null && !actionBusy) {
                                actionBusy = true
                                scope.launch {
                                    try {
                                        val file = withContext(Dispatchers.IO) {
                                            val bytes = current.exportSession()
                                            val dir = java.io.File(context.getExternalFilesDir(null) ?: context.filesDir, "downloads/exports").apply { mkdirs() }
                                            java.io.File(dir, "$title.json").apply { writeBytes(bytes) }
                                        }
                                        ParkWorkDownload.shareFile(context, file, "分享酒馆会话")
                                        notice = "已导出会话并准备分享：${file.absolutePath}"
                                        detailsOpen = false
                                    } catch (cancel: CancellationException) {
                                        throw cancel
                                    } catch (t: Throwable) {
                                        notice = "导出会话失败：${t.message ?: sourceErrorText(t)}"
                                    } finally {
                                        actionBusy = false
                                    }
                                }
                            }
                        }, Modifier.height(40.dp), enabled = !actionBusy && !generating && chat != null, primary = false)
                        ParkButton("关闭", { detailsOpen = false }, Modifier.height(40.dp), enabled = !actionBusy && !generating, primary = false)
                    }
                }
            }
        }
        ParkBottomSheet(promptOpen, { promptOpen = false }, title = "本轮提示词") {
            if (promptOpen) {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                    Text(
                        lastPrompt.ifBlank { "尚未生成；发送或重新生成后显示本轮 prompt。" },
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                            .background(colors.surfaceContainer).padding(10.dp),
                        color = colors.onSurface,
                        style = MiuixTheme.textStyles.footnote2,
                    )
                    ParkButton("关闭", { promptOpen = false }, Modifier.padding(top = 8.dp).height(40.dp), primary = false)
                }
            }
        }
        val menuIdx = messageMenuIndex
        val menuMessage = menuIdx?.let { messages.getOrNull(it) }
        ParkBottomSheet(menuIdx != null, { messageMenuIndex = null }, title = menuIdx?.let { "消息操作 · 第 ${it + 1} 条" }) {
            if (menuIdx != null && menuMessage != null) {
                val altCount = alternatives.optJSONArray(menuIdx.toString())?.length() ?: 0
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                    ParkButton("编辑消息", {
                        messageMenuIndex = null
                        editingIndex = menuIdx
                        editDraft = menuMessage.optString("content")
                    }, Modifier.fillMaxWidth().height(40.dp), primary = false)
                    ParkButton("从此处分支", {
                        messageMenuIndex = null
                        branchFrom(menuIdx)
                    }, Modifier.fillMaxWidth().padding(top = 4.dp).height(40.dp), primary = false)
                    if (menuIdx < messages.lastIndex) {
                        ParkButton("回滚到此处", {
                            messageMenuIndex = null
                            confirmTruncate = Triple(menuIdx, true, menuMessage)
                        }, Modifier.fillMaxWidth().padding(top = 4.dp).height(40.dp), primary = false)
                    }
                    if (altCount > 0) {
                        ParkButton("切换候选回复", {
                            messageMenuIndex = null
                            perform("切换备选回复", JSONObject().put("action", "alternative").put("index", menuIdx))
                        }, Modifier.fillMaxWidth().padding(top = 4.dp).height(40.dp), primary = false)
                    }
                    ParkButton("删除", {
                        messageMenuIndex = null
                        confirmTruncate = Triple(menuIdx, false, menuMessage)
                    }, Modifier.fillMaxWidth().padding(top = 4.dp).height(40.dp), primary = false)
                    ParkButton("关闭", { messageMenuIndex = null }, Modifier.fillMaxWidth().padding(top = 4.dp).height(40.dp), primary = false)
                }
            }
        }
        val editMessageIdx = editingIndex
        val editMessageRow = editMessageIdx?.let { messages.getOrNull(it) }
        ParkBottomSheet(editMessageIdx != null, { if (!actionBusy && !generating) editingIndex = null }, title = editMessageIdx?.let { "编辑第 ${it + 1} 条消息" }) {
            if (editMessageIdx != null) {
                val idx = editMessageIdx
                val message = editMessageRow
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        "保存后经 Rust TavernChat.change(editMessage) 更新该消息，并清除该处的备选回复。",
                        color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote2,
                    )
                    ParkTextField(
                        editDraft, { editDraft = it }, Modifier.padding(top = 6.dp),
                        label = "消息内容", singleLine = false, maxLines = 8, enabled = !actionBusy,
                    )
                    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ParkButton("保存", {
                            if (message != null && editDraft.isNotBlank()) {
                                perform(
                                    "编辑消息",
                                    JSONObject().put("action", "editMessage").put("index", idx)
                                        .put("expected", message).put("text", editDraft),
                                ) { editingIndex = null }
                            }
                        }, Modifier.height(40.dp), enabled = !actionBusy && !generating && editDraft.isNotBlank())
                        ParkButton("取消", { editingIndex = null }, Modifier.height(40.dp), enabled = !actionBusy && !generating, primary = false)
                    }
                }
            }
        }
        ParkBottomSheet(historyOpen, { historyOpen = false }, title = "会话历史") {
            if (historyOpen) {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                    if (sessions.isEmpty()) {
                        Text("还没有保存的会话", color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1)
                    }
                    sessions.take(100).forEach { row ->
                        val current = row.id == session.id
                        ParkRow(
                            title = row.title,
                            summary = (if (current) "当前 · " else "") + formatTime(row.updatedAt),
                            enabled = !current,
                            onClick = {
                                historyOpen = false
                                if (!current) {
                                    scope.launch {
                                        flushInputDraft()
                                        onSwitchSession?.invoke(row)
                                    }
                                }
                            },
                        )
                    }
                    ParkButton("关闭", { historyOpen = false }, Modifier.fillMaxWidth().padding(top = 6.dp).height(40.dp), primary = false)
                }
            }
        }
        val trunc = confirmTruncate
        ParkDialog(
            show = trunc != null,
            title = if (trunc?.second == true) "回滚到此处？" else "删除消息？",
            message = if (trunc?.second == true) "保留此条消息，删除后续消息。若要保留原对话，请选择从此处分支。" else "将删除此条及后续消息。",
            confirm = if (trunc?.second == true) "回滚" else "删除",
            onConfirm = {
                val target = trunc
                confirmTruncate = null
                if (target != null) {
                    val label = if (target.second) "回滚到此处" else "删除消息"
                    perform(
                        label,
                        JSONObject().put("action", "truncate").put("index", target.first)
                            .put("expected", target.third).put("keep", target.second),
                    )
                }
            },
            onDismiss = { confirmTruncate = null },
        )
        ParkDialog(
            show = leaveConfirmOpen,
            title = "离开会话？",
            message = "停止生成并保存已收到的回复后离开。",
            confirm = "离开",
            onConfirm = { confirmLeave() },
            onDismiss = { leaveConfirmOpen = false },
        )
    }
}

/** 酒馆在线世界书浏览：从 manifest.feeds 声明 lorebooks 的站点浏览并保存到本地 tavern 资源。 */
@Composable
private fun TavernOnlineBooksScreen(
    runtime: LeeParkRuntime,
    prefs: ParkPrefs,
    onBack: () -> Unit,
    onImported: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val scope = rememberCoroutineScope()
    var sources by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var selected by remember { mutableStateOf<String?>(null) }
    var works by remember { mutableStateOf<List<ParkWork>>(emptyList()) }
    var cursor by remember { mutableStateOf<String?>(null) }
    var hasNext by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var importing by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }

    LaunchedEffect(Unit) {
        sources = withContext(Dispatchers.IO) {
            runCatching {
                SourceSite.parseArray(runtime.discoverySourcesJson()).filter { site ->
                    if (!site.enabled || site.unavailable) return@filter false
                    runCatching {
                        val manifest = JSONObject(runtime.sourceManifestJson(site.key))
                        val feeds = manifest.optJSONArray("feeds") ?: JSONArray()
                        (0 until feeds.length()).any { feeds.optJSONObject(it)?.optString("key") == "lorebooks" }
                    }.getOrDefault(false)
                }.map { it.key to it.name }
            }.getOrDefault(emptyList())
        }
    }
    fun loadMore(reset: Boolean) {
        val key = selected ?: return
        if (loading) return
        if (!reset && !hasNext) return
        if (reset) { works = emptyList(); cursor = null; hasNext = true }
        loading = true; error = null
        scope.launch {
            try {
                val loaded = withContext(Dispatchers.IO) {
                    val option = JSONObject().apply {
                        put("page", 1); put("cursor", if (reset) JSONObject.NULL else (cursor ?: JSONObject.NULL))
                        put("options", JSONObject()); put("common", JSONObject())
                    }
                    val response = runtime.browse(key, BrowseMethod.FEED, JSONArray().put("lorebooks").put(option).toString())
                    val content = response.content.orEmpty()
                    val root = runCatching { JSONObject(content) }.getOrNull()
                    val items = parseBrowseItems(key, content)
                    val next = root?.optString("cursor")?.takeIf { it.isNotBlank() && !root.isNull("cursor") }
                    Triple(items, next, root?.optBoolean("hasNext", false) ?: false)
                }
                works = if (reset) loaded.first else (works + loaded.first).distinctBy { "${it.source}:${it.id}" }
                cursor = loaded.second
                hasNext = loaded.third && cursor != null
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                error = sourceErrorText(t)
            } finally { loading = false }
        }
    }
    LaunchedEffect(selected, reload) { if (selected != null) loadMore(true) }
    ParkPage("在线世界书", onBack = onBack) {
        Column(Modifier.fillMaxSize().navigationBarsPadding().padding(12.dp)) {
            Text(
                "从已安装站点中声明 lorebooks feed 的站点浏览世界书，可保存到本地后在编辑角色卡/世界书时关联。",
                color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1,
            )
            if (sources.isEmpty()) {
                Text("没有支持在线世界书浏览的站点。", modifier = Modifier.padding(top = 12.dp), color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.body2)
            } else {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    sources.forEach { (key, name) ->
                        ParkChip(name, selected == key) { selected = key; reload++ }
                    }
                }
            }
            notice?.let { Text(it, modifier = Modifier.padding(top = 6.dp), color = colors.primary, style = MiuixTheme.textStyles.footnote1) }
            error?.let { Text(it, modifier = Modifier.padding(top = 6.dp), color = colors.error, style = MiuixTheme.textStyles.footnote1) }
            if (selected == null) {
                Text("请选择站点", modifier = Modifier.padding(top = 12.dp), color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.body2)
            } else if (loading && works.isEmpty()) {
                ParkLoading("正在读取在线世界书…")
            } else if (works.isEmpty()) {
                ParkEmpty(error ?: "这个站点暂时没有世界书")
            } else {
                LazyColumn(Modifier.fillMaxSize().padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listItems(works, key = { "${it.source}:${it.id}" }) { work ->
                        ParkCard {
                            Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(work.title, color = colors.onSurface, style = MiuixTheme.textStyles.body2, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    if (work.summary.isNotBlank()) {
                                        Text(work.summary.take(120), modifier = Modifier.padding(top = 2.dp), color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote2, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                                ParkButton(
                                    if (importing == work.id) "保存中…" else "保存到本地",
                                    {
                                        val key = selected ?: return@ParkButton
                                        if (importing == null) {
                                            importing = work.id; notice = null; error = null
                                            scope.launch {
                                                try {
                                                    withContext(Dispatchers.IO) {
                                                        runtime.withRequest { req ->
                                                            runtime.source.tavernResource(runtime.store, key, work.id, work.summary, req)
                                                        }.use { resource ->
                                                            resource.save(runtime.store)
                                                        }
                                                    }
                                                    notice = "已保存到本地酒馆资源：${work.title}"
                                                    onImported()
                                                } catch (cancel: CancellationException) {
                                                    throw cancel
                                                } catch (t: Throwable) {
                                                    error = "保存失败：${t.message ?: sourceErrorText(t)}"
                                                } finally { importing = null }
                                            }
                                        }
                                    },
                                    Modifier.height(38.dp),
                                    enabled = importing == null,
                                )
                            }
                        }
                    }
                    if (hasNext) item("more") {
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            ParkButton(if (loading) "加载中…" else "加载更多", { loadMore(false) }, Modifier.height(40.dp), enabled = !loading, primary = false)
                        }
                    }
                }
            }
        }
    }
}

/** 原生 WebView 网页页（内置网页/游戏/登录的统一容器）。 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebScreen(runtime: LeeParkRuntime, url: String, title: String, onBack: () -> Unit) {
    val context = LocalContext.current
    var address by remember(url) { mutableStateOf(url) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    DisposableEffect(Unit) {
        onDispose {
            runCatching { webView?.stopLoading(); webView?.destroy() }
        }
    }
    ParkPage(title.ifBlank { "网页" }, onBack = onBack) {
        Column(Modifier.fillMaxSize()) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView?, request: android.webkit.WebResourceRequest?): Boolean {
                                val target = request?.url?.toString() ?: return false
                                if (target.startsWith("http://") || target.startsWith("https://")) {
                                    address = target
                                }
                                return false
                            }
                        }
                        webView = this
                        loadUrl(address)
                    }
                },
                update = { view ->
                    if (view.url != address && address.isNotBlank()) view.loadUrl(address)
                },
            )
        }
    }
}

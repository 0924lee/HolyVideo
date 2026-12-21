package com.holyvideo.app.leepark

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items as listItems
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.park_ffi.ComicFormat
import uniffi.park_ffi.DownloadRowInfo
import uniffi.park_ffi.PlaybackSession
import uniffi.park_ffi.Request
import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val relativeTimeFormatter = java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault())

fun formatTime(millis: Long): String = if (millis <= 0) "" else relativeTimeFormatter.format(java.util.Date(millis))

data class SettingsChoice(val label: String, val value: Any)

/** 根页面通用的顶部标题区（不用顶栏返回，给悬浮底栏留空间）。 */
@Composable
private fun RootHeader(
    title: String,
    subtitle: String,
    actions: (@Composable () -> Unit)? = null,
) {
    val colors = MiuixTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, top = 8.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = colors.onSurface, style = MiuixTheme.textStyles.title1)
            Text(
                subtitle,
                modifier = Modifier.padding(top = 2.dp),
                color = colors.onSurfaceVariantSummary,
                style = MiuixTheme.textStyles.footnote1,
            )
        }
        actions?.invoke()
    }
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
) {
    val colors = MiuixTheme.colorScheme
    val context = LocalContext.current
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

    Box(Modifier.fillMaxSize().background(colors.background)) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            RootHeader("收藏", "本地书库 · ${favorites.size} 部收藏", actions = {
                Box(
                    Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(colors.surfaceContainer)
                        .clickable(onClick = onSearch),
                    contentAlignment = Alignment.Center,
                ) { ParkIcon("search", colors.onSurface, Modifier.size(22.dp)) }
            })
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
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 104.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    gridItems(shown, key = { "${it.source}:${it.id}" }) { work ->
                        ParkWorkCard(work, prefs, runtime) { onOpenDetail(work) }
                    }
                }
                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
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
    var downloads by remember { mutableStateOf<List<ParkDownloadEntry>>(emptyList()) }
    var infos by remember { mutableStateOf<Map<String, DownloadRowInfo>>(emptyMap()) }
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
        val media = runCatching { JSONObject(entry.rawJson).optString("media") }.getOrDefault("")
        busyLabel = "正在导出…"
        status = null
        scope.launch {
            try {
                val exports = java.io.File(ParkWorkDownload.downloadDirectory(context), "exports").apply { mkdirs() }
                val result = withContext(Dispatchers.IO) {
                    when (media) {
                        "video" -> {
                            val chapter = info.completed.firstOrNull() ?: throw IllegalStateException("还没有已完成的视频章节")
                            "已导出视频：" + ParkWorkDownload.exportVideo(runtime, entry.source, workId, chapter, exports)
                        }
                        "comic" -> {
                            val locale = java.util.Locale.getDefault().toLanguageTag()
                            val files = ParkWorkDownload.exportComic(runtime, entry.source, workId, format, exports, context.cacheDir, locale, prefs.pdfPages)
                            "已导出漫画（$format）：${files.joinToString("，")}"
                        }
                        "novel", "bundle", "voice" -> throw IllegalStateException("该类型暂不支持原生导出（请用旧版导出）")
                        else -> throw IllegalStateException("不支持的导出类型：$media")
                    }
                }
                status = result
                reload++
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                status = "导出失败：${sourceErrorText(t)}"
            } finally { busyLabel = null }
        }
    }

    Box(Modifier.fillMaxSize().background(colors.background)) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            RootHeader("下载", "离线任务 ${downloads.size} · 直播录制 ${recordings.size}", actions = {
                ParkTextButton("刷新", { reload++ })
            })
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 104.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item("notice") {
                    ParkCard {
                        Column(Modifier.padding(14.dp)) {
                            Text("离线下载与直播录制", color = colors.onSurface, style = MiuixTheme.textStyles.body1)
                            Text(
                                "下载任务表与旧 LeePark 共用（download_tasks）。原生通过 Rust enqueueDownload / runDownload 执行漫画、小说整部与视频全部章节下载（视频线路由 Rust 逐章解析），支持暂停/继续重试（changeDownloadQueue）、导出视频 ZIP 与漫画 CBZ（exportVideoEpisode/exportComic）；仅 WiFi 下载设置会在开始/继续下载时强制检查。直播录制由 Rust createRecording/capture 写入应用下载目录，可在本页播放与删除。",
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
    confirmDelete?.let { entry ->
        ParkDialog(
            title = "删除下载任务",
            message = "将停止并删除「${entry.title}」的离线任务记录；已导出的文件不受影响。",
            confirm = "删除",
            onConfirm = {
                val target = entry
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
            },
            onDismiss = { confirmDelete = null },
        )
    }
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
    onOpenLegacy: () -> Unit,
    onOpenWeb: () -> Unit,
    onRefresh: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    var counts by remember { mutableStateOf(Triple(0, 0, 0)) }
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { counts = db.counts() } }
    Box(Modifier.fillMaxSize().background(colors.background)) {
        LazyColumn(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 104.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item("header") { RootHeader("我的", "LeePark 原生版 · Rust 核心") {} }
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
                    ProfileRow("迁移与兼容", "源标识映射、书库核对与备份", "migration", onOpenMigration)
                    ParkDivider()
                    ProfileRow("旧版界面（Flutter 回退）", "登录、验证码、下载执行等未覆盖功能", "web", onOpenLegacy)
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
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)).background(colors.secondaryContainer),
            contentAlignment = Alignment.Center,
        ) { ParkIcon(icon, colors.primary, Modifier.size(20.dp)) }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(title, color = colors.onSurface, style = MiuixTheme.textStyles.body1, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(summary, modifier = Modifier.padding(top = 1.dp), color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        ParkIcon("chevron", colors.onSurfaceVariantSummary, Modifier.size(18.dp))
    }
}

@Composable
private fun ChoiceRow(
    title: String,
    choices: List<SettingsChoice>,
    current: Any?,
    onSelect: (Any) -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
        Text(title, color = colors.onSurface, style = MiuixTheme.textStyles.body1)
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            choices.forEach { choice ->
                ParkChip(choice.label, choice.value == current) { onSelect(choice.value) }
            }
        }
    }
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
                ParkRow("下载执行", "下载页已支持原生下载/暂停/继续/删除任务与视频/漫画(CBZ/PDF)导出；直播录制可在下载页播放与删除", onClick = { LeeparkLegacyBridge.openLegacy(context) })
            }
            SettingsSection("小说阅读") {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                    Text("字号 ${"%.0f".format(prefs.novelFontSize)}sp", color = colors.onSurface, style = MiuixTheme.textStyles.body1)
                    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ParkChip("减小", false) { prefs.changeNovelFontSize(prefs.novelFontSize - 1f) }
                        ParkChip("${"%.0f".format(prefs.novelFontSize)}", true) {}
                        ParkChip("增大", false) { prefs.changeNovelFontSize(prefs.novelFontSize + 1f) }
                    }
                }
                ParkDivider()
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                    Text("行距 ${"%.1f".format(prefs.novelLineHeight)}", color = colors.onSurface, style = MiuixTheme.textStyles.body1)
                    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ParkChip("紧凑", prefs.novelLineHeight <= 1.55f) { prefs.changeNovelLineHeight(1.5f) }
                        ParkChip("标准", prefs.novelLineHeight > 1.55f && prefs.novelLineHeight < 2.05f) { prefs.changeNovelLineHeight(1.8f) }
                        ParkChip("宽松", prefs.novelLineHeight >= 2.05f) { prefs.changeNovelLineHeight(2.2f) }
                    }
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
                ParkRow("迁移与兼容", "源标识映射、数据库逐表核对说明与备份入口", onClick = { onPush(ParkScreen.Migration) })
                ParkDivider()
                ParkRow("旧版 Flutter 界面", "未覆盖功能可随时切回，数据文件与原生共用", onClick = { LeeparkLegacyBridge.openLegacy(context) })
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
        if (confirmClear) ParkDialog(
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
fun SubscriptionsScreen(runtime: LeeParkRuntime, db: ParkDb, prefs: ParkPrefs, onBack: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var rows by remember { mutableStateOf<List<ParkDb.SubscriptionRow>>(emptyList()) }
    var sites by remember { mutableStateOf<List<uniffi.park_ffi.SubscriptionSite>>(emptyList()) }
    var events by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var reload by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var adding by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<ParkDb.SubscriptionRow?>(null) }
    var addSiteKey by remember { mutableStateOf<String?>(null) }
    var addDimension by remember { mutableStateOf<String?>(null) }
    var addTarget by remember { mutableStateOf("") }
    var addLabel by remember { mutableStateOf("") }
    var addNotify by remember { mutableStateOf(true) }
    var editLabel by remember { mutableStateOf("") }
    var editEnabled by remember { mutableStateOf(true) }
    var editNotify by remember { mutableStateOf(true) }

    fun refresh() {
        scope.launch {
            withContext(Dispatchers.IO) {
                rows = db.subscriptions()
                events = runCatching {
                    JSONArray(runtime.store.subscriptionEventPage(null, "", 50u))
                }.getOrNull()?.let { arr -> (0 until arr.length()).mapNotNull { arr.optJSONObject(it) } }.orEmpty()
            }
        }
    }
    LaunchedEffect(reload) { refresh() }
    LaunchedEffect(Unit) {
        scope.launch {
            val loaded = withContext(Dispatchers.IO) {
                runCatching {
                    runtime.withRequest { req ->
                        runtime.source.subscriptionSites(java.util.Locale.getDefault().toLanguageTag(), req)
                    }
                }.getOrDefault(emptyList())
            }
            sites = loaded
        }
    }

    fun runCheck() {
        if (busy != null) return
        busy = "正在检查订阅更新（Rust checkSubscriptions，最多 180 秒）…"
        message = null
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    runtime.withRequest { req -> runtime.source.checkSubscriptions(runtime.store, true, req) }
                }
                message = "检查完成：${result.take(300)}"
                refresh()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                message = "检查失败：${sourceErrorText(t)}"
            } finally { busy = null }
        }
    }

    ParkPage("订阅", onBack = onBack, actions = {
        ParkTextButton("新增", { adding = true; addSiteKey = sites.firstOrNull()?.key; addDimension = null; addTarget = ""; addLabel = "" }, enabled = busy == null)
        ParkTextButton("立即检查", { runCheck() }, enabled = busy == null)
        ParkTextButton("旧版", { LeeparkLegacyBridge.openLegacy(context) })
    }) {
        Column(Modifier.fillMaxSize()) {
            Text(
                "订阅表与旧版/Rust 共用（subscriptions / subscription_checks / subscription_events）。原生支持新增、编辑、启停、通知开关、删除、立即检查与事件查看；后台定时通知仍由旧版 SubscriptionJob 驱动。",
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                color = colors.onSurfaceVariantSummary,
                style = MiuixTheme.textStyles.footnote1,
            )
            busy?.let {
                Text(it, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp), color = colors.primary, style = MiuixTheme.textStyles.footnote1)
            }
            message?.let {
                Text(it, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp), color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1)
            }
            if (rows.isEmpty()) ParkEmpty("还没有订阅。点击「新增」选择站点与维度创建。")
            else LazyColumn(
                Modifier.fillMaxSize().navigationBarsPadding(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listItems(rows, key = { it.identity }) { row ->
                    ParkCard {
                        ParkRow(
                            title = row.label.ifBlank { row.target },
                            summary = "${row.source} · ${row.dimension} · ${row.target} · 通知${if (row.enabled) "开启" else "关闭（检查）"}",
                            onClick = {
                                editing = row
                                editLabel = row.label
                                editEnabled = row.enabled
                                editNotify = row.notify
                            },
                            trailing = {
                                ParkSwitch(row.enabled, { enabled ->
                                    scope.launch {
                                        withContext(Dispatchers.IO) {
                                            db.updateSubscription(row.identity, row.label, enabled, row.notify)
                                        }
                                        reload++
                                    }
                                })
                            },
                        )
                    }
                }
                item("events-title") { ParkSectionTitle("更新事件（${events.size}）") }
                if (events.isEmpty()) item("events-empty") {
                    Text(
                        "没有订阅更新事件。点击「立即检查」会按 Rust 核心抓取已启用订阅的新内容。",
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
                        color = colors.onSurfaceVariantSummary,
                        style = MiuixTheme.textStyles.footnote1,
                    )
                } else {
                    item("events-actions") {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
                    }
                    listItems(events.take(30), key = { it.optString("eventKey").ifBlank { it.optString("event_key").ifBlank { it.toString() } } }) { ev ->
                        ParkCard {
                            Column(Modifier.fillMaxWidth().padding(12.dp)) {
                                Text(
                                    ev.optString("title").ifBlank { ev.optString("contentId") },
                                    color = colors.onSurface,
                                    style = MiuixTheme.textStyles.body2,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    listOf(
                                        ev.optString("source"),
                                        ev.optString("createdAt").ifBlank { ev.optString("created_at") },
                                        if (ev.optBoolean("unread", false)) "未读" else "",
                                    ).filter { it.isNotBlank() && it != "null" }.joinToString(" · "),
                                    modifier = Modifier.padding(top = 2.dp),
                                    color = colors.onSurfaceVariantSummary,
                                    style = MiuixTheme.textStyles.footnote2,
                                )
                            }
                        }
                    }
                }
            }
        }
        if (adding) {
            val site = sites.firstOrNull { it.key == addSiteKey } ?: sites.firstOrNull()
            ParkBottomSheet(true, { adding = false }, title = "新增订阅") {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    if (sites.isEmpty()) {
                        Text("正在读取可订阅站点…（需要时可在旧版创建）", color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.body2)
                    } else {
                        Text("站点", color = colors.onSurface, style = MiuixTheme.textStyles.body1)
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            sites.take(30).forEach { s ->
                                ParkChip(s.name, s.key == (addSiteKey ?: site?.key)) {
                                    addSiteKey = s.key
                                    addDimension = null
                                }
                            }
                        }
                        val dims = site?.dimensions.orEmpty()
                        if (dims.isNotEmpty()) {
                            Text("维度", modifier = Modifier.padding(top = 8.dp), color = colors.onSurface, style = MiuixTheme.textStyles.body1)
                            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                dims.forEach { d ->
                                    ParkChip(d.label.ifBlank { d.key }, (addDimension ?: dims.first().key) == d.key) { addDimension = d.key }
                                }
                            }
                        }
                        ParkTextField(addTarget, { addTarget = it }, Modifier.padding(top = 8.dp), label = "目标标识（站点提供的 ${dimName(addDimension ?: dims.firstOrNull()?.key.orEmpty())}）")
                        ParkTextField(addLabel, { addLabel = it }, Modifier.padding(top = 8.dp), label = "显示名称（可留空）")
                        ParkSwitchRow("接收更新通知", null, addNotify) { addNotify = it }
                        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ParkButton("保存", {
                                val s = site
                                val dim = addDimension ?: dims.firstOrNull()?.key
                                val target = addTarget.trim()
                                if (s == null || dim == null || target.isEmpty()) {
                                    message = "请选择站点、维度并填写目标标识"
                                } else {
                                    val identity = subscriptionIdentity(s.key, dim, target)
                                    val label = addLabel.trim().ifBlank { "${s.name} · $target" }
                                    scope.launch {
                                        val ok = withContext(Dispatchers.IO) {
                                            db.upsertSubscription(s.key, dim, target, label, addNotify, identity)
                                        }
                                        if (ok) { adding = false; message = "已新增订阅：$label"; reload++ }
                                        else message = "保存订阅失败，请重试"
                                    }
                                }
                            }, Modifier.height(42.dp))
                            ParkButton("取消", { adding = false }, Modifier.height(42.dp), primary = false)
                        }
                    }
                }
            }
        }
        editing?.let { row ->
            ParkBottomSheet(true, { editing = null }, title = "编辑订阅") {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("${row.source} · ${row.dimension} · ${row.target}", color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1)
                    ParkTextField(editLabel, { editLabel = it }, Modifier.padding(top = 8.dp), label = "显示名称")
                    ParkSwitchRow("启用检查", null, editEnabled) { editEnabled = it }
                    ParkSwitchRow("更新时通知", "后台通知投递仍由旧版服务执行", editNotify) { editNotify = it }
                    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ParkButton("保存", {
                            scope.launch {
                                withContext(Dispatchers.IO) {
                                    db.updateSubscription(row.identity, editLabel.trim().ifBlank { row.target }, editEnabled, editNotify)
                                }
                                editing = null
                                message = "订阅已更新"
                                reload++
                            }
                        }, Modifier.height(42.dp))
                        ParkButton("删除", {
                            scope.launch {
                                withContext(Dispatchers.IO) { db.deleteSubscription(row.identity) }
                                editing = null
                                message = "订阅已删除"
                                reload++
                            }
                        }, Modifier.height(42.dp), primary = false)
                        ParkButton("取消", { editing = null }, Modifier.height(42.dp), primary = false)
                    }
                }
            }
        }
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
    LaunchedEffect(reload) { loadBackups() }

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
                backupMessage = "恢复完成（涉及 ${restored.size} 个待确认/已恢复站点）。请点击「重启 LeePark」让书库与源重新加载。"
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
                    Text("本地备份与恢复", color = colors.onSurface, style = MiuixTheme.textStyles.title4)
                    Text(
                        "备份目录：${backupDir.absolutePath}\n通过 Rust createBackup / restoreBackup 写入与恢复；旧版备份（含密码加密的 .parkbak）同样可在此恢复。",
                        modifier = Modifier.padding(top = 6.dp),
                        color = colors.onSurfaceVariantSummary,
                        style = MiuixTheme.textStyles.footnote1,
                    )
                    ParkTextField(password, { password = it }, Modifier.padding(top = 8.dp), label = "备份/恢复密码（本机或未加密备份留空）")
                    ParkSwitchRow("备份包含登录与确认凭据", "开启后使用 Rust WITH_CREDENTIALS 范围；请设置密码", includeCredentials) { includeCredentials = it }
                    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ParkButton(if (busy != null) "处理中…" else "创建备份", {
                            if (busy == null) {
                                busy = "正在创建备份…"
                                backupMessage = null
                                scope.launch {
                                    try {
                                        val dir = backupDir
                                        dir.mkdirs()
                                        val stamp = java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.ROOT).format(java.util.Date())
                                        val path = withContext(Dispatchers.IO) {
                                            runtime.withRequest { req ->
                                                runtime.store.createBackup(
                                                    dir.path, stamp,
                                                    if (includeCredentials) uniffi.park_ffi.BackupScope.WITH_CREDENTIALS else uniffi.park_ffi.BackupScope.MANUAL,
                                                    true, true, true,
                                                    password.takeIf { it.isNotBlank() }, req,
                                                )
                                            }
                                        }
                                        backupMessage = "备份已创建：$path"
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
                        }, Modifier.height(42.dp), enabled = busy == null)
                        ParkButton("选择备份文件恢复", {
                            runCatching { restoreLauncher.launch(arrayOf("*/*")) }.onFailure { backupMessage = "无法打开文件选择器" }
                        }, Modifier.height(42.dp), primary = false, enabled = busy == null)
                        ParkButton("旧版", { LeeparkLegacyBridge.openLegacy(context) }, Modifier.height(42.dp), primary = false)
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
                                ParkTextButton("恢复", { restoreFile(file) }, enabled = busy == null)
                            }
                        }
                    }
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
    var deleteResource by remember { mutableStateOf<uniffi.park_ffi.TavernEntry?>(null) }
    var deleteSessionTarget by remember { mutableStateOf<ParkDb.TavernSessionRow?>(null) }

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

    fun openEditor(uid: String?, kind: String, title: String) {
        if (busy) return
        busy = true; statusMessage = null; editError = null
        scope.launch {
            try {
                val editor = withContext(Dispatchers.IO) {
                    runtime.store.tavernEditor(uid, kind, false)
                }
                editing = TavernEditTarget(uid, kind, editor.key, title, editor.content, editor.recovered)
                editText = runCatching { JSONObject(editor.content).toString(2) }.getOrDefault(editor.content)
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
        scope.launch {
            try {
                val row = withContext(Dispatchers.IO) {
                    val chat = runtime.store.createTavernChat(entry.id, false)
                    val doc = try { chat.document() } finally { runCatching { chat.close() } }
                    val obj = runCatching { JSONObject(doc) }.getOrDefault(JSONObject())
                    val id = obj.optString("id")
                    require(id.isNotBlank()) { "新会话缺少 id" }
                    ParkDb.TavernSessionRow(
                        id = id,
                        resourceUid = entry.id,
                        title = obj.optString("title").ifBlank { entry.title },
                        dataJson = obj.toString(),
                        updatedAt = obj.optLong("updatedAt", System.currentTimeMillis()),
                    )
                }
                activeSession = row
                reload++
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

    val current = activeSession
    if (current != null) {
        TavernChatView(runtime, db, prefs, current, onBack = {
            activeSession = null
            reload++
        })
        return
    }

    ParkPage("酒馆", onBack = onBack, actions = {
        ParkTextButton("旧版", { LeeparkLegacyBridge.openLegacy(context) })
    }) {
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
                            ParkButton("新建角色卡", { openEditor(null, "character", "新角色卡") }, Modifier.height(40.dp))
                            ParkButton("新建世界书", { openEditor(null, "lorebook", "新世界书") }, Modifier.height(40.dp), primary = false)
                            ParkButton("导入文件", {
                                importLauncher.launch(arrayOf("application/json", "image/png", "text/plain", "application/octet-stream"))
                            }, Modifier.height(40.dp), enabled = !busy, primary = false)
                        }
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
                                ParkTextButton("编辑", { openEditor(res.id, res.kind, res.title) }, enabled = !busy)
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
        editing?.let { target ->
            ParkBottomSheet(true, { if (!saving) { editing = null; editText = ""; editError = null } }, title = "编辑${if (target.kind == "lorebook") "世界书" else "角色卡"}：${target.title}") {
                Column(Modifier.verticalScroll(rememberScrollState())) {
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
                    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
    }

    deleteResource?.let { entry ->
        ParkDialog(
            title = "删除已保存的资源？",
            message = "将删除「${entry.title}」（${entry.kind}）。使用此资源的会话需先删除，否则会提示冲突。",
            confirm = "删除",
            onConfirm = {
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
            },
            onDismiss = { deleteResource = null },
        )
    }
    deleteSessionTarget?.let { row ->
        ParkDialog(
            title = "删除会话？",
            message = "将删除会话「${row.title}」及其消息记录，不会删除角色卡/世界书资源。",
            confirm = "删除",
            onConfirm = {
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
            },
            onDismiss = { deleteSessionTarget = null },
        )
    }
}

private data class TavernEditTarget(
    val uid: String?,
    val kind: String,
    val key: String,
    val title: String,
    val initialContent: String,
    val recovered: Boolean,
)

@Composable
private fun TavernChatView(
    runtime: LeeParkRuntime,
    db: ParkDb,
    prefs: ParkPrefs,
    session: ParkDb.TavernSessionRow,
    onBack: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val baseJson = remember(session.id) { runCatching { JSONObject(session.dataJson) }.getOrDefault(JSONObject()) }
    val messages = remember(session.id) { androidx.compose.runtime.mutableStateListOf<JSONObject>() }
    LaunchedEffect(session.id) {
        messages.clear()
        val arr = baseJson.optJSONArray("messages") ?: JSONArray()
        for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { messages.add(JSONObject(it.toString())) }
    }
    var input by remember { mutableStateOf("") }
    var generating by remember { mutableStateOf(false) }
    var streaming by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf<String?>(null) }
    var configOpen by remember { mutableStateOf(false) }
    var cfgBase by remember { mutableStateOf("") }
    var cfgModel by remember { mutableStateOf("") }
    var cfgKey by remember { mutableStateOf("") }
    var cfgTemp by remember { mutableStateOf("0.7") }
    var cfgMax by remember { mutableStateOf("4096") }
    var cfgPrompt by remember { mutableStateOf("") }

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

    fun persist(messagesSnapshot: List<JSONObject>) {
        val next = JSONObject(baseJson.toString())
        val arr = JSONArray()
        messagesSnapshot.forEach { arr.put(JSONObject(it.toString())) }
        next.put("messages", arr)
        next.put("updatedAt", System.currentTimeMillis())
        baseJson.put("messages", JSONArray(arr.toString()))
        baseJson.put("updatedAt", next.optLong("updatedAt"))
        db.updateTavernSession(session.id, next.toString())
    }

    fun send() {
        val text = input.trim()
        if (text.isEmpty() || generating) return
        val api = TavernNativeConfig.read(context)
        if (api == null || api.baseUrl.isBlank() || api.model.isBlank() || api.apiKey.isBlank()) {
            notice = if (api == null || api.baseUrl.isBlank() || api.model.isBlank())
                "请先配置酒馆 API（Base URL / 模型 / API Key）" else "缺少 API Key（旧版密钥无法解密，请在本页重新输入）"
            openConfig()
            return
        }
        val userMsg = JSONObject().put("role", "user").put("content", text)
        // 先把用户消息入库，避免离开会话时丢失输入。
        val snapshotForUser = messages.toList() + userMsg
        scope.launch {
            withContext(Dispatchers.IO) { persist(snapshotForUser) }
        }
        messages.add(userMsg)
        input = ""
        generating = true
        streaming = ""
        notice = null
        scope.launch {
            val request = Request()
            val channel = Channel<String>(Channel.UNLIMITED)
            val watcher = launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
                try { kotlinx.coroutines.awaitCancellation() } finally { runCatching { request.cancel() } }
            }
            val consumer = launch { for (delta in channel) streaming += delta }
            try {
                val payload = JSONArray()
                if (api.systemPrompt.isNotBlank()) {
                    payload.put(JSONObject().put("role", "system").put("content", api.systemPrompt))
                }
                messages.forEach { m ->
                    val role = m.optString("role").takeIf { it in setOf("system", "user", "assistant") } ?: "user"
                    payload.put(JSONObject().put("role", role).put("content", m.optString("content")))
                }
                withContext(Dispatchers.IO) {
                    runtime.source.generateTavern(
                        api.baseUrl, api.model, api.apiKey, payload.toString(),
                        api.temperature.coerceIn(0.0, 2.0), api.maxTokens.coerceIn(1, 32768).toUInt(),
                        request,
                        object : uniffi.park_ffi.TavernOutput {
                            override fun delta(text: String) { channel.trySend(text) }
                        },
                    )
                }
            } catch (cancel: CancellationException) {
                channel.close()
                consumer.cancel()
                watcher.cancel()
                runCatching { request.close() }
                generating = false
                streaming = ""
                throw cancel
            } catch (t: Throwable) {
                notice = "生成失败：${sourceErrorText(t)}"
            } finally {
                channel.close()
                watcher.cancel()
                runCatching { request.close() }
            }
            consumer.join()
            val reply = streaming.trim()
            if (reply.isNotEmpty()) {
                messages.add(JSONObject().put("role", "assistant").put("content", reply))
            } else if (notice == null) {
                notice = "模型没有返回内容"
            }
            val snapshot = messages.toList()
            withContext(Dispatchers.IO) {
                runCatching { persist(snapshot) }.onFailure { notice = "保存会话失败" }
            }
            generating = false
            streaming = ""
        }
    }

    ParkPage(
        session.title,
        onBack = onBack,
        actions = {
            ParkTextButton("配置", { openConfig() })
            ParkTextButton("旧版", { LeeparkLegacyBridge.openLegacy(context) })
        },
    ) {
        Column(Modifier.fillMaxSize().navigationBarsPadding().imePadding()) {
            notice?.let {
                Text(
                    it,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
                        .clip(RoundedCornerShape(10.dp)).background(colors.secondaryContainer).padding(8.dp),
                    color = colors.onSecondaryContainer,
                    style = MiuixTheme.textStyles.footnote1,
                )
            }
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (messages.isEmpty() && !generating) item("empty") {
                    Text(
                        "还没有消息。输入内容后通过 Rust generateTavern 流式生成；回复会追加到会话 messages 并写回 tavern_sessions。",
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
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start,
                    ) {
                        Box(
                            Modifier.fillMaxWidth(0.84f).clip(RoundedCornerShape(14.dp))
                                .background(if (isUser) colors.primary else colors.surfaceContainer)
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                        ) {
                            Text(
                                content,
                                color = if (isUser) colors.onPrimary else colors.onSurface,
                                style = MiuixTheme.textStyles.body2,
                            )
                        }
                    }
                }
                if (generating) item("streaming") {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
                        Box(
                            Modifier.fillMaxWidth(0.84f).clip(RoundedCornerShape(14.dp))
                                .background(colors.surfaceContainer).padding(horizontal = 12.dp, vertical = 8.dp),
                        ) {
                            Text(
                                streaming.ifBlank { "正在生成…" },
                                color = colors.onSurface,
                                style = MiuixTheme.textStyles.body2,
                            )
                        }
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ParkTextField(
                    input, { input = it },
                    modifier = Modifier.weight(1f), label = "输入消息", enabled = !generating,
                )
                Spacer(Modifier.width(8.dp))
                ParkButton(
                    if (generating) "生成中…" else "发送",
                    { send() },
                    Modifier.height(48.dp),
                    enabled = !generating && input.isNotBlank(),
                )
            }
        }
        if (configOpen) {
            ParkBottomSheet(true, { configOpen = false }, title = "酒馆 API 配置") {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        "支持 OpenAI 兼容 /chat/completions 兼容接口（Base URL 需为 http(s) 域名，例如 https://api.example.com/v1）。配置保存在原生文件，密钥写入原生加密存储；不会修改旧版 tavern_api.json 与旧 secretRef。",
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
                    ParkTextField(cfgPrompt, { cfgPrompt = it }, Modifier.padding(top = 6.dp), label = "系统提示词（可留空）", singleLine = false, maxLines = 5)
                    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ParkButton("保存", {
                            val base = cfgBase.trim().trimEnd('/')
                            val okBase = base.startsWith("https://") || base.startsWith("http://localhost") || base.startsWith("http://127.0.0.1")
                            if (base.isBlank() || cfgModel.isBlank() || !okBase) {
                                notice = "请填写有效的 Base URL（https）与模型名"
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

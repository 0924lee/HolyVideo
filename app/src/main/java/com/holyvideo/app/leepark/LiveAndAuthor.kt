package com.holyvideo.app.leepark

import android.content.Context
import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File
import org.json.JSONObject
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import uniffi.park_ffi.BrowseMethod
import uniffi.park_ffi.ChatMessage
import uniffi.park_ffi.LiveChatOutput
import uniffi.park_ffi.Request
import uniffi.park_ffi.SourceFailure

/**
 * 直播聊天滚动 overlay：对照旧 LeePark `live_chat_overlay.dart`（DanmakuScheduler 渲染）
 * 与上游 `LiveChat.kt`（接 Rust `listenLiveChat`）。消息经 DanmakuScheduler 排轨、
 * 以 Canvas 每帧推进绘制；支持连接重试、区域（顶部四分之一/上半屏/下半屏/全屏）与开关。
 */
@Composable
fun LiveChatOverlayView(
    runtime: LeeParkRuntime,
    source: String,
    workId: String,
    area: String,
    visible: Boolean,
    modifier: Modifier = Modifier,
) {
    if (!visible) return
    val lifecycleOwner = LocalLifecycleOwner.current
    val density = LocalDensity.current
    var resumed by remember {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, _ ->
            resumed = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val scheduler = remember(source, workId) { DanmakuScheduler() }
    val textSizePx = with(density) { 15.sp.toPx() }
    val rowHeightPx = textSizePx * 1.5f
    val paint = remember(textSizePx) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textSize = textSizePx
            setShadowLayer(3f, 1f, 1f, android.graphics.Color.BLACK)
        }
    }
    var connected by remember(source, workId) { mutableStateOf(false) }
    var failed by remember(source, workId) { mutableStateOf(false) }
    var retry by remember(source, workId) { mutableIntStateOf(0) }
    var frame by remember(source, workId) { mutableIntStateOf(0) }

    val fraction = when (area) {
        "topQuarter" -> 0.25f
        "full" -> 1f
        else -> 0.5f
    }

    BoxWithConstraints(modifier.clipToBounds()) {
        val widthPx = with(density) { maxWidth.toPx() }
        val heightPx = with(density) { maxHeight.toPx() }
        val bandHeightPx = minOf(heightPx, maxOf(rowHeightPx, heightPx * fraction))
        val bandHeightDp = with(density) { bandHeightPx.toDp() }

        SideEffect {
            scheduler.configure(widthPx, bandHeightPx, rowHeightPx)
        }

        LaunchedEffect(source, workId, retry, resumed, widthPx, bandHeightPx) {
            if (!resumed) return@LaunchedEffect
            scheduler.clear(forget = false)
            connected = false
            failed = false
            val retryDelays = listOf(0L, 1_000L, 3_000L, 7_000L)
            for (waitMs in retryDelays) {
                if (!isActive) break
                if (waitMs > 0) delay(waitMs)
                connected = false
                failed = false
                val events = Channel<Any>(32)
                val consumer = launch {
                    for (event in events) {
                        when (event) {
                            Connected -> connected = true
                            is Messages -> {
                                connected = true
                                for (row in event.rows) {
                                    val raw = row.text.replace('\n', ' ').replace('\r', ' ').trim()
                                    if (raw.isEmpty()) continue
                                    val author = row.author.trim()
                                    val text = if (author.isEmpty()) raw else "$author · $raw"
                                    val entry = DanmakuEntry(row.id, text, paint.measureText(text), author)
                                    scheduler.add(entry)
                                }
                            }
                            else -> Unit
                        }
                    }
                }
                val request = Request()
                try {
                    val watcher = launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
                        try {
                            kotlinx.coroutines.awaitCancellation()
                        } finally {
                            runCatching { request.cancel() }
                        }
                    }
                    try {
                        withContext(Dispatchers.IO) {
                            runtime.source.listenLiveChat(
                                source, workId, request,
                                object : LiveChatOutput {
                                    override fun connected() {
                                        events.trySend(Connected)
                                    }

                                    override fun messages(rows: List<ChatMessage>) {
                                        if (events.trySend(Messages(rows)).isFailure) request.cancel()
                                    }
                                },
                            )
                        }
                    } finally {
                        watcher.cancel()
                    }
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Throwable) {
                    failed = true
                } finally {
                    runCatching { request.close() }
                    events.close()
                    consumer.cancel()
                }
                if (connected) break
                if (!isActive) break
            }
            if (!connected) failed = true
        }

        LaunchedEffect(source, workId, resumed, widthPx, bandHeightPx) {
            if (!resumed) return@LaunchedEffect
            var lastNanos = 0L
            while (isActive) {
                if (!scheduler.hasWork) {
                    lastNanos = 0L
                    delay(40)
                    continue
                }
                withFrameNanos { now ->
                    if (lastNanos != 0L) scheduler.advance(now - lastNanos)
                    lastNanos = now
                    frame++
                }
            }
        }

        Canvas(
            Modifier
                .fillMaxWidth()
                .height(bandHeightDp)
                .align(if (area == "bottomHalf") Alignment.BottomStart else Alignment.TopStart)
                .clipToBounds(),
        ) {
            val tick = frame
            if (tick < 0) return@Canvas
            val canvas = drawContext.canvas.nativeCanvas
            for (flight in scheduler.active) {
                val baseline = (flight.lane + 1) * rowHeightPx - paint.descent()
                canvas.drawText(flight.entry.text, flight.x, baseline, paint)
            }
        }
        if (!connected && failed) {
            Text(
                "重试弹幕",
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 10.dp, bottom = 6.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.Black.copy(alpha = 0.45f))
                    .clickable { retry++ }
                    .padding(horizontal = 8.dp, vertical = 3.dp),
                color = Color.White,
                style = MiuixTheme.textStyles.footnote2,
            )
        } else if (!connected) {
            Text(
                "弹幕连接中…",
                modifier = Modifier.align(Alignment.BottomStart).padding(start = 10.dp, bottom = 6.dp),
                color = Color.White.copy(alpha = 0.8f),
                style = MiuixTheme.textStyles.footnote2,
            )
        }
    }
}

private data object Connected
private data class Messages(val rows: List<ChatMessage>)

/** 作者播单页：经 Rust SEARCH_LINK（作者/播单页链接）或 SEARCH 收集视频，保存并支持继续播放。 */
@Composable
fun AuthorPlaylistScreen(
    runtime: LeeParkRuntime,
    prefs: ParkPrefs,
    work: ParkWork,
    authorUrlHint: String?,
    authorHint: String?,
    onBack: () -> Unit,
    onOpenWork: (ParkWork) -> Unit,
    onPush: (ParkScreen) -> Unit = {},
) {
    val colors = MiuixTheme.colorScheme
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val info = remember(work.source, work.id, authorUrlHint, authorHint) {
        deriveAuthorInfo(work, authorUrlHint, authorHint)
    }
    val key = AuthorPlaylistData.storeKey(work.source, info.first ?: "", info.second ?: "")
    var data by remember(work.source, work.id) {
        mutableStateOf(AuthorPlaylistStore.read(AuthorPlaylistStore.load(FileStore.authorFile(context)), key))
    }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var progress by remember { mutableIntStateOf(data?.items?.size ?: 0) }
    var blockSettings by remember { mutableStateOf(JSONObject()) }
    var blockReload by remember { mutableIntStateOf(0) }
    LaunchedEffect(blockReload) {
        blockSettings = withContext(Dispatchers.IO) { ParkBlocklist.readSettings(context) }
    }
    val visibleData = remember(data, blockSettings) {
        data?.let { AuthorPlaylistVisibleLogic.visible(blockSettings, it) }
    }

    fun persist(update: (AuthorPlaylistData) -> AuthorPlaylistData) {
        val current = data ?: return
        val next = update(current)
        data = next
        AuthorPlaylistStore.refresh(context, next) { root -> upsertData(root, next) }
    }

    fun collect() {
        if (loading) return
        val author = info.second.orEmpty()
        val url = info.first.orEmpty()
        if (url.isBlank() && author.isBlank()) {
            error = "作品信息里没有作者或作者页链接，无法收集播单"
            return
        }
        loading = true; error = null; progress = 0
        scope.launch {
            try {
                val collected = LinkedHashMap<String, ParkWork>()
                withContext(Dispatchers.IO) {
                    if (url.isNotBlank()) {
                        var page = 1
                        var cursor: String? = null
                        var guard = 0
                        while (guard++ < 30) {
                            val option = JSONObject().apply {
                                put("page", page)
                                put("cursor", cursor ?: JSONObject.NULL)
                                put("options", JSONObject())
                                put("common", JSONObject())
                            }
                            val result = runtime.browse(
                                work.source, BrowseMethod.SEARCH_LINK,
                                JSONArray().put(url).put(option).toString(),
                            )
                            val content = result.content.orEmpty()
                            parseBrowseItems(work.source, content).forEach { collected.putIfAbsent(it.id, it) }
                            withContext(Dispatchers.Main) { progress = collected.size }
                            val root = runCatching { JSONObject(content) }.getOrNull() ?: break
                            val next = root.optString("cursor").takeIf { it.isNotBlank() && !root.isNull("cursor") }
                            val hasNext = root.optBoolean("hasNext", false)
                            if (!hasNext || next == null || next == cursor) break
                            cursor = next
                            page++
                        }
                    } else {
                        var page = 1
                        var cursor: String? = null
                        var guard = 0
                        while (guard++ < 3) {
                            val option = JSONObject().apply {
                                put("page", page)
                                put("cursor", cursor ?: JSONObject.NULL)
                                put("options", JSONObject())
                                put("common", JSONObject())
                                put("keyword", author)
                                put("filters", JSONObject())
                            }
                            val result = runtime.browse(
                                work.source, BrowseMethod.SEARCH,
                                JSONArray().put(option).toString(),
                            )
                            val content = result.content.orEmpty()
                            parseBrowseItems(work.source, content).forEach { collected.putIfAbsent(it.id, it) }
                            withContext(Dispatchers.Main) { progress = collected.size }
                            val root = runCatching { JSONObject(content) }.getOrNull() ?: break
                            val next = root.optString("cursor").takeIf { it.isNotBlank() && !root.isNull("cursor") }
                            val hasNext = root.optBoolean("hasNext", false)
                            if (!hasNext || next == null || next == cursor) break
                            cursor = next
                            page++
                        }
                    }
                }
                val items = collected.values.take(500)
                if (items.isEmpty()) {
                    error = "没有收集到作者视频"
                } else {
                    val previous = data?.currentIndex?.coerceIn(0, items.lastIndex) ?: 0
                    val next = AuthorPlaylistData(
                        source = work.source, url = url, author = author.ifBlank { "作者" },
                        items = items, currentIndex = previous, updatedAt = System.currentTimeMillis(),
                    )
                    data = next
                    withContext(Dispatchers.IO) {
                        val file = FileStore.authorFile(context)
                        val root = AuthorPlaylistStore.load(file)
                        AuthorPlaylistStore.save(file, AuthorPlaylistStore.upsert(root, next))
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
    }

    LaunchedEffect(work.source, work.id) {
        if (data == null && info.first != null) collect()
    }

    ParkPage(
        title = "作者播单",
        onBack = onBack,
        actions = { ParkTextButton("刷新", { collect() }, enabled = !loading) },
    ) {
        Column(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)) {
                Text(
                    info.second?.takeIf { it.isNotBlank() } ?: "作者视频",
                    color = colors.onSurface,
                    style = MiuixTheme.textStyles.title3,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    buildString {
                        append("来源 ${work.source}")
                        if (info.first != null) append(" · 已关联作者页")
                        else if (info.second != null) append(" · 按作者名搜索")
                        if (data != null) {
                            append(" · 已收集 ${data!!.items.size} 条")
                            val vis = visibleData?.items?.size ?: 0
                            if (vis != data!!.items.size) append("（屏蔽后 $vis 条）")
                            append(" · 队列自动续播")
                        } else if (progress > 0) append(" · 已找到 $progress 条")
                        if (prefs.incognito) append(" · 无痕（不记录进度与当前项）")
                    },
                    modifier = Modifier.padding(top = 4.dp),
                    color = colors.onSurfaceVariantSummary,
                    style = MiuixTheme.textStyles.footnote1,
                )
                if (loading) {
                    Text(
                        "正在收集作者视频…（支持分页链接，最多 30 页）",
                        modifier = Modifier.padding(top = 6.dp),
                        color = colors.primary,
                        style = MiuixTheme.textStyles.footnote1,
                    )
                }
                error?.let {
                    Text(it, modifier = Modifier.padding(top = 6.dp), color = colors.error, style = MiuixTheme.textStyles.footnote1)
                }
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val saved = visibleData
                    if (saved != null && saved.items.isNotEmpty()) {
                        val idx = saved.currentIndex.coerceIn(0, saved.items.lastIndex)
                        val current = saved.items[idx]
                        ParkButton("继续播放", {
                            if (!prefs.incognito) {
                                val fullIndex = data?.items?.indexOfFirst { it.id == current.id }?.takeIf { it >= 0 } ?: 0
                                persist { it.copy(currentIndex = fullIndex, updatedAt = System.currentTimeMillis()) }
                            }
                            onPush(ParkScreen.Video(
                                current, playlist = saved.items, playlistIndex = idx,
                                incognito = prefs.incognito,
                            ))
                        }, Modifier.height(42.dp))
                        ParkTextButton(if (prefs.incognito) "无痕播放：开" else "无痕播放：关", {
                            prefs.changeIncognito(!prefs.incognito)
                        })
                    }
                    ParkButton("重新收集", { collect() }, Modifier.height(42.dp), primary = false, enabled = !loading)
                    ParkButton("刷新屏蔽", { blockReload++ }, Modifier.height(42.dp), primary = false)
                    ParkButton("全部播单", { onPush(ParkScreen.AuthorPlaylists) }, Modifier.height(42.dp), primary = false)
                }
            }
            val saved = visibleData
            when {
                saved == null && loading -> ParkLoading("正在加载作者播单…")
                saved == null && data != null -> ParkEmpty("播单内容已全部被屏蔽规则隐藏")
                saved == null -> ParkEmpty(error ?: "还没有收集到作者视频")
                saved.items.isEmpty() -> ParkEmpty("播单为空")
                else -> LazyColumn(
                    Modifier.fillMaxSize().navigationBarsPadding(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(saved.items, key = { it.id }) { item ->
                        val index = saved.items.indexOfFirst { it.id == item.id }
                        ParkCard(onClick = {
                            if (!prefs.incognito) {
                                val fullIndex = data?.items?.indexOfFirst { it.id == item.id }?.takeIf { it >= 0 } ?: 0
                                persist {
                                    it.copy(currentIndex = fullIndex, updatedAt = System.currentTimeMillis())
                                }
                            }
                            onPush(ParkScreen.Video(
                                item, playlist = saved.items, playlistIndex = index.coerceAtLeast(0),
                                incognito = prefs.incognito,
                            ))
                        }) {
                            Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                ParkCover(item.cover, Modifier.size(width = 54.dp, height = 72.dp).clip(RoundedCornerShape(10.dp)), item.title)
                                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                    Text(
                                        item.title,
                                        color = colors.onSurface,
                                        style = MiuixTheme.textStyles.body2,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        "第 ${index + 1} 条" + if (index == saved.currentIndex) " · 上次看到这里" else "",
                                        modifier = Modifier.padding(top = 3.dp),
                                        color = if (index == saved.currentIndex) colors.primary else colors.onSurfaceVariantSummary,
                                        style = MiuixTheme.textStyles.footnote1,
                                    )
                                }
                                ParkIcon("play", colors.primary, Modifier.size(20.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun upsertData(root: JSONObject, data: AuthorPlaylistData): AuthorPlaylistData {
    AuthorPlaylistStore.upsert(root, data)
    return data
}

private fun deriveAuthorInfo(work: ParkWork, urlHint: String?, authorHint: String?): Pair<String?, String?> {
    val obj = runCatching { JSONObject(work.rawJson) }.getOrDefault(JSONObject())
    fun http(value: String?): String? = value?.trim()?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
    val author = authorHint?.takeIf { it.isNotBlank() }
        ?: obj.optString("author").takeIf { it.isNotBlank() && it != "null" }
        ?: obj.optJSONArray("authors")?.optString(0)?.takeIf { it.isNotBlank() }
        ?: obj.optString("uploader").takeIf { it.isNotBlank() && it != "null" }
        ?: obj.optJSONObject("author")?.optString("name")?.takeIf { it.isNotBlank() }
    val url = http(urlHint)
        ?: listOf("authorUrl", "playlistUrl", "seriesUrl", "authorLink", "uploaderUrl", "authorPage")
            .mapNotNull { http(obj.optString(it)) }.firstOrNull()
        ?: obj.optJSONObject("author")?.let { a ->
            listOf("url", "link", "href", "page").mapNotNull { http(a.optString(it)) }.firstOrNull()
        }
    return url to author
}

object FileStore {
    fun authorFile(context: Context) = java.io.File(File(context.filesDir, "park"), AuthorPlaylistStore.FILE_NAME)
}

/** 评论区（Rust `browse COMMENTS`），对照旧 Dart / 上游 DetailComments.kt 的数据结构与分页。 */
@Composable
fun CommentsScreen(
    runtime: LeeParkRuntime,
    prefs: ParkPrefs,
    work: ParkWork,
    onBack: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var rows by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var sorts by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var sort by remember { mutableStateOf("default") }
    var page by remember { mutableIntStateOf(0) }
    var cursor by remember { mutableStateOf<String?>(null) }
    var hasNext by remember { mutableStateOf(true) }
    var total by remember { mutableStateOf<Int?>(null) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var webOpen by remember { mutableStateOf(false) }
    var replyRoot by remember { mutableStateOf<JSONObject?>(null) }
    var replyRows by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var replyPage by remember { mutableIntStateOf(0) }
    var replyCursor by remember { mutableStateOf<String?>(null) }
    var replyHasNext by remember { mutableStateOf(false) }
    var replyLoading by remember { mutableStateOf(false) }
    var replyError by remember { mutableStateOf<String?>(null) }
    var translateComments by remember { mutableStateOf(false) }
    val translations = remember { androidx.compose.runtime.mutableStateMapOf<String, String>() }
    var translatingComments by remember { mutableStateOf(false) }
    var translationError by remember { mutableStateOf<String?>(null) }
    var translationAttempt by remember { mutableIntStateOf(0) }
    val replySeen = remember { mutableSetOf<String>() }
    val seen = remember { mutableSetOf<String>() }
    val siteUrl = remember(work.rawJson) {
        runCatching { JSONObject(work.rawJson) }.getOrDefault(JSONObject()).let { obj ->
            obj.optString("url").ifBlank { obj.optString("webUrl").ifBlank { obj.optString("link").ifBlank { obj.optString("detailUrl") } } }
        }
    }

    suspend fun load(reset: Boolean) {
        if (loading) return
        if (!reset && (!hasNext || loading)) return
        if (reset) {
            rows = emptyList(); page = 0; cursor = null; hasNext = true; seen.clear(); total = null
        }
        loading = true; error = null
        try {
            val url = runCatching { JSONObject(work.rawJson).optString("url") }.getOrDefault("")
            val result = withContext(Dispatchers.IO) {
                val options = JSONObject().apply {
                    put("page", page + 1)
                    put("cursor", cursor ?: JSONObject.NULL)
                    put("sort", sort)
                    put("parentId", JSONObject.NULL)
                    put("context", JSONObject().put("url", url))
                }
                runtime.browse(
                    work.source, BrowseMethod.COMMENTS,
                    JSONArray().put(work.id).put(options).toString(),
                )
            }
            val obj = JSONObject(result.content.orEmpty())
            if (obj.optBoolean("reset", false)) {
                rows = emptyList(); seen.clear(); cursor = null
            }
            val items = obj.optJSONArray("items") ?: JSONArray()
            val added = ArrayList<JSONObject>()
            for (i in 0 until items.length()) {
                val row = items.optJSONObject(i) ?: continue
                val id = row.optString("id").ifBlank { "row-$i-${row.toString().hashCode()}" }
                if (seen.add(id)) added.add(row)
            }
            rows = rows + added
            val sortArray = obj.optJSONArray("sorts")
            if (sortArray != null && sortArray.length() > 0) {
                val parsed = ArrayList<Pair<String, String>>()
                for (i in 0 until sortArray.length()) {
                    val item = sortArray.optJSONObject(i) ?: continue
                    val value = item.optString("value").ifBlank { item.optString("key") }
                    if (value.isNotBlank()) parsed.add(value to item.optString("label").ifBlank { value })
                }
                sorts = parsed
            }
            if (obj.has("total") && !obj.isNull("total")) total = obj.optInt("total")
            page = obj.optInt("page", page + 1)
            cursor = obj.optString("cursor").takeIf { it.isNotBlank() && !obj.isNull("cursor") }
            hasNext = obj.optBoolean("hasNext", false) && cursor != null
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (t: Throwable) {
            error = sourceErrorText(t)
        } finally {
            loading = false
        }
    }

    suspend fun loadReplies(root: JSONObject, reset: Boolean) {
        if (replyLoading) return
        if (!reset && !replyHasNext) return
        if (reset) {
            replyRows = emptyList(); replyPage = 0; replyCursor = null; replyHasNext = true; replySeen.clear()
        }
        replyLoading = true; replyError = null
        try {
            val rootId = root.optString("id")
            val url = runCatching { JSONObject(work.rawJson).optString("url") }.getOrDefault("")
            val result = withContext(Dispatchers.IO) {
                val options = JSONObject().apply {
                    put("page", replyPage + 1)
                    put("cursor", replyCursor ?: JSONObject.NULL)
                    put("sort", sort)
                    put("parentId", rootId)
                    put("context", JSONObject().put("url", url))
                }
                runtime.browse(work.source, BrowseMethod.COMMENTS, JSONArray().put(work.id).put(options).toString())
            }
            val obj = JSONObject(result.content.orEmpty())
            if (obj.optBoolean("reset", false)) { replyRows = emptyList(); replySeen.clear(); replyPage = 0; replyCursor = null }
            val items = obj.optJSONArray("items") ?: JSONArray()
            val added = ArrayList<JSONObject>()
            for (i in 0 until items.length()) {
                val row = items.optJSONObject(i) ?: continue
                val id = row.optString("id").ifBlank { "reply-$i-${row.toString().hashCode()}" }
                if (replySeen.add(id)) added.add(row)
            }
            replyRows = replyRows + added
            replyPage = obj.optInt("page", replyPage + 1)
            replyCursor = obj.optString("cursor").takeIf { it.isNotBlank() && !obj.isNull("cursor") }
            replyHasNext = obj.optBoolean("hasNext", false) && replyCursor != null
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (t: Throwable) {
            replyError = sourceErrorText(t)
        } finally {
            replyLoading = false
        }
    }

    fun openReplies(root: JSONObject) {
        replyRoot = root
        replyError = null
        scope.launch { loadReplies(root, true) }
    }

    LaunchedEffect(work.source, work.id, sort) { load(true) }

    // 评论翻译：可翻译当前已加载评论及嵌套回复；写入本页缓存（不持久化），失败可重试。
    LaunchedEffect(translateComments, rows, replyRows, prefs.novelTranslateLocale, translationAttempt) {
        if (!translateComments) {
            translatingComments = false
            return@LaunchedEffect
        }
        translationError = null
        val all = ArrayList<Pair<String, JSONObject>>()
        fun collect(list: List<JSONObject>) {
            for (row in list) {
                val key = commentKey(row)
                if (key.isNotBlank()) all.add(key to row)
                row.optJSONArray("replies")?.let { arr ->
                    collect((0 until arr.length()).mapNotNull { arr.optJSONObject(it) })
                }
            }
        }
        collect(rows); collect(replyRows)
        val pending = all.filter { (key, row) -> commentBodyText(row).first.isNotBlank() && translations[key] == null }
        if (pending.isEmpty()) {
            translatingComments = false
            return@LaunchedEffect
        }
        translatingComments = true
        try {
            val locale = prefs.novelTranslateLocale
            for ((key, row) in pending) {
                val text = commentBodyText(row).first
                if (text.isBlank()) continue
                try {
                    val translated = ParkTranslate.translateLong(runtime, text, locale)
                    translations[key] = translated
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (t: Throwable) {
                    translationError = "评论翻译失败：${t.message ?: sourceErrorText(t)}"
                    break
                }
            }
        } finally {
            translatingComments = false
        }
    }

    if (webOpen && siteUrl.isNotBlank()) {
        SiteDocumentContent(
            runtime = runtime,
            source = work.source,
            address = siteUrl,
            login = false,
            title = "原站评论页",
            onBack = { webOpen = false },
        )
        return
    }

    ParkPage(
        "评论",
        onBack = onBack,
        actions = {
            ParkTextButton("原站评论", {
                if (siteUrl.isNotBlank()) {
                    webOpen = true
                } else {
                    android.widget.Toast.makeText(context, "该作品没有原站链接，无法打开发表/点赞页面（插件也未提供评论写入接口）", android.widget.Toast.LENGTH_LONG).show()
                }
            })
            ParkTextButton(
                when {
                    translatingComments -> "翻译中…"
                    translateComments -> "关闭翻译"
                    else -> "翻译评论"
                },
                {
                    translateComments = !translateComments
                    translationError = null
                },
                enabled = !translatingComments,
            )
        },
    ) {
        Column(Modifier.fillMaxSize()) {
            if (translateComments && translationError != null) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "$translationError（目标语言 ${translationLocaleLabels[prefs.novelTranslateLocale] ?: prefs.novelTranslateLocale}）",
                        modifier = Modifier.weight(1f),
                        color = colors.error, style = MiuixTheme.textStyles.footnote1,
                    )
                    ParkTextButton("重试", { translationAttempt++ })
                }
            }
            if (sorts.size > 1) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    sorts.take(6).forEach { (value, label) ->
                        ParkChip(label, sort == value) {
                            if (sort != value) { sort = value; scope.launch { load(true) } }
                        }
                    }
                }
            }
            Text(
                buildString {
                    append("来源 ${work.source}")
                    total?.let { append(" · 共 $it 条评论") }
                    if (rows.isNotEmpty()) append(" · 已加载 ${rows.size} 条")
                },
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
                color = colors.onSurfaceVariantSummary,
                style = MiuixTheme.textStyles.footnote1,
            )
            when {
                loading && rows.isEmpty() -> ParkLoading("正在加载评论…")
                error != null && rows.isEmpty() -> ParkError(error ?: "", onRetry = { scope.launch { load(true) } })
                rows.isEmpty() -> ParkEmpty("还没有评论")
                else -> LazyColumn(
                    Modifier.fillMaxSize().navigationBarsPadding(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(rows.size, key = { rows[it].optString("id").ifBlank { "comment-$it" } }) { index ->
                        val row = rows[index]
                        CommentRow(
                            row,
                            translations = translations,
                            translateEnabled = translateComments,
                            translating = translatingComments,
                            onOpenReplies = { openReplies(row) },
                        )
                    }
                    if (error != null) item("error") {
                        Text(error ?: "", modifier = Modifier.fillMaxWidth().padding(10.dp), color = colors.error, style = MiuixTheme.textStyles.footnote1)
                    }
                    item("more") {
                        Box(Modifier.fillMaxWidth().padding(8.dp), contentAlignment = Alignment.Center) {
                            if (hasNext) ParkButton(
                                if (loading) "加载中…" else "加载更多评论",
                                { scope.launch { load(false) } },
                                Modifier.width(170.dp), enabled = !loading, primary = false,
                            ) else Text("没有更多评论", color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1)
                        }
                    }
                }
            }
        }
        val replySheetRoot = replyRoot
        ParkBottomSheet(replySheetRoot != null, { replyRoot = null }, title = "评论回复") {
            if (replySheetRoot != null) {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                    CommentRow(
                        replySheetRoot,
                        translations = translations,
                        translateEnabled = translateComments,
                        translating = translatingComments,
                        onOpenReplies = { openReplies(replySheetRoot) },
                    )
                    replyError?.let {
                        Text(it, modifier = Modifier.padding(top = 6.dp), color = colors.error, style = MiuixTheme.textStyles.footnote1)
                    }
                    if (replyLoading && replyRows.isEmpty()) {
                        Text("正在加载回复…", modifier = Modifier.padding(top = 8.dp), color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1)
                    }
                    replyRows.forEach { child ->
                        Box(Modifier.padding(top = 6.dp)) {
                            CommentRow(
                                child,
                                translations = translations,
                                translateEnabled = translateComments,
                                translating = translatingComments,
                                onOpenReplies = { openReplies(child) },
                            )
                        }
                    }
                    if (!replyLoading && replyRows.isEmpty() && replyError == null) {
                        Text("暂无可见回复（部分站点需要登录后由原站网页查看）", modifier = Modifier.padding(top = 8.dp), color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1)
                    }
                    if (replyHasNext) {
                        Box(Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.Center) {
                            ParkButton(
                                if (replyLoading) "加载中…" else "加载更多回复",
                                { scope.launch { loadReplies(replySheetRoot, false) } },
                                Modifier.width(170.dp), enabled = !replyLoading, primary = false,
                            )
                        }
                    }
                    if (!replyLoading && replyHasNext == false) {
                        ParkButton("关闭", { replyRoot = null }, Modifier.fillMaxWidth().padding(top = 8.dp).height(40.dp), primary = false)
                    }
                }
            }
        }
    }
}

private fun commentKey(row: JSONObject): String {
    val id = row.optString("id")
    if (id.isNotBlank()) return id
    val content = row.optString("content").ifBlank { row.optString("text") }
    return "anon:${row.optString("author").ifBlank { row.optJSONObject("author")?.optString("name").orEmpty() }}:${content.hashCode()}"
}

private fun commentBodyText(row: JSONObject): Pair<String, List<String>> {
    val parts = CommentDisplayLogic.parseParts(row)
    return CommentDisplayLogic.plainText(parts) to CommentDisplayLogic.previewImages(parts)
}

@Composable
private fun CommentRow(
    row: JSONObject,
    translations: Map<String, String> = emptyMap(),
    translateEnabled: Boolean = false,
    translating: Boolean = false,
    depth: Int = 0,
    onOpenReplies: (() -> Unit)? = null,
) {
    val colors = MiuixTheme.colorScheme
    val context = androidx.compose.ui.platform.LocalContext.current
    val author = row.optJSONObject("author")
    val name = author?.optString("name").orEmpty().ifBlank {
        row.optString("author").ifBlank { row.optString("userName").ifBlank { row.optString("name") } }
    }
    val date = row.optString("date").ifBlank { row.optString("time").ifBlank { row.optString("createdAt") } }
    val parts = remember(row.toString()) { CommentDisplayLogic.parseParts(row) }
    val badges = remember(row.toString()) { CommentDisplayLogic.badges(row) }
    val text = remember(parts) { CommentDisplayLogic.plainText(parts) }
    val images = remember(parts) { CommentDisplayLogic.previewImages(parts) }
    val translated = if (translateEnabled) translations[commentKey(row)] else null
    val replies = row.optInt("replyCount", 0).takeIf { it > 0 } ?: (row.optJSONArray("replies")?.length() ?: 0)
    val likes = (row.opt("likes") as? Number)?.toInt() ?: (row.optJSONObject("score")?.opt("value") as? Number)?.toInt()
    val rating = row.optDouble("rating", Double.NaN).takeIf { it.isFinite() && it > 0.0 }
    val nested = row.optJSONArray("replies")?.let { arr ->
        (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
    }.orEmpty()
    val spoiler = row.optBoolean("spoiler", false)
    var revealed by remember(commentKey(row)) { mutableStateOf(false) }
    var expanded by remember(commentKey(row)) { mutableStateOf(false) }
    var showAllNested by remember(commentKey(row)) { mutableStateOf(false) }

    fun openUrl(url: String) {
        if (url.isBlank()) return
        runCatching {
            context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure {
            android.widget.Toast.makeText(context, "无法打开链接", android.widget.Toast.LENGTH_SHORT).show()
        }
    }
    fun copyText() {
        val content = text.ifBlank { translated.orEmpty() }
        runCatching {
            val cm = context.getSystemService(android.content.ClipboardManager::class.java)
            cm?.setPrimaryClip(android.content.ClipData.newPlainText("comment", content))
            android.widget.Toast.makeText(context, "已复制评论", android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    ParkCard(modifier = if (depth > 0) Modifier.padding(start = (depth * 10).coerceAtMost(40).dp) else Modifier) {
        Column(Modifier.fillMaxWidth().padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    name.ifBlank { "匿名" },
                    color = colors.primary,
                    style = MiuixTheme.textStyles.footnote1,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                badges.take(3).forEach { badge ->
                    ParkBadge(badge, colors.primary, Modifier.padding(start = 4.dp))
                }
                Text(
                    date,
                    modifier = Modifier.weight(1f).padding(start = 6.dp),
                    color = colors.onSurfaceVariantSummary,
                    style = MiuixTheme.textStyles.footnote2,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                ParkTextButton("复制", { copyText() })
            }
            if (spoiler && !revealed) {
                ParkTextButton("显示剧透评论", { revealed = true })
            } else {
                if (translated != null && translated.isNotBlank()) {
                    Text(
                        translated,
                        modifier = Modifier.padding(top = 5.dp),
                        color = colors.onSurface,
                        style = MiuixTheme.textStyles.body2,
                    )
                    if (text.isNotBlank()) {
                        Text(
                            "原文：${text.take(160)}${if (text.length > 160) "…" else ""}",
                            modifier = Modifier.padding(top = 2.dp),
                            color = colors.onSurfaceVariantSummary,
                            style = MiuixTheme.textStyles.footnote2,
                        )
                    }
                } else if (translateEnabled && translating && text.isNotBlank()) {
                    Text("正在翻译…", modifier = Modifier.padding(top = 2.dp), color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote2)
                } else if (text.length > 800 && !expanded) {
                    Text(
                        text.take(800) + "…",
                        modifier = Modifier.padding(top = 5.dp),
                        color = colors.onSurface,
                        style = MiuixTheme.textStyles.body2,
                    )
                    ParkTextButton("展开全文", { expanded = true })
                } else {
                    val rich = parts.any { it.kind == "link" || it.kind == "url" }
                    if (rich) {
                        Column(Modifier.padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            parts.forEach { part ->
                                when (part.kind) {
                                    "image" -> if (part.url != null) {
                                        ParkCover(
                                            part.url, Modifier.height(140.dp).fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { openUrl(part.url) },
                                            "评论图片", contentScale = ContentScale.Fit,
                                        )
                                    }
                                    "link", "url" -> {
                                        val url = part.url.orEmpty()
                                        if (url.startsWith("http://") || url.startsWith("https://")) {
                                            Text(
                                                part.text.ifBlank { url },
                                                modifier = Modifier.clickable { openUrl(url) }.padding(vertical = 2.dp),
                                                color = colors.primary,
                                                style = MiuixTheme.textStyles.body2,
                                            )
                                        } else if (part.text.isNotBlank()) {
                                            Text(part.text, color = colors.onSurface, style = MiuixTheme.textStyles.body2)
                                        }
                                    }
                                    "quote" -> Text(
                                        part.text,
                                        modifier = Modifier.padding(start = 8.dp),
                                        color = colors.onSurfaceVariantSummary,
                                        style = MiuixTheme.textStyles.body2,
                                    )
                                    else -> if (part.text.isNotBlank()) {
                                        Text(part.text, color = colors.onSurface, style = MiuixTheme.textStyles.body2)
                                    }
                                }
                            }
                        }
                    } else {
                        Text(
                            text.ifBlank { "（空评论）" },
                            modifier = Modifier.padding(top = 5.dp),
                            color = colors.onSurface,
                            style = MiuixTheme.textStyles.body2,
                        )
                    }
                    if (text.length > 800) ParkTextButton("收起", { expanded = false })
                }
                if (images.isNotEmpty() && (translated == null || translated.isBlank())) {
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        images.take(4).forEach { url ->
                            ParkCover(
                                url,
                                Modifier.size(84.dp).clip(RoundedCornerShape(8.dp)).clickable { openUrl(url) },
                                "评论图片",
                                contentScale = ContentScale.Crop,
                            )
                        }
                    }
                }
            }
            if (replies > 0 || likes != null || rating != null) {
                Row(
                    Modifier.padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        listOfNotNull(
                            likes?.let { "♡ $it" },
                            rating?.let { "评分 ${"%.1f".format(java.util.Locale.US, it)}" },
                            replies.takeIf { it > 0 }?.let { "$it 条回复" },
                        ).joinToString(" · "),
                        modifier = Modifier.weight(1f),
                        color = colors.onSurfaceVariantSummary,
                        style = MiuixTheme.textStyles.footnote2,
                    )
                    if (onOpenReplies != null && (replies > 0 || row.optBoolean("repliesAvailable", false))) {
                        ParkTextButton("查看回复", onOpenReplies)
                    }
                }
            }
            if (nested.isNotEmpty() && depth < 4) {
                val shown = if (showAllNested) nested else nested.take(2)
                Column(Modifier.padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    shown.forEach { child ->
                        CommentRow(
                            child,
                            translations = translations,
                            translateEnabled = translateEnabled,
                            translating = translating,
                            depth = depth + 1,
                            onOpenReplies = onOpenReplies,
                        )
                    }
                    if (nested.size > 2) {
                        ParkTextButton(if (showAllNested) "收起嵌套回复" else "展开全部 ${nested.size} 条嵌套回复", {
                            showAllNested = !showAllNested
                        })
                    }
                }
            }
        }
    }
}

/** 站点/插件更新检查与安装（Rust checkPluginUpdates + previewRepositoryPlugin + confirmPlugin）。 */
@Composable
fun PluginUpdatesScreen(runtime: LeeParkRuntime, prefs: ParkPrefs, onBack: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var rows by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var incomplete by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var installing by remember { mutableStateOf<String?>(null) }

    fun check() {
        if (loading) return
        loading = true; error = null; message = null
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    runtime.withRequest { req ->
                        val updates = runtime.source.checkPluginUpdates(req)
                        val list = ArrayList<Pair<String, String>>()
                        for (item in updates.items()) {
                            list.add(item.description() to (runCatching { JSONObject(item.description()).optJSONObject("existing")?.optString("key") }.getOrNull().orEmpty()))
                        }
                        list to updates.incomplete()
                    }
                }
                rows = result.first
                incomplete = result.second
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                error = sourceErrorText(t)
            } finally {
                loading = false
            }
        }
    }

    fun install(description: String) {
        if (installing != null) return
        installing = description.take(32); message = null; error = null
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    val desc = JSONObject(description)
                    val entry = desc.optJSONObject("entry") ?: throw IllegalStateException("更新条目无效")
                    val url = entry.optString("url")
                    if (url.isBlank()) throw IllegalStateException("缺少更新地址")
                    val key = entry.optString("key").takeIf { it.isNotBlank() }
                    val sha = entry.optString("sha256").takeIf { it.length == 64 }
                    val app = runCatching {
                        context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
                    }.getOrDefault("")
                    val offer = runtime.withRequest { req ->
                        runtime.source.previewRepositoryPlugin(url, sha, null, key, app, req)
                    }
                    try {
                        runtime.withRequest { req ->
                            runtime.source.confirmPlugin(offer, ParkRecoveryBrowser, req)
                        }
                    } finally {
                        runCatching { offer.close() }
                    }
                    "已更新：${entry.optString("name").ifBlank { key ?: url }}"
                }
                message = result
                check()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                error = sourceErrorText(t)
            } finally {
                installing = null
            }
        }
    }

    LaunchedEffect(Unit) { check() }

    ParkPage(
        "站点与插件更新",
        onBack = onBack,
        actions = { ParkTextButton(if (loading) "检查中…" else "重新检查", { check() }, enabled = !loading) },
    ) {
        Column(Modifier.fillMaxSize()) {
            Text(
                "通过 Rust 核心检查已安装站点脚本的仓库更新；安装经 previewPluginRepository + confirmPlugin 校验（Cookie 恢复走 ParkRecoveryBrowser）。应用自身更新仅检查版本并跳转官方发布页，不自动安装 APK；本地文件与仓库管理在插件管理页。",
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                color = colors.onSurfaceVariantSummary,
                style = MiuixTheme.textStyles.footnote1,
            )
            message?.let {
                Text("✓ $it", modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp), color = colors.primary, style = MiuixTheme.textStyles.footnote1)
            }
            error?.let {
                Text(it, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp), color = colors.error, style = MiuixTheme.textStyles.footnote1)
            }
            when {
                loading && rows.isEmpty() -> ParkLoading("正在检查站点更新…")
                rows.isEmpty() -> ParkEmpty(if (incomplete) "部分站点未检查完成，没有可用更新" else "所有已安装站点都是最新版本")
                else -> LazyColumn(
                    Modifier.fillMaxSize().navigationBarsPadding(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (incomplete) item("incomplete") {
                        Text("部分站点检查未完成，列表可能不完整", color = colors.error, style = MiuixTheme.textStyles.footnote1)
                    }
                    items(rows.size, key = { rows[it].first }) { index ->
                        val (description, _) = rows[index]
                        val desc = runCatching { JSONObject(description) }.getOrDefault(JSONObject())
                        val existing = desc.optJSONObject("existing") ?: JSONObject()
                        val entry = desc.optJSONObject("entry") ?: JSONObject()
                        ParkCard {
                            Column(Modifier.fillMaxWidth().padding(12.dp)) {
                                Text(
                                    existing.optString("name").ifBlank { entry.optString("name").ifBlank { existing.optString("key") } },
                                    color = colors.onSurface,
                                    style = MiuixTheme.textStyles.body1,
                                )
                                Text(
                                    "v${existing.optString("version").ifBlank { "?" }} → v${entry.optString("version").ifBlank { "?" }} · ${existing.optString("key").ifBlank { entry.optString("key") }}",
                                    modifier = Modifier.padding(top = 4.dp),
                                    color = colors.primary,
                                    style = MiuixTheme.textStyles.footnote1,
                                )
                                entry.optString("description").takeIf { it.isNotBlank() }?.let {
                                    Text(it, modifier = Modifier.padding(top = 3.dp), color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote2)
                                }
                                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    ParkButton(
                                        if (installing == description.take(32)) "正在安装…" else "安装更新",
                                        { install(description) },
                                        Modifier.height(38.dp),
                                        enabled = installing == null,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

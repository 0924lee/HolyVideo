package com.holyvideo.app.leepark

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.grid.items as gridItems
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import uniffi.park_ffi.BrowseMethod
import uniffi.park_ffi.DownloadBook
import uniffi.park_ffi.PostVideo
import uniffi.park_ffi.SubscriptionSite

/** 把订阅输入解析为目标 id/label：posts 先试 subscription.resolve，再回退 updateSubscriptions.normalize；其他维度直接 normalize。 */
suspend fun resolveSubscriptionInput(
    runtime: LeeParkRuntime,
    source: String,
    dimension: String,
    input: String,
): Pair<String, String> {
    return withContext(Dispatchers.IO) {
        val value = input.trim()
        require(value.isNotEmpty()) { "请填写订阅目标" }
        if (dimension == "filter" && value.startsWith("{")) {
            val obj = JSONObject(value)
            val keyword = obj.optString("keyword")
            require(keyword.isNotBlank() && obj.opt("filters") is JSONObject) { "筛选订阅 JSON 需要 keyword 与 filters 对象" }
            return@withContext value to keyword
        }
        var lastError: Throwable? = null
        if (dimension == "posts") {
            runCatching {
                val raw = runtime.browse(
                    source, BrowseMethod.SUBSCRIPTION_RESOLVE,
                    JSONArray().put(value).toString(),
                ).content.orEmpty()
                val obj = JSONObject(raw)
                val id = obj.optString("id")
                require(id.isNotBlank()) { "订阅目标无效" }
                id to obj.optString("label").ifBlank { id }
            }.onSuccess { return@withContext it }.onFailure { if (it is CancellationException) throw it; lastError = it }
        }
        runCatching {
            val raw = runtime.browse(
                source, BrowseMethod.SUBSCRIPTION_NORMALIZE,
                JSONArray().put(dimension).put(value).toString(),
            ).content.orEmpty()
            val obj = JSONObject(raw)
            val id = obj.optString("id")
            require(id.isNotBlank()) { "订阅目标无效" }
            id to obj.optString("label").ifBlank { id }
        }.onSuccess { return@withContext it }.onFailure { if (it is CancellationException) throw it; lastError = it }
        throw IllegalStateException("无法解析订阅目标：${sourceErrorText(lastError ?: IllegalStateException("无效输入"))}")
    }
}

/** 已加入/已关注目标分页选择（subscription.targets mode=page）。 */
@Composable
fun SubscriptionTargetsPickerSheet(
    show: Boolean,
    runtime: LeeParkRuntime,
    source: String,
    communities: Boolean,
    onDismiss: () -> Unit,
    onPicked: (String, String) -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var rows by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var cursor by remember { mutableStateOf<String?>(null) }
    var next by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var revision by remember { mutableIntStateOf(0) }
    val visited = remember { mutableSetOf<String>() }

    LaunchedEffect(show, source, communities, revision) {
        if (!show) return@LaunchedEffect
        loading = true; error = null; rows = emptyList(); cursor = null; next = null; visited.clear()
        try {
            val params = JSONObject().put("mode", "page")
            if (communities) params.put("kind", "community")
            if (query.isNotBlank()) params.put("query", query.trim())
            val page = withContext(Dispatchers.IO) {
                JSONObject(
                    runtime.browse(source, BrowseMethod.SUBSCRIPTION_TARGETS, JSONArray().put(params).toString()).content.orEmpty()
                )
            }
            rows = page.optJSONArray("targets")?.let { arr ->
                (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
                    .filter { it.optString("id").isNotBlank() }
            }.orEmpty()
            val token = page.optString("cursor").takeIf { it.isNotBlank() && !page.isNull("cursor") }
            next = token?.takeIf { page.optBoolean("hasNext", false) && it.isNotBlank() }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (t: Throwable) {
            error = sourceErrorText(t)
        } finally {
            loading = false
        }
    }

    fun loadMore() {
        val token = next ?: return
        if (loading) return
        loading = true; error = null
        scope.launch {
            try {
                val params = JSONObject().put("mode", "page").put("cursor", token)
                if (communities) params.put("kind", "community")
                if (query.isNotBlank()) params.put("query", query.trim())
                val page = withContext(Dispatchers.IO) {
                    JSONObject(
                        runtime.browse(source, BrowseMethod.SUBSCRIPTION_TARGETS, JSONArray().put(params).toString()).content.orEmpty()
                    )
                }
                val fetched = page.optJSONArray("targets")?.let { arr ->
                    (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
                }.orEmpty()
                rows = (rows + fetched).distinctBy { it.optString("id") }
                val nextCursor = page.optString("cursor").takeIf { it.isNotBlank() && !page.isNull("cursor") }
                visited += token
                next = nextCursor?.takeIf { page.optBoolean("hasNext", false) && it !in visited }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                error = sourceErrorText(t)
            } finally {
                loading = false
            }
        }
    }

    ParkBottomSheet(show, onDismiss, title = if (communities) "已加入频道" else "已加入或已关注") {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                ParkTextField(query, { query = it }, Modifier.weight(1f), label = "搜索频道/作者", singleLine = true)
                Spacer(Modifier.width(6.dp))
                ParkButton("搜索", { revision++ }, Modifier.height(48.dp), enabled = !loading)
            }
            if (loading && rows.isEmpty()) {
                Text("正在读取列表…", modifier = Modifier.padding(top = 8.dp), color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1)
            }
            error?.let {
                Text(it, modifier = Modifier.padding(top = 6.dp), color = colors.error, style = MiuixTheme.textStyles.footnote1)
                ParkButton("重试", { revision++ }, Modifier.height(36.dp), primary = false)
            }
            if (!loading && error == null && rows.isEmpty()) {
                Text("没有匹配的目标", modifier = Modifier.padding(top = 8.dp), color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1)
            }
            rows.forEach { target ->
                val id = target.optString("id")
                val label = target.optString("label").ifBlank { id }
                ParkRow(title = label, summary = id, onClick = {
                    onDismiss()
                    onPicked(id, label)
                })
            }
            if (next != null) {
                ParkButton(if (loading) "加载中…" else "加载更多", { loadMore() }, Modifier.fillMaxWidth().padding(top = 6.dp).height(40.dp), enabled = !loading, primary = false)
            }
            ParkButton("关闭", onDismiss, Modifier.fillMaxWidth().padding(top = 6.dp).height(40.dp), primary = false)
        }
    }
}

/** 新增订阅面板：站点 → 维度 → 输入 → 解析（normalize/resolve）→ 保存并打开内容；支持已加入目标选择。 */
@Composable
fun SubscriptionAddSheet(
    show: Boolean,
    runtime: LeeParkRuntime,
    db: ParkDb,
    prefs: ParkPrefs,
    sites: List<SubscriptionSite>,
    onDismiss: () -> Unit,
    onSaved: (JSONObject) -> Unit,
    onOpenContent: (JSONObject) -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val scope = rememberCoroutineScope()
    var siteKey by remember(show) { mutableStateOf(sites.firstOrNull()?.key.orEmpty()) }
    var dimension by remember(show) { mutableStateOf<String?>(null) }
    var input by remember(show) { mutableStateOf("") }
    var label by remember(show) { mutableStateOf("") }
    var notify by remember(show) { mutableStateOf(true) }
    var resolvedId by remember(show) { mutableStateOf<String?>(null) }
    var resolvedLabel by remember(show) { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var pickerOpen by remember { mutableStateOf(false) }
    val site = sites.firstOrNull { it.key == siteKey } ?: sites.firstOrNull()
    val dims = site?.dimensions.orEmpty()
    val dim = dimension?.takeIf { d -> dims.any { it.key == d } } ?: dims.firstOrNull()?.key

    SubscriptionTargetsPickerSheet(
        show = pickerOpen,
        runtime = runtime,
        source = site?.key.orEmpty(),
        communities = dim == "community" || dim == "communities",
        onDismiss = { pickerOpen = false },
        onPicked = { id, pickedLabel ->
            input = id
            resolvedId = id
            resolvedLabel = pickedLabel
            if (label.isBlank()) label = pickedLabel
        },
    )

    ParkBottomSheet(show, { if (!busy) onDismiss() }, title = "新增订阅") {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
            if (sites.isEmpty()) {
                Text("尚未读取到支持订阅更新的站点（可在插件管理中确认站点已启用并声明 subscriptionUpdates）", color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1)
                ParkButton("关闭", onDismiss, Modifier.fillMaxWidth().padding(top = 8.dp).height(40.dp), primary = false)
                return@Column
            }
            Text("站点", color = colors.onSurface, style = MiuixTheme.textStyles.body1)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                sites.forEach { s ->
                    ParkChip(s.name, s.key == siteKey) {
                        siteKey = s.key; dimension = null; resolvedId = null; resolvedLabel = null; error = null
                    }
                }
            }
            if (dims.isNotEmpty()) {
                Text("订阅维度", modifier = Modifier.padding(top = 8.dp), color = colors.onSurface, style = MiuixTheme.textStyles.body1)
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    dims.forEach { d ->
                        ParkChip(d.label.ifBlank { d.key }, dim == d.key) {
                            dimension = d.key; resolvedId = null; resolvedLabel = null; error = null
                        }
                    }
                }
            }
            ParkTextField(
                input,
                { input = it; resolvedId = null; resolvedLabel = null; error = null },
                Modifier.padding(top = 8.dp),
                label = "订阅目标（用户名 / 频道 / 主页链接 / 关键词 JSON）",
                enabled = !busy,
            )
            Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                ParkButton("解析目标", {
                    val s = site ?: return@ParkButton
                    val d = dim ?: return@ParkButton
                    if (input.isBlank()) { error = "请先填写订阅目标" } else {
                        busy = true; error = null
                        scope.launch {
                            try {
                                val pair = resolveSubscriptionInput(runtime, s.key, d, input)
                                resolvedId = pair.first
                                resolvedLabel = pair.second
                                input = pair.first
                                if (label.isBlank()) label = pair.second
                            } catch (cancel: CancellationException) {
                                throw cancel
                            } catch (t: Throwable) {
                                error = t.message ?: sourceErrorText(t)
                            } finally {
                                busy = false
                            }
                        }
                    }
                }, Modifier.height(38.dp), enabled = !busy && input.isNotBlank(), primary = false)
                ParkButton("已加入/已关注", {
                    val s = site ?: return@ParkButton
                    val d = dim ?: return@ParkButton
                    pickerOpen = true
                }, Modifier.height(38.dp), enabled = !busy)
            }
            resolvedId?.let {
                Text(
                    "已解析：$it${resolvedLabel?.takeIf { l -> l.isNotBlank() && l != it }?.let { l -> " · $l" }.orEmpty()}",
                    modifier = Modifier.padding(top = 6.dp), color = colors.primary, style = MiuixTheme.textStyles.footnote1,
                )
            }
            ParkTextField(label, { label = it }, Modifier.padding(top = 6.dp), label = "显示名称（可留空，自动使用解析名称）", enabled = !busy)
            ParkSwitchRow("接收更新通知", "全局通知开关开启时投递新事件", notify) { notify = it }
            error?.let { Text(it, modifier = Modifier.padding(top = 4.dp), color = colors.error, style = MiuixTheme.textStyles.footnote1) }
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ParkButton(if (busy) "处理中…" else "保存并打开", {
                    val s = site; val d = dim
                    if (s == null || d == null) { error = "请选择站点与维度"; return@ParkButton }
                    val target = (resolvedId ?: input).trim()
                    if (target.isEmpty()) { error = "请填写或解析订阅目标"; return@ParkButton }
                    busy = true; error = null
                    scope.launch {
                        try {
                            val finalLabel = label.trim().ifBlank { resolvedLabel.orEmpty().ifBlank { "${s.name} · $target" } }
                            val accepted = withContext(Dispatchers.IO) {
                                runtime.withRequest { req ->
                                    runtime.source.saveSubscription(runtime.store, null, s.key, d, target, finalLabel, req)
                                }
                            }
                            if (!accepted) {
                                error = "该订阅目标已存在"
                            } else {
                                val identity = subscriptionIdentity(s.key, d, target)
                                withContext(Dispatchers.IO) {
                                    db.upsertSubscription(s.key, d, target, finalLabel, notify, identity)
                                }
                                val targetJson = JSONObject()
                                    .put("id", identity).put("source", s.key).put("dimension", d)
                                    .put("target", target).put("label", finalLabel)
                                onSaved(targetJson)
                                onDismiss()
                                onOpenContent(targetJson)
                            }
                        } catch (cancel: CancellationException) {
                            throw cancel
                        } catch (t: Throwable) {
                            error = "保存订阅失败：${t.message ?: sourceErrorText(t)}"
                        } finally {
                            busy = false
                        }
                    }
                }, Modifier.height(42.dp), enabled = !busy && (resolvedId != null || input.isNotBlank()))
                ParkButton("取消", { if (!busy) onDismiss() }, Modifier.height(42.dp), enabled = !busy, primary = false)
            }
        }
    }
}

/** 订阅内容页：work → 打开详情；posts → 原生帖子流；其余维度经 SUBSCRIPTION_QUERY 取关键词/筛选后复用站点搜索流。 */
@Composable
fun SubscriptionContentScreen(
    runtime: LeeParkRuntime,
    db: ParkDb,
    prefs: ParkPrefs,
    target: JSONObject,
    onBack: () -> Unit,
    onOpenWork: (ParkWork) -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val source = target.optString("source")
    val dimension = target.optString("dimension")
    val value = target.optString("target")
    val label = target.optString("label").ifBlank { value }
    val scope = rememberCoroutineScope()
    var query by remember(source, dimension, value) { mutableStateOf<JSONObject?>(null) }
    var queryError by remember { mutableStateOf<String?>(null) }
    var queryAttempt by remember { mutableIntStateOf(0) }
    val needsQuery = dimension != "work" && dimension != "posts"

    LaunchedEffect(source, dimension, value, queryAttempt) {
        if (!needsQuery) return@LaunchedEffect
        queryError = null
        try {
            query = withContext(Dispatchers.IO) {
                val args = JSONArray().put(JSONObject().put("dimension", dimension).put("target", value))
                val raw = runtime.browse(source, BrowseMethod.SUBSCRIPTION_QUERY, args.toString()).content.orEmpty()
                JSONObject(raw).also {
                    require(it.opt("keyword") is String && it.opt("filters") is JSONObject) { "订阅筛选无效" }
                }
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (t: Throwable) {
            queryError = sourceErrorText(t)
        }
    }

    when (dimension) {
        "posts" -> SubscriptionPostsScreen(runtime, db, prefs, source, value, label, onBack, onOpenWork)
        "work" -> {
            // 订阅目标是单作品：先读取详情并展示条目，进入原详情页。
            LaunchedEffect(source, value) {
                runCatching {
                    val work = ParkWork(source, value, label, "", rawJson = JSONObject().put("id", value).toString())
                    onOpenWork(work)
                    onBack()
                }
            }
            ParkLoading("正在打开订阅作品…")
        }
        else -> when {
            queryError != null -> ParkError(queryError ?: "", onRetry = { queryAttempt++ })
            query == null -> ParkLoading("正在读取订阅筛选…")
            else -> SourceBrowseScreen(
                runtime = runtime,
                db = db,
                prefs = prefs,
                screen = ParkScreen.SourceBrowse(source, label, "", ""),
                onBack = onBack,
                onOpenWork = onOpenWork,
                initialSearch = query?.optString("keyword").orEmpty(),
                initialFilters = query?.optJSONObject("filters")?.toString() ?: "{}",
                initialSearching = true,
            )
        }
    }
}

private data class SubscriptionPostMedia(val type: String, val url: String, val preview: String, val json: JSONObject)

private data class SubscriptionPost(
    val id: String,
    val title: String,
    val text: String,
    val url: String,
    val date: String,
    val locked: Boolean,
    val media: List<SubscriptionPostMedia>,
    val json: JSONObject,
)

private fun parseSubscriptionPosts(content: String): Triple<List<SubscriptionPost>, String?, Boolean> {
    val root = runCatching { JSONObject(content) }.getOrNull() ?: return Triple(emptyList(), null, false)
    val posts = root.optJSONArray("items")?.let { arr ->
        (0 until arr.length()).mapNotNull { idx ->
            val o = arr.optJSONObject(idx) ?: return@mapNotNull null
            val media = o.optJSONArray("media")?.let { mArr ->
                (0 until mArr.length()).mapNotNull { mArr.optJSONObject(it) }.map { m ->
                    SubscriptionPostMedia(
                        type = m.optString("type").ifBlank { "image" },
                        url = m.optString("url").ifBlank { m.optString("resource")?.let { "" }.orEmpty() },
                        preview = m.optString("preview").ifBlank { m.optString("thumbnail") },
                        json = m,
                    )
                }
            }.orEmpty()
            SubscriptionPost(
                id = o.optString("id").ifBlank { "post-$idx" },
                title = o.optString("title"),
                text = o.optString("text"),
                url = o.optString("url"),
                date = o.optString("date"),
                locked = o.optBoolean("locked", false),
                media = media,
                json = o,
            )
        }
    }.orEmpty()
    val cursor = root.optString("cursor").takeIf { it.isNotBlank() && !root.isNull("cursor") }
    return Triple(posts, cursor, root.optBoolean("hasNext", false))
}

@Composable
private fun SubscriptionPostsScreen(
    runtime: LeeParkRuntime,
    db: ParkDb,
    prefs: ParkPrefs,
    source: String,
    target: String,
    title: String,
    onBack: () -> Unit,
    onOpenWork: (ParkWork) -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var posts by remember { mutableStateOf<List<SubscriptionPost>>(emptyList()) }
    var cursor by remember { mutableStateOf<String?>(null) }
    var hasNext by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var filter by remember { mutableStateOf("all") }
    var webUrl by remember { mutableStateOf<String?>(null) }
    var albumOpen by remember { mutableStateOf(false) }
    var shortVideoOpen by remember { mutableStateOf(false) }
    var settingsOpen by remember { mutableStateOf(false) }
    var hidePreviews by remember { mutableStateOf(false) }
    var showBlocked by remember { mutableStateOf(false) }
    var translateOn by remember { mutableStateOf(false) }
    var translating by remember { mutableStateOf(false) }
    var translationError by remember { mutableStateOf<String?>(null) }
    var translations by remember { mutableStateOf<Map<String, Pair<String, String>>>(emptyMap()) }
    var blockSettings by remember { mutableStateOf(JSONObject()) }
    var galleryPost by remember { mutableStateOf<SubscriptionPost?>(null) }
    var galleryIndex by remember { mutableIntStateOf(0) }
    var downloadPostId by remember { mutableStateOf<String?>(null) }
    val manifestObj = remember(source) {
        runCatching { JSONObject(runtime.sourceManifestJson(source)) }.getOrDefault(JSONObject())
    }
    val supportsAlbum = remember(manifestObj) {
        manifestObj.optJSONObject("capabilities")?.optBoolean("album", false) == true
    }
    val supportsShortVideoMode = remember(manifestObj) {
        manifestObj.optString("category") == "other" && manifestObj.optBoolean("postShortVideos", false)
    }
    fun reloadBlockSettings() {
        scope.launch(Dispatchers.IO) {
            val settings = runCatching { JSONObject(java.io.File(context.filesDir, "park/settings.json").readText()) }.getOrDefault(JSONObject())
            withContext(Dispatchers.Main) { blockSettings = settings }
        }
    }
    LaunchedEffect(Unit) { reloadBlockSettings() }
    LaunchedEffect(translateOn, posts) {
        if (!translateOn || translating || translations.isNotEmpty()) return@LaunchedEffect
        translating = true; translationError = null
        try {
            val map = LinkedHashMap<String, Pair<String, String>>()
            withContext(Dispatchers.IO) {
                for (post in posts) {
                    val t = runCatching {
                        ParkTranslate.translateLong(runtime, post.title.ifBlank { post.text }, prefs.novelTranslateLocale)
                    }.getOrNull().orEmpty()
                    val body = if (post.text.isNotBlank()) runCatching {
                        ParkTranslate.translateLong(runtime, post.text, prefs.novelTranslateLocale)
                    }.getOrNull().orEmpty() else ""
                    if (t.isNotBlank() || body.isNotBlank()) map[post.id] = t to body
                }
            }
            translations = map
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (t: Throwable) {
            translationError = "帖子翻译失败：${t.message ?: sourceErrorText(t)}"
        } finally {
            translating = false
        }
    }

    if (settingsOpen) {
        SourceOptionsScreen(
            runtime = runtime, prefs = prefs, source = source,
            onBack = { settingsOpen = false; reloadBlockSettings(); reload++ },
            onSourceChanged = { reload++ },
        )
        return
    }
    if (albumOpen) {
        SubscriptionAlbumScreen(
            runtime = runtime, db = db, prefs = prefs,
            source = source, title = title, target = target,
            onBack = { albumOpen = false },
            onOpenWork = onOpenWork,
        )
        return
    }
    if (shortVideoOpen) {
        SubscriptionPostVideoScreen(
            runtime = runtime, prefs = prefs, source = source, target = target, title = title,
            initialPosts = posts,
            onBack = {
                shortVideoOpen = false
                cursor = null; hasNext = false; posts = emptyList(); reload++
            },
        )
        return
    }

    LaunchedEffect(reload) {
        if (loading) return@LaunchedEffect
        loading = true; error = null
        try {
            val params = JSONObject().put("cursor", cursor ?: JSONObject.NULL)
            val args = JSONArray().put(target).put(params)
            val loaded = withContext(Dispatchers.IO) {
                val result = runtime.browse(source, BrowseMethod.SUBSCRIPTION_POSTS, args.toString())
                parseSubscriptionPosts(result.content.orEmpty())
            }
            posts = (if (cursor == null) loaded.first else posts + loaded.first).distinctBy { it.id }
            cursor = loaded.second
            hasNext = loaded.third && cursor != null
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (t: Throwable) {
            error = sourceErrorText(t)
        } finally {
            loading = false
        }
    }

    fun refresh() {
        if (loading) return
        cursor = null; hasNext = false; posts = emptyList(); reload++
    }

    val visible = remember(posts, filter, hidePreviews, showBlocked, blockSettings) {
        posts.filter { post ->
            val work = ParkWork(
                source = source, id = post.id, title = post.title, cover = post.media.firstOrNull()?.preview.orEmpty(),
                mediaKind = "album", rawJson = post.json.toString(),
            )
            val blocked = !showBlocked && ParkBlocklist.isBlocked(blockSettings, work)
            val previewHidden = hidePreviews && SubscriptionExtras.isPreviewOnlyPost(work)
            if (blocked || previewHidden) return@filter false
            when (filter) {
                "image" -> post.media.any { it.type == "image" }
                "video" -> post.media.any { it.type == "video" }
                "text" -> post.media.isEmpty() && post.text.isNotBlank()
                "media" -> post.media.isNotEmpty()
                else -> true
            }
        }
    }

    fun downloadPost(post: SubscriptionPost) {
        if (downloadPostId != null) return
        downloadPostId = post.id
        scope.launch {
            try {
                val message = withContext(Dispatchers.IO) {
                    val dir = ParkWorkDownload.downloadDirectory(context)
                    val cover = post.media.firstOrNull()?.preview?.takeIf { it.startsWith("https://") }
                    val scopeJson = JSONObject().put("target", target).toString()
                    val book = DownloadBook(
                        source = source,
                        work = post.id,
                        title = post.title.ifBlank { post.id },
                        media = "article",
                        domain = post.json.optString("contentDomain").ifBlank { "article" },
                        cover = cover,
                        singleChapterId = null,
                    )
                    runtime.store.enqueueAttachmentBundle(book, null, scopeJson, dir.path)
                    val ok = runtime.withRequest { req ->
                        runtime.source.runDownload(runtime.store, source, post.id, 3u, 1u, 3u, req)
                    }
                    val info = runCatching { runtime.store.downloadRowInfo(source, post.id) }.getOrNull()
                    when {
                        info != null && info.status == 3 -> "帖子下载完成（${info.completed.size}/${info.total} 项）"
                        info?.error?.isNotBlank() == true -> "帖子下载失败：${info.error}"
                        ok -> "帖子已下载"
                        else -> "帖子已加入下载队列"
                    }
                }
                android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_LONG).show()
                reload++
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                android.widget.Toast.makeText(context, "帖子下载失败：${sourceErrorText(t)}", android.widget.Toast.LENGTH_LONG).show()
            } finally {
                downloadPostId = null
            }
        }
    }

    val gallery = galleryPost
    if (gallery != null) {
        BackHandler { galleryPost = null }
        SubscriptionGalleryScreen(
            runtime = runtime,
            prefs = prefs,
            source = source,
            target = target,
            post = gallery,
            initialIndex = galleryIndex,
            downloading = downloadPostId == gallery.id,
            onDownload = { downloadPost(gallery) },
            onBack = { galleryPost = null },
        )
        return
    }

    val openUrl = webUrl
    if (openUrl != null) {
        SiteDocumentScreen(
            runtime = runtime, source = source, address = openUrl, login = false,
            title = "原站帖子", onBack = { webUrl = null }, onCompleted = { webUrl = null },
        )
        return
    }

    ParkPage(
        title = "$title · 帖子",
        onBack = onBack,
        actions = {
            if (supportsAlbum) {
                ParkTextButton("相册", { albumOpen = true })
            }
            if (supportsShortVideoMode) {
                ParkTextButton("短视频", { shortVideoOpen = true })
            }
            ParkTextButton("站点设置", { settingsOpen = true })
            ParkTextButton("刷新", { refresh(); reloadBlockSettings() }, enabled = !loading)
        },
    ) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                listOf("all" to "全部", "image" to "图片", "video" to "视频", "media" to "含媒体", "text" to "纯文字").forEach { (key, label) ->
                    ParkChip(label, filter == key) { filter = key }
                }
                ParkChip(if (hidePreviews) "显示预览" else "隐藏预览", hidePreviews) { hidePreviews = !hidePreviews }
                ParkChip(if (showBlocked) "屏蔽已显示" else "显示屏蔽", showBlocked) { showBlocked = !showBlocked }
                ParkChip(
                    when {
                        translating -> "翻译中…"
                        translateOn -> "关闭翻译"
                        else -> "翻译正文"
                    },
                    translateOn,
                ) {
                    if (!translating) {
                        translateOn = !translateOn
                        if (!translateOn) translations = emptyMap()
                        translationError = null
                    }
                }
            }
            translationError?.let {
                Text(it, modifier = Modifier.padding(horizontal = 20.dp, vertical = 3.dp), color = colors.error, style = MiuixTheme.textStyles.footnote1)
            }
            error?.let {
                Text(it, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp), color = colors.error, style = MiuixTheme.textStyles.footnote1)
            }
            when {
                loading && posts.isEmpty() -> ParkLoading("正在读取订阅帖子…")
                visible.isEmpty() && !loading -> ParkEmpty(if (posts.isEmpty()) "该订阅目标暂无帖子" else "当前筛选条件下没有帖子")
                else -> LazyColumn(
                    Modifier.fillMaxSize().navigationBarsPadding(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(visible, key = { it.id }) { post ->
                        ParkCard {
                            Column(Modifier.fillMaxWidth().padding(12.dp)) {
                                val translated = if (translateOn) translations[post.id] else null
                                val shownTitle = translated?.first?.takeIf { it.isNotBlank() } ?: post.title
                                if (shownTitle.isNotBlank()) {
                                    Text(shownTitle, color = colors.onSurface, style = MiuixTheme.textStyles.title4)
                                    if (translated?.first?.isNotBlank() == true && post.title.isNotBlank()) {
                                        Text("原文：${post.title}", modifier = Modifier.padding(top = 2.dp), color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote2)
                                    }
                                }
                                if (post.date.isNotBlank()) {
                                    Text(post.date, modifier = Modifier.padding(top = 2.dp), color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote2)
                                }
                                if (post.locked || post.media.any { it.json.optBoolean("previewOnly", false) }) {
                                    Text(
                                        if (post.locked) "受限内容，仅展示原站公开预览" else "公开预览，完整内容取决于原站权限",
                                        modifier = Modifier.padding(top = 4.dp), color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote2,
                                    )
                                }
                                val shownText = translated?.second?.takeIf { it.isNotBlank() } ?: post.text
                                if (shownText.isNotBlank()) {
                                    Text(shownText, modifier = Modifier.padding(top = 6.dp), color = colors.onSurface, style = MiuixTheme.textStyles.body2)
                                }
                                if (translated?.second?.isNotBlank() == true && post.text.isNotBlank()) {
                                    Text("原文：${post.text.take(160)}", modifier = Modifier.padding(top = 2.dp), color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote2)
                                }
                                val filteredMedia = post.media.withIndex().filter { (_, m) -> filter == "all" || filter == "media" || m.type == filter || (filter == "image" && m.type != "video") }
                                if (filteredMedia.isNotEmpty()) {
                                    Row(
                                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 8.dp),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        filteredMedia.forEach { (mediaIndex, media) ->
                                            SubscriptionMediaTile(runtime, source, post, media) {
                                                galleryPost = post
                                                galleryIndex = mediaIndex
                                            }
                                        }
                                    }
                                }
                                Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    if (post.url.isNotBlank()) {
                                        ParkTextButton("原站帖子", { webUrl = post.url })
                                    }
                                    val work = runCatching { ParkWork.fromBrowse(source, post.json) }.getOrNull()
                                    if (work != null && post.json.optString("workId").isNotBlank()) {
                                        ParkTextButton("作品详情", { onOpenWork(work) })
                                    }
                                    ParkTextButton(if (downloadPostId == post.id) "下载中…" else "下载帖子", {
                                        downloadPost(post)
                                    }, enabled = downloadPostId == null)
                                    Text(
                                        "${post.media.size} 项媒体",
                                        modifier = Modifier.weight(1f),
                                        color = colors.onSurfaceVariantSummary,
                                        style = MiuixTheme.textStyles.footnote2,
                                        textAlign = TextAlign.End,
                                    )
                                }
                            }
                        }
                    }
                    item("more") {
                        Box(Modifier.fillMaxWidth().padding(8.dp), contentAlignment = Alignment.Center) {
                            if (hasNext) {
                                ParkButton(if (loading) "加载中…" else "加载更多", { reload++ }, Modifier.width(170.dp).height(40.dp), enabled = !loading, primary = false)
                            } else {
                                Text("已加载全部帖子", color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote2)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SubscriptionMediaTile(
    runtime: LeeParkRuntime,
    source: String,
    post: SubscriptionPost,
    media: SubscriptionPostMedia,
    onOpen: () -> Unit,
) {
    val context = LocalContext.current
    var coverPath by remember(source, media.preview, media.url, media.json.toString()) { mutableStateOf<String?>(null) }
    LaunchedEffect(source, media.preview, media.url, media.json.toString()) {
        coverPath = resolveSubscriptionMediaPath(runtime, source, media, context.cacheDir)
    }
    val hasResource = media.json.optJSONObject("resource") != null
    val directUrl = media.url.takeIf { it.startsWith("http://") || it.startsWith("https://") }
    Box(
        Modifier.size(128.dp).clip(RoundedCornerShape(10.dp)).background(Color.Black)
            .clickable(onClick = onOpen),
        contentAlignment = Alignment.Center,
    ) {
        val path = coverPath
        if (path != null) {
            ParkLocalImage(path, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
        } else if (media.preview.isNotBlank() || media.url.isNotBlank()) {
            ParkCover(media.preview.ifBlank { media.url }, Modifier.fillMaxSize(), "媒体", contentScale = androidx.compose.ui.layout.ContentScale.Crop)
        }
        if (media.type == "video" || hasResource || directUrl != null) {
            Box(Modifier.size(44.dp).clip(androidx.compose.foundation.shape.CircleShape).background(Color.Black.copy(alpha = 0.45f)), contentAlignment = Alignment.Center) {
                if (media.type == "video" || hasResource) ParkIcon("play", Color.White, Modifier.size(22.dp))
                else ParkIcon("image", Color.White, Modifier.size(22.dp))
            }
        }
        if (media.json.optBoolean("previewOnly", false) || media.json.optBoolean("locked", false)) {
            Box(
                Modifier.align(Alignment.TopStart).padding(4.dp).size(24.dp)
                    .clip(androidx.compose.foundation.shape.CircleShape).background(Color.Black.copy(alpha = 0.5f)),
                contentAlignment = Alignment.Center,
            ) { ParkIcon("lock", Color.White, Modifier.size(14.dp)) }
        }
    }
}

/** 解析订阅帖子媒体预览/资源（previewOnly 用 postImage 临时文件，复制到缓存后释放句柄）。 */
private suspend fun resolveSubscriptionMediaPath(
    runtime: LeeParkRuntime,
    source: String,
    media: SubscriptionPostMedia,
    cacheDir: java.io.File?,
): String? {
    val resource = media.json.optJSONObject("resource")
    if (resource != null) {
        val key = resource.optString("cacheKey").takeIf { it.isNotBlank() } ?: resource.toString().hashCode().toString()
        val dest = java.io.File(
            cacheDir ?: return null,
            "postimg_${key.replace(Regex("[^A-Za-z0-9._-]"), "_").take(60)}.img",
        )
        if (dest.isFile && dest.length() > 0) return dest.absolutePath
        return runCatching {
            val image = withContext(Dispatchers.IO) {
                runtime.withRequest { req -> runtime.source.postImage(source, resource.toString(), req) }
            }
            try {
                withContext(Dispatchers.IO) {
                    val src = java.io.File(image.path())
                    src.copyTo(dest, overwrite = true)
                }
                dest.absolutePath
            } finally {
                runCatching { image.close() }
            }
        }.getOrNull()
    }
    val address = media.preview.ifBlank { media.url }
    if (address.startsWith("http://") || address.startsWith("https://")) {
        return runCatching { runtime.coverPath(source, address) }.getOrNull()
    }
    return null
}

/** 订阅单帖全屏媒体画廊：左右翻页，图片双指/双击缩放与放大后拖动，视频全屏播放，顶栏可下载帖子。 */
@Composable
private fun SubscriptionGalleryScreen(
    runtime: LeeParkRuntime,
    prefs: ParkPrefs,
    source: String,
    target: String,
    post: SubscriptionPost,
    initialIndex: Int,
    downloading: Boolean,
    onDownload: () -> Unit,
    onBack: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val start = initialIndex.coerceIn(0, (post.media.size - 1).coerceAtLeast(0))
    val pagerState = rememberPagerState(initialPage = start) { post.media.size }
    val scope = rememberCoroutineScope()
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize(),
            beyondViewportPageCount = 1,
        ) { index ->
            val media = post.media.getOrNull(index)
            if (media == null) {
                Box(Modifier.fillMaxSize())
            } else if (media.type == "video" || media.json.optJSONObject("resource") != null && media.type != "image") {
                if (index == pagerState.currentPage) {
                    val directUrl = media.url.takeIf { it.startsWith("http://") || it.startsWith("https://") }
                    PostVideoInline(
                        runtime = runtime,
                        source = source,
                        workId = post.json.optString("workId").ifBlank { post.id },
                        episodeId = media.json.optString("episodeId").ifBlank { media.json.optString("id").ifBlank { post.id } },
                        attachment = media.json,
                        directUrl = directUrl,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Box(Modifier.fillMaxSize().background(Color.Black))
                }
            } else {
                SubscriptionGalleryImage(runtime, source, post, media, index)
            }
        }
        Row(
            Modifier.align(Alignment.TopStart).fillMaxWidth().statusBarsPadding()
                .background(Color.Black.copy(alpha = 0.35f)).padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(42.dp).clip(androidx.compose.foundation.shape.CircleShape)
                    .clickable(onClick = onBack),
                contentAlignment = Alignment.Center,
            ) { ParkIcon("back", Color.White, Modifier.size(22.dp)) }
            Column(Modifier.weight(1f).padding(horizontal = 6.dp)) {
                Text(
                    post.title.ifBlank { "订阅媒体" },
                    color = Color.White, style = MiuixTheme.textStyles.body2,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "${pagerState.currentPage + 1}/${post.media.size}" + if (post.media.getOrNull(pagerState.currentPage)?.json?.optBoolean("previewOnly", false) == true || post.media.getOrNull(pagerState.currentPage)?.json?.optBoolean("locked", false) == true || post.locked) " · 仅原站预览" else "",
                    color = Color.White.copy(alpha = 0.75f), style = MiuixTheme.textStyles.footnote2,
                )
            }
            ParkTextButton(if (downloading) "下载中…" else "下载帖子", onDownload, enabled = !downloading, color = Color.White)
        }
        if (post.media.size > 1) {
            Row(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                ParkTextButton("上一项", {
                    if (pagerState.currentPage > 0) scope.launch { pagerState.animateScrollToPage(pagerState.currentPage - 1) }
                }, enabled = pagerState.currentPage > 0, color = Color.White)
                ParkTextButton("下一项", {
                    if (pagerState.currentPage < post.media.lastIndex) scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
                }, enabled = pagerState.currentPage < post.media.lastIndex, color = Color.White)
            }
        }
    }
}

@Composable
private fun SubscriptionGalleryImage(
    runtime: LeeParkRuntime,
    source: String,
    post: SubscriptionPost,
    media: SubscriptionPostMedia,
    index: Int,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var path by remember(source, media.preview, media.url, media.json.toString()) { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    var zoom by remember(path) { mutableStateOf(ReaderZoom()) }
    LaunchedEffect(source, media.json.toString(), retry) {
        loading = true; error = null
        val resolved = resolveSubscriptionMediaPath(runtime, source, media, context.cacheDir)
        path = resolved
        if (resolved == null) error = "媒体数据无效或暂不支持离线读取"
        loading = false
    }
    val w = viewport.width.toFloat().coerceAtLeast(1f)
    val h = viewport.height.toFloat().coerceAtLeast(1f)
    Box(
        Modifier.fillMaxSize().clipToBounds()
            .onSizeChanged { viewport = it }
            .pointerInput(path, w, h) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var lastPressed = 1
                    while (true) {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.count { it.pressed }
                        if (pressed == 0) break
                        val zoomChange = event.calculateZoom()
                        val panChange = event.calculatePan()
                        val centroid = event.calculateCentroid(useCurrent = true)
                        val pointerCountChanged = pressed != lastPressed
                        lastPressed = pressed
                        if (pressed >= 2 || zoom.scale > 1.001f) {
                            val deltaPan = if (pointerCountChanged) Offset.Zero else panChange
                            if (zoomChange != 1f || deltaPan != Offset.Zero) {
                                val focus = Offset(
                                    (if (centroid != Offset.Unspecified) centroid.x else w / 2f) - w / 2f,
                                    (if (centroid != Offset.Unspecified) centroid.y else h / 2f) - h / 2f,
                                )
                                zoom = ReaderZoomLogic.transformAt(zoom, zoomChange, deltaPan, focus.x, focus.y, w, h)
                                event.changes.forEach { change -> if (change.position != change.previousPosition || pressed >= 2) change.consume() }
                            }
                        }
                    }
                }
            }
            .pointerInput(path, w, h) {
                detectTapGestures(onDoubleTap = { offset ->
                    zoom = ReaderZoomLogic.toggleAt(zoom, offset.x - w / 2f, offset.y - h / 2f, w, h)
                })
            },
        contentAlignment = Alignment.Center,
    ) {
        val file = path
        when {
            loading -> Text("正在读取媒体…", color = Color.White, style = MiuixTheme.textStyles.body2)
            file != null -> {
                val blurred = media.json.optBoolean("blurred", false)
                ParkLocalImage(
                    file,
                    Modifier.fillMaxSize()
                        .graphicsLayer {
                            scaleX = zoom.scale; scaleY = zoom.scale
                            translationX = zoom.panX; translationY = zoom.panY
                        },
                    contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                )
                if (blurred) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.25f)))
            }
            else -> Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(error ?: "媒体数据无效", color = Color.White, style = MiuixTheme.textStyles.body2, textAlign = TextAlign.Center)
                ParkButton("重试", { retry++ }, Modifier.padding(top = 8.dp).height(40.dp))
                if (post.url.isNotBlank()) {
                    ParkTextButton("在原站打开", {
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(post.url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }
                    }, color = Color.White)
                }
            }
        }
        if (zoom.scale > 1.001f && file != null) {
            Text(
                "双击还原缩放",
                modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp),
                color = Color.White.copy(alpha = 0.7f), style = MiuixTheme.textStyles.footnote2,
            )
        }
    }
}

/** 订阅帖子短视频模式：把帖子内 video 媒体展开为竖滑流，使用 openPostVideo 或直链播放。 */
@Composable
private fun SubscriptionPostVideoScreen(
    runtime: LeeParkRuntime,
    prefs: ParkPrefs,
    source: String,
    target: String,
    title: String,
    initialPosts: List<SubscriptionPost> = emptyList(),
    onBack: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var posts by remember { mutableStateOf(initialPosts) }
    var cursor by remember { mutableStateOf<String?>(null) }
    var hasNext by remember { mutableStateOf(true) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val videos = remember(posts) { SubscriptionExtras.flattenPostVideos(source, posts.map { p ->
        ParkWork(source, p.id, p.title, p.media.firstOrNull()?.preview.orEmpty(), mediaKind = "video", rawJson = p.json.toString())
    }) }
    val pagerState = rememberPagerState { videos.size }

    fun loadMore(reset: Boolean) {
        if (loading) return
        if (!reset && !hasNext) return
        if (reset) { cursor = null; hasNext = true; if (videos.isEmpty()) posts = emptyList() }
        loading = true; error = null
        scope.launch {
            try {
                val params = JSONObject().put("cursor", if (reset) JSONObject.NULL else (cursor ?: JSONObject.NULL))
                val loaded = withContext(Dispatchers.IO) {
                    val result = runtime.browse(source, BrowseMethod.SUBSCRIPTION_POSTS, JSONArray().put(target).put(params).toString())
                    parseSubscriptionPosts(result.content.orEmpty())
                }
                posts = if (reset) loaded.first else (posts + loaded.first).distinctBy { it.id }
                cursor = loaded.second
                hasNext = loaded.third && cursor != null
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                error = sourceErrorText(t)
            } finally {
                loading = false
            }
        }
    }
    LaunchedEffect(initialPosts.isEmpty()) { if (initialPosts.isEmpty()) loadMore(true) }
    LaunchedEffect(pagerState.currentPage, videos.size, hasNext, loading) {
        if (videos.isNotEmpty() && pagerState.currentPage >= videos.size - 2 && hasNext && !loading) loadMore(false)
    }
    if (videos.isEmpty()) {
        ParkPage(title.ifBlank { "订阅短视频" }, onBack = onBack) {
            Column(Modifier.fillMaxSize().navigationBarsPadding()) {
                if (error != null) ParkError(error ?: "加载失败", onRetry = { loadMore(true) })
                else if (loading) ParkLoading("正在读取帖子视频…")
                else ParkEmpty("该订阅目标暂无帖子视频")
            }
        }
        return
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        VerticalPager(state = pagerState, modifier = Modifier.fillMaxSize(), beyondViewportPageCount = 0) { index ->
            val item = videos.getOrNull(index)
            if (item == null) Box(Modifier.fillMaxSize().background(Color.Black))
            else SubscriptionShortItem(runtime, prefs, source, item, active = pagerState.currentPage == index)
        }
        Row(
            Modifier.align(Alignment.TopStart).fillMaxWidth().statusBarsPadding().padding(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(42.dp).clip(androidx.compose.foundation.shape.CircleShape).background(Color.Black.copy(alpha = 0.4f))
                    .clickable(onClick = onBack),
                contentAlignment = Alignment.Center,
            ) { ParkIcon("back", Color.White, Modifier.size(22.dp)) }
            Text(
                "$title · 短视频 ${pagerState.currentPage + 1}/${videos.size}",
                modifier = Modifier.weight(1f).padding(start = 8.dp),
                color = Color.White, style = MiuixTheme.textStyles.body2, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun SubscriptionShortItem(
    runtime: LeeParkRuntime,
    prefs: ParkPrefs,
    source: String,
    item: ParkWork,
    active: Boolean,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val attachment = remember(item.rawJson) {
        runCatching { JSONObject(item.rawJson).optJSONArray("media")?.optJSONObject(0) ?: JSONObject() }.getOrDefault(JSONObject())
    }
    val postId = remember(item.rawJson) { runCatching { JSONObject(item.rawJson).optString("postId").ifBlank { item.id } }.getOrDefault(item.id) }
    val mediaIndex = remember(item.rawJson) { runCatching { JSONObject(item.rawJson).optInt("postVideoMediaIndex", 0) }.getOrDefault(0) }
    val episodeId = attachment.optString("episodeId").ifBlank { "media:$mediaIndex" }
    val directUrl = attachment.optString("url").takeIf { it.startsWith("http://") || it.startsWith("https://") }
    var location by remember(item.id) { mutableStateOf<String?>(null) }
    var status by remember(item.id) { mutableStateOf("正在解析帖子视频…") }
    var playing by remember(item.id) { mutableStateOf(false) }
    var position by remember(item.id) { mutableStateOf(0L) }
    var duration by remember(item.id) { mutableStateOf(0L) }
    var muted by remember { mutableStateOf(prefs.shortMuted) }
    val player = remember(item.id) { ExoPlayer.Builder(context).build() }
    DisposableEffect(item.id) {
        onDispose { runCatching { player.release() } }
    }
    LaunchedEffect(item.id, active) {
        if (!active) {
            runCatching { player.pause() }
            return@LaunchedEffect
        }
        if (location == null) {
            status = "正在解析帖子视频…"
            val resolved = withContext(Dispatchers.IO) {
                runCatching {
                    val payload = JSONObject(attachment.toString()).apply {
                        put("type", "video")
                        if (optJSONObject("resource") == null && optString("url").isBlank()) put("url", directUrl ?: "")
                        if (optString("episodeId").isBlank()) put("episodeId", episodeId)
                    }
                    val opened = runtime.withRequest { req -> runtime.source.openPostVideo(source, postId, episodeId, payload.toString(), req) }
                    val loc = opened.location()
                    runCatching { opened.close() }
                    loc
                }.getOrNull()?.takeIf { it.isNotBlank() } ?: directUrl
            }
            location = resolved
            if (resolved == null) {
                status = "该帖子媒体没有可播放地址"
                return@LaunchedEffect
            }
        }
        val loc = location ?: return@LaunchedEffect
        runCatching {
            if (player.mediaItemCount == 0) {
                player.setMediaItem(MediaItem.fromUri(loc))
                player.repeatMode = Player.REPEAT_MODE_ONE
                player.volume = if (muted) 0f else 1f
                player.prepare()
            }
            player.playWhenReady = true
        }
    }
    LaunchedEffect(active, muted) {
        runCatching { player.volume = if (muted) 0f else 1f }
    }
    LaunchedEffect(item.id) {
        while (true) {
            playing = player.isPlaying
            position = player.currentPosition.coerceAtLeast(0L)
            duration = player.duration.coerceAtLeast(0L)
            if (!active && player.isPlaying) runCatching { player.pause() }
            kotlinx.coroutines.delay(300)
        }
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        val loc = location
        if (loc != null) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx -> android.view.SurfaceView(ctx).also { player.setVideoSurfaceView(it) } },
                update = { player.setVideoSurfaceView(it) },
            )
            Box(Modifier.fillMaxSize().clickable {
                if (player.isPlaying) player.pause() else player.play()
            })
            Column(
                Modifier.align(Alignment.BottomStart).fillMaxWidth().navigationBarsPadding()
                    .background(Color.Black.copy(alpha = 0.45f)).padding(12.dp),
            ) {
                ParkProgressBar(position, duration, Modifier.fillMaxWidth(), enabled = duration > 0) { fraction ->
                    if (duration > 0) player.seekTo((duration * fraction).toLong())
                }
                Text(item.title, color = Color.White, style = MiuixTheme.textStyles.body1, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("$source · 帖子视频", modifier = Modifier.weight(1f), color = Color.White.copy(alpha = 0.8f), style = MiuixTheme.textStyles.footnote2)
                    ParkTextButton(if (muted) "静音" else "声音", { muted = !muted; prefs.changeShortMuted(muted) }, color = Color.White)
                    Box(
                        Modifier.size(42.dp).clip(androidx.compose.foundation.shape.CircleShape).background(Color.White.copy(alpha = 0.16f))
                            .clickable { if (player.isPlaying) player.pause() else player.play() },
                        contentAlignment = Alignment.Center,
                    ) { ParkIcon(if (playing) "pause" else "play", Color.White, Modifier.size(20.dp)) }
                }
            }
        } else {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(status, color = Color.White, style = MiuixTheme.textStyles.body2, textAlign = TextAlign.Center)
            }
        }
    }
}

/** 订阅相册（Rust BrowseMethod.SUBSCRIPTION_MEDIA）：旧版 openMediaAlbum 订阅模式的原生实现。 */
@Composable
private fun SubscriptionAlbumScreen(
    runtime: LeeParkRuntime,
    db: ParkDb,
    prefs: ParkPrefs,
    source: String,
    title: String,
    target: String,
    onBack: () -> Unit,
    onOpenWork: (ParkWork) -> Unit = {},
) {
    val colors = MiuixTheme.colorScheme
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var works by remember { mutableStateOf<List<ParkWork>>(emptyList()) }
    var page by remember { mutableIntStateOf(0) }
    var cursor by remember { mutableStateOf<String?>(null) }
    var hasNext by remember { mutableStateOf(true) }
    var loading by remember { mutableStateOf(false) }
    var loadingMore by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    var mediaFilter by remember { mutableStateOf("all") }
    var collapseGroups by remember { mutableStateOf(prefs.albumCollapsed) }
    var dateQuick by remember { mutableStateOf("all") }
    var dateFromMs by remember { mutableStateOf<Long?>(null) }
    var dateToMs by remember { mutableStateOf<Long?>(null) }
    var datePickerTarget by remember { mutableStateOf<String?>(null) }
    var showBlocked by remember { mutableStateOf(false) }
    var blockSettings by remember { mutableStateOf(JSONObject()) }
    val scrollKey = "subalbum:$source:$target"
    val scrollStart = remember(scrollKey) { ParkAlbumScrollMemory.read(scrollKey) }
    val gridState = rememberLazyGridState(scrollStart.first, scrollStart.second)
    DisposableEffect(gridState, scrollKey) {
        onDispose {
            ParkAlbumScrollMemory.save(scrollKey, gridState.firstVisibleItemIndex, gridState.firstVisibleItemScrollOffset)
        }
    }
    LaunchedEffect(Unit) {
        blockSettings = withContext(Dispatchers.IO) {
            runCatching { JSONObject(java.io.File(context.filesDir, "park/settings.json").readText()) }.getOrDefault(JSONObject())
        }
    }
    val seenCursors = remember { mutableSetOf<String>() }

    fun load(reset: Boolean) {
        if (loading || loadingMore) return
        if (reset) {
            loading = true; error = null; page = 0; cursor = null; hasNext = true; seenCursors.clear(); works = emptyList()
        } else {
            if (!hasNext) return
            loadingMore = true
        }
        scope.launch {
            try {
                val nextPage = if (reset) 1 else page + 1
                val args = buildSubscriptionAlbumArgs(target, nextPage, cursor)
                val loaded = withContext(Dispatchers.IO) {
                    val raw = runtime.browse(source, BrowseMethod.SUBSCRIPTION_MEDIA, args).content.orEmpty()
                    parseSubscriptionAlbumPage(source, raw)
                }
                works = mergeSubscriptionAlbumWorks(source, if (reset) emptyList() else works, loaded.works)
                page = nextPage
                val next = loaded.nextCursor
                val nextOk = loaded.hasNext && next != null && seenCursors.add(next)
                if (loaded.hasNext && !nextOk) error = "分页链接无效"
                cursor = next
                hasNext = nextOk
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                error = t.message ?: sourceErrorText(t)
            } finally {
                loading = false
                loadingMore = false
            }
        }
    }
    LaunchedEffect(source, target, retry) { load(true) }

    val visibleWorks = remember(works, dateFromMs, dateToMs) {
        val from = dateFromMs
        val to = dateToMs
        works.filter { work ->
            if (from == null && to == null) true else {
                val ts = albumWorkTimestamp(work) ?: return@filter false
                (from == null || ts >= from) && (to == null || ts <= to)
            }
        }
    }
    val shownWorks = remember(visibleWorks, showBlocked, blockSettings) {
        if (showBlocked || blockSettings.length() == 0) visibleWorks
        else visibleWorks.filter { !ParkBlocklist.isBlocked(blockSettings, it) }
    }
    val displayEntries = remember(shownWorks, mediaFilter, collapseGroups) {
        buildAlbumEntries(shownWorks, mediaFilter, collapseGroups)
    }

    ParkPage(
        title = "$title · 相册",
        onBack = onBack,
        actions = {
            ParkTextButton("刷新", { retry++ }, enabled = !loading && !loadingMore)
        },
    ) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ParkChip("全部", mediaFilter == "all") { mediaFilter = "all" }
                ParkChip("照片", mediaFilter == "image") { mediaFilter = "image" }
                ParkChip("视频", mediaFilter == "video") { mediaFilter = "video" }
                ParkChip("收起同作品媒体", collapseGroups) {
                    collapseGroups = !collapseGroups
                    prefs.changeAlbumCollapsed(collapseGroups)
                }
                ParkChip(if (showBlocked) "已显示屏蔽" else "显示屏蔽", showBlocked) { showBlocked = !showBlocked }
            }
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val now = System.currentTimeMillis()
                ParkChip("全部时间", dateQuick == "all") { dateQuick = "all"; dateFromMs = null; dateToMs = null }
                ParkChip("近7天", dateQuick == "7d") { dateQuick = "7d"; dateFromMs = now - 7L * 24 * 3600 * 1000; dateToMs = null }
                ParkChip("近30天", dateQuick == "30d") { dateQuick = "30d"; dateFromMs = now - 30L * 24 * 3600 * 1000; dateToMs = null }
                ParkChip("起始 ${albumFormatDay(dateFromMs)}", dateQuick == "custom" && dateFromMs != null) { datePickerTarget = "from" }
                ParkChip("结束 ${albumFormatDay(dateToMs)}", dateQuick == "custom" && dateToMs != null) { datePickerTarget = "to" }
                if (dateFromMs != null || dateToMs != null) {
                    ParkTextButton("清除", { dateFromMs = null; dateToMs = null; dateQuick = "all" })
                }
            }
            error?.let {
                Text(it, modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp), color = colors.error, style = MiuixTheme.textStyles.footnote1)
            }
            when {
                loading && works.isEmpty() -> ParkLoading("正在加载订阅相册…")
                works.isEmpty() && !loading -> ParkEmpty("订阅相册没有内容" + if (error != null) "，可重试" else "")
                else -> {
                    if (displayEntries.isEmpty()) {
                        Text("当前筛选条件下没有匹配媒体", modifier = Modifier.padding(16.dp), color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.body2)
                    }
                    val gridLastIndex = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
                    LaunchedEffect(gridLastIndex, gridState.layoutInfo.totalItemsCount, hasNext, loadingMore, loading) {
                        if (gridLastIndex >= 0 && gridLastIndex >= gridState.layoutInfo.totalItemsCount - 6 && hasNext && !loadingMore && !loading) {
                            load(false)
                        }
                    }
                    LazyVerticalGrid(
                        state = gridState,
                        columns = GridCells.Fixed(prefs.albumColumns.coerceIn(1, 6)),
                        modifier = Modifier.fillMaxSize().navigationBarsPadding(),
                        contentPadding = PaddingValues(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        gridItems(
                            displayEntries,
                            key = { "${it.work.id}:${it.mediaIndex}:${it.media.id}:${it.count}:${collapseGroups}" },
                        ) { entry ->
                            AlbumGridTile(entry, collapseGroups, colors, runtime) {
                                onOpenWork(entry.work)
                            }
                        }
                        if (hasNext || loadingMore) {
                            item(key = "album-more", span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                                Box(Modifier.fillMaxWidth().padding(10.dp), contentAlignment = Alignment.Center) {
                                    ParkButton(
                                        if (loadingMore) "加载中…" else "加载更多",
                                        { load(false) },
                                        Modifier.width(160.dp).height(40.dp),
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
            java.util.Calendar.getInstance().apply { set(pickerYear, pickerMonth, 1) }
                .getActualMaximum(java.util.Calendar.DAY_OF_MONTH).coerceAtLeast(1)
        }
        val dayChoices = remember(maxDay) { (1..maxDay).toList() }
        ParkBottomSheet(
            show = dateTarget != null,
            onDismiss = { datePickerTarget = null },
            title = if (dateTarget == "from") "选择起始日期" else "选择结束日期",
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

/** 订阅/相册帖子内嵌视频：优先 openPostVideo（Rust 代理/权限），否则直链；Media3 ExoPlayer + SurfaceView，循环播放。 */
@Composable
fun PostVideoInline(
    runtime: LeeParkRuntime,
    source: String,
    workId: String,
    episodeId: String,
    attachment: JSONObject,
    directUrl: String?,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember(episodeId, attachment.toString()) { mutableStateOf("正在解析帖子视频…") }
    var location by remember(episodeId, attachment.toString()) { mutableStateOf<String?>(null) }
    var postVideo by remember(episodeId) { mutableStateOf<PostVideo?>(null) }
    LaunchedEffect(episodeId, attachment.toString(), directUrl) {
        status = "正在解析帖子视频…"
        location = null
        try {
            val parsed = JSONObject(attachment.toString()).apply {
                put("type", "video")
                if (!has("resource") && optJSONObject("resource") == null && isNull("url")) {
                    put("url", directUrl ?: "")
                }
                if (optString("episodeId").isBlank()) put("episodeId", episodeId)
            }
            val resolved = withContext(Dispatchers.IO) {
                val opened = runtime.withRequest { req ->
                    runtime.source.openPostVideo(source, workId, episodeId, parsed.toString(), req)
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
            if (directUrl == null) status = "帖子视频解析失败：${sourceErrorText(t)}"
        }
        if (directUrl != null) location = directUrl else if (location == null) status = "该媒体没有可播放的视频地址"
    }
    DisposableEffect(episodeId) {
        onDispose {
            runCatching { postVideo?.close() }
            postVideo = null
        }
    }
    val loc = location
    if (loc == null) {
        Box(modifier.background(Color.Black), contentAlignment = Alignment.Center) {
            Text(status, modifier = Modifier.padding(8.dp), color = Color.White, style = MiuixTheme.textStyles.footnote2, textAlign = TextAlign.Center, maxLines = 4)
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
            kotlinx.coroutines.delay(500)
        }
    }
    Box(modifier.background(Color.Black)) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                android.view.SurfaceView(ctx).also { player.setVideoSurfaceView(it) }
            },
            update = { player.setVideoSurfaceView(it) },
        )
        Box(
            Modifier.fillMaxSize().clickable {
                if (player.isPlaying) player.pause() else player.play()
            },
        )
        if (duration > 0) {
            ParkProgressBar(position, duration, Modifier.align(Alignment.BottomCenter).padding(horizontal = 4.dp)) { fraction ->
                player.seekTo((duration * fraction).toLong())
            }
        }
        Text(
            if (playing) "⟳ 循环" else "已暂停",
            modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).clip(RoundedCornerShape(6.dp)).background(Color.Black.copy(alpha = 0.5f)).padding(horizontal = 6.dp, vertical = 2.dp),
            color = Color.White, style = MiuixTheme.textStyles.footnote2,
        )
    }
}

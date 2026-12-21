package com.holyvideo.app.leepark

import android.content.Context
import android.content.res.Configuration
import androidx.compose.foundation.background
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
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import uniffi.park_ffi.BrowseMethod

val parkDomainNames = mapOf(
    "feed" to "吃瓜", "gallery" to "三次元美图", "illustration" to "二次元美图",
    "doujin" to "本子", "anime" to "里番", "jav" to "JAV", "adult" to "成人视频",
    "shortvideo" to "短视频", "aiDrama" to "AI短剧", "recording" to "录播", "live" to "直播",
    "asmr" to "音声", "novel" to "小说", "tavern" to "酒馆", "onlineGame" to "在线游戏",
    "game" to "游戏资源", "other" to "创作社区",
)

data class SourceSite(
    val key: String,
    val name: String,
    val category: String,
    val type: String,
    val description: String,
    val enabled: Boolean,
    val unavailable: Boolean,
    val feed: Boolean,
    val search: Boolean,
    val detail: Boolean,
    val color: Int?,
    val browserOnly: Boolean,
    val reverseOnly: Boolean,
    val rankingOnly: Boolean,
) {
    companion object {
        fun parseArray(raw: String): List<SourceSite> = runCatching {
            val array = if (raw.trimStart().startsWith("[")) JSONArray(raw) else JSONObject(raw).optJSONArray("sources") ?: JSONArray()
            val out = mutableListOf<SourceSite>()
            for (i in 0 until array.length()) {
                val o = array.optJSONObject(i) ?: continue
                val key = o.optString("key")
                if (key.isBlank()) continue
                out.add(
                    SourceSite(
                        key = key,
                        name = o.optString("name").ifBlank { key },
                        category = o.optString("category"),
                        type = o.optString("type"),
                        description = o.optString("description"),
                        enabled = o.optBoolean("enabled", true),
                        unavailable = o.optBoolean("unavailable", false),
                        feed = o.optBoolean("feed", false),
                        search = o.optBoolean("search", false),
                        detail = o.optBoolean("detail", false),
                        color = parseColor(o.optString("color")),
                        browserOnly = o.has("browser") && o.optBoolean("browser", false),
                        reverseOnly = o.optBoolean("reverseOnly", false) || o.optBoolean("reverseSearchOnly", false),
                        rankingOnly = o.optBoolean("rankingOnly", false),
                    )
                )
            }
            out
        }.getOrDefault(emptyList())
    }
}

private fun parseColor(text: String): Int? = runCatching {
    if (text.isBlank()) return@runCatching null
    val cleaned = text.trim().removePrefix("#")
    when (cleaned.length) {
        6 -> (0xFF000000.toInt() or cleaned.toLong(16).toInt())
        8 -> cleaned.toLong(16).toInt()
        else -> null
    }
}.getOrNull()

@Composable
fun DiscoverScreen(
    runtime: LeeParkRuntime,
    prefs: ParkPrefs,
    refreshTick: Int,
    onOpenSource: (String, String, String, String) -> Unit,
    onSearch: (String) -> Unit,
    onOpenWork: (ParkWork) -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val context = LocalContext.current
    var sites by remember { mutableStateOf<List<SourceSite>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var domain by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    var retry by remember { mutableIntStateOf(0) }

    LaunchedEffect(refreshTick, retry) {
        loading = true
        error = null
        try {
            val raw = withContext(Dispatchers.IO) { runtime.discoverySourcesJson() }
            sites = SourceSite.parseArray(raw)
        } catch (t: Throwable) {
            error = t.message ?: "站点清单加载失败"
        } finally {
            loading = false
        }
    }

    val categories = remember(sites) {
        sites.map { it.category }.filter { it.isNotBlank() }.distinct()
            .sortedBy { parkDomainNames[it] ?: it }
    }
    val shown = remember(sites, domain) {
        sites.filter { (domain == null || it.category == domain) && it.enabled }
            .sortedBy { it.name.lowercase() }
    }
    val columns = if (context.resources.configuration.screenWidthDp >= 600) 3 else 2

    Box(Modifier.fillMaxSize().background(colors.background)) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("发现", color = colors.onSurface, style = MiuixTheme.textStyles.title1)
                        Text(
                            "本地分类导航 · ${sites.size} 个内置与已安装站点",
                            modifier = Modifier.padding(top = 2.dp),
                            color = colors.onSurfaceVariantSummary,
                            style = MiuixTheme.textStyles.footnote1,
                        )
                    }
                    Box(
                        Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(colors.surfaceContainer)
                            .clickable { onSearch("") },
                        contentAlignment = Alignment.Center,
                    ) { ParkIcon("search", colors.onSurface, Modifier.size(22.dp)) }
                }
                Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    ParkTextField(
                        value = query, onValueChange = { query = it },
                        modifier = Modifier.weight(1f), label = "搜索作品或输入关键词",
                    )
                    Spacer(Modifier.width(8.dp))
                    ParkButton("搜索", { onSearch(query.trim()) }, Modifier.height(48.dp))
                }
            }
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ParkChip("全部", domain == null) { domain = null }
                categories.forEach { key ->
                    ParkChip(parkDomainNames[key] ?: key, domain == key) { domain = key }
                }
            }
            when {
                loading -> ParkLoading("正在读取站点清单…")
                error != null -> ParkError("站点清单加载失败：$error", onRetry = { retry++ })
                shown.isEmpty() -> ParkEmpty("这个分类下没有可用站点")
                else -> {
                    LazyColumn(
                        Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 104.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (domain == null && prefs.shortPreload >= 0) {
                            item("quick") {
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    QuickEntry("短视频", "play", colors.primary) { onSearch("") }
                                    QuickEntry("音声", "audio", Color(0xFF765A80)) { domain = "asmr" }
                                    QuickEntry("小说", "book", Color(0xFF2E7D5B)) { domain = "novel" }
                                    QuickEntry("酒馆", "tavern", Color(0xFFB05A3C)) { domain = "tavern" }
                                }
                            }
                        }
                        listItems(shown, key = { it.key }) { site ->
                            ParkCard(onClick = {
                                if (site.unavailable) return@ParkCard
                                onOpenSource(site.key, site.name, site.type, site.category)
                            }) {
                                Row(
                                    Modifier.fillMaxWidth().padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Box(
                                        Modifier.size(46.dp).clip(RoundedCornerShape(14.dp))
                                            .background(Color(site.color ?: colors.primary.toArgbInt())),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            site.name.take(1).uppercase(),
                                            color = Color.White,
                                            style = MiuixTheme.textStyles.title3,
                                        )
                                    }
                                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                site.name,
                                                modifier = Modifier.weight(1f, fill = false),
                                                color = colors.onSurface,
                                                style = MiuixTheme.textStyles.body1,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            if (site.reverseOnly) {
                                                ParkBadge("反搜", modifier = Modifier.padding(start = 6.dp))
                                            }
                                            if (site.rankingOnly) {
                                                ParkBadge("排行", color = colors.onSurfaceVariantSummary, modifier = Modifier.padding(start = 6.dp))
                                            }
                                        }
                                        Text(
                                            site.description.ifBlank { parkDomainNames[site.category] ?: site.type },
                                            modifier = Modifier.padding(top = 2.dp),
                                            color = colors.onSurfaceVariantSummary,
                                            style = MiuixTheme.textStyles.footnote1,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    if (site.unavailable) {
                                        Text("不可用", color = colors.error, style = MiuixTheme.textStyles.footnote2)
                                    } else {
                                        ParkIcon("chevron", colors.onSurfaceVariantSummary, Modifier.size(18.dp))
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

private fun Color.toArgbInt(): Int = this.toArgb()

@Composable
private fun androidx.compose.foundation.layout.RowScope.QuickEntry(
    label: String, icon: String, tint: Color, onClick: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    Column(
        Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).background(colors.surfaceContainer)
            .clickable(onClick = onClick).padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        ParkIcon(icon, tint, Modifier.size(22.dp))
        Text(label, modifier = Modifier.padding(top = 4.dp), color = colors.onSurface, style = MiuixTheme.textStyles.footnote1)
    }
}

/** 单站点浏览：内置源由 Rust QuickJS 运行时执行 feed/search，分页加载。 */
@Composable
fun SourceBrowseScreen(
    runtime: LeeParkRuntime,
    db: ParkDb,
    prefs: ParkPrefs,
    screen: ParkScreen.SourceBrowse,
    onBack: () -> Unit,
    onOpenWork: (ParkWork) -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val context = LocalContext.current
    var manifest by remember { mutableStateOf<JSONObject?>(null) }
    var feeds by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var feedKey by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var items by remember { mutableStateOf<List<ParkWork>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var loadingMore by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var page by remember { mutableIntStateOf(1) }
    var cursor by remember { mutableStateOf<String?>(null) }
    var hasNext by remember { mutableStateOf(false) }
    var rankingMode by remember { mutableStateOf(false) }
    var rankOffset by remember { mutableIntStateOf(0) }
    var accountOpen by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val gridColumns = if (prefs.gridColumns > 0) prefs.gridColumns
    else if (context.resources.configuration.screenWidthDp >= 600) 4 else 2

    suspend fun load(reset: Boolean) {
        if (reset) {
            loading = true; error = null; items = emptyList(); page = 1; cursor = null; hasNext = false; rankOffset = 0
        } else {
            if (!hasNext || loadingMore) return
            loadingMore = true
        }
        try {
            val result = withContext(Dispatchers.IO) {
                val args: String
                val method: BrowseMethod
                if (searching && query.isNotBlank()) {
                    method = BrowseMethod.SEARCH
                    val option = JSONObject().apply {
                        put("page", page)
                        if (cursor != null) put("cursor", cursor!!) else put("cursor", JSONObject.NULL)
                        put("options", JSONObject())
                        put("common", JSONObject())
                        put("keyword", query.trim())
                        put("filters", JSONObject())
                    }
                    args = JSONArray().put(option).toString()
                } else {
                    method = if (rankingMode) BrowseMethod.RANKING else BrowseMethod.FEED
                    val option = JSONObject().apply {
                        put("page", page)
                        if (cursor != null) put("cursor", cursor!!) else put("cursor", JSONObject.NULL)
                        put("options", JSONObject())
                        put("common", JSONObject())
                        if (rankingMode) put("offset", rankOffset)
                    }
                    args = JSONArray().put(feedKey).put(option).toString()
                }
                runtime.browse(screen.source, method, args)
            }
            val content = result.content ?: ""
            val parsed = withContext(Dispatchers.Default) { parseBrowseItems(screen.source, content) }
            val root = runCatching { JSONObject(content) }.getOrNull()
            val nextCursor = root?.optString("cursor")?.takeIf { it.isNotBlank() && !root.isNull("cursor") }
            val next = root?.optBoolean("hasNext", false) ?: false
            if (next && nextCursor == cursor) hasNext = false else {
                hasNext = next
                cursor = nextCursor
            }
            items = if (reset) parsed else (items + parsed).distinctBy { it.id }
            if (rankingMode) {
                if (reset) rankOffset = 0
                rankOffset += parsed.size
            }
            if (parsed.isNotEmpty()) page += 1
        } catch (t: Throwable) {
            error = sourceErrorText(t)
        } finally {
            loading = false
            loadingMore = false
        }
    }

    LaunchedEffect(screen.source) {
        loading = true
        try {
            val raw = withContext(Dispatchers.IO) { runtime.sourceManifestJson(screen.source) }
            val obj = JSONObject(raw)
            manifest = obj
            val feedArray = obj.optJSONArray("feeds")
            val list = mutableListOf<Pair<String, String>>()
            if (feedArray != null) {
                for (i in 0 until feedArray.length()) {
                    val f = feedArray.optJSONObject(i) ?: continue
                    val key = f.optString("key")
                    if (key.isNotBlank()) list.add(key to f.optString("label").ifBlank { key })
                }
            }
            var boardMode = false
            if (list.isEmpty()) {
                val rankings = obj.optJSONArray("rankings")
                if (rankings != null) {
                    for (i in 0 until rankings.length()) {
                        val f = rankings.optJSONObject(i) ?: continue
                        val key = f.optString("key")
                        if (key.isNotBlank()) list.add(key to f.optString("label").ifBlank { key })
                    }
                    boardMode = list.isNotEmpty()
                }
            }
            rankingMode = boardMode
            feeds = list
            feedKey = obj.optString("defaultFeed").takeIf { key -> list.any { it.first == key } }
                ?: list.firstOrNull()?.first ?: "browse"
            searching = false
        } catch (t: Throwable) {
            manifest = null
            error = sourceErrorText(t)
            loading = false
            return@LaunchedEffect
        }
        load(true)
    }

    ParkPage(
        title = manifest?.optString("name")?.ifBlank { screen.name } ?: screen.name,
        onBack = onBack,
        actions = {
            ParkTextButton("搜索", {
                searching = !searching
                if (searching) {
                    scope.launch { load(true) }
                } else {
                    query = ""
                    scope.launch { load(true) }
                }
            })
            ParkTextButton("账号", { accountOpen = true })
        },
    ) {
        Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            if (searching) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    ParkTextField(
                        value = query, onValueChange = { query = it },
                        modifier = Modifier.weight(1f), label = "在 ${screen.name} 内搜索",
                    )
                    Spacer(Modifier.width(8.dp))
                    ParkButton("搜索", { scope.launch { load(true) } }, Modifier.height(48.dp), enabled = query.isNotBlank())
                }
            } else if (feeds.size > 1) {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    feeds.forEach { (key, label) ->
                        ParkChip(label, feedKey == key) {
                            if (feedKey != key) {
                                feedKey = key
                                scope.launch { load(true) }
                            }
                        }
                    }
                }
            }
            val detail = manifest?.optString("description").orEmpty()
            if (detail.isNotBlank()) {
                Text(
                    detail,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                    color = colors.onSurfaceVariantSummary,
                    style = MiuixTheme.textStyles.footnote1,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            when {
                loading -> ParkLoading("正在加载 ${screen.name}…")
                error != null -> ParkError(error ?: "加载失败", onRetry = { scope.launch { load(true) } })
                items.isEmpty() -> ParkEmpty("没有找到作品，换个关键词或筛选后再试")
                else -> LazyVerticalGrid(
                    columns = GridCells.Fixed(gridColumns),
                    modifier = Modifier.fillMaxSize().navigationBarsPadding(),
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 28.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    gridItems(items, key = { "${it.source}:${it.id}" }) { work ->
                        ParkWorkCard(work, prefs, runtime) { onOpenWork(work) }
                    }
                    if (hasNext) {
                        item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                            Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                                ParkButton(
                                    if (loadingMore) "加载中…" else "加载更多",
                                    {
                                        scope.launch { load(false) }
                                    },
                                    Modifier.width(160.dp),
                                    enabled = !loadingMore,
                                    primary = false,
                                )
                            }
                        }
                    }
                }
            }
        }
        if (accountOpen) AccountSheet(runtime, screen.source) { accountOpen = false }
        }
    }
}

@Composable
private fun AccountSheet(runtime: LeeParkRuntime, source: String, onDismiss: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var account by remember { mutableStateOf<uniffi.park_ffi.SiteAccount?>(null) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    LaunchedEffect(source, reload) {
        loading = true; error = null
        try {
            account = withContext(Dispatchers.IO) {
                runtime.withRequest { req -> runtime.source.siteAccount(source, req) }
            }
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            throw cancel
        } catch (t: Throwable) {
            error = sourceErrorText(t)
        } finally { loading = false }
    }
    ParkBottomSheet(true, onDismiss, title = "站点账号") {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            when {
                loading -> Text("正在读取账号状态…", color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1)
                error != null -> Text(error ?: "", color = colors.error, style = MiuixTheme.textStyles.footnote1)
                else -> {
                    val acc = account
                    if (acc == null) Text("该站点未提供账号接口", color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1)
                    else {
                        Text(
                            if (acc.loggedIn) "已登录${if (acc.name.isNotBlank()) "：${acc.name}" else ""}" else "当前未登录",
                            color = colors.onSurface,
                            style = MiuixTheme.textStyles.body1,
                        )
                        Text(
                            if (acc.configured) "该站点已声明账号能力；原生提供状态查看与退出登录，表单登录/验证码仍由旧版界面完成。" else "该站点未声明账号配置。",
                            modifier = Modifier.padding(top = 4.dp),
                            color = colors.onSurfaceVariantSummary,
                            style = MiuixTheme.textStyles.footnote1,
                        )
                    }
                }
            }
            message?.let { Text("✓ $it", modifier = Modifier.padding(top = 6.dp), color = colors.primary, style = MiuixTheme.textStyles.footnote1) }
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val acc = account
                if (acc?.loggedIn == true) {
                    ParkButton("退出登录", {
                        scope.launch {
                            try {
                                withContext(Dispatchers.IO) {
                                    runtime.withRequest { req -> runtime.source.signOut(source, req) }
                                }
                                message = "已退出登录"; reload++
                            } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
                            catch (t: Throwable) { message = "退出失败：${sourceErrorText(t)}" }
                        }
                    }, Modifier.height(42.dp), primary = false)
                }
                ParkButton("旧版登录/管理", { LeeparkLegacyBridge.openLegacy(context) }, Modifier.height(42.dp), primary = false)
                ParkButton("关闭", onDismiss, Modifier.height(42.dp), primary = false)
            }
        }
    }
}

@Composable
fun ParkWorkCard(work: ParkWork, prefs: ParkPrefs, runtime: LeeParkRuntime? = null, onClick: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    var coverPath by remember(work.source, work.cover, runtime) { mutableStateOf<String?>(null) }
    LaunchedEffect(work.source, work.cover, runtime) {
        coverPath = runtime?.coverPath(work.source, work.cover)
    }
    Column(
        Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(colors.surfaceContainer)
            .clickable(onClick = onClick),
    ) {
        ParkCover(
            coverPath ?: work.cover,
            Modifier.fillMaxWidth().aspectRatio(0.72f),
            placeholder = work.title,
        )
        Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(
                work.title,
                color = colors.onSurface,
                style = MiuixTheme.textStyles.body2,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val kind = work.mediaKind.ifBlank { work.category }
            if (kind.isNotBlank()) {
                Text(
                    parkDomainNames[kind] ?: kind,
                    modifier = Modifier.padding(top = 2.dp),
                    color = colors.onSurfaceVariantSummary,
                    style = MiuixTheme.textStyles.footnote2,
                    maxLines = 1,
                )
            }
        }
    }
}

/** 聚合搜索 + 本地书库搜索。 */
@Composable
fun SearchScreen(
    runtime: LeeParkRuntime,
    db: ParkDb,
    prefs: ParkPrefs,
    screen: ParkScreen.Search,
    onBack: () -> Unit,
    onOpenWork: (ParkWork) -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    var query by remember { mutableStateOf("") }
    var localResults by remember { mutableStateOf<List<ParkWork>>(emptyList()) }
    var results by remember { mutableStateOf<List<Pair<String, ParkWork>>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var searched by remember { mutableStateOf(false) }
    var sites by remember { mutableStateOf<List<SourceSite>>(emptyList()) }
    var selectedSource by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        sites = runCatching { withContext(Dispatchers.IO) { SourceSite.parseArray(runtime.discoverySourcesJson()) } }
            .getOrDefault(emptyList())
            .filter { it.search && it.enabled && !it.unavailable && !it.browserOnly }
    }

    fun runSearch() {
        val word = query.trim()
        if (word.isEmpty() || loading) return
        loading = true; error = null; searched = true
        results = emptyList()
        localResults = db.search(word)
        scope.launch {
            try {
                val targets = sites.filter { selectedSource == null || it.key == selectedSource }.take(10)
                val found = withContext(Dispatchers.IO) {
                    coroutineScope {
                        targets.map { site ->
                            async {
                                runCatching {
                                    val option = JSONObject().apply {
                                        put("page", 1)
                                        put("cursor", JSONObject.NULL)
                                        put("options", JSONObject())
                                        put("common", JSONObject())
                                        put("keyword", word)
                                        put("filters", JSONObject())
                                    }
                                    val raw = runtime.browse(site.key, BrowseMethod.SEARCH, JSONArray().put(option).toString())
                                    parseBrowseItems(site.key, raw.content.orEmpty()).map { site.name to it }
                                }.getOrDefault(emptyList())
                            }
                        }.awaitAll().flatten()
                    }
                }
                results = found.distinctBy { it.second.source + "/" + it.second.id }
                if (targets.isEmpty()) error = "没有可用的搜索站点；试试打开旧版界面使用更多源"
            } catch (t: Throwable) {
                error = sourceErrorText(t)
            } finally {
                loading = false
            }
        }
    }

    ParkPage("搜索", onBack = onBack) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                ParkTextField(
                    value = query, onValueChange = { query = it },
                    modifier = Modifier.weight(1f), label = "搜索作品（各站聚合）",
                )
                Spacer(Modifier.width(8.dp))
                ParkButton("搜索", { runSearch() }, Modifier.height(48.dp), enabled = query.isNotBlank() && !loading)
            }
            if (sites.isNotEmpty()) {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ParkChip("全部站点", selectedSource == null) { selectedSource = null }
                    sites.forEach { site ->
                        ParkChip(site.name, selectedSource == site.key) { selectedSource = site.key }
                    }
                }
            }
            if (loading) {
                ParkLoading("正在搜索 ${sites.size} 个站点…")
            } else {
                LazyColumn(
                    Modifier.fillMaxSize().navigationBarsPadding(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (localResults.isNotEmpty()) {
                        item("local-title") { ParkSectionTitle("本地书库结果（${localResults.size}）") }
                        listItems(localResults, key = { "local:${it.source}:${it.id}" }) { work ->
                            SearchRow(work, "本地书库", runtime) { onOpenWork(work) }
                        }
                    }
                    if (searched && results.isNotEmpty()) {
                        item("web-title") { ParkSectionTitle("站点搜索（${results.size}）") }
                        listItems(results, key = { "web:${it.first}:${it.second.source}:${it.second.id}" }) { pair ->
                            SearchRow(pair.second, pair.first, runtime) { onOpenWork(pair.second) }
                        }
                    }
                    if (error != null) item("error") {
                        Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(error ?: "", color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.body2)
                        }
                    }
                    if (!loading && searched && localResults.isEmpty() && results.isEmpty()) item("empty") {
                        Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                            Text("没有找到匹配作品", color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.body2)
                        }
                    }
                    if (!searched) item("hint") {
                        Text(
                            "输入关键词后会对支持搜索的站点发起请求，同时检索本地已记住的作品。\n需要登录、验证码或浏览器模式的站点请在详情页使用「打开旧版界面」。",
                            modifier = Modifier.padding(8.dp),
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
private fun SearchRow(work: ParkWork, sourceName: String, runtime: LeeParkRuntime? = null, onClick: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    var coverPath by remember(work.source, work.cover, runtime) { mutableStateOf<String?>(null) }
    LaunchedEffect(work.source, work.cover, runtime) { coverPath = runtime?.coverPath(work.source, work.cover) }
    ParkCard(onClick = onClick) {
        Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            ParkCover(coverPath ?: work.cover, Modifier.size(width = 54.dp, height = 72.dp).clip(RoundedCornerShape(10.dp)), work.title)
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(work.title, color = colors.onSurface, style = MiuixTheme.textStyles.body1, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    sourceName,
                    modifier = Modifier.padding(top = 4.dp),
                    color = colors.primary,
                    style = MiuixTheme.textStyles.footnote1,
                    maxLines = 1,
                )
            }
        }
    }
}

/** 把 Rust uniffi 异常转成用户可读文案。 */
fun sourceErrorText(t: Throwable): String = when (t) {
    is uniffi.park_ffi.SourceFailure.Network, is uniffi.park_ffi.SourceFailure.Connection -> "网络连接失败，请检查网络或代理"
    is uniffi.park_ffi.SourceFailure.Timeout, is uniffi.park_ffi.SourceFailure.ReceiveTimeout -> "请求超时，请稍后重试"
    is uniffi.park_ffi.SourceFailure.ConfirmationRequired -> "站点需要浏览器确认，原生首版暂不支持，请打开旧版界面"
    is uniffi.park_ffi.SourceFailure.LoginRequired -> "该站点需要登录，请打开旧版界面完成登录"
    is uniffi.park_ffi.SourceFailure.Dns -> "域名解析失败"
    is uniffi.park_ffi.SourceFailure.Cancelled -> "请求已取消"
    is uniffi.park_ffi.SourceFailure.FirewallBlocked -> "站点拒绝了当前网络的访问"
    is uniffi.park_ffi.SourceFailure.AccessDenied -> "访问受限，请在原站检查权限"
    is uniffi.park_ffi.SourceFailure.NotFound -> "内容不存在或已被删除"
    is uniffi.park_ffi.SourceFailure.Limit -> "响应内容超出限制"
    is uniffi.park_ffi.SourceFailure.Parse -> "站点返回了无法解析的数据"
    is uniffi.park_ffi.SourceFailure.Unsupported -> "原生首版不支持该操作（可尝试打开旧版界面）"
    is uniffi.park_ffi.SourceFailure.Configuration -> "请求参数无效"
    is uniffi.park_ffi.SourceFailure.Storage -> "存储读写失败"
    is uniffi.park_ffi.SourceFailure.Unavailable -> "站点暂不可用，请稍后重试"
    else -> t.message?.takeIf { it.isNotBlank() } ?: "请求失败，请重试"
}

package com.hentaipark.hentai_park

import com.holyvideo.app.R
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.holyvideo.app.leepark.miuix3.*
import com.holyvideo.app.ui.compose.CatalogGlassPanel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.theme.MiuixTheme
import uniffi.park_ffi.*

internal class HomeShelves {
    var catalog by mutableStateOf<List<JSONObject>?>(null)
    var failed by mutableStateOf(false)
    var revision by mutableIntStateOf(0)
    val previews = mutableStateMapOf<String, HomeFeed>()
    var showBlocked by mutableStateOf(false)
    var translation by mutableStateOf(PageTranslation.Default)
}

private fun JSONArray?.names(): List<String> = buildList {
    val values = this@names ?: return@buildList
    for (i in 0 until values.length()) when (val value = values.opt(i)) {
        is String -> add(value)
        is JSONObject -> add(value.optString("name"))
    }
}.filter(String::isNotBlank)

internal fun JSONObject.filterTags(): List<String> = buildList {
    for (key in listOf("tags", "tagGroups")) {
        val values = optJSONArray(key) ?: continue
        for (i in 0 until values.length()) when (val tag = values.opt(i)) {
            is String -> add(tag)
            is JSONObject -> {
                val namespace = tag.optString("namespace")
                val names = tag.optJSONArray("tags")?.names() ?: listOf(tag.optString("name"))
                for (name in names.filter(String::isNotBlank)) add(if (namespace.isEmpty()) name else "$namespace:$name")
            }
        }
    }
}.distinct()

internal fun JSONObject.filterAuthors(): List<String> = buildList {
    addAll(optJSONArray("authors").names())
    for (key in listOf("uploader", "author")) (opt(key) as? String)?.let(::add)
    for (group in optJSONArray("tagGroups").objects()) if (group.optString("namespace") in setOf("artist", "author", "group"))
        addAll(group.optJSONArray("tags").names())
}.filter(String::isNotBlank).distinct()

internal fun ContentFilter.matchItem(source: String, item: JSONObject): String? =
    workMatch(source, item.optString("id"), item.optString("title"), item.filterTags(), item.filterAuthors())

/** 按源顺序投影发现页货架前缀：无规则时直接截取；有规则时取满 [limit] 条立即停止。 */
internal fun projectDiscoverPreviewRows(
    source: String,
    items: List<JSONObject>,
    limit: Int,
    showBlocked: Boolean,
    hasBlockRules: Boolean,
    match: (String, JSONObject) -> String?,
): List<JSONObject> {
    if (limit <= 0 || items.isEmpty()) return emptyList()
    if (showBlocked || !hasBlockRules) return items.take(limit)
    val result = ArrayList<JSONObject>(limit)
    for (item in items) {
        if (match(source, item) == null) {
            result.add(item)
            if (result.size >= limit) break
        }
    }
    return result
}

@Composable
internal fun LoadHomeSites(home: HomeShelves, prefs: ReaderPreferences, active: Boolean) {
    val context = LocalContext.current
    LaunchedEffect(home, active, home.revision) {
        if (!active || home.catalog != null) return@LaunchedEffect
        home.failed = false
        try {
            val sites = sourceCall(context) { s, r -> JSONArray(s.discoverySources(r)).objects() }
            // A failed manifest yields only a key and unavailable, with no category to display.
            if (sites.isNotEmpty() && sites.all { it.optBoolean("unavailable") }) home.failed = true
            else home.catalog = sites
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            RuntimeJournal.sourceFailure(RuntimeJournal.Event.SourceManifest, e)
            home.failed = true
        }
    }
}

/** 发现页货架网格：吃瓜/短视频/录播/音声 2 列 16:9；三次元/二次元/本子等竖版域名 3 列 7:10。 */
internal data class DiscoverShelfSpec(val columns: Int, val aspect: Float)

internal fun discoverShelfSpec(category: String): DiscoverShelfSpec = when (category) {
    "feed", "shortvideo", "recording", "asmr", "live", "aiDrama", "adult", "jav", "anime" ->
        DiscoverShelfSpec(columns = 2, aspect = 16f / 9f)
    else -> DiscoverShelfSpec(columns = 3, aspect = 0.7f)
}

@Composable
internal fun DiscoverDomainTitle(title: String, filterLabel: String, onFilter: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // SmallTitle 默认 InsideMargin(28.dp, 8.dp)，严格置于玻璃卡片外部正上方。
        SmallTitle(text = title, modifier = Modifier.weight(1f))
        Row(
            modifier = Modifier
                .heightIn(min = 40.dp)
                .clip(CircleShape)
                .clickable(role = Role.Button, onClick = onFilter)
                .padding(start = 12.dp, end = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painterResource(R.drawable.tune),
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = colors.primary,
            )
            Spacer(Modifier.width(4.dp))
            Text(
                filterLabel,
                style = MiuixTheme.textStyles.button,
                color = colors.primary,
            )
        }
    }
}

internal fun LazyListScope.homeShelves(
    home: HomeShelves,
    store: ProgressStore,
    prefs: ReaderPreferences,
    domain: String,
    active: Boolean,
    progress: WorkCardProgress,
    changed: () -> Unit,
    enter: (String) -> Unit,
    open: (String, JSONObject?) -> Unit,
    directory: () -> Unit,
    onOpenScope: () -> Unit,
    onOpenSitePicker: (String, List<JSONObject>) -> Unit,
    onHideSite: (JSONObject) -> Unit,
    onToggleDomain: (String) -> Unit,
    onPreferenceError: () -> Unit,
) {
    val catalog = home.catalog
    if (catalog == null) {
        if (home.failed) {
            item(key = "shelves-error", contentType = "shelf-placeholder") {
                CatalogGlassPanel(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 12.dp),
                    cornerRadius = CardDefaults.CornerRadius,
                ) {
                    Column(
                        Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            prefs.tr("站点加载失败，请重试"),
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                        TextButton(onClick = { home.revision++ }) { Text(prefs.tr("重试")) }
                    }
                }
            }
        } else if (!prefs.dataSaver) {
            items(2, contentType = { "shelf-placeholder" }) { index ->
                DiscoverShelfPlaceholder(prefs, if (index == 0) "feed" else "gallery")
            }
        }
        return
    }
    val domains = if (domain.isEmpty()) {
        prefs.homeDomains.filter { prefs.homeCategories.isEmpty() || it in prefs.homeCategories }
    } else listOf(domain)
    val ordered = prefs.displayOrder.apply(catalog)
    val hidden = prefs.hiddenHomeSources
    val grouped = ordered.filter { site ->
        !site.optBoolean("rankingOnly") && !site.optBoolean("metadata") && !site.optBoolean("reverseOnly") &&
            !site.optBoolean("unavailable") && (prefs.dataSaver || site.optBoolean("feed") || site.optBoolean("subscription")) &&
            site.getString("key") !in hidden
    }.groupBy { it.optString("category") }
    val hiddenCount = ordered.count { it.getString("key") in hidden }
    val errors = if (prefs.dataSaver) emptyList() else domains.flatMap { category ->
        val sites = grouped[category].orEmpty()
        if (domain.isNotEmpty() || category in prefs.expandedDomains) sites else sites.take(1)
    }.mapNotNull { site ->
        val id = site.getString("key")
        val feed = home.previews[id] ?: return@mapNotNull null
        val error = feed.error ?: return@mapNotNull null
        if (id in hidden || feed.items.isNotEmpty() ||
            error !in setOf("无法解析站点域名", "网络连接失败")) null else id to error
    }
    // Keep the shared explanation in the first affected row so it cannot scroll out
    // of view when a second request fails and the lazy list preserves its anchor.
    val repeated = errors.groupBy({ it.second }, { it.first }).values.flatMap { it.drop(1) }.toSet()
    var count = 0
    for (category in domains) {
        val sites = grouped[category].orEmpty()
        if (sites.isEmpty()) continue
        val expanded = category in prefs.expandedDomains
        val visibleSites = if (domain.isNotEmpty() || expanded) sites else sites.take(1)
        item(key = "domain/$category", contentType = "domain-title") {
            DiscoverDomainTitle(
                title = prefs.tr(domainNames[category] ?: category),
                filterLabel = prefs.tr("筛选"),
                onFilter = onOpenScope,
            )
        }
        items(visibleSites, key = { "site/" + it.getString("key") }, contentType = { "site-card" }) { site ->
            HomeShelf(
                home = home,
                store = store,
                prefs = prefs,
                site = site,
                active = active,
                progress = progress,
                changed = changed,
                open = open,
                repeatedError = site.getString("key") in repeated,
                category = category,
                canSwitch = sites.size > 1,
                onSwitchSite = { onOpenSitePicker(category, sites) },
                canExpand = domain.isEmpty() && sites.size > 1,
                expanded = expanded,
                onToggleExpand = { onToggleDomain(category) },
                showEnter = domain.isEmpty(),
                onEnterDomain = { enter(category) },
                onHideSite = { onHideSite(site) },
                onPreferenceError = onPreferenceError,
            )
        }
        count += visibleSites.size
    }
    if (count == 0) item(key = "shelves-empty") {
        val enabled = ordered.any { site ->
            site.getString("key") !in hidden && site.optString("category") in domains && !site.optBoolean("rankingOnly") &&
                !site.optBoolean("metadata") && !site.optBoolean("reverseOnly") && !site.optBoolean("unavailable")
        }
        LibraryEmptyState(
            prefs,
            R.drawable.nav_discovery,
            if (enabled || hiddenCount > 0) "暂时没有内容" else if (domain.isEmpty()) "还没有启用的站点" else "这个分类还没有启用的站点",
            if (hiddenCount > 0) "可从更多菜单恢复已隐藏站点" else if (enabled) "可切换分类，或通过站点入口浏览和搜索" else "在站点管理中启用或安装站点",
        ) {
            Button(onClick = directory) { Text(prefs.tr(if (enabled) "站点" else "查看全部")) }
        }
    }
}

@Composable
private fun DiscoverShelfPlaceholder(prefs: ReaderPreferences, category: String) {
    val spec = remember(category) { discoverShelfSpec(category) }
    val colors = MiuixTheme.colorScheme
    CatalogGlassPanel(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 12.dp),
        cornerRadius = CardDefaults.CornerRadius,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(24.dp).clip(RoundedCornerShape(8.dp)).background(colors.surfaceContainerHigh))
            Spacer(Modifier.width(8.dp))
            Box(Modifier.width(96.dp).height(14.dp).clip(RoundedCornerShape(6.dp)).background(colors.surfaceContainerHigh))
        }
        DiscoverShelfSkeletonContent(columns = spec.columns, aspect = spec.aspect)
    }
}

@Composable
private fun DiscoverShelfSkeletonContent(columns: Int, aspect: Float) {
    val colors = MiuixTheme.colorScheme
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        repeat(2) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                repeat(columns) {
                    Column(Modifier.weight(1f)) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .aspectRatio(aspect.coerceIn(0.45f, 2.4f))
                                .clip(RoundedCornerShape(10.dp))
                                .background(colors.surfaceContainerHigh),
                        )
                        Spacer(Modifier.height(4.dp))
                        Box(Modifier.fillMaxWidth(0.86f).height(10.dp).clip(RoundedCornerShape(4.dp)).background(colors.surfaceContainerHigh))
                    }
                }
            }
        }
    }
}

@Composable
private fun DiscoverShelfHeader(
    prefs: ReaderPreferences,
    site: JSONObject,
    visible: Boolean,
    onOpenSite: () -> Unit,
    canSwitch: Boolean,
    onSwitchSite: () -> Unit,
    canExpand: Boolean,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    showEnter: Boolean,
    onEnterDomain: () -> Unit,
    onHideSite: () -> Unit,
) {
    val id = site.getString("key")
    val name = site.optString("name", id)
    val colors = MiuixTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .clickable(role = Role.Button, onClick = onOpenSite)
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SiteMark(id, site, prefs, 24.dp)
            Spacer(Modifier.width(8.dp))
            Text(
                name,
                modifier = Modifier.weight(1f),
                style = MiuixTheme.textStyles.body1.copy(fontWeight = FontWeight.Medium),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (canSwitch) {
            DiscoverHeaderAction(
                label = prefs.tr("换站"),
                primary = false,
                onClick = onSwitchSite,
            )
        }
        if (canExpand) {
            DiscoverHeaderAction(
                label = prefs.tr(if (expanded) "收起" else "展开"),
                primary = false,
                onClick = onToggleExpand,
            )
        }
        if (showEnter) {
            DiscoverHeaderAction(
                label = prefs.tr("进入域"),
                primary = true,
                onClick = onEnterDomain,
            )
        }
        IconButton(onClick = onHideSite, modifier = Modifier.size(40.dp)) {
            Icon(
                painterResource(if (visible) R.drawable.visibility else R.drawable.visibility_off),
                "$name · ${prefs.tr(if (visible) "隐藏该站点的作品并停止自动加载" else "显示该站点的作品并自动加载")}",
                modifier = Modifier.size(20.dp),
                tint = colors.onSurfaceVariantSummary,
            )
        }
    }
}

@Composable
private fun DiscoverHeaderAction(
    label: String,
    primary: Boolean,
    onClick: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    Box(
        modifier = Modifier
            .heightIn(min = 40.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = MiuixTheme.textStyles.button,
            color = if (primary) colors.primary else colors.onSurfaceVariantSummary,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun HomeShelf(
    home: HomeShelves,
    store: ProgressStore,
    prefs: ReaderPreferences,
    site: JSONObject,
    active: Boolean,
    progress: WorkCardProgress,
    changed: () -> Unit,
    open: (String, JSONObject?) -> Unit,
    repeatedError: Boolean,
    category: String,
    canSwitch: Boolean,
    onSwitchSite: () -> Unit,
    canExpand: Boolean,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    showEnter: Boolean,
    onEnterDomain: () -> Unit,
    onHideSite: () -> Unit,
    onPreferenceError: () -> Unit,
) {
    val id = site.getString("key")
    val visible = id !in prefs.hiddenHomeSources
    val arguments = remember(site) { site.entryArguments() }
    val kind = site.optString("type")
    val spec = remember(category) { discoverShelfSpec(category) }
    val live = category == "live"
    var selected by remember(id) { mutableStateOf<JSONObject?>(null) }
    selected?.let { row ->
        BrowseWorkActions(
            store = store,
            prefs = prefs,
            site = site,
            catalog = home.catalog.orEmpty(),
            row = row,
            progress = progress,
            dismiss = { selected = null },
            changed = changed,
            openExisting = { source, work -> open(source, JSONObject().put("id", work)) },
            open = { selected = null; open(id, it) },
        )
    }
    @Composable
    fun CardHeader() {
        DiscoverShelfHeader(
            prefs = prefs,
            site = site,
            visible = visible,
            onOpenSite = { open(id, null) },
            canSwitch = canSwitch,
            onSwitchSite = onSwitchSite,
            canExpand = canExpand,
            expanded = expanded,
            onToggleExpand = onToggleExpand,
            showEnter = showEnter,
            onEnterDomain = onEnterDomain,
            onHideSite = onHideSite,
        )
    }
    if (prefs.dataSaver || !visible || arguments == null) {
        CatalogGlassPanel(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 12.dp),
            cornerRadius = CardDefaults.CornerRadius,
        ) {
            CardHeader()
            if (prefs.dataSaver && visible) {
                Text(
                    prefs.tr("省流量模式"),
                    modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
        }
        return
    }
    val context = LocalContext.current
    val session = remember(home, id, arguments, home.revision) {
        home.previews[id]?.takeIf { it.arguments == arguments }
            ?: HomeFeed(arguments, store.takeUnless { prefs.incognito })
    }
    SideEffect {
        if (home.previews[id] !== session) home.previews[id] = session
    }
    val scope = rememberCoroutineScope()
    val siteReader = rememberSiteReader(prefs)
    suspend fun load(retry: Boolean = false) {
        session.load(context, id, retry, siteReader) {}
    }
    val retry = { scope.launch { load(retry = true) }; Unit }
    val filterJson = prefs.filterJson
    val needsFilter = !home.showBlocked && prefs.hasBlockRules
    val unfilteredRows by remember(session, spec.columns) {
        derivedStateOf { session.items.take(spec.columns) }
    }
    val sourceItems by remember(session, needsFilter) {
        derivedStateOf { if (needsFilter) session.items.toList() else emptyList() }
    }
    val filterKey = if (needsFilter) Triple(session, sourceItems, filterJson to spec.columns) else null
    val filteredState by produceState<Pair<Any, List<JSONObject>>?>(
        initialValue = null,
        key1 = filterKey,
    ) {
        val key = filterKey ?: return@produceState
        val projected = withContext(Dispatchers.Default) {
            prefs.contentFilter().use { filter ->
                projectDiscoverPreviewRows(
                    source = id,
                    items = sourceItems,
                    limit = spec.columns,
                    showBlocked = false,
                    hasBlockRules = true,
                    match = { source, item -> filter.matchItem(source, item) },
                )
            }
        }
        value = key to projected
    }
    val filtering = needsFilter && filteredState?.first != filterKey
    val rows: List<JSONObject> = when {
        !needsFilter -> unfilteredRows
        filteredState?.first == filterKey -> filteredState?.second.orEmpty()
        else -> emptyList()
    }
    LaunchedEffect(session, active) {
        if (!active) return@LaunchedEffect
        if (session.needsRefresh || session.items.isEmpty() || session.error != null) load()
    }
    var images by remember(session) { mutableStateOf<SourceImages?>(null) }
    val needsImages by remember(session, rows) {
        derivedStateOf { rows.any { it.optString("cover").startsWith("https://") } }
    }
    LaunchedEffect(session, active, needsImages) {
        if (!active || !needsImages) return@LaunchedEffect
        try {
            receiveHandle(context, { s, r -> s.sourceImages(id, store, r) }) { images = it }
            awaitCancellation()
        } catch (e: CancellationException) {
            throw e
        } catch (_: SourceFailure) {
            images = null
        } finally {
            images?.close()
            images = null
        }
    }
    val inlineRetry = rows.isEmpty() && repeatedError && session.error != null
    val catalog = home.catalog.orEmpty()
    CatalogGlassPanel(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 12.dp),
        cornerRadius = CardDefaults.CornerRadius,
    ) {
        CardHeader()
        if (inlineRetry) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    prefs.tr(requireNotNull(session.error)),
                    modifier = Modifier.weight(1f),
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
                TextButton(onClick = retry) { Text(prefs.tr("重试")) }
            }
            return@CatalogGlassPanel
        }
        if (rows.isEmpty()) {
            when {
                session.error == "这个站点需要登录后才能浏览" -> Column(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                ) { SourceReadFailure(id, requireNotNull(session.error), prefs, retry) }
                session.error != null -> Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        prefs.tr(requireNotNull(session.error)),
                        modifier = Modifier.weight(1f),
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                    TextButton(onClick = retry) { Text(prefs.tr("重试")) }
                }
                filtering || session.restoring || session.loading || (session.needsRefresh && !session.automaticPaused) ->
                    DiscoverShelfSkeletonContent(columns = spec.columns, aspect = spec.aspect)
                else -> Column(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        prefs.tr("暂时没有内容"),
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                    TextButton(onClick = retry) { Text(prefs.tr("重试")) }
                }
            }
        } else {
            val visibleRows = rows.take(spec.columns)
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(top = 4.dp, bottom = 12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    visibleRows.forEach { row ->
                        key(row.optString("id")) {
                            DiscoverWorkTile(
                                modifier = Modifier.weight(1f),
                                store = store,
                                prefs = prefs,
                                site = site,
                                catalog = catalog,
                                row = row,
                                images = images,
                                progress = progress,
                                translated = home.translation.enabled(prefs),
                                spec = spec,
                                live = live,
                                kind = kind,
                                changed = changed,
                                openExisting = { source, work -> open(source, JSONObject().put("id", work)) },
                                open = { row -> selected = null; open(id, row) },
                                onLongClick = { selected = row },
                            )
                        }
                    }
                    repeat(spec.columns - visibleRows.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun DiscoverWorkTile(
    modifier: Modifier,
    store: ProgressStore,
    prefs: ReaderPreferences,
    site: JSONObject,
    catalog: List<JSONObject>,
    row: JSONObject,
    images: SourceImages?,
    progress: WorkCardProgress,
    translated: Boolean,
    spec: DiscoverShelfSpec,
    live: Boolean,
    kind: String,
    changed: () -> Unit,
    openExisting: (String, String) -> Unit,
    open: (JSONObject) -> Unit,
    onLongClick: () -> Unit,
) {
    val source = site.getString("key")
    val workId = row.getString("id")
    val title = row.optString("title")
    val category = site.optString("category")
    val colors = MiuixTheme.colorScheme
    val context = LocalContext.current
    val origin = rememberCoverOrigin(source, row)
    val favorite = progress.isFavorite(source, workId)
    val coverUrl = row.optString("cover")
    val configuration = LocalConfiguration.current
    val density = LocalDensity.current
    val aspect = spec.aspect.coerceIn(0.45f, 2.4f)
    val (targetWidthPx, targetHeightPx) = remember(configuration.screenWidthDp, density.density, spec.columns, aspect) {
        val cardWidthDp = (configuration.screenWidthDp - 24).coerceAtLeast(1)
        val contentWidthDp = (cardWidthDp - 24 - 8 * (spec.columns - 1)).coerceAtLeast(1)
        val tileWidthDp = contentWidthDp.toFloat() / spec.columns.coerceAtLeast(1)
        val tileHeightDp = tileWidthDp / aspect
        val w = bucketDecodePx((tileWidthDp * density.density * 1.5f).toInt())
        val h = bucketDecodePx((tileHeightDp * density.density * 1.5f).toInt())
        w to h
    }
    val duration = row.optString("duration").ifBlank { row.optString("length") }
    val pages = row.optInt("pages")
    val coverTag = duration.ifBlank {
        if (pages > 0) prefs.tr("{value0} 页", mapOf("value0" to pages.toString())) else row.optString("badge")
    }
    Column(
        modifier = modifier.combinedClickable(
            onClick = { origin.capture(); open(row) },
            onLongClick = onLongClick,
        ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(spec.aspect.coerceIn(0.45f, 2.4f))
                .clip(RoundedCornerShape(10.dp))
                .background(colors.surfaceContainer),
        ) {
            if (coverUrl.startsWith("https://")) {
                OnlinePicture(
                    images = images,
                    url = coverUrl,
                    title = title,
                    prefs = prefs,
                    cover = true,
                    sourceBlurred = row.optBoolean("coverBlurred"),
                    origin = origin,
                    modifier = Modifier.fillMaxSize(),
                    targetWidthPx = targetWidthPx,
                    targetHeightPx = targetHeightPx,
                )
            } else {
                CoverPlaceholder(kind, if (live) title else null, Modifier.fillMaxSize(), subdued = true)
            }
            if (!live && coverTag.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color.Black.copy(alpha = 0.46f))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(
                        coverTag,
                        style = MiuixTheme.textStyles.footnote2,
                        color = Color.White,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (!live) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.42f)),
                    contentAlignment = Alignment.Center,
                ) {
                    WorkFavoriteAction(
                        store = store,
                        prefs = prefs,
                        source = source,
                        id = workId,
                        summaryProvider = {
                            JSONObject(row.toString()).apply {
                                if (optString("mediaKind").isBlank()) put("mediaKind", site.optString("type"))
                                if (optString("contentDomain").isBlank()) put("contentDomain", site.optString("category"))
                            }
                        },
                        favorite = favorite,
                        catalog = catalog,
                        changed = { changed() },
                        navigate = { payload ->
                            val s = payload.optString("source")
                            val target = payload.optString("id")
                            if (s.isNotBlank() && target.isNotBlank()) openExisting(s, target)
                        },
                        onSaveFailed = {
                            android.widget.Toast.makeText(
                                context,
                                prefs.tr("保存失败，请重试"),
                                android.widget.Toast.LENGTH_SHORT,
                            ).show()
                        },
                    ) { enabled, toggle ->
                        IconButton(enabled = enabled, onClick = toggle, modifier = Modifier.size(30.dp)) {
                            Icon(
                                painterResource(if (favorite) R.drawable.discover_heart_filled else R.drawable.discover_heart),
                                contentDescription = prefs.tr(if (favorite) "取消应用内收藏" else "应用内收藏"),
                                modifier = Modifier.size(18.dp),
                                tint = if (favorite) colors.primary else Color.White,
                            )
                        }
                    }
                }
            }
        }
        if (!live) {
            Spacer(Modifier.height(4.dp))
            val titleStyle = if (spec.columns <= 2) {
                MiuixTheme.textStyles.body2.copy(fontWeight = FontWeight.Medium)
            } else {
                MiuixTheme.textStyles.footnote1.copy(fontWeight = FontWeight.Medium)
            }
            RemoteText(
                title,
                translated && source !in setOf("local", "tavern-session"),
                prefs,
                titleStyle,
                maxLines = 2,
                cardTitle = true,
            )
            val meta = workCardMetadata(row, kind, category, prefs)
            if (meta.isNotBlank()) {
                Text(
                    meta,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MiuixTheme.textStyles.footnote2,
                    color = colors.onSurfaceVariantSummary,
                )
            }
        }
    }
}

// The legacy horizontal shelf remains for aggregate search results (not part of the discover tab).

@Composable
internal fun WorkShelfSkeleton(site: JSONObject, prefs: ReaderPreferences) {
    val category = site.optString("category")
    ShelfPlaceholder(prefs, coverFrameAspect(site.optString("type"), category), category != "live")
}

@Composable
private fun ShelfPlaceholder(prefs: ReaderPreferences, aspect: Float, showText: Boolean) {
    val fontScale = LocalConfiguration.current.fontScale
    BoxWithConstraints(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        val columns = adaptiveGridColumns(maxWidth.value.toInt(), fontScale, prefs.gridColumns, aspect > 1f)
        val width = shelfWidth(maxWidth, columns)
        ShelfSkeletonRow(aspect, width, columns, showText)
    }
}

@Composable
internal fun workTileTitleStyle(width: Dp) =
    (if (width >= 136.dp) MiuixTheme.textStyles.body2 else MiuixTheme.textStyles.footnote1)
        .copy(fontWeight = FontWeight.Medium)

private fun shelfWidth(available: Dp, columns: Int): Dp =
    ((available - ParkGap.page * 2 - ParkGap.s * (columns - 1)) / columns).coerceAtLeast(48.dp)

@Composable
internal fun SiteWorkShelf(
    store: ProgressStore,
    catalog: List<JSONObject>,
    progress: WorkCardProgress,
    changed: () -> Unit,
    openExisting: (String, String) -> Unit,
    site: JSONObject,
    rows: List<JSONObject>,
    images: SourceImages?,
    prefs: ReaderPreferences,
    translated: Boolean,
    initialBatch: List<JSONObject> = rows,
    position: LazyListState = rememberLazyListState(),
    tail: LazyListScope.() -> Unit = {},
    open: (JSONObject) -> Unit,
) {
    val configuration = LocalConfiguration.current
    val fontScale = configuration.fontScale
    val kind = site.optString("type")
    val category = site.optString("category")
    val live = category == "live"
    val source = site.getString("key")
    val shelfAspect = remember(initialBatch, kind) { siteGridAspect(initialBatch, kind) }
    var selected by remember(source) { mutableStateOf<JSONObject?>(null) }
    selected?.let { row ->
        BrowseWorkActions(store, prefs, site, catalog, row, progress, { selected = null }, changed, openExisting, open)
    }
    val translatedActive = translated && !live
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = adaptiveGridColumns(maxWidth.value.toInt(), fontScale, prefs.gridColumns, shelfAspect > 1f)
        val width = shelfWidth(maxWidth, columns)
        val titleStyle = workTileTitleStyle(width)
        ShelfRow(
            state = position,
            modifier = Modifier.fillMaxWidth().pageGutter(),
            horizontalArrangement = Arrangement.spacedBy(ParkGap.s),
            verticalAlignment = Alignment.Top,
        ) {
            items(rows, key = { it.getString("id") }) { row ->
                val title = row.optString("title")
                val duration = row.optString("duration").ifBlank { row.optString("length") }
                val badge = if (live) "" else row.optString("badge")
                val origin = rememberCoverOrigin(source, row)
                Column(
                    modifier = Modifier
                        .width(width)
                        .combinedClickable(
                            onClick = { origin.capture(); open(row) },
                            onLongClick = { selected = row },
                        )
                        .padding(bottom = 4.dp),
                ) {
                    WorkCoverBox(
                        images = images,
                        url = row.optString("cover"),
                        title = title,
                        kind = kind,
                        prefs = prefs,
                        aspect = shelfAspect,
                        sourceBlurred = row.optBoolean("coverBlurred"),
                        live = live,
                        duration = duration,
                        badge = badge,
                        origin = origin,
                        favorite = progress.isFavorite(source, row.getString("id")),
                    )
                    if (!live) {
                        Spacer(Modifier.height(ParkGap.s))
                        RemoteText(title, translatedActive, prefs, style = titleStyle, maxLines = 2, minLines = 2, cardTitle = true)
                        val meta = workCardMetadata(row, kind, category, prefs)
                        if (meta.isNotBlank()) Text(meta, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    }
                }
            }
            tail()
        }
    }
}

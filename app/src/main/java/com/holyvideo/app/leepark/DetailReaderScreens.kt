package com.holyvideo.app.leepark

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items as listItems
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.theme.MiuixTheme
import uniffi.park_ffi.BrowseMethod
import uniffi.park_ffi.ChapterImages
import uniffi.park_ffi.ChapterKey

private fun parseChaptersFromDetail(detail: JSONObject): List<ParkChapter> {
    val array = detail.optJSONArray("chapters") ?: return emptyList()
    val out = mutableListOf<ParkChapter>()
    for (i in 0 until array.length()) {
        val o = array.optJSONObject(i) ?: continue
        val id = o.optString("id").ifBlank { o.optString("chapterId") }
        if (id.isBlank()) continue
        out.add(
            ParkChapter(
                id = id,
                title = o.optString("title").ifBlank { o.optString("name") }.ifBlank { id },
                sort = o.optInt("sort", i),
                read = false, lastPage = 0, pageCount = 0, position = 0, duration = 0,
            )
        )
    }
    return out
}

@Composable
private fun DetailRelatedStrip(
    items: List<ParkWork>,
    colors: top.yukonga.miuix.kmp.theme.Colors,
    onOpenWork: (ParkWork) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items.distinctBy { "${it.source}:${it.id}" }.take(20).forEach { item ->
            Column(
                Modifier.width(104.dp).clip(RoundedCornerShape(10.dp)).clickable { onOpenWork(item) }
                    .background(colors.surfaceContainer).padding(6.dp),
            ) {
                ParkCover(item.cover, Modifier.fillMaxWidth().height(110.dp).clip(RoundedCornerShape(8.dp)), item.title)
                Text(
                    item.title,
                    modifier = Modifier.padding(top = 4.dp),
                    color = colors.onSurface,
                    style = MiuixTheme.textStyles.footnote2,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
fun DetailScreen(
    runtime: LeeParkRuntime,
    db: ParkDb,
    prefs: ParkPrefs,
    work: ParkWork,
    onBack: () -> Unit,
    onPush: (ParkScreen) -> Unit,
    onOpenWork: (ParkWork) -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val context = LocalContext.current
    val scrollBehavior = MiuixScrollBehavior()
    var detail by remember(work.source, work.id) { mutableStateOf<JSONObject?>(null) }
    var loading by remember(work.source, work.id) { mutableStateOf(true) }
    var error by remember(work.source, work.id) { mutableStateOf<String?>(null) }
    var favorite by remember(work.source, work.id) { mutableStateOf(work.favorite) }
    var coverPath by remember(work.source, work.cover) { mutableStateOf<String?>(null) }
    var sourceType by remember(work.source) { mutableStateOf(work.mediaKind) }
    var retry by remember(work.source, work.id) { mutableIntStateOf(0) }
    var chapters by remember(work.source, work.id) { mutableStateOf<List<ParkChapter>>(emptyList()) }
    var downloadBusy by remember(work.source, work.id) { mutableStateOf(false) }
    var downloadSheetOpen by remember { mutableStateOf(false) }
    var downloadSelected by remember(work.source, work.id) { mutableStateOf<Set<String>>(emptySet()) }
    var downloadLineOptions by remember { mutableStateOf<List<String>>(emptyList()) }
    var downloadLineIndex by remember { mutableIntStateOf(0) }
    var downloadLines by remember { mutableStateOf<uniffi.park_ffi.VideoLines?>(null) }
    var downloadLineLoading by remember { mutableStateOf(false) }
    var interactions by remember(work.source, work.id) { mutableStateOf<Map<String, JSONObject>>(emptyMap()) }
    var interactionBusy by remember { mutableStateOf(false) }
    var relatedRemote by remember(work.source, work.id) { mutableStateOf<List<ParkWork>>(emptyList()) }
    var relatedLoading by remember { mutableStateOf(false) }
    var relatedError by remember { mutableStateOf<String?>(null) }
    var relatedCursor by remember { mutableStateOf<String?>(null) }
    var relatedHasNext by remember { mutableStateOf(false) }
    var relatedLoaded by remember { mutableStateOf(false) }
    var relatedPage by remember { mutableIntStateOf(0) }
    val downloadScope = rememberCoroutineScope()
    val readScope = rememberCoroutineScope()
    DisposableEffect(Unit) {
        onDispose { runCatching { downloadLines?.close() } }
    }

    LaunchedEffect(work.source, work.id, retry) {
        loading = true
        error = null
        try {
            val loaded = withContext(Dispatchers.IO) {
                val raw = runtime.browse(work.source, BrowseMethod.DETAIL, JSONArray().put(work.id).toString())
                val obj = JSONObject(raw.content.orEmpty())
                val manifestType = runCatching { JSONObject(runtime.sourceManifestJson(work.source)).optString("type") }.getOrDefault(work.mediaKind)
                val merged = JSONObject(work.rawJson).apply {
                    for (key in listOf(
                        "title", "cover", "coverImages", "coverAspect", "uploaded", "tags", "tagGroups",
                        "authors", "author", "uploader", "subtitle", "mediaKind", "contentDomain",
                        "singleChapterId", "voiceNodeType", "workCode", "editions", "chapters", "desc", "description",
                    )) if (obj.has(key)) put(key, obj.get(key))
                    if (!has("mediaKind")) put("mediaKind", manifestType)
                }
                if (merged.optString("title").isBlank()) merged.put("title", work.title)
                if (merged.optString("cover").isBlank()) merged.put("cover", work.cover)
                val coverValue = merged.optString("cover")
                val loadedCover = if (coverValue.isNotBlank()) runtime.coverPath(work.source, coverValue) else null
                val localChapters = db.chapters(work.source, work.id)
                val loadedChapters = ParkDetailExtras.mergeChapterReadStates(
                    parseChaptersFromDetail(obj).ifEmpty { parseChaptersFromDetail(merged) },
                    localChapters,
                )
                val local = db.work(work.source, work.id)
                Quad(merged, loadedCover, loadedChapters, local?.favorite ?: work.favorite)
            }
            detail = loaded.json
            coverPath = loaded.cover
            chapters = loaded.chapters
            favorite = loaded.favorite
            sourceType = loaded.json.optString("mediaKind").ifBlank { sourceType }
            withContext(Dispatchers.IO) {
                db.rememberWork(
                    work.copy(
                        title = loaded.json.optString("title").ifBlank { work.title },
                        cover = loaded.json.optString("cover").ifBlank { work.cover },
                        rawJson = loaded.json.toString(),
                        mediaKind = sourceType,
                    ),
                    loaded.json.toString(),
                )
            }
        } catch (t: Throwable) {
            error = sourceErrorText(t)
            chapters = db.chapters(work.source, work.id)
        } finally {
            loading = false
        }
    }

    LaunchedEffect(work.source, work.id, retry) {
        interactions = withContext<Map<String, JSONObject>>(Dispatchers.IO) {
            val supported = runCatching {
                JSONObject(runtime.sourceManifestJson(work.source)).optJSONObject("capabilities")?.optBoolean("interaction", false)
            }.getOrDefault(false)
            if (supported != true) return@withContext emptyMap<String, JSONObject>()
            runCatching<Map<String, JSONObject>> {
                val raw = runtime.withRequest { req ->
                    runtime.source.siteInteractions(work.source, work.id, null, req)
                }
                parseInteractionRows(raw)
            }.getOrDefault(emptyMap())
        }
    }

    val currentWork = remember(work, detail, coverPath, sourceType, favorite) {
        val merged = detail ?: runCatching { JSONObject(work.rawJson) }.getOrDefault(JSONObject())
        work.copy(
            title = merged.optString("title").ifBlank { work.title },
            cover = merged.optString("cover").ifBlank { work.cover },
            rawJson = merged.toString(),
            mediaKind = merged.optString("mediaKind").ifBlank { sourceType },
            category = merged.optString("contentDomain").ifBlank { work.category },
            favorite = favorite,
        )
    }
    val chapterList = if (chapters.isNotEmpty()) chapters else db.chapters(work.source, work.id)
    val coverValue = coverPath ?: currentWork.cover
    val kindLabel = parkDomainNames[currentWork.mediaKind] ?: currentWork.mediaKind
    val manifestObj = remember(work.source) { runCatching { JSONObject(runtime.sourceManifestJson(work.source)) }.getOrDefault(JSONObject()) }
    val supportsRelated = remember(manifestObj) {
        manifestObj.optJSONObject("capabilities")?.optBoolean("related", false) == true
    }
    val variants = remember(detail, work.source, work.id) {
        ParkDetailExtras.parseVariantWorks(work.source, work.id, detail?.optJSONArray("variants"))
    }
    val seriesWorks = remember(detail, work.source) {
        ParkDetailExtras.parseRelatedWorks(work.source, detail?.optJSONArray("series"))
    }
    val staticRelated = remember(detail, work.source) {
        ParkDetailExtras.parseRelatedWorks(work.source, detail?.optJSONArray("related"))
    }
    val relatedSections = remember(detail, work.source) {
        ParkDetailExtras.parseRelatedSections(work.source, detail?.optJSONArray("relatedSections"))
    }
    val workCode = remember(detail, currentWork) {
        detail?.optString("workCode").orEmpty().ifBlank {
            runCatching { JSONObject(currentWork.rawJson).optString("workCode") }.getOrDefault("")
        }.trim()
    }
    val originalUrl = remember(detail, work) {
        listOfNotNull(
            detail?.optString("url"),
            work.toJson().optString("url"),
        ).map { it.trim() }.firstOrNull { it.startsWith("https://") || it.startsWith("http://") }.orEmpty()
    }
    fun openExternal(url: String) {
        if (url.isBlank()) return
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure {
            android.widget.Toast.makeText(context, "无法打开原站，请稍后重试", android.widget.Toast.LENGTH_SHORT).show()
        }
    }
    fun toggleChaptersRead(ids: Collection<String>, read: Boolean) {
        if (ids.isEmpty()) return
        val idSet = ids.toSet()
        chapters = chapters.map { ch ->
            if (ch.id in idSet) ch.copy(
                read = read,
                lastPage = if (read) ch.lastPage else 0,
                position = if (read) ch.position else 0,
            ) else ch
        }
        val titles = chapterList.filter { it.id in idSet }.associate { it.id to it.title }
        readScope.launch(Dispatchers.IO) {
            runCatching { db.setChaptersRead(work.source, work.id, idSet.toList(), read) }
            runCatching {
                runtime.store.markChaptersRead(
                    work.source, work.id,
                    idSet.map { id -> uniffi.park_ffi.OfflineChapter(id, titles[id] ?: id) },
                    read,
                )
            }
        }
    }
    fun loadRelated(reset: Boolean) {
        if (relatedLoading) return
        if (!reset && !relatedHasNext) return
        relatedLoading = true; relatedError = null
        downloadScope.launch {
            try {
                val nextPage = if (reset) 1 else relatedPage + 1
                val cur = if (reset) null else relatedCursor
                val loaded = withContext(Dispatchers.IO) {
                    val args = JSONArray()
                        .put(work.id)
                        .put(JSONObject().apply {
                            put("page", nextPage)
                            put("cursor", cur ?: JSONObject.NULL)
                        })
                    val response = runtime.browse(work.source, BrowseMethod.RELATED, args.toString())
                    val content = response.content.orEmpty()
                    val root = runCatching { JSONObject(content) }.getOrNull()
                    val items = parseBrowseItems(work.source, content)
                    val next = root?.optString("nextCursor").orEmpty().ifBlank { root?.optString("cursor").orEmpty() }
                        .takeIf { it.isNotBlank() && root?.isNull("cursor") != true }
                    Triple(items, next, root?.optBoolean("hasNext", false) ?: false)
                }
                relatedRemote = if (reset) loaded.first else (relatedRemote + loaded.first).distinctBy { "${it.source}:${it.id}" }
                relatedPage = nextPage
                relatedCursor = loaded.second
                relatedHasNext = loaded.third && loaded.second != null
                relatedLoaded = true
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                relatedError = sourceErrorText(t)
                if (reset) relatedLoaded = true
            } finally {
                relatedLoading = false
            }
        }
    }
    LaunchedEffect(detail, supportsRelated) {
        if (supportsRelated && detail != null && !relatedLoaded) loadRelated(true)
    }

    fun openDownloadSheet() {
        if (downloadBusy) return
        downloadSelected = chapterList.map { it.id }.toSet()
        downloadLineOptions = emptyList()
        downloadLineIndex = 0
        runCatching { downloadLines?.close() }
        downloadLines = null
        downloadSheetOpen = true
        val firstId = chapterList.firstOrNull()?.id ?: "_"
        downloadLineLoading = true
        downloadScope.launch {
            try {
                val loaded = withContext(Dispatchers.IO) { runtime.videoLines(work.source, work.id, firstId) }
                val lines = loaded.options()
                if (lines.size > 1) {
                    downloadLines = loaded
                    downloadLineOptions = lines.mapIndexed { idx, line ->
                        "线路 ${idx + 1}：" + line.label.ifBlank { if (line.preferred) "首选" else "默认" }
                    }
                    downloadLineIndex = lines.indexOfFirst { it.preferred }.coerceAtLeast(0)
                } else {
                    runCatching { loaded.close() }
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Throwable) {
                // 非视频源或单线路：不显示线路选择，不影响下载。
            } finally {
                downloadLineLoading = false
            }
        }
    }

    fun applyInteraction(change: uniffi.park_ffi.SitePreference) {
        if (interactionBusy) return
        interactionBusy = true
        downloadScope.launch {
            try {
                val raw = withContext(Dispatchers.IO) {
                    runtime.withRequest { req -> runtime.source.siteInteractions(work.source, work.id, change, req) }
                }
                interactions = parseInteractionRows(raw)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                android.widget.Toast.makeText(context, "站点互动失败：${sourceErrorText(t)}", android.widget.Toast.LENGTH_LONG).show()
            } finally {
                interactionBusy = false
            }
        }
    }

    val guideSourceName = remember(work.source) {
        runCatching { JSONObject(runtime.sourceManifestJson(work.source)).optString("name") }.getOrDefault(work.source)
    }
    DictionaryGuideHost(
        runtime = runtime,
        prefs = prefs,
        source = work.source,
        sourceName = guideSourceName.ifBlank { work.source },
        active = !loading && detail != null,
        localeKey = prefs.novelTranslateLocale,
    )
    Box(Modifier.fillMaxSize().background(ParkSurfaces.page(colors))) {
        LazyColumn(
            Modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
            contentPadding = PaddingValues(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item("bar") {
                top.yukonga.miuix.kmp.basic.SmallTopAppBar(
                    title = currentWork.title,
                    color = ParkSurfaces.page(colors),
                    titleColor = colors.onSurface,
                    scrollBehavior = scrollBehavior,
                    navigationIcon = {
                        top.yukonga.miuix.kmp.basic.IconButton(onClick = onBack) {
                            ParkIcon("back", colors.onSurface, Modifier.size(22.dp))
                        }
                    },
                    actions = {
                        ParkTextButton(if (favorite) "已收藏" else "收藏", {
                            val target = !favorite
                            val ok = db.toggleFavorite(currentWork, target)
                            if (ok) favorite = target
                        }, color = if (favorite) colors.primary else colors.onSurface)
                    },
                )
            }
            item("header") {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                    ParkCover(
                        coverValue,
                        Modifier.width(112.dp).height(156.dp).clip(RoundedCornerShape(14.dp)),
                        currentWork.title,
                    )
                    Column(Modifier.weight(1f).padding(start = 14.dp)) {
                        Text(
                            currentWork.title,
                            color = colors.onSurface,
                            style = MiuixTheme.textStyles.title3,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            ParkBadge(currentWork.source)
                            if (kindLabel.isNotBlank()) ParkBadge(kindLabel, colors.onSurfaceVariantSummary)
                        }
                        val summary = currentWork.summary.ifBlank {
                            detail?.optString("desc") ?: detail?.optString("description") ?: ""
                        }
                        if (summary.isNotBlank()) {
                            Text(
                                summary,
                                modifier = Modifier.padding(top = 8.dp),
                                color = colors.onSurfaceVariantSummary,
                                style = MiuixTheme.textStyles.footnote1,
                                maxLines = 4,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
            if (currentWork.tags.isNotEmpty()) {
                item("tags") {
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        currentWork.tags.take(16).forEach { tag ->
                            ParkBadge(tag, colors.onSurfaceVariantSummary)
                        }
                    }
                }
            }
            item("actions") {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ParkButton(
                        "继续",
                        { openByMedia(runtime, db, prefs, currentWork, onPush, chapterList.firstOrNull()?.id) },
                        Modifier.weight(1f).height(46.dp),
                    )
                    ParkButton(
                        "下载",
                        { openDownloadSheet() },
                        Modifier.height(46.dp),
                        enabled = !downloadBusy,
                        primary = false,
                    )
                    ParkButton(
                        "同站搜索",
                        { onPush(ParkScreen.Search(work.source)) },
                        Modifier.height(46.dp),
                        primary = false,
                    )
                    if (originalUrl.isNotBlank()) {
                        ParkButton(
                            "外部浏览器",
                            { openExternal(originalUrl) },
                            Modifier.height(46.dp),
                            primary = false,
                        )
                    }
                    ParkButton(
                        "旧版",
                        { LeeparkLegacyBridge.openLegacy(context) },
                        Modifier.height(46.dp),
                        primary = false,
                    )
                }
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ParkButton(
                        "作者播单",
                        { onPush(ParkScreen.AuthorPlaylist(currentWork)) },
                        Modifier.weight(1f).height(42.dp),
                        primary = false,
                    )
                    ParkButton(
                        "评论",
                        { onPush(ParkScreen.Comments(currentWork)) },
                        Modifier.weight(1f).height(42.dp),
                        primary = false,
                    )
                }
                if (interactions.isNotEmpty()) {
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        interactions["like"]?.let { row ->
                            val on = row.opt("value") as? Boolean ?: false
                            ParkChip(if (on) "已赞" else "点赞", on) {
                                if (!interactionBusy) applyInteraction(uniffi.park_ffi.SitePreference.Like(!on))
                            }
                        }
                        interactions["favorite"]?.let { row ->
                            val on = row.opt("value") as? Boolean ?: false
                            ParkChip(if (on) "已站内收藏" else "站内收藏", on) {
                                if (!interactionBusy) applyInteraction(uniffi.park_ffi.SitePreference.Favorite(!on))
                            }
                        }
                        interactions["rating"]?.let { row ->
                            val current = (row.opt("value") as? Number)?.toDouble()
                            for (star in 1..5) {
                                val on = current != null && kotlin.math.abs(current - star) < 0.01
                                ParkChip("★$star", on) {
                                    if (!interactionBusy) applyInteraction(uniffi.park_ffi.SitePreference.Rating(star.toDouble()))
                                }
                            }
                        }
                    }
                }
            }
            if (variants.isNotEmpty() || workCode.isNotBlank()) {
                item("variants") {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                        Text("其他版本", color = colors.onSurface, style = MiuixTheme.textStyles.body1)
                        Row(
                            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            variants.forEach { variant ->
                                ParkChip(ParkDetailExtras.variantLabel(variant).take(40), false) {
                                    onOpenWork(variant)
                                }
                            }
                            if (workCode.isNotBlank()) {
                                ParkChip("站内查找版本", false) {
                                    onPush(ParkScreen.Search(work.source, workCode))
                                }
                                ParkChip("跨站查找版本", false) {
                                    onPush(ParkScreen.Search(null, workCode))
                                }
                            }
                        }
                    }
                }
            }
            val hasRelated = staticRelated.isNotEmpty() || relatedSections.isNotEmpty() ||
                seriesWorks.isNotEmpty() || relatedRemote.isNotEmpty() || supportsRelated
            if (hasRelated) {
                item("related") {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                        if (seriesWorks.isNotEmpty()) {
                            Text("同系列", color = colors.onSurface, style = MiuixTheme.textStyles.body1)
                            DetailRelatedStrip(seriesWorks, colors) { onOpenWork(it) }
                        }
                        relatedSections.forEach { (title, works) ->
                            Text(title, modifier = Modifier.padding(top = 8.dp), color = colors.onSurface, style = MiuixTheme.textStyles.body1)
                            DetailRelatedStrip(works, colors) { onOpenWork(it) }
                        }
                        val mergedRelated = (staticRelated + relatedRemote).distinctBy { "${it.source}:${it.id}" }
                            .filter { it.id != work.id }
                        if (mergedRelated.isNotEmpty() || supportsRelated) {
                            Text("相关推荐", modifier = Modifier.padding(top = 8.dp), color = colors.onSurface, style = MiuixTheme.textStyles.body1)
                            if (mergedRelated.isNotEmpty()) {
                                DetailRelatedStrip(mergedRelated, colors) { onOpenWork(it) }
                            }
                            relatedError?.let {
                                Text(it, modifier = Modifier.padding(top = 4.dp), color = colors.error, style = MiuixTheme.textStyles.footnote2)
                            }
                            if (relatedHasNext && !relatedLoading) {
                                ParkTextButton("加载更多相关推荐", { loadRelated(false) })
                            } else if (relatedLoading) {
                                Text("正在加载相关推荐…", modifier = Modifier.padding(top = 4.dp), color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote2)
                            } else if (relatedError != null && mergedRelated.isEmpty()) {
                                ParkTextButton("重试相关推荐", { loadRelated(true) })
                            }
                        }
                    }
                }
            }
            if (loading) item("loading") {
                Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.Center) {
                    Text("正在读取详情…", color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1)
                }
            }
            if (error != null) item("error") {
                ParkError("详情加载失败：$error", onRetry = { retry++ }, modifier = Modifier.height(160.dp))
            }
            if (chapterList.isNotEmpty()) {
                item("chapters-title") {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            "章节（${chapterList.size}） · 已读 ${chapterList.count { it.read }}",
                            modifier = Modifier.weight(1f),
                            color = colors.primary,
                            style = MiuixTheme.textStyles.footnote1,
                        )
                        ParkTextButton("全部已读", {
                            toggleChaptersRead(chapterList.map { it.id }, true)
                        })
                        ParkTextButton("全部未读", {
                            toggleChaptersRead(chapterList.map { it.id }, false)
                        })
                    }
                }
                listItems(chapterList, key = { it.id }) { chapter ->
                    ParkCard(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        onClick = { openByMedia(runtime, db, prefs, currentWork, onPush, chapter.id) },
                    ) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    chapter.title,
                                    color = colors.onSurface,
                                    style = MiuixTheme.textStyles.body2,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val progress = when {
                                    chapter.pageCount > 0 -> "已读至 ${chapter.lastPage + 1}/${chapter.pageCount} 页"
                                    chapter.position > 0 -> "已播放到 ${chapter.position} 秒"
                                    else -> ""
                                }
                                if (chapter.read || progress.isNotBlank()) {
                                    Text(
                                        if (chapter.read) "已读完${if (progress.isNotBlank()) " · $progress" else ""}" else progress,
                                        modifier = Modifier.padding(top = 2.dp),
                                        color = if (chapter.read) colors.primary else colors.onSurfaceVariantSummary,
                                        style = MiuixTheme.textStyles.footnote2,
                                    )
                                }
                            }
                            ParkTextButton(
                                if (chapter.read) "标未读" else "标已读",
                                { toggleChaptersRead(listOf(chapter.id), !chapter.read) },
                            )
                            ParkIcon("chevron", colors.onSurfaceVariantSummary, Modifier.size(18.dp))
                        }
                    }
                }
            } else if (!loading) {
                item("single") {
                    ParkCard(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        onClick = { openByMedia(runtime, db, prefs, currentWork, onPush, null) },
                    ) {
                        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("打开内容", color = colors.onSurface, style = MiuixTheme.textStyles.body1)
                                Text(
                                    "这个作品没有章节目录，按单篇处理",
                                    modifier = Modifier.padding(top = 2.dp),
                                    color = colors.onSurfaceVariantSummary,
                                    style = MiuixTheme.textStyles.footnote1,
                                )
                            }
                            if (favorite) ParkBadge("已收藏")
                        }
                    }
                }
            }
        }
        ParkBottomSheet(downloadSheetOpen, {
            downloadSheetOpen = false
            runCatching { downloadLines?.close() }
            downloadLines = null
        }, title = "下载：${currentWork.title}") {
            if (downloadSheetOpen) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    if (downloadLineLoading) {
                        Text("正在读取可用下载线路…", color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1)
                    }
                    if (downloadLineOptions.size > 1) {
                        ParkDropdownRow(
                            title = "视频下载线路",
                            items = downloadLineOptions,
                            selectedIndex = downloadLineIndex,
                            summary = "默认使用所选线路；若某线路不可用由插件回退",
                            onSelectedIndexChange = { downloadLineIndex = it },
                        )
                    }
                    if (chapterList.isNotEmpty()) {
                        Row(
                            Modifier.fillMaxWidth().padding(top = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "选择章节（${downloadSelected.size}/${chapterList.size}）",
                                modifier = Modifier.weight(1f),
                                color = colors.onSurface,
                                style = MiuixTheme.textStyles.body2,
                            )
                            ParkTextButton("全选", { downloadSelected = chapterList.map { it.id }.toSet() })
                            ParkTextButton("清空", { downloadSelected = emptySet() })
                        }
                        chapterList.forEach { chapter ->
                            val checked = chapter.id in downloadSelected
                            ParkCheckboxRow(
                                title = chapter.title,
                                checked = checked,
                                onCheckedChange = { on ->
                                    downloadSelected = if (on) downloadSelected + chapter.id else downloadSelected - chapter.id
                                },
                            )
                        }
                    } else {
                        Text(
                            "该作品没有章节目录，将作为单篇/整部任务下载。",
                            modifier = Modifier.padding(top = 4.dp),
                            color = colors.onSurfaceVariantSummary,
                            style = MiuixTheme.textStyles.footnote1,
                        )
                    }
                    Text(
                        "仅 WiFi 下载当前为${if (prefs.wifiOnly) "开启（移动网络下会拒绝开始）" else "关闭"}。入队后可在下载页暂停/继续/导出，视频下载使用所选章节与线路。",
                        modifier = Modifier.padding(top = 6.dp),
                        color = colors.onSurfaceVariantSummary,
                        style = MiuixTheme.textStyles.footnote2,
                    )
                    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ParkButton(
                            if (downloadBusy) "下载中…" else if (chapterList.isNotEmpty()) "下载选中（${downloadSelected.size}）" else "开始下载",
                            {
                                if (!downloadBusy) {
                                    if (prefs.wifiOnly && !ParkWorkDownload.isWifiConnected(context)) {
                                        android.widget.Toast.makeText(context, "已开启仅 WiFi 下载，请连接 WiFi 后重试", android.widget.Toast.LENGTH_SHORT).show()
                                    } else if (chapterList.isNotEmpty() && downloadSelected.isEmpty()) {
                                        android.widget.Toast.makeText(context, "请至少选择一个章节", android.widget.Toast.LENGTH_SHORT).show()
                                    } else {
                                        downloadBusy = true
                                        downloadScope.launch {
                                            try {
                                                val message = ParkWorkDownload.downloadWork(
                                                    runtime, currentWork, detail?.toString(),
                                                    ParkWorkDownload.downloadDirectory(context),
                                                    selectedChapters = if (chapterList.isNotEmpty()) downloadSelected else null,
                                                    preferredLine = downloadLineIndex.takeIf { downloadLineOptions.isNotEmpty() },
                                                )
                                                android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_LONG).show()
                                                downloadSheetOpen = false
                                            } catch (cancel: CancellationException) {
                                                throw cancel
                                            } catch (t: Throwable) {
                                                android.widget.Toast.makeText(context, "下载失败：${sourceErrorText(t)}", android.widget.Toast.LENGTH_LONG).show()
                                            } finally {
                                                downloadBusy = false
                                            }
                                        }
                                    }
                                }
                            },
                            Modifier.height(42.dp),
                            enabled = !downloadBusy,
                        )
                        ParkButton("取消", { downloadSheetOpen = false }, Modifier.height(42.dp), primary = false)
                    }
                }
            }
        }
    }
}

private fun parseInteractionRows(raw: String): Map<String, JSONObject> {
    val root = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyMap()
    val out = LinkedHashMap<String, JSONObject>()
    for (i in 0 until root.length()) {
        root.optJSONObject(i)?.let { row ->
            val type = row.optString("type")
            if (type.isNotBlank()) out[type] = row
        }
    }
    return out
}

private data class Quad(
    val json: JSONObject,
    val cover: String?,
    val chapters: List<ParkChapter>,
    val favorite: Boolean,
)

private enum class ReaderGesture { None, Tap, Transform }

/**
 * 图片阅读器：上下滚动 / 左右翻页（左到右、日漫右到左）三种模式，
 * 由 Rust `SourceService.comicChapter` 解析章节图片并带解密/缓存；
 * 支持缩放、胶片条、预加载与进度记忆（写回 chapters/history 表）。
 */
@Composable
fun ReaderScreen(
    runtime: LeeParkRuntime,
    db: ParkDb,
    prefs: ParkPrefs,
    work: ParkWork,
    chapterId: String?,
    onBack: () -> Unit,
    onPush: (ParkScreen) -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val context = LocalContext.current
    var chapters by remember(work.source, work.id) { mutableStateOf<List<ParkChapter>>(emptyList()) }
    var activeChapter by remember(work.source, work.id, chapterId) { mutableStateOf(chapterId ?: "") }

    LaunchedEffect(work.source, work.id) {
        val local = withContext(Dispatchers.IO) { db.chapters(work.source, work.id) }
        chapters = local
        if (local.isEmpty()) {
            val remote = withContext(Dispatchers.IO) {
                runCatching {
                    val raw = runtime.browse(work.source, BrowseMethod.DETAIL, JSONArray().put(work.id).toString())
                    parseChaptersFromDetail(JSONObject(raw.content.orEmpty()))
                }.getOrDefault(emptyList())
            }
            if (remote.isNotEmpty()) chapters = remote
        }
        if (activeChapter.isBlank()) activeChapter = chapters.firstOrNull()?.id ?: "_"
    }

    val effectiveChapter = activeChapter.ifBlank { chapterId ?: chapters.firstOrNull()?.id ?: "_" }
    val chapterTitle = chapters.firstOrNull { it.id == effectiveChapter }?.title
        ?: if (effectiveChapter == "_") "单篇" else effectiveChapter

    KeyedReader(
        runtime = runtime, db = db, prefs = prefs, work = work,
        chapterId = effectiveChapter, chapterTitle = chapterTitle, chapters = chapters,
        onBack = onBack, onChangeChapter = { activeChapter = it }, onPush = onPush,
    )
}

private fun Modifier.readerColorFilter(grayscale: Boolean, invert: Boolean): Modifier {
    if (!grayscale && !invert) return this
    val base = floatArrayOf(
        0.2126f, 0.7152f, 0.0722f, 0f, 0f,
        0.2126f, 0.7152f, 0.0722f, 0f, 0f,
        0.2126f, 0.7152f, 0.0722f, 0f, 0f,
        0f, 0f, 0f, 1f, 0f,
    )
    val invertOnly = floatArrayOf(
        -1f, 0f, 0f, 0f, 255f,
        0f, -1f, 0f, 0f, 255f,
        0f, 0f, -1f, 0f, 255f,
        0f, 0f, 0f, 1f, 0f,
    )
    val matrix = when {
        grayscale && invert -> floatArrayOf(
            -0.2126f, -0.7152f, -0.0722f, 0f, 255f,
            -0.2126f, -0.7152f, -0.0722f, 0f, 255f,
            -0.2126f, -0.7152f, -0.0722f, 0f, 255f,
            0f, 0f, 0f, 1f, 0f,
        )
        grayscale -> base
        else -> invertOnly
    }
    return this.drawWithCache {
        val paint = androidx.compose.ui.graphics.Paint().apply {
            colorFilter = androidx.compose.ui.graphics.ColorFilter.colorMatrix(
                androidx.compose.ui.graphics.ColorMatrix(matrix),
            )
        }
        val bounds = androidx.compose.ui.geometry.Rect(0f, 0f, size.width, size.height)
        onDrawWithContent {
            drawContext.canvas.saveLayer(bounds, paint)
            drawContent()
            drawContext.canvas.restore()
        }
    }
}

@Composable
private fun KeyedReader(
    runtime: LeeParkRuntime,
    db: ParkDb,
    prefs: ParkPrefs,
    work: ParkWork,
    chapterId: String,
    chapterTitle: String,
    chapters: List<ParkChapter>,
    onBack: () -> Unit,
    onChangeChapter: (String) -> Unit,
    onPush: (ParkScreen) -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val activity = remember(context) {
        var c: android.content.Context? = context
        while (c != null && c !is android.app.Activity) c = (c as? android.content.ContextWrapper)?.baseContext
        c as? android.app.Activity
    }
    val pageBackground = when (prefs.readerBackground) {
        "white" -> Color.White
        "gray" -> Color(0xFF7A7A7A)
        else -> Color.Black
    }
    val pageInk = if (prefs.readerBackground == "white") Color.Black else Color.White
    DisposableEffect(Unit) {
        onDispose { runCatching { activity?.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED } }
    }
    LaunchedEffect(prefs.readerOrientation) {
        runCatching {
            activity?.requestedOrientation = when (prefs.readerOrientation) {
                "portrait" -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                "landscape" -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                else -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
    }
    val filterModifier = Modifier.readerColorFilter(prefs.readerGrayscale, prefs.readerInvert)
    val key = remember(work.source, work.id, chapterId) { ChapterKey(work.source, work.id, chapterId) }
    var images by remember(key) { mutableStateOf<ChapterImages?>(null) }
    var loading by remember(key) { mutableStateOf(true) }
    var error by remember(key) { mutableStateOf<String?>(null) }
    var retry by remember(key) { mutableIntStateOf(0) }
    var pageCount by remember(key) { mutableIntStateOf(0) }
    var aspects by remember(key) { mutableStateOf(listOf<Double>()) }
    val paths = remember(key) { mutableStateListOf<String?>() }
    val loadingPages = remember(key) { java.util.concurrent.ConcurrentHashMap.newKeySet<Int>() }
    var currentPage by remember(key) { mutableIntStateOf(0) }
    var mode by remember { mutableIntStateOf(prefs.readerMode) }
    var chrome by remember { mutableStateOf(true) }
    var settingsOpen by remember { mutableStateOf(false) }
    val zoomStates = remember(key) { androidx.compose.runtime.mutableStateMapOf<Int, ReaderZoom>() }
    var currentZoom by remember(key) { mutableStateOf(ReaderZoom()) }
    val configuration = LocalConfiguration.current
    val density = androidx.compose.ui.platform.LocalDensity.current
    val viewportWidthPx = with(density) { configuration.screenWidthDp.dp.toPx() }.coerceAtLeast(1f)
    val viewportHeightPx = with(density) { configuration.screenHeightDp.dp.toPx() }.coerceAtLeast(1f)
    fun setZoomAt(page: Int, zoom: ReaderZoom) {
        zoomStates[page] = zoom
        if (page == currentPage) currentZoom = zoom
    }
    fun zoomAt(page: Int): ReaderZoom = zoomStates[page] ?: ReaderZoom()
    LaunchedEffect(currentPage) {
        currentZoom = zoomStates[currentPage] ?: ReaderZoom()
    }
    // 旋转/窗口尺寸变化后按新视口重新限制所有页面的平移，保留每页缩放比例。
    LaunchedEffect(configuration.orientation, configuration.screenWidthDp, configuration.screenHeightDp) {
        val keys = zoomStates.keys.toList()
        for (page in keys) {
            val z = zoomStates[page] ?: continue
            zoomStates[page] = ReaderZoomLogic.clamp(z, viewportWidthPx, viewportHeightPx)
        }
        currentZoom = zoomStates[currentPage] ?: ReaderZoom()
    }
    val dualActive = mode != 0 && (
        prefs.readerDual == "always" ||
            (prefs.readerDual == "landscape" && configuration.screenWidthDp > configuration.screenHeightDp)
        )
    val spreads = remember(mode, pageCount, aspects, dualActive, prefs.readerCoverSingle, prefs.readerSplitWide) {
        if (mode == 0) emptyList() else buildReaderSpreads(
            count = pageCount,
            aspects = aspects.withIndex().associate { it.index to it.value },
            dual = dualActive,
            coverSingle = prefs.readerCoverSingle,
            splitWide = prefs.readerSplitWide,
            rtl = mode == 2,
        )
    }
    var currentSpread by remember(key) { mutableIntStateOf(-1) }
    var jumpSpread by remember(key) { mutableStateOf<Int?>(null) }

    fun loadPage(index: Int, preload: Boolean = false) {
        val loader = images ?: return
        if (index !in 0 until pageCount) return
        if (index < paths.size && paths[index] != null) return
        if (!loadingPages.add(index)) return
        scope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) { runtime.pageImage(loader, index, prefs.readerCrop, preload).path() }
            }.getOrNull()
            loadingPages.remove(index)
            if (result != null && index < paths.size) paths[index] = result
        }
    }

    LaunchedEffect(key, retry) {
        loading = true
        error = null
        try {
            val loaded = withContext(Dispatchers.IO) { runtime.comicChapter(key) }
            images = loaded
            val count = loaded.count()
            val aspectList = loaded.aspects()
            pageCount = count
            aspects = aspectList
            paths.clear()
            repeat(count) { paths.add(null) }
            val saved = withContext(Dispatchers.IO) { db.chapter(work.source, work.id, chapterId)?.lastPage ?: 0 }
            currentPage = saved.coerceIn(0, (count - 1).coerceAtLeast(0))
            loadPage(currentPage)
        } catch (t: Throwable) {
            error = sourceErrorText(t)
        } finally {
            loading = false
        }
    }

    DisposableEffect(key) {
        onDispose {
            runCatching { images?.close() }
        }
    }

    LaunchedEffect(key, currentPage, pageCount) {
        if (images == null || pageCount <= 0) return@LaunchedEffect
        loadPage(currentPage)
        val preload = prefs.preloadPages
        for (i in 1..preload) loadPage(currentPage + i, preload = true)
        if (currentPage > 0) loadPage(currentPage - 1, preload = true)
        // 胶片条缩略图：前后各 3 页独立于正文预加载设置（对应旧版 reader_filmstrip 的缩略图策略）。
        for (i in maxOf(0, currentPage - 3)..minOf(pageCount - 1, currentPage + 3)) {
            if (i != currentPage) loadPage(i, preload = true)
        }
        withContext(Dispatchers.IO) {
            db.saveProgress(
                work = work, chapterId = chapterId, chapterTitle = chapterTitle,
                page = currentPage, pageCount = pageCount, read = currentPage >= pageCount - 1,
            )
        }
    }

    Box(Modifier.fillMaxSize().background(pageBackground)) {
        Box(Modifier.fillMaxSize().then(filterModifier)) {
        when {
            loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("正在解析章节图片…", color = pageInk, style = MiuixTheme.textStyles.body2)
            }
            error != null -> Column(
                Modifier.fillMaxSize().padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(error ?: "", color = pageInk, style = MiuixTheme.textStyles.body1, textAlign = TextAlign.Center)
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ParkButton("重试", { retry++ }, Modifier.height(44.dp))
                    ParkButton("旧版阅读器", { LeeparkLegacyBridge.openLegacy(context) }, Modifier.height(44.dp), primary = false)
                }
            }
            pageCount > 0 -> {
                when (mode) {
                    0 -> VerticalReader(
                        paths = paths, aspects = aspects, pageCount = pageCount,
                        currentPage = currentPage,
                        onPageVisible = { if (it != currentPage) currentPage = it },
                        onTap = { chrome = !chrome },
                        zoomAt = { page -> if (page == currentPage) currentZoom else zoomAt(page) },
                        onTransformAt = { page, zoom, pan ->
                            val base = if (page == currentPage) currentZoom else zoomAt(page)
                            setZoomAt(page, ReaderZoomLogic.transform(base, zoom, pan, viewportWidthPx, viewportHeightPx))
                        },
                        onToggleZoomAt = { page ->
                            val base = if (page == currentPage) currentZoom else zoomAt(page)
                            setZoomAt(page, ReaderZoomLogic.toggle(base, viewportWidthPx, viewportHeightPx))
                        },
                        volumeKeyPaging = prefs.volumeKeyPaging,
                        tapLayout = prefs.readerTapLayout,
                        tapInvertH = prefs.readerTapInvertH,
                        tapInvertV = prefs.readerTapInvertV,
                        gapDp = prefs.readerGap,
                    )
                    else -> PagedReader(
                        paths = paths, aspects = aspects, pageCount = pageCount,
                        spreads = spreads, rtl = mode == 2, currentPage = currentPage,
                        onPageChanged = { currentPage = it },
                        onSpreadChanged = { currentSpread = it },
                        jumpToSpread = jumpSpread,
                        onJumpHandled = { jumpSpread = null },
                        onTap = { chrome = !chrome },
                        scale = currentZoom.scale, panX = currentZoom.panX, panY = currentZoom.panY,
                        onTransform = { zoom, pan ->
                            setZoomAt(currentPage, ReaderZoomLogic.transform(currentZoom, zoom, pan, viewportWidthPx, viewportHeightPx))
                        },
                        onResetZoom = { setZoomAt(currentPage, ReaderZoom()) },
                        onToggleZoom = {
                            setZoomAt(currentPage, ReaderZoomLogic.toggle(currentZoom, viewportWidthPx, viewportHeightPx))
                        },
                        volumeKeyPaging = prefs.volumeKeyPaging,
                        tapLayout = prefs.readerTapLayout,
                        tapInvertH = prefs.readerTapInvertH,
                        tapInvertV = prefs.readerTapInvertV,
                        animate = prefs.readerAnimate,
                    )
                }
                if (chrome) {
                    // 顶部栏
                    Row(
                        Modifier.fillMaxWidth().align(Alignment.TopCenter)
                            .background(Color.Black.copy(alpha = 0.62f)).statusBarsPadding()
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier.size(44.dp).clip(CircleShape).clickable(onClick = onBack),
                            contentAlignment = Alignment.Center,
                        ) { ParkIcon("back", Color.White, Modifier.size(22.dp)) }
                        Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
                            Text(chapterTitle, color = Color.White, style = MiuixTheme.textStyles.body1, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "${currentPage + 1} / $pageCount 页 · " + when (mode) {
                                    0 -> "上下滚动"
                                    1 -> "左到右"
                                    else -> "右到左"
                                },
                                color = Color.White.copy(alpha = 0.7f),
                                style = MiuixTheme.textStyles.footnote2,
                            )
                        }
                        ParkTextButton("设置", { settingsOpen = true }, color = Color.White)
                    }
                    // 胶片条 + 底部操作
                    Column(Modifier.fillMaxWidth().align(Alignment.BottomCenter)) {
                        Filmstrip(
                            paths = paths, pageCount = pageCount, currentPage = currentPage,
                            onSelect = { currentPage = it; if (mode != 0) loadPage(it) },
                        )
                        Row(
                            Modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.62f))
                                .navigationBarsPadding().padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val spreadIndex = if (mode == 0) -1 else readerSpreadIndexOf(spreads, currentPage)
                            val activeSpread = if (spreadIndex >= 0) (if (currentSpread >= 0) currentSpread else spreadIndex) else -1
                            ParkTextButton("上一页", {
                                if (mode == 0) {
                                    if (currentPage > 0) currentPage--
                                } else {
                                    val target = activeSpread - 1
                                    if (target >= 0) jumpSpread = target
                                }
                            }, enabled = if (mode == 0) currentPage > 0 else activeSpread > 0, color = Color.White)
                            Text(
                                "${currentPage + 1}/$pageCount",
                                modifier = Modifier.weight(1f),
                                color = Color.White,
                                style = MiuixTheme.textStyles.footnote1,
                                textAlign = TextAlign.Center,
                            )
                            ParkTextButton("下一页", {
                                if (mode == 0) {
                                    if (currentPage < pageCount - 1) currentPage++
                                } else {
                                    val target = activeSpread + 1
                                    if (target <= spreads.lastIndex) jumpSpread = target
                                }
                            }, enabled = if (mode == 0) currentPage < pageCount - 1 else activeSpread < spreads.lastIndex, color = Color.White)
                            if (chapters.size > 1) {
                                ParkTextButton("章节", { settingsOpen = true }, color = Color.White)
                            }
                        }
                    }
                }
                ParkBottomSheet(settingsOpen, { settingsOpen = false }, title = "阅读设置") {
                    if (settingsOpen) {
                        Text("阅读模式", color = colors.onSurface, style = MiuixTheme.textStyles.body1)
                        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ParkChip("上下滚动", mode == 0) { mode = 0; prefs.changeReaderMode(0) }
                            ParkChip("左到右", mode == 1) { mode = 1; prefs.changeReaderMode(1) }
                            ParkChip("右到左", mode == 2) { mode = 2; prefs.changeReaderMode(2) }
                        }
                        Text("双页分栏（左右翻页模式）", modifier = Modifier.padding(top = 10.dp), color = colors.onSurface, style = MiuixTheme.textStyles.body1)
                        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ParkChip("关闭", prefs.readerDual == "off") { prefs.changeReaderDual("off") }
                            ParkChip("横屏", prefs.readerDual == "landscape") { prefs.changeReaderDual("landscape") }
                            ParkChip("始终", prefs.readerDual == "always") { prefs.changeReaderDual("always") }
                        }
                        ParkSwitchRow("首图单页", "双页时第一页（封面）单独显示", prefs.readerCoverSingle) { prefs.changeReaderCoverSingle(it) }
                        ParkSwitchRow("宽图切半", "单页模式下宽图按阅读方向切成两屏", prefs.readerSplitWide) { prefs.changeReaderSplitWide(it) }
                        ParkSwitchRow(
                            "裁切页面留白",
                            "重新加载后按裁切后的页面显示",
                            prefs.readerCrop,
                        ) { prefs.changeReaderCrop(it) }
                        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("预加载页数", color = colors.onSurface, style = MiuixTheme.textStyles.body1, modifier = Modifier.weight(1f))
                            listOf(0, 2, 4, 8, 10).forEach { n ->
                                ParkChip("$n", prefs.preloadPages == n) { prefs.changePreload(n) }
                            }
                        }
                        if (chapters.isNotEmpty()) {
                            Text(
                                "章节（${chapters.size}）",
                                modifier = Modifier.padding(top = 12.dp),
                                color = colors.onSurface,
                                style = MiuixTheme.textStyles.body1,
                            )
                            Row(
                                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                chapters.take(80).forEach { chapter ->
                                    ParkChip(chapter.title, chapter.id == chapterId) {
                                        settingsOpen = false
                                        onChangeChapter(chapter.id)
                                    }
                                }
                            }
                        }
                        Text("翻页与点击", modifier = Modifier.padding(top = 12.dp), color = colors.onSurface, style = MiuixTheme.textStyles.body1)
                        ParkSwitchRow("翻页动画", "双页/横向翻页使用动画", prefs.readerAnimate) { prefs.changeReaderAnimate(it) }
                        ParkSwitchRow("点击翻页", null, prefs.tapToPage) { prefs.changeTapToPage(it) }
                        ParkSwitchRow("左右反转点击区域", null, prefs.readerTapInvertH, enabled = prefs.tapToPage) { prefs.changeReaderTapInvertH(it) }
                        ParkSwitchRow("上下反转点击区域", null, prefs.readerTapInvertV, enabled = prefs.tapToPage) { prefs.changeReaderTapInvertV(it) }
                        ParkSwitchRow("显示页码", null, prefs.readerShowPageNumber) { prefs.changeReaderShowPageNumber(it) }
                        ParkSwitchRow("保持屏幕常亮", null, prefs.keepScreenOn) { prefs.changeKeepScreenOn(it) }
                        ParkSwitchRow("音量键翻页", null, prefs.volumeKeyPaging) { prefs.changeVolumeKeyPaging(it) }
                        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("页间距 ${"%.0f".format(prefs.readerGap)}", modifier = Modifier.weight(1f), color = colors.onSurface, style = MiuixTheme.textStyles.body2)
                            ParkSlider(
                                value = prefs.readerGap,
                                onValueChange = { prefs.changeReaderGap(it) },
                                valueRange = 0f..32f,
                                modifier = Modifier.width(150.dp),
                            )
                        }
                        Text("背景颜色", modifier = Modifier.padding(top = 8.dp), color = colors.onSurface, style = MiuixTheme.textStyles.body1)
                        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ParkChip("黑", prefs.readerBackground == "black") { prefs.changeReaderBackground("black") }
                            ParkChip("灰", prefs.readerBackground == "gray") { prefs.changeReaderBackground("gray") }
                            ParkChip("白", prefs.readerBackground == "white") { prefs.changeReaderBackground("white") }
                        }
                        Text("屏幕方向", modifier = Modifier.padding(top = 8.dp), color = colors.onSurface, style = MiuixTheme.textStyles.body1)
                        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ParkChip("跟随系统", prefs.readerOrientation == "auto") { prefs.changeReaderOrientation("auto") }
                            ParkChip("竖屏", prefs.readerOrientation == "portrait") { prefs.changeReaderOrientation("portrait") }
                            ParkChip("横屏", prefs.readerOrientation == "landscape") { prefs.changeReaderOrientation("landscape") }
                        }
                        Text("滤镜", modifier = Modifier.padding(top = 12.dp), color = colors.onSurface, style = MiuixTheme.textStyles.body1)
                        Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("调暗 ${"%.0f".format(prefs.readerDim * 100)}%", modifier = Modifier.weight(1f), color = colors.onSurface, style = MiuixTheme.textStyles.body2)
                            ParkSlider(value = prefs.readerDim, onValueChange = { prefs.changeReaderDim(it) }, valueRange = 0f..0.8f, modifier = Modifier.width(150.dp))
                        }
                        Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("护眼暖色 ${"%.0f".format(prefs.readerWarm * 200)}%", modifier = Modifier.weight(1f), color = colors.onSurface, style = MiuixTheme.textStyles.body2)
                            ParkSlider(value = prefs.readerWarm, onValueChange = { prefs.changeReaderWarm(it) }, valueRange = 0f..0.5f, modifier = Modifier.width(150.dp))
                        }
                        ParkSwitchRow("灰度", null, prefs.readerGrayscale) { prefs.changeReaderGrayscale(it) }
                        ParkSwitchRow("反色", null, prefs.readerInvert) { prefs.changeReaderInvert(it) }
                        ParkTextButton("重置滤镜", { prefs.resetReaderFilters() })
                        Spacer(Modifier.height(8.dp))
                        ParkButton("旧版阅读器", { LeeparkLegacyBridge.openLegacy(context) }, Modifier.height(42.dp), primary = false)
                    }
                }
            }
        }
        }
        if (prefs.readerDim > 0f) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = prefs.readerDim.coerceIn(0f, 0.8f))))
        }
        if (prefs.readerWarm > 0f) {
            Box(Modifier.fillMaxSize().background(Color(0xFFFF9800).copy(alpha = (prefs.readerWarm.coerceIn(0f, 0.5f)) * 0.55f)))
        }
        if (prefs.readerShowPageNumber && pageCount > 0 && !settingsOpen) {
            Box(
                Modifier.align(Alignment.BottomEnd).padding(end = 12.dp, bottom = if (chrome) 120.dp else 24.dp)
                    .clip(RoundedCornerShape(8.dp)).background(Color.Black.copy(alpha = 0.45f))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            ) {
                Text("${currentPage + 1} / $pageCount", color = Color.White, style = MiuixTheme.textStyles.footnote2)
            }
        }
    }
}

@Composable
private fun VerticalReader(
    paths: SnapshotStateList<String?>,
    aspects: List<Double>,
    pageCount: Int,
    currentPage: Int,
    onPageVisible: (Int) -> Unit,
    onTap: () -> Unit,
    zoomAt: (Int) -> ReaderZoom,
    onTransformAt: (Int, Float, Offset) -> Unit,
    onToggleZoomAt: (Int) -> Unit,
    volumeKeyPaging: Boolean = true,
    tapLayout: Int = 0,
    tapInvertH: Boolean = false,
    tapInvertV: Boolean = false,
    gapDp: Float = 12f,
) {
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val scope = rememberCoroutineScope()
    fun scrollToPage(target: Int): Boolean {
        if (pageCount <= 0) return false
        val clamped = target.coerceIn(0, pageCount - 1)
        if (clamped == listState.firstVisibleItemIndex) return true
        scope.launch { listState.scrollToItem(clamped) }
        return true
    }
    RegisterVolumeKeys(volumeKeyPaging) { key ->
        when (key) {
            android.view.KeyEvent.KEYCODE_VOLUME_DOWN -> scrollToPage(listState.firstVisibleItemIndex + 1)
            android.view.KeyEvent.KEYCODE_VOLUME_UP -> scrollToPage(listState.firstVisibleItemIndex - 1)
            else -> false
        }
    }
    LaunchedEffect(currentPage, pageCount) {
        if (listState.firstVisibleItemIndex != currentPage && currentPage in 0 until pageCount) {
            listState.scrollToItem(currentPage)
        }
    }
    LaunchedEffect(listState) {
        androidx.compose.runtime.snapshotFlow { listState.firstVisibleItemIndex }.collect { if (it in 0 until pageCount) onPageVisible(it) }
    }
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().pointerInput(pageCount) {
            detectTapGestures { offset ->
                when (readerTapAction(offset.x / size.width.coerceAtLeast(1), offset.y / size.height.coerceAtLeast(1), vertical = true, layoutIndex = tapLayout, invertH = tapInvertH, invertV = tapInvertV)) {
                    ReaderTapAction.PREV -> scrollToPage(listState.firstVisibleItemIndex - 1)
                    ReaderTapAction.NEXT -> scrollToPage(listState.firstVisibleItemIndex + 1)
                    ReaderTapAction.MENU -> onTap()
                }
            }
        },
        verticalArrangement = Arrangement.spacedBy(gapDp.coerceIn(0f, 100f).dp),
    ) {
        listItems((0 until pageCount).toList(), key = { it }) { index ->
            val aspect = aspects.getOrNull(index)?.toFloat()?.takeIf { it > 0.1f } ?: 1.45f
            Box(
                Modifier.fillMaxWidth()
                    .pointerInput(index) {
                        detectTransformGestures { _, pan, zoom, _ -> onTransformAt(index, zoom, pan) }
                    }
                    .pointerInput(index) { detectTapGestures(onDoubleTap = { onToggleZoomAt(index) }) },
                contentAlignment = Alignment.Center,
            ) {
                val pageZoom = zoomAt(index)
                Box(
                    Modifier.fillMaxWidth().aspectRatio(1f / aspect)
                        .graphicsLayer {
                            scaleX = pageZoom.scale; scaleY = pageZoom.scale
                            translationX = pageZoom.panX; translationY = pageZoom.panY
                        },
                ) {
                    val path = paths.getOrNull(index)
                    if (path != null) {
                        ParkLocalImage(path, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                    } else {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("第 ${index + 1} 页加载中…", color = Color.White.copy(alpha = 0.7f), style = MiuixTheme.textStyles.footnote1)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PagedReader(
    paths: SnapshotStateList<String?>,
    aspects: List<Double>,
    pageCount: Int,
    spreads: List<ReaderSpread>,
    rtl: Boolean,
    currentPage: Int,
    onPageChanged: (Int) -> Unit,
    onSpreadChanged: (Int) -> Unit,
    jumpToSpread: Int?,
    onJumpHandled: () -> Unit,
    onTap: () -> Unit,
    scale: Float,
    panX: Float,
    panY: Float,
    onTransform: (Float, Offset) -> Unit,
    onResetZoom: () -> Unit,
    onToggleZoom: () -> Unit,
    volumeKeyPaging: Boolean = true,
    tapLayout: Int = 0,
    tapInvertH: Boolean = false,
    tapInvertV: Boolean = false,
    animate: Boolean = true,
) {
    val effectiveSpreads = if (spreads.isEmpty()) listOf(ReaderSpread((0 until pageCount).toList())) else spreads
    val pagerState = rememberPagerState(
        initialPage = readerSpreadIndexOf(effectiveSpreads, currentPage).coerceIn(0, (effectiveSpreads.size - 1).coerceAtLeast(0)),
    ) { effectiveSpreads.size }
    val scope = rememberCoroutineScope()
    LaunchedEffect(pagerState.currentPage) {
        onSpreadChanged(pagerState.currentPage)
        effectiveSpreads.getOrNull(pagerState.currentPage)?.let { onPageChanged(it.first) }
    }
    LaunchedEffect(currentPage, effectiveSpreads, pageCount) {
        if (currentPage !in 0 until pageCount) return@LaunchedEffect
        val pageSpread = effectiveSpreads.getOrNull(pagerState.currentPage)
        if (pageSpread == null || currentPage !in pageSpread.pages) {
            pagerState.scrollToPage(readerSpreadIndexOf(effectiveSpreads, currentPage))
        }
    }
    LaunchedEffect(jumpToSpread, effectiveSpreads.size) {
        val target = jumpToSpread ?: return@LaunchedEffect
        pagerState.scrollToPage(target.coerceIn(0, (effectiveSpreads.size - 1).coerceAtLeast(0)))
        onJumpHandled()
    }
    fun goSpread(delta: Int) {
        val target = (pagerState.currentPage + delta).coerceIn(0, (effectiveSpreads.size - 1).coerceAtLeast(0))
        if (target != pagerState.currentPage) scope.launch {
            if (animate) pagerState.animateScrollToPage(target) else pagerState.scrollToPage(target)
        }
    }
    RegisterVolumeKeys(volumeKeyPaging) { key ->
        when (key) {
            android.view.KeyEvent.KEYCODE_VOLUME_DOWN -> { goSpread(1); true }
            android.view.KeyEvent.KEYCODE_VOLUME_UP -> { goSpread(-1); true }
            else -> false
        }
    }
    Box(Modifier.fillMaxSize()) {
        HorizontalPager(
            state = pagerState,
            reverseLayout = rtl,
            modifier = Modifier.fillMaxSize(),
            beyondViewportPageCount = 1,
            userScrollEnabled = scale <= 1.001f,
        ) { spreadIndex ->
            val spread = effectiveSpreads.getOrNull(spreadIndex) ?: return@HorizontalPager
            val layer = Modifier.fillMaxSize().graphicsLayer {
                scaleX = scale; scaleY = scale; translationX = panX; translationY = panY
            }
            when {
                spread.half != null -> {
                    val page = spread.first
                    val path = paths.getOrNull(page)
                    Box(Modifier.fillMaxSize().clipToBounds(), contentAlignment = Alignment.Center) {
                        if (path != null) {
                            ParkLocalImage(
                                path,
                                Modifier.fillMaxSize().graphicsLayer {
                                    scaleX = scale * 2f
                                    scaleY = scale
                                    transformOrigin = TransformOrigin(0f, 0.5f)
                                    translationX = (if (spread.half == SpreadHalf.RIGHT) -size.width else 0f) + panX
                                    translationY = panY
                                },
                                contentScale = ContentScale.Fit,
                            )
                        } else {
                            Text("第 ${page + 1} 页加载中…", color = Color.White.copy(alpha = 0.7f), style = MiuixTheme.textStyles.footnote1)
                        }
                    }
                }
                spread.pages.size >= 2 -> {
                    val ordered = if (rtl) spread.pages.reversed() else spread.pages
                    Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                        ordered.forEach { page ->
                            Box(Modifier.weight(1f).fillMaxHeight().then(layer), contentAlignment = Alignment.Center) {
                                val path = paths.getOrNull(page)
                                if (path != null) {
                                    ParkLocalImage(path, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                                } else {
                                    Text(
                                        "第 ${page + 1} 页加载中…",
                                        color = Color.White.copy(alpha = 0.7f),
                                        style = MiuixTheme.textStyles.footnote1,
                                    )
                                }
                            }
                        }
                    }
                }
                else -> {
                    val page = spread.first
                    Box(Modifier.fillMaxSize().then(layer), contentAlignment = Alignment.Center) {
                        val path = paths.getOrNull(page)
                        if (path != null) {
                            ParkLocalImage(path, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                        } else {
                            Text(
                                "第 ${page + 1} 页加载中…",
                                color = Color.White.copy(alpha = 0.7f),
                                style = MiuixTheme.textStyles.footnote1,
                            )
                        }
                    }
                }
            }
        }
        // 横向双指缩放/放大后单指平移：单指且未放大时不消费事件，翻页仍由 HorizontalPager 处理。
        Box(
            Modifier.fillMaxSize().pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    while (true) {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.count { it.pressed }
                        if (pressed == 0) break
                        val zoomChange = event.calculateZoom()
                        val panChange = event.calculatePan()
                        if (pressed >= 2 || scale > 1.001f) {
                            if (zoomChange != 1f || panChange != Offset.Zero) onTransform(zoomChange, panChange)
                            event.changes.forEach { change -> if (change.position != change.previousPosition) change.consume() }
                        }
                    }
                }
            },
        )
        // 阅读点击区（左右翻页/菜单），双击切换 1x/2x 缩放；滑动翻页事件不被消费。
        Box(
            Modifier.fillMaxSize().pointerInput(rtl, pagerState.currentPage, effectiveSpreads, tapLayout) {
                detectTapGestures(
                    onTap = { offset ->
                        when (
                            readerTapAction(
                                offset.x / size.width.coerceAtLeast(1),
                                offset.y / size.height.coerceAtLeast(1),
                                vertical = false,
                                rtl = rtl,
                                layoutIndex = tapLayout,
                                invertH = tapInvertH,
                                invertV = tapInvertV,
                            )
                        ) {
                            ReaderTapAction.PREV -> goSpread(-1)
                            ReaderTapAction.NEXT -> goSpread(1)
                            ReaderTapAction.MENU -> onTap()
                        }
                    },
                    onDoubleTap = { onToggleZoom() },
                )
            },
        )
    }
}

@Composable
private fun Filmstrip(
    paths: SnapshotStateList<String?>,
    pageCount: Int,
    currentPage: Int,
    onSelect: (Int) -> Unit,
) {
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    LaunchedEffect(currentPage) {
        runCatching { listState.animateScrollToItem(currentPage.coerceIn(0, (pageCount - 1).coerceAtLeast(0))) }
    }
    LazyRow(
        state = listState,
        modifier = Modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.55f)).height(52.dp),
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        listItems((0 until pageCount).toList(), key = { it }) { index ->
            val selected = index == currentPage
            Box(
                Modifier
                    .width(30.dp).fillMaxHeight()
                    .clip(RoundedCornerShape(5.dp))
                    .background(if (selected) Color.White.copy(alpha = 0.28f) else Color.White.copy(alpha = 0.08f))
                    .clickable { onSelect(index) },
                contentAlignment = Alignment.Center,
            ) {
                val path = paths.getOrNull(index)
                if (path != null) {
                    ParkLocalThumb(path, Modifier.fillMaxSize(), reqSize = 120, contentScale = ContentScale.Crop)
                } else {
                    Text("${index + 1}", color = Color.White.copy(alpha = 0.7f), style = MiuixTheme.textStyles.footnote2)
                }
            }
        }
    }
}

package com.holyvideo.app.leepark

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateCentroid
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
import androidx.compose.runtime.rememberUpdatedState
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
import androidx.compose.ui.graphics.nativeCanvas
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
    var interactionSheetOpen by remember { mutableStateOf(false) }
    var ratingSheetOpen by remember { mutableStateOf(false) }
    var relatedRemote by remember(work.source, work.id) { mutableStateOf<List<ParkWork>>(emptyList()) }
    var relatedLoading by remember { mutableStateOf(false) }
    var relatedError by remember { mutableStateOf<String?>(null) }
    var relatedCursor by remember { mutableStateOf<String?>(null) }
    var relatedHasNext by remember { mutableStateOf(false) }
    var relatedLoaded by remember { mutableStateOf(false) }
    var relatedPage by remember { mutableIntStateOf(0) }
    var moreOpen by remember { mutableStateOf(false) }
    var tagMenu by remember { mutableStateOf<Pair<ParkDetailExtras.ParkTagGroupRef, ParkDetailExtras.ParkTagRef>?>(null) }
    var blockSettings by remember { mutableStateOf(JSONObject()) }
    var showBlocked by remember { mutableStateOf(false) }
    var selectedChapters by remember(work.source, work.id) { mutableStateOf<Set<String>>(emptySet()) }
    var reversedChapters by remember(work.source, work.id) { mutableStateOf(false) }
    var thumbs by remember(work.source, work.id) { mutableStateOf<List<ParkDetailExtras.ParkThumb>>(emptyList()) }
    var thumbsPage by remember(work.source, work.id) { mutableIntStateOf(0) }
    var thumbsHasNext by remember(work.source, work.id) { mutableStateOf(false) }
    var thumbsLoading by remember { mutableStateOf(false) }
    var thumbsError by remember { mutableStateOf<String?>(null) }
    var tagSubBusy by remember { mutableStateOf(false) }
    val downloadScope = rememberCoroutineScope()
    val readScope = rememberCoroutineScope()
    val actionScope = rememberCoroutineScope()
    DisposableEffect(Unit) {
        onDispose { runCatching { downloadLines?.close() } }
    }

    fun toast(message: String) {
        android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_SHORT).show()
    }
    fun copyText(label: String, value: String) {
        runCatching {
            val cm = context.getSystemService(android.content.ClipboardManager::class.java)
            cm?.setPrimaryClip(android.content.ClipData.newPlainText(label, value))
            toast("已复制")
        }.onFailure { toast("复制失败，请重试") }
    }
    fun shareText(title: String, text: String) {
        runCatching {
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
            context.startActivity(Intent.createChooser(send, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { toast("分享失败，请重试") }
    }

    LaunchedEffect(work.source, work.id) {
        blockSettings = withContext(Dispatchers.IO) { ParkBlocklist.readSettings(context) }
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
                        "title", "cover", "coverImages", "coverAspect", "uploaded", "tags", "tagGroups", "authors", "author", "uploader",
                        "subtitle", "mediaKind", "contentDomain", "singleChapterId", "voiceNodeType", "workCode", "editions",
                        "chapters", "desc", "description", "url", "thumbnails", "thumbnailsTotal", "authorSearch",
                        "tagSearchMaxTerms", "tagSearchMaxLength", "rating", "likes", "views", "size", "uploaded", "language",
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
            val initialThumbs = ParkDetailExtras.thumbnailsFromDetail(loaded.json)
            if (initialThumbs.isNotEmpty() || thumbs.isEmpty()) thumbs = initialThumbs.take(20)
            val total = loaded.json.optInt("thumbnailsTotal", -1)
            thumbsHasNext = initialThumbs.size > 20 || (total > thumbs.size)
            thumbsPage = 0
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
    val manifestCaps = remember(manifestObj) { manifestObj.optJSONObject("capabilities") ?: JSONObject() }
    val supportsRelated = remember(manifestObj) { manifestCaps.optBoolean("related", false) }
    val supportsThumbs = remember(manifestObj) { manifestCaps.optBoolean("thumbnails", false) }
    val supportsInteraction = remember(manifestObj) { manifestCaps.optBoolean("interaction", false) }
    val canSubscribeFilter = remember(manifestObj) {
        if (!manifestCaps.optBoolean("subscriptionUpdates", false)) return@remember false
        val dims = manifestObj.optJSONObject("updateSubscriptions")?.optJSONArray("dimensions")
            ?: manifestObj.optJSONArray("updateSubscriptions")
        if (dims == null) return@remember true
        (0 until dims.length()).any { i ->
            val d = dims.opt(i)
            when (d) {
                is String -> d == "filter"
                is JSONObject -> d.optString("key") == "filter" || d.optString("dimension") == "filter"
                else -> false
            }
        }
    }
    val tagGroups = remember(detail, currentWork.rawJson) {
        ParkDetailExtras.parseTagGroups(detail ?: runCatching { JSONObject(currentWork.rawJson) }.getOrDefault(JSONObject()))
    }
    val authors = remember(detail, currentWork.rawJson) {
        ParkDetailExtras.parseAuthors(detail ?: runCatching { JSONObject(currentWork.rawJson) }.getOrDefault(JSONObject()))
    }
    val blockedHits = remember(blockSettings, detail, work.source, work.id, currentWork.title) {
        if (detail == null && currentWork.rawJson == "{}") emptyList() else
            ParkBlocklist.matchDetail(blockSettings, work.source, work.id, currentWork.title, (detail ?: runCatching { JSONObject(currentWork.rawJson) }.getOrDefault(JSONObject())).toString())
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
            runCatching { JSONObject(work.rawJson).optString("url") }.getOrNull(),
        ).map { it.trim() }.firstOrNull { it.startsWith("https://") || it.startsWith("http://") }.orEmpty()
    }
    fun openExternal(url: String) {
        if (url.isBlank()) return
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { toast("无法打开原站，请稍后重试") }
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
    fun loadThumbs() {
        if (thumbsLoading) return
        if (!supportsThumbs && thumbsPage > 0) return
        thumbsLoading = true; thumbsError = null
        actionScope.launch {
            try {
                val nextPage = thumbsPage + 1
                val (pageThumbs, hasMore) = withContext(Dispatchers.IO) {
                    val content = runtime.browse(
                        work.source, BrowseMethod.THUMBNAILS,
                        JSONArray().put(work.id).put(nextPage).toString(),
                    ).content.orEmpty()
                    ParkDetailExtras.parseThumbnailsPage(content)
                }
                val merged = (thumbs + pageThumbs).distinctBy { "${it.url}|${it.index}|${it.offsetX}|${it.offsetY}" }
                thumbs = merged
                thumbsPage = nextPage
                thumbsHasNext = hasMore && pageThumbs.isNotEmpty()
                if (pageThumbs.isEmpty() && !hasMore) thumbsHasNext = false
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                thumbsError = sourceErrorText(t)
            } finally {
                thumbsLoading = false
            }
        }
    }
    LaunchedEffect(detail, supportsThumbs, work.source, work.id) {
        if (detail != null && supportsThumbs && thumbsPage == 0 && !thumbsLoading) loadThumbs()
    }
    fun openDownloadSheet(initialSelected: Set<String>? = null) {
        if (downloadBusy) return
        downloadSelected = initialSelected ?: chapterList.map { it.id }.toSet()
        downloadLineOptions = emptyList()
        downloadLineIndex = 0
        runCatching { downloadLines?.close() }
        downloadLines = null
        downloadSheetOpen = true
        val firstId = chapterList.firstOrNull { it.id in downloadSelected }?.id ?: chapterList.firstOrNull()?.id ?: "_"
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
        actionScope.launch {
            try {
                val raw = withContext(Dispatchers.IO) {
                    runtime.withRequest { req -> runtime.source.siteInteractions(work.source, work.id, change, req) }
                }
                interactions = parseInteractionRows(raw)
                toast("原站操作已完成")
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                toast("站点互动失败：${sourceErrorText(t)}")
            } finally {
                interactionBusy = false
            }
        }
    }

    fun subscribeTag(tag: ParkDetailExtras.ParkTagRef, busyRef: Pair<ParkDetailExtras.ParkTagGroupRef, ParkDetailExtras.ParkTagRef>?) {
        if (tagSubBusy) return
        tagSubBusy = true
        actionScope.launch {
            try {
                val target = JSONObject()
                    .put("keyword", tag.keyword)
                    .put("filters", runCatching { JSONObject(tag.filtersJson ?: "{}") }.getOrDefault(JSONObject()))
                    .toString()
                val accepted = withContext(Dispatchers.IO) {
                    runtime.withRequest { req ->
                        runtime.source.saveSubscription(runtime.store, null, work.source, "filter", target, tag.name, req)
                    }
                }
                if (!accepted) {
                    toast("该订阅目标已存在")
                } else {
                    val identity = subscriptionIdentity(work.source, "filter", target)
                    withContext(Dispatchers.IO) { db.upsertSubscription(work.source, "filter", target, tag.name, true, identity) }
                    toast("已添加更新订阅")
                    tagMenu = null
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                toast("添加订阅失败：${sourceErrorText(t)}")
            } finally {
                tagSubBusy = false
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
                        if (blockedHits.isNotEmpty()) {
                            ParkTextButton(if (showBlocked) "隐藏屏蔽" else "显示屏蔽", {
                                showBlocked = !showBlocked
                                toast(if (showBlocked) "已显示屏蔽内容" else "已隐藏屏蔽内容")
                            })
                        }
                        ParkTextButton(if (favorite) "已收藏" else "收藏", {
                            val target = !favorite
                            val ok = db.toggleFavorite(currentWork, target)
                            if (ok) favorite = target
                        }, color = if (favorite) colors.primary else colors.onSurface)
                        ParkTextButton("更多", { moreOpen = true })
                    },
                )
            }
            if (blockedHits.isNotEmpty() && !showBlocked) {
                item("blocked") {
                    ParkCard(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                        Column(Modifier.fillMaxWidth().padding(14.dp)) {
                            Text("已屏蔽作品", color = colors.onSurface, style = MiuixTheme.textStyles.title4)
                            Text(
                                "包含已屏蔽的内容：${blockedHits.joinToString("、")}",
                                modifier = Modifier.padding(top = 6.dp),
                                color = colors.onSurfaceVariantSummary,
                                style = MiuixTheme.textStyles.body2,
                            )
                            ParkButton("显示已屏蔽内容", {
                                showBlocked = true
                                toast("已显示屏蔽内容")
                            }, Modifier.padding(top = 10.dp).height(42.dp))
                        }
                    }
                }
            } else {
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
                if (authors.isNotEmpty() || tagGroups.isNotEmpty()) {
                    item("tag-groups") {
                        Column(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (authors.isNotEmpty()) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("作者", modifier = Modifier.width(48.dp), color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote2)
                                    Row(
                                        Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        authors.take(24).forEach { author ->
                                            Box(
                                                Modifier.clip(RoundedCornerShape(8.dp)).background(colors.secondaryContainer)
                                                    .pointerInput(author) {
                                                        detectTapGestures(onTap = { onPush(ParkScreen.Search(work.source, author)) })
                                                    }
                                                    .padding(horizontal = 10.dp, vertical = 5.dp),
                                            ) {
                                                Text(author, color = colors.onSecondaryContainer, style = MiuixTheme.textStyles.footnote2)
                                            }
                                        }
                                    }
                                }
                            }
                            tagGroups.forEach { group ->
                                Row(verticalAlignment = Alignment.Top) {
                                    Text(
                                        group.label.ifBlank { "标签" },
                                        modifier = Modifier.width(48.dp).padding(top = 5.dp),
                                        color = colors.onSurfaceVariantSummary,
                                        style = MiuixTheme.textStyles.footnote2,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Row(
                                        Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        group.tags.forEach { tag ->
                                            Box(
                                                Modifier.clip(RoundedCornerShape(8.dp)).background(colors.surfaceContainerHigh)
                                                    .pointerInput(tag, group.namespace) {
                                                        detectTapGestures(
                                                            onTap = {
                                                                val filters = runCatching { JSONObject(tag.filtersJson ?: "{}") }.getOrNull()?.takeIf { it.length() > 0 }
                                                                onPush(ParkScreen.Search(work.source, tag.keyword, filters))
                                                            },
                                                            onLongPress = { tagMenu = group to tag },
                                                        )
                                                    }
                                                    .padding(horizontal = 10.dp, vertical = 5.dp),
                                            ) {
                                                Text(
                                                    tag.name + if (tag.count != null && tag.count > 0) " ${tag.count}" else "",
                                                    color = colors.onSurface,
                                                    style = MiuixTheme.textStyles.footnote2,
                                                    maxLines = 1,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                item("actions") {
                    Column {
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
                            if (originalUrl.isNotBlank()) {
                                ParkButton(
                                    "外部浏览器",
                                    { openExternal(originalUrl) },
                                    Modifier.height(46.dp),
                                    primary = false,
                                )
                            }
                            if (supportsInteraction || interactions.isNotEmpty()) {
                                ParkButton(
                                    "原站互动",
                                    { interactionSheetOpen = true },
                                    Modifier.height(46.dp),
                                    primary = false,
                                )
                            }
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
                            if (variants.isNotEmpty() || workCode.isNotBlank()) {
                                ParkButton(
                                    "版本",
                                    { onPush(ParkScreen.Search(work.source, workCode.ifBlank { currentWork.title })) },
                                    Modifier.height(42.dp),
                                    primary = false,
                                )
                            }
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
                        if (selectedChapters.isNotEmpty()) {
                            Column(
                                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text("已选 ${selectedChapters.size}", modifier = Modifier.weight(1f), color = colors.primary, style = MiuixTheme.textStyles.body2)
                                    ParkTextButton("全选", { selectedChapters = chapterList.map { it.id }.toSet() })
                                    ParkTextButton("取消选择", { selectedChapters = emptySet() })
                                    ParkTextButton("下载", { openDownloadSheet(selectedChapters) }, enabled = !downloadBusy)
                                }
                                Row(
                                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    ParkTextButton("标为已读", { toggleChaptersRead(selectedChapters, true) })
                                    ParkTextButton("标为未读", { toggleChaptersRead(selectedChapters, false) })
                                    if (selectedChapters.size == 1) {
                                        val first = chapterList.indexOfFirst { it.id == selectedChapters.first() }
                                        if (first > 0) {
                                            ParkTextButton("之前的章节标为已读", {
                                                toggleChaptersRead(chapterList.take(first).map { it.id }, true)
                                            })
                                        }
                                    }
                                }
                            }
                        } else {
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
                                ParkTextButton(if (reversedChapters) "倒序" else "正序", { reversedChapters = !reversedChapters })
                                ParkTextButton("全部已读", { toggleChaptersRead(chapterList.map { it.id }, true) })
                                ParkTextButton("全部未读", { toggleChaptersRead(chapterList.map { it.id }, false) })
                            }
                        }
                    }
                    val shownChapters = if (reversedChapters) chapterList.reversed() else chapterList
                    listItems(shownChapters, key = { "chapter:${it.id}" }) { chapter ->
                        val selecting = selectedChapters.isNotEmpty()
                        val selected = chapter.id in selectedChapters
                        Box(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(RoundedCornerShape(16.dp))
                                .background(if (selected) colors.secondaryContainer else Color.Transparent)
                                .pointerInput(chapter.id, selecting) {
                                    detectTapGestures(
                                        onTap = {
                                            if (selecting) {
                                                selectedChapters = if (selected) selectedChapters - chapter.id else selectedChapters + chapter.id
                                            } else {
                                                openByMedia(runtime, db, prefs, currentWork, onPush, chapter.id)
                                            }
                                        },
                                        onLongPress = {
                                            selectedChapters = if (chapter.id in selectedChapters) selectedChapters - chapter.id else selectedChapters + chapter.id
                                        },
                                    )
                                },
                        ) {
                            ParkCard {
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
                                    if (selecting) {
                                        if (selected) ParkIcon("check", colors.primary, Modifier.size(20.dp))
                                    } else {
                                        ParkTextButton(
                                            if (chapter.read) "标未读" else "标已读",
                                            { toggleChaptersRead(listOf(chapter.id), !chapter.read) },
                                        )
                                    }
                                    ParkIcon("chevron", colors.onSurfaceVariantSummary, Modifier.size(18.dp))
                                }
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
                if (!loading && detail != null && supportThumbsSection(currentWork, supportsThumbs, thumbs)) {
                    item("thumbs-title") {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("预览", modifier = Modifier.weight(1f), color = colors.primary, style = MiuixTheme.textStyles.body1)
                            if (thumbs.isNotEmpty()) {
                                Text("${thumbs.size} 张", color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote2)
                            }
                        }
                    }
                    item("thumbs-grid") {
                        Column(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            thumbs.chunked(4).forEachIndexed { rowIndex, row ->
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    row.forEachIndexed { col, thumb ->
                                        val index = rowIndex * 4 + col
                                        Column(
                                            Modifier.weight(1f),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                        ) {
                                            Box(
                                                Modifier.fillMaxWidth().aspectRatio(0.62f).clip(RoundedCornerShape(8.dp))
                                                    .pointerInput(index) {
                                                        detectTapGestures(onTap = {
                                                            onPush(ParkScreen.Reader(currentWork, chapterList.firstOrNull()?.id, startPage = thumb.index ?: index))
                                                        })
                                                    },
                                            ) {
                                                DetailThumbTile(runtime, work.source, thumb)
                                                Text(
                                                    "${(thumb.index ?: index) + 1}",
                                                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 2.dp),
                                                    color = Color.White,
                                                    style = MiuixTheme.textStyles.footnote2,
                                                )
                                            }
                                        }
                                    }
                                    repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                                }
                            }
                            if (thumbsError != null) {
                                Text(thumbsError ?: "", color = colors.error, style = MiuixTheme.textStyles.footnote2)
                            }
                            if ((supportsThumbs && (thumbsHasNext || thumbsPage == 0)) && !thumbsLoading) {
                                ParkTextButton(if (thumbsLoading) "加载中…" else "加载更多预览", { loadThumbs() })
                            } else if (thumbsLoading) {
                                Text("正在加载预览…", color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote2)
                            }
                        }
                    }
                }
            }
        }
        ParkBottomSheet(moreOpen, { moreOpen = false }, title = "更多操作") {
            if (moreOpen) {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                    if (supportsInteraction || interactions.isNotEmpty()) {
                        ParkButton("原站互动", {
                            moreOpen = false
                            interactionSheetOpen = true
                        }, Modifier.fillMaxWidth().height(42.dp))
                    }
                    if (originalUrl.isNotBlank()) {
                        ParkButton("在浏览器中打开", {
                            moreOpen = false
                            openExternal(originalUrl)
                        }, Modifier.fillMaxWidth().padding(top = 6.dp).height(42.dp), primary = false)
                        ParkButton("分享链接", {
                            moreOpen = false
                            shareText("分享链接", "${currentWork.title}\n$originalUrl")
                        }, Modifier.fillMaxWidth().padding(top = 6.dp).height(42.dp), primary = false)
                    }
                    ParkButton("复制标题", {
                        moreOpen = false
                        copyText("标题", currentWork.title)
                    }, Modifier.fillMaxWidth().padding(top = 6.dp).height(42.dp), primary = false)
                    ParkButton("复制编号 ${currentWork.id}", {
                        moreOpen = false
                        copyText("编号", currentWork.id)
                    }, Modifier.fillMaxWidth().padding(top = 6.dp).height(42.dp), primary = false)
                    ParkButton("在所有站点搜索标题", {
                        moreOpen = false
                        onPush(ParkScreen.Search(null, ParkDetailExtras.searchableTitle(currentWork.title)))
                    }, Modifier.fillMaxWidth().padding(top = 6.dp).height(42.dp), primary = false)
                    if (favorite) {
                        ParkButton("迁移到其他站点", {
                            moreOpen = false
                            onPush(ParkScreen.Migration(seed = currentWork))
                        }, Modifier.fillMaxWidth().padding(top = 6.dp).height(42.dp), primary = false)
                    }
                    if (variants.isNotEmpty() || workCode.isNotBlank()) {
                        ParkButton("站内查找其他版本", {
                            moreOpen = false
                            onPush(ParkScreen.Search(work.source, workCode.ifBlank { currentWork.title }))
                        }, Modifier.fillMaxWidth().padding(top = 6.dp).height(42.dp), primary = false)
                        ParkButton("跨站查找其他版本", {
                            moreOpen = false
                            onPush(ParkScreen.Search(null, workCode.ifBlank { currentWork.title }))
                        }, Modifier.fillMaxWidth().padding(top = 6.dp).height(42.dp), primary = false)
                    }
                    ParkButton("关闭", { moreOpen = false }, Modifier.fillMaxWidth().padding(top = 6.dp).height(40.dp), primary = false)
                }
            }
        }
        ParkBottomSheet(interactionSheetOpen, { if (!interactionBusy) interactionSheetOpen = false }, title = "原站互动") {
            if (interactionSheetOpen) {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                    Text("使用当前登录账号，保存到原站用于表达喜好", color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1)
                    val likeRow = interactions["like"]
                    val favRow = interactions["favorite"]
                    val ratingRow = interactions["rating"]
                    if (likeRow != null) {
                        val on = likeRow.opt("value") as? Boolean ?: false
                        val canUnset = likeRow.optBoolean("canUnset", true)
                        ParkRow(
                            title = "原站点赞",
                            summary = if (on) (if (canUnset) "已保存到原站" else "已点赞，原站不支持取消") else "未保存到原站",
                            onClick = if (!interactionBusy && !(on && !canUnset)) ({ applyInteraction(uniffi.park_ffi.SitePreference.Like(!on)) }) else null,
                            trailing = { if (on) ParkIcon("check", colors.primary, Modifier.size(18.dp)) },
                        )
                    }
                    if (favRow != null) {
                        val on = favRow.opt("value") as? Boolean ?: false
                        val canUnset = favRow.optBoolean("canUnset", true)
                        ParkRow(
                            title = "原站收藏",
                            summary = if (on) (if (canUnset) "已保存到原站" else "已收藏，原站不支持取消") else "未保存到原站",
                            onClick = if (!interactionBusy && !(on && !canUnset)) ({ applyInteraction(uniffi.park_ffi.SitePreference.Favorite(!on)) }) else null,
                            trailing = { if (on) ParkIcon("check", colors.primary, Modifier.size(18.dp)) },
                        )
                    }
                    if (ratingRow != null) {
                        val current = (ratingRow.opt("value") as? Number)?.toDouble()
                        ParkRow(
                            title = "原站评分",
                            summary = current?.let { "当前：${it}" } ?: "原站未提供个人评分",
                            onClick = if (!interactionBusy) ({ ratingSheetOpen = true }) else null,
                            trailing = { ParkIcon("chevron", colors.onSurfaceVariantSummary, Modifier.size(18.dp)) },
                        )
                    }
                    if (interactions.isEmpty()) {
                        Text("该站点当前没有可用的互动项", modifier = Modifier.padding(top = 8.dp), color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1)
                    }
                    if (interactionBusy) Text("正在同步原站…", modifier = Modifier.padding(top = 6.dp), color = colors.primary, style = MiuixTheme.textStyles.footnote1)
                    ParkButton("关闭", { if (!interactionBusy) interactionSheetOpen = false }, Modifier.fillMaxWidth().padding(top = 8.dp).height(40.dp), primary = false)
                }
            }
        }
        ParkBottomSheet(ratingSheetOpen, { if (!interactionBusy) ratingSheetOpen = false }, title = "原站评分") {
            if (ratingSheetOpen) {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                    for (i in 10 downTo 1) {
                        val value = i / 2.0
                        ParkButton("★ $value", {
                            ratingSheetOpen = false
                            applyInteraction(uniffi.park_ffi.SitePreference.Rating(value))
                        }, Modifier.fillMaxWidth().padding(top = 4.dp).height(38.dp), enabled = !interactionBusy, primary = false)
                    }
                    ParkButton("取消", { ratingSheetOpen = false }, Modifier.fillMaxWidth().padding(top = 6.dp).height(40.dp), enabled = !interactionBusy, primary = false)
                }
            }
        }
        val menu = tagMenu
        ParkBottomSheet(menu != null, { if (!tagSubBusy) tagMenu = null }, title = menu?.second?.name?.let { "标签「$it」" }) {
            if (menu != null) {
                val (group, tag) = menu
                val scoped = if (group.namespace.isNotBlank()) "${group.namespace}:${tag.name}" else tag.name
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                    Text("标签：$scoped", color = colors.onSurface, style = MiuixTheme.textStyles.body2)
                    ParkButton("复制标签", {
                        tagMenu = null
                        copyText("标签", scoped)
                    }, Modifier.fillMaxWidth().padding(top = 6.dp).height(40.dp), primary = false)
                    ParkButton("在本站搜索此标签", {
                        tagMenu = null
                        val filters = runCatching { JSONObject(tag.filtersJson ?: "{}") }.getOrNull()?.takeIf { it.length() > 0 }
                        onPush(ParkScreen.Search(work.source, tag.keyword, filters))
                    }, Modifier.fillMaxWidth().padding(top = 6.dp).height(40.dp), primary = false)
                    if (canSubscribeFilter) {
                        ParkButton(if (tagSubBusy) "正在添加订阅…" else "订阅此标签更新", {
                            subscribeTag(tag, menu)
                        }, Modifier.fillMaxWidth().padding(top = 6.dp).height(40.dp), enabled = !tagSubBusy, primary = false)
                    }
                    ParkButton("屏蔽「${tag.name}」", {
                        tagMenu = null
                        if (ParkBlocklist.addBlockedTag(context, tag.name)) {
                            blockSettings = ParkBlocklist.readSettings(context)
                            showBlocked = true
                            toast("已屏蔽「${tag.name}」，列表中将隐藏带有该标签的作品")
                        } else {
                            toast("保存屏蔽规则失败")
                        }
                    }, Modifier.fillMaxWidth().padding(top = 6.dp).height(40.dp), primary = false)
                    if (group.namespace.isNotBlank() && scoped != tag.name) {
                        ParkButton("仅屏蔽「$scoped」", {
                            tagMenu = null
                            if (ParkBlocklist.addBlockedTag(context, scoped)) {
                                blockSettings = ParkBlocklist.readSettings(context)
                                showBlocked = true
                                toast("已屏蔽「$scoped」，列表中将隐藏带有该标签的作品")
                            } else {
                                toast("保存屏蔽规则失败")
                            }
                        }, Modifier.fillMaxWidth().padding(top = 6.dp).height(40.dp), primary = false)
                    }
                    ParkButton("关闭", { if (!tagSubBusy) tagMenu = null }, Modifier.fillMaxWidth().padding(top = 6.dp).height(40.dp), enabled = !tagSubBusy, primary = false)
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
                                        toast("已开启仅 WiFi 下载，请连接 WiFi 后重试")
                                    } else if (chapterList.isNotEmpty() && downloadSelected.isEmpty()) {
                                        toast("请至少选择一个章节")
                                    } else {
                                        downloadBusy = true
                                        downloadScope.launch {
                                            try {
                                                val manifestType = runCatching {
                                                    JSONObject(runtime.sourceManifestJson(work.source)).optString("type")
                                                }.getOrDefault(currentWork.mediaKind)
                                                val isVoiceArchive = manifestType == "voice" || currentWork.mediaKind == "voice" || currentWork.mediaKind == "asmr"
                                                val message = if (isVoiceArchive) {
                                                    ParkWorkDownload.downloadVoiceChapters(
                                                        runtime, currentWork, detail?.toString() ?: currentWork.rawJson,
                                                        ParkWorkDownload.downloadDirectory(context),
                                                        selected = if (chapterList.isNotEmpty()) downloadSelected else null,
                                                    )
                                                } else {
                                                    ParkWorkDownload.downloadWork(
                                                        runtime, currentWork, detail?.toString(),
                                                        ParkWorkDownload.downloadDirectory(context),
                                                        selectedChapters = if (chapterList.isNotEmpty()) downloadSelected else null,
                                                        preferredLine = downloadLineIndex.takeIf { downloadLineOptions.isNotEmpty() },
                                                    )
                                                }
                                                toast(message)
                                                downloadSheetOpen = false
                                                if (chapterList.isNotEmpty()) selectedChapters = emptySet()
                                            } catch (cancel: CancellationException) {
                                                throw cancel
                                            } catch (t: Throwable) {
                                                toast("下载失败：${sourceErrorText(t)}")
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

private fun supportThumbsSection(work: ParkWork, supportsThumbs: Boolean, thumbs: List<ParkDetailExtras.ParkThumb>): Boolean {
    val kind = work.mediaKind.lowercase()
    if (kind == "video" || kind == "anime" || kind == "game" || kind == "onlinegame" || kind == "sound" || kind == "voice") return false
    return thumbs.isNotEmpty() || supportsThumbs
}

@Composable
private fun DetailThumbTile(runtime: LeeParkRuntime, source: String, thumb: ParkDetailExtras.ParkThumb) {
    val colors = MiuixTheme.colorScheme
    var path by remember(source, thumb.url) { mutableStateOf<String?>(null) }
    var bitmap by remember(thumb.url) { mutableStateOf<android.graphics.Bitmap?>(null) }
    LaunchedEffect(source, thumb.url, thumb.sprite) {
        if (thumb.url.startsWith("/")) {
            path = thumb.url
        } else if (thumb.url.startsWith("http://") || thumb.url.startsWith("https://")) {
            path = runCatching { runtime.coverPath(source, thumb.url) }.getOrNull()
        }
        if (thumb.sprite && path != null) {
            bitmap = runCatching { android.graphics.BitmapFactory.decodeFile(path) }.getOrNull()
        }
    }
    Box(
        Modifier.fillMaxSize().background(colors.surfaceContainerHigh),
        contentAlignment = Alignment.Center,
    ) {
        if (thumb.sprite && bitmap != null && thumb.width != null && thumb.height != null) {
            androidx.compose.foundation.Canvas(Modifier.fillMaxSize().clipToBounds()) {
                val bmp = bitmap ?: return@Canvas
                val w = thumb.width.toFloat().coerceAtLeast(1f)
                val h = thumb.height.toFloat().coerceAtLeast(1f)
                val scale = minOf(size.width / w, size.height / h)
                val drawW = w * scale
                val drawH = h * scale
                val bx = (size.width - drawW) / 2f - thumb.offsetX.toFloat() * scale
                val by = (size.height - drawH) / 2f - thumb.offsetY.toFloat() * scale
                val dst = android.graphics.RectF(bx, by, bx + drawW, by + drawH)
                drawContext.canvas.nativeCanvas.drawBitmap(bmp, null, dst, null)
            }
        } else if (path != null) {
            ParkLocalImage(path, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else if (thumb.url.isNotBlank()) {
            ParkCover(thumb.url, Modifier.fillMaxSize(), "", contentScale = ContentScale.Crop)
        } else {
            ParkIcon("image", colors.onSurfaceVariantSummary, Modifier.size(24.dp))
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
    startPage: Int? = null,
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
        startPage = startPage,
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
    startPage: Int? = null,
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
    var modeOverride by remember(work.source, work.id) { mutableStateOf(false) }
    var chrome by remember { mutableStateOf(true) }
    var settingsOpen by remember { mutableStateOf(false) }
    var longPressPage by remember { mutableStateOf<Int?>(null) }
    var pendingSavePage by remember { mutableStateOf<Int?>(null) }
    val readerModeKey = remember(work.source, work.id) { ChapterKey(work.source, work.id, "") }
    LaunchedEffect(work.source, work.id) {
        val savedMode = withContext(Dispatchers.IO) {
            runCatching { runtime.store.readerMode(readerModeKey) }.getOrNull()
        }
        if (savedMode != null && savedMode in 0..2) {
            mode = savedMode
            modeOverride = true
        } else {
            mode = prefs.readerMode
            modeOverride = false
        }
    }
    LaunchedEffect(prefs.readerMode, modeOverride) {
        if (!modeOverride) mode = prefs.readerMode
    }
    fun setWorkMode(next: Int) {
        mode = next
        modeOverride = true
        scope.launch(Dispatchers.IO) { runCatching { runtime.store.setReaderMode(readerModeKey, next) } }
    }
    fun clearWorkMode() {
        modeOverride = false
        mode = prefs.readerMode
        scope.launch(Dispatchers.IO) { runCatching { runtime.store.setReaderMode(readerModeKey, null) } }
    }
    val pageSaveLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/*")) { uri ->
        val index = pendingSavePage
        pendingSavePage = null
        if (uri == null || index == null) return@rememberLauncherForActivityResult
        val path = paths.getOrNull(index)
        if (path == null) {
            toastMessage(context, "图片尚未加载完成，请稍后再试")
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val output = context.contentResolver.openOutputStream(uri, "wt") ?: throw IllegalStateException("无法写入目标文件")
                    output.use { out -> java.io.File(path).inputStream().use { input -> input.copyTo(out) } }
                }.isSuccess
            }
            toastMessage(context, if (ok) "已保存图片" else "保存失败，请重试")
        }
    }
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
            val saved = startPage ?: withContext(Dispatchers.IO) { db.chapter(work.source, work.id, chapterId)?.lastPage ?: 0 }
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
                }
            }
            pageCount > 0 -> {
                when (mode) {
                    0 -> VerticalReader(
                        paths = paths, aspects = aspects, pageCount = pageCount,
                        currentPage = currentPage,
                        onPageVisible = { if (it != currentPage) currentPage = it },
                        onTap = { chrome = !chrome },
                        onLongPress = { index -> longPressPage = index },
                        zoomAt = { page -> if (page == currentPage) currentZoom else zoomAt(page) },
                        onTransformAt = { page, zoom, pan, focus ->
                            val base = if (page == currentPage) currentZoom else zoomAt(page)
                            setZoomAt(page, ReaderZoomLogic.transformAt(base, zoom, pan, focus.x, focus.y, viewportWidthPx, viewportHeightPx))
                        },
                        onToggleZoomAt = { page, focus ->
                            val base = if (page == currentPage) currentZoom else zoomAt(page)
                            setZoomAt(page, ReaderZoomLogic.toggleAt(base, focus.x, focus.y, viewportWidthPx, viewportHeightPx))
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
                        onLongPress = { longPressPage = currentPage },
                        scale = currentZoom.scale, panX = currentZoom.panX, panY = currentZoom.panY,
                        onTransform = { zoom, pan, focus ->
                            setZoomAt(currentPage, ReaderZoomLogic.transformAt(currentZoom, zoom, pan, focus.x, focus.y, viewportWidthPx, viewportHeightPx))
                        },
                        onResetZoom = { setZoomAt(currentPage, ReaderZoom()) },
                        onToggleZoom = { focus ->
                            setZoomAt(currentPage, ReaderZoomLogic.toggleAt(currentZoom, focus.x, focus.y, viewportWidthPx, viewportHeightPx))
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
                            ParkChip("上下滚动", mode == 0) { setWorkMode(0) }
                            ParkChip("左到右", mode == 1) { setWorkMode(1) }
                            ParkChip("右到左", mode == 2) { setWorkMode(2) }
                        }
                        Text(
                            if (modeOverride) "仅对本作生效（默认：${readerModeLabel(prefs.readerMode)}）" else "使用默认阅读模式（${readerModeLabel(prefs.readerMode)}），选择即仅对本作生效",
                            modifier = Modifier.padding(top = 6.dp),
                            color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote2,
                        )
                        if (modeOverride) {
                            Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (prefs.readerMode != mode) {
                                    ParkTextButton("设为默认", {
                                        prefs.changeReaderMode(mode)
                                        clearWorkMode()
                                    })
                                }
                                ParkTextButton("跟随默认", { clearWorkMode() })
                            }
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
    val menuPage = longPressPage
    ParkBottomSheet(menuPage != null, { longPressPage = null }, title = menuPage?.let { "第 ${it + 1} 页" }) {
        if (menuPage != null) {
            val path = paths.getOrNull(menuPage)
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                ParkButton("分享图片", {
                    longPressPage = null
                    if (path == null) {
                        toastMessage(context, "图片尚未加载完成，请稍后再试")
                    } else {
                        val file = java.io.File(path)
                        if (!ParkWorkDownload.shareFile(context, file, "分享图片")) toastMessage(context, "分享失败，请重试")
                    }
                }, Modifier.fillMaxWidth().height(40.dp))
                ParkButton("保存到本地", {
                    if (path == null) {
                        toastMessage(context, "图片尚未加载完成，请稍后再试")
                        longPressPage = null
                    } else {
                        pendingSavePage = menuPage
                        longPressPage = null
                        val ext = path.substringAfterLast('.', "png").lowercase().takeIf { it in setOf("png", "jpg", "jpeg", "webp", "gif") } ?: "png"
                        runCatching { pageSaveLauncher.launch("Leepark_${work.id.take(24)}_${menuPage + 1}.$ext") }
                            .onFailure { toastMessage(context, "无法打开保存位置") }
                    }
                }, Modifier.fillMaxWidth().padding(top = 6.dp).height(40.dp), primary = false)
                ParkButton("关闭", { longPressPage = null }, Modifier.fillMaxWidth().padding(top = 6.dp).height(40.dp), primary = false)
            }
        }
    }
}

private fun toastMessage(context: android.content.Context, message: String) {
    android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_SHORT).show()
}

private fun readerModeLabel(mode: Int): String = when (mode) {
    1 -> "左到右"
    2 -> "右到左"
    else -> "上下滚动"
}

@Composable
private fun VerticalReader(
    paths: SnapshotStateList<String?>,
    aspects: List<Double>,
    pageCount: Int,
    currentPage: Int,
    onPageVisible: (Int) -> Unit,
    onTap: () -> Unit,
    onLongPress: (Int) -> Unit = {},
    zoomAt: (Int) -> ReaderZoom,
    onTransformAt: (Int, Float, Offset, Offset) -> Unit,
    onToggleZoomAt: (Int, Offset) -> Unit,
    volumeKeyPaging: Boolean = true,
    tapLayout: Int = 0,
    tapInvertH: Boolean = false,
    tapInvertV: Boolean = false,
    gapDp: Float = 12f,
) {
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val scope = rememberCoroutineScope()
    val latestZoom by rememberUpdatedState(zoomAt(listState.firstVisibleItemIndex))
    fun pageAt(y: Float): Int {
        val visible = listState.layoutInfo.visibleItemsInfo
        return visible.firstOrNull { y >= it.offset && y <= it.offset + it.size }?.index
            ?: listState.firstVisibleItemIndex
    }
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
    Box(Modifier.fillMaxSize()) {
        androidx.compose.foundation.lazy.LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize()
                .pointerInput(pageCount) {
                    detectTapGestures(
                        onTap = { offset ->
                            when (readerTapAction(offset.x / size.width.coerceAtLeast(1), offset.y / size.height.coerceAtLeast(1), vertical = true, layoutIndex = tapLayout, invertH = tapInvertH, invertV = tapInvertV)) {
                                ReaderTapAction.PREV -> scrollToPage(listState.firstVisibleItemIndex - 1)
                                ReaderTapAction.NEXT -> scrollToPage(listState.firstVisibleItemIndex + 1)
                                ReaderTapAction.MENU -> onTap()
                            }
                        },
                        onLongPress = { offset -> onLongPress(pageAt(offset.y)) },
                        onDoubleTap = { offset ->
                            val page = pageAt(offset.y)
                            val item = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == page }
                            val centerY = (item?.let { it.offset + it.size / 2f } ?: (size.height / 2f))
                            val focus = Offset(offset.x - size.width / 2f, offset.y - centerY)
                            onToggleZoomAt(page, focus)
                        },
                    )
                }
                .pointerInput(pageCount) {
                    // 双指缩放/放大后平移：单指未放大时不消费，保持 LazyColumn 滚动。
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
                            val cy = if (centroid != Offset.Unspecified) centroid.y else size.height / 2f
                            val page = pageAt(cy)
                            val activeZoom = zoomAt(page).scale
                            val pointerCountChanged = pressed != lastPressed
                            lastPressed = pressed
                            if (pressed >= 2 || activeZoom > 1.001f) {
                                val deltaPan = if (pointerCountChanged) Offset.Zero else panChange
                                if (zoomChange != 1f || deltaPan != Offset.Zero) {
                                    val item = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == page }
                                    val pageCenterY = item?.let { it.offset + it.size / 2f } ?: (size.height / 2f)
                                    val focus = Offset(
                                        (if (centroid != Offset.Unspecified) centroid.x else size.width / 2f) - size.width / 2f,
                                        cy - pageCenterY,
                                    )
                                    onTransformAt(page, zoomChange, deltaPan, focus)
                                    event.changes.forEach { change -> if (change.position != change.previousPosition || pressed >= 2) change.consume() }
                                }
                            }
                        }
                    }
                },
            verticalArrangement = Arrangement.spacedBy(gapDp.coerceIn(0f, 100f).dp),
        ) {
            listItems((0 until pageCount).toList(), key = { it }) { index ->
                val aspect = aspects.getOrNull(index)?.toFloat()?.takeIf { it > 0.1f } ?: 1.45f
                val pageZoom = zoomAt(index)
                Box(
                    modifier = Modifier.fillMaxWidth().aspectRatio(1f / aspect).clipToBounds(),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier.fillMaxSize()
                            .graphicsLayer {
                                scaleX = pageZoom.scale; scaleY = pageZoom.scale
                                translationX = pageZoom.panX; translationY = pageZoom.panY
                            },
                        contentAlignment = Alignment.Center,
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
    onLongPress: () -> Unit = {},
    scale: Float,
    panX: Float,
    panY: Float,
    onTransform: (Float, Offset, Offset) -> Unit,
    onResetZoom: () -> Unit,
    onToggleZoom: (Offset) -> Unit,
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
    val latestScale by rememberUpdatedState(scale)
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
                        val activeScale = latestScale
                        if (pressed >= 2 || activeScale > 1.001f) {
                            val deltaPan = if (pointerCountChanged) Offset.Zero else panChange
                            if (zoomChange != 1f || deltaPan != Offset.Zero) {
                                val focus = Offset(
                                    (if (centroid != Offset.Unspecified) centroid.x else size.width / 2f) - size.width / 2f,
                                    (if (centroid != Offset.Unspecified) centroid.y else size.height / 2f) - size.height / 2f,
                                )
                                onTransform(zoomChange, deltaPan, focus)
                                event.changes.forEach { change -> if (change.position != change.previousPosition || pressed >= 2) change.consume() }
                            }
                        }
                    }
                }
            },
        )
        // 阅读点击区（左右翻页/菜单），双击以点击位置放大/还原，长按打开页面菜单。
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
                    onLongPress = { onLongPress() },
                    onDoubleTap = { offset ->
                        onToggleZoom(Offset(offset.x - size.width / 2f, offset.y - size.height / 2f))
                    },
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

package com.holyvideo.app.leepark

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import top.yukonga.miuix.kmp.basic.Text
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
    var detail by remember(work.source, work.id) { mutableStateOf<JSONObject?>(null) }
    var loading by remember(work.source, work.id) { mutableStateOf(true) }
    var error by remember(work.source, work.id) { mutableStateOf<String?>(null) }
    var favorite by remember(work.source, work.id) { mutableStateOf(work.favorite) }
    var coverPath by remember(work.source, work.cover) { mutableStateOf<String?>(null) }
    var sourceType by remember(work.source) { mutableStateOf(work.mediaKind) }
    var retry by remember(work.source, work.id) { mutableIntStateOf(0) }
    var chapters by remember(work.source, work.id) { mutableStateOf<List<ParkChapter>>(emptyList()) }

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
                val loadedChapters = parseChaptersFromDetail(obj).ifEmpty { parseChaptersFromDetail(merged) }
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

    Box(Modifier.fillMaxSize().background(colors.background).statusBarsPadding()) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item("bar") {
                Row(
                    Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.size(48.dp).clip(CircleShape).clickable(onClick = onBack),
                        contentAlignment = Alignment.Center,
                    ) { ParkIcon("back", colors.onSurface, Modifier.size(24.dp)) }
                    Text(
                        currentWork.title,
                        modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
                        color = colors.onSurface,
                        style = MiuixTheme.textStyles.title2,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    ParkTextButton(if (favorite) "已收藏" else "收藏", {
                        val target = !favorite
                        val ok = db.toggleFavorite(currentWork, target)
                        if (ok) favorite = target
                    }, color = if (favorite) colors.primary else colors.onSurface)
                }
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
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ParkButton(
                        "继续",
                        { openByMedia(runtime, db, prefs, currentWork, onPush, chapterList.firstOrNull()?.id) },
                        Modifier.weight(1f).height(46.dp),
                    )
                    ParkButton(
                        "同站搜索",
                        { onPush(ParkScreen.Search(work.source)) },
                        Modifier.height(46.dp),
                        primary = false,
                    )
                    ParkButton(
                        "旧版",
                        { LeeparkLegacyBridge.openLegacy(context) },
                        Modifier.height(46.dp),
                        primary = false,
                    )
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
                    Text(
                        "章节（${chapterList.size}）",
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                        color = colors.primary,
                        style = MiuixTheme.textStyles.footnote1,
                    )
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
    }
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
    var scale by remember(key) { mutableFloatStateOf(1f) }
    var panX by remember(key) { mutableFloatStateOf(0f) }
    var panY by remember(key) { mutableFloatStateOf(0f) }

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
        withContext(Dispatchers.IO) {
            db.saveProgress(
                work = work, chapterId = chapterId, chapterTitle = chapterTitle,
                page = currentPage, pageCount = pageCount, read = currentPage >= pageCount - 1,
            )
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        when {
            loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("正在解析章节图片…", color = Color.White, style = MiuixTheme.textStyles.body2)
            }
            error != null -> Column(
                Modifier.fillMaxSize().padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(error ?: "", color = Color.White, style = MiuixTheme.textStyles.body1, textAlign = TextAlign.Center)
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
                        scale = scale, panX = panX, panY = panY,
                        onTransform = { zoom, pan ->
                            scale = (scale * zoom).coerceIn(1f, 4f)
                            if (scale > 1f) {
                                panX = (panX + pan.x * 0.5f).coerceIn(-600f, 600f)
                                panY = (panY + pan.y * 0.5f).coerceIn(-800f, 800f)
                            } else { panX = 0f; panY = 0f }
                        },
                        onResetZoom = { scale = 1f; panX = 0f; panY = 0f },
                    )
                    else -> PagedReader(
                        paths = paths, aspects = aspects, pageCount = pageCount,
                        rtl = mode == 2, currentPage = currentPage,
                        onPageChanged = { currentPage = it },
                        onTap = { chrome = !chrome },
                        scale = scale, panX = panX, panY = panY,
                        onTransform = { zoom, pan ->
                            scale = (scale * zoom).coerceIn(1f, 4f)
                            if (scale > 1f) {
                                panX = (panX + pan.x * 0.5f).coerceIn(-600f, 600f)
                                panY = (panY + pan.y * 0.5f).coerceIn(-800f, 800f)
                            } else { panX = 0f; panY = 0f }
                        },
                        onResetZoom = { scale = 1f; panX = 0f; panY = 0f },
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
                            ParkTextButton("上一页", {
                                if (currentPage > 0) currentPage--
                            }, enabled = currentPage > 0, color = Color.White)
                            Text(
                                "${currentPage + 1}/$pageCount",
                                modifier = Modifier.weight(1f),
                                color = Color.White,
                                style = MiuixTheme.textStyles.footnote1,
                                textAlign = TextAlign.Center,
                            )
                            ParkTextButton("下一页", {
                                if (currentPage < pageCount - 1) currentPage++
                            }, enabled = currentPage < pageCount - 1, color = Color.White)
                            if (chapters.size > 1) {
                                ParkTextButton("章节", { settingsOpen = true }, color = Color.White)
                            }
                        }
                    }
                }
                if (settingsOpen) {
                    ParkBottomSheet(true, { settingsOpen = false }, title = "阅读设置") {
                        Text("阅读模式", color = colors.onSurface, style = MiuixTheme.textStyles.body1)
                        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ParkChip("上下滚动", mode == 0) { mode = 0; prefs.changeReaderMode(0) }
                            ParkChip("左到右", mode == 1) { mode = 1; prefs.changeReaderMode(1) }
                            ParkChip("右到左", mode == 2) { mode = 2; prefs.changeReaderMode(2) }
                        }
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
                        Spacer(Modifier.height(8.dp))
                        ParkButton("旧版阅读器", { LeeparkLegacyBridge.openLegacy(context) }, Modifier.height(42.dp), primary = false)
                    }
                }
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
    scale: Float,
    panX: Float,
    panY: Float,
    onTransform: (Float, Offset) -> Unit,
    onResetZoom: () -> Unit,
) {
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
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
        modifier = Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { onTap() } },
    ) {
        listItems((0 until pageCount).toList(), key = { it }) { index ->
            val aspect = aspects.getOrNull(index)?.toFloat()?.takeIf { it > 0.1f } ?: 1.45f
            Box(
                Modifier.fillMaxWidth()
                    .pointerInput(index) {
                        detectTransformGestures { _, pan, zoom, _ -> onTransform(zoom, pan) }
                    }
                    .pointerInput(index) { detectTapGestures(onDoubleTap = { onResetZoom() }) },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier.fillMaxWidth().aspectRatio(1f / aspect)
                        .graphicsLayer {
                            scaleX = scale; scaleY = scale; translationX = panX; translationY = panY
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
    rtl: Boolean,
    currentPage: Int,
    onPageChanged: (Int) -> Unit,
    onTap: () -> Unit,
    scale: Float,
    panX: Float,
    panY: Float,
    onTransform: (Float, Offset) -> Unit,
    onResetZoom: () -> Unit,
) {
    val pagerState = rememberPagerState(initialPage = currentPage.coerceIn(0, (pageCount - 1).coerceAtLeast(0))) { pageCount }
    LaunchedEffect(pagerState.currentPage) { onPageChanged(pagerState.currentPage) }
    LaunchedEffect(currentPage) {
        if (pagerState.currentPage != currentPage && currentPage in 0 until pageCount) {
            pagerState.scrollToPage(currentPage)
        }
    }
    val scope = rememberCoroutineScope()
    Box(Modifier.fillMaxSize()) {
        HorizontalPager(
            state = pagerState,
            reverseLayout = rtl,
            modifier = Modifier.fillMaxSize(),
        ) { page ->
            Box(
                Modifier.fillMaxSize()
                    .pointerInput(page) {
                        detectTransformGestures { _, pan, zoom, _ -> onTransform(zoom, pan) }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.fillMaxSize().graphicsLayer {
                    scaleX = scale; scaleY = scale; translationX = panX; translationY = panY
                }) {
                    val path = paths.getOrNull(page)
                    if (path != null) {
                        ParkLocalImage(path, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                    } else {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("第 ${page + 1} 页加载中…", color = Color.White.copy(alpha = 0.7f), style = MiuixTheme.textStyles.footnote1)
                        }
                    }
                }
            }
        }
        // 点击左右区域翻页，中间切换控制栏。
        Box(
            Modifier.fillMaxSize().pointerInput(rtl, currentPage, pageCount) {
                detectTapGestures { offset ->
                    val w = size.width.toFloat()
                    when {
                        offset.x < w * 0.24f -> {
                            val target = if (rtl) currentPage + 1 else currentPage - 1
                            if (target in 0 until pageCount) scope.launch { pagerState.animateScrollToPage(target) }
                        }
                        offset.x > w * 0.76f -> {
                            val target = if (rtl) currentPage - 1 else currentPage + 1
                            if (target in 0 until pageCount) scope.launch { pagerState.animateScrollToPage(target) }
                        }
                        else -> onTap()
                    }
                }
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
                    ParkLocalImage(path, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                } else {
                    Text("${index + 1}", color = Color.White.copy(alpha = 0.7f), style = MiuixTheme.textStyles.footnote2)
                }
            }
        }
    }
}

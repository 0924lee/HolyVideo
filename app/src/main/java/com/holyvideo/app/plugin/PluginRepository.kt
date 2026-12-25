package com.holyvideo.app.plugin

import android.content.Context
import com.holyvideo.app.business.HostBusinessNative
import com.holyvideo.app.business.HostBusinessResult
import com.holyvideo.app.business.expectStringList
import com.holyvideo.app.business.expectStringValue
import com.holyvideo.app.business.invalidShape
import com.holyvideo.app.business.strictMap
import com.holyvideo.app.cms.CmsCachePolicy
import kotlinx.serialization.json.buildJsonArray
import com.holyvideo.app.cms.CmsAuthorCopy
import com.holyvideo.app.cms.CmsAuthorDirectory
import com.holyvideo.app.cms.CmsAuthorRef
import com.holyvideo.app.cms.CmsCategory
import com.holyvideo.app.cms.CmsPlayPreheat
import com.holyvideo.app.cms.CmsCommentPage
import com.holyvideo.app.cms.CmsDetail
import com.holyvideo.app.cms.CmsHomePlan
import com.holyvideo.app.cms.CmsPage
import com.holyvideo.app.cms.CmsTagDirectory
import com.holyvideo.app.cms.CmsUrls
import com.holyvideo.app.data.CatalogEntity
import com.holyvideo.app.data.CatalogListOrder
import com.holyvideo.app.data.HolyVideoDatabase
import com.holyvideo.app.data.writeListOrder
import com.holyvideo.app.data.PluginDetailCacheEntity
import com.holyvideo.app.data.PluginListingCacheEntity
import com.holyvideo.app.data.PluginSourceEntity
import com.holyvideo.app.data.PluginStorageEntity
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import com.holyvideo.app.cms.CmsCacheFirst
import com.holyvideo.app.cms.CmsDirectoryCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import com.holyvideo.app.business.HostBusinessCaller

internal fun acceptedPlaybackUrl(url: String, caller: HostBusinessCaller = HostBusinessNative): String {
    if (caller === HostBusinessNative) return acceptedPlaybackUrlLegacy(url)
    when (val result = caller.call("pluginRepo.acceptedPlaybackUrl", buildJsonObject {
        put("url", url)
    })) {
        is HostBusinessResult.Success -> {
            val mapped = result.strictMap("pluginRepo.acceptedPlaybackUrl") { data ->
                val value = expectStringValue(data, "pluginRepo.acceptedPlaybackUrl")
                if (value != url) invalidShape("pluginRepo.acceptedPlaybackUrl 返回值不一致")
                value
            }
            if (mapped.isSuccess) return mapped.getOrThrow()
        }
        is HostBusinessResult.Failure -> if (result.kind == "pluginInput") {
            throw PluginInputException(result.message)
        }
        HostBusinessResult.Unavailable -> Unit
    }
    return acceptedPlaybackUrlLegacy(url)
}

internal fun acceptedPlaybackUrlLegacy(url: String): String {
    if (url.isBlank()) throw PluginInputException("没有可播地址。")
    if (!url.startsWith("https://")) throw PluginInputException("播放地址只接受 HTTPS。")
    val host = CmsUrls.hostLegacy(url)
    if (PluginInlinePlaylists.isInlineUrl(url) && host == "inline.holyvideo.invalid") return url
    if (CmsUrls.blockedHostLegacy(host)) throw PluginInputException("播放地址不能指向内网或本机。")
    return url
}

data class PluginAuthStatus(
    val accountEnabled: Boolean,
    val loggedIn: Boolean,
    val loginFields: List<PluginAccountField>,
    val submitLabel: String,
)

class PluginRepository(
    context: Context,
    private val db: HolyVideoDatabase,
    private val wire: PluginWire = RustlsPluginWire(),
    private val challenges: PluginChallengeGate = PluginChallengeGate.Off,
    browserEngine: PluginBrowserEngine? = null,
    private val runtimeOf: (PluginHost) -> PluginRuntime = { host -> QuickJsRuntime(host) },
) {
    private val browser: PluginBrowserEngine = browserEngine ?: PluginBrowserWebEngine(context.applicationContext)
    private val appContext = context.applicationContext
    private val root = File(appContext.filesDir, "plugin-packages")
    init {
        PluginCookieJars.install(PluginCookieStore(appContext))
    }
    private val methods = PluginMethodMemory()
    private val authJson = Json { ignoreUnknownKeys = true; isLenient = true }
    private val memories = ConcurrentHashMap<String, MemoryPluginStorage>()
    private val storageGate = Mutex()
    private val detailFlights = ConcurrentHashMap<String, CompletableDeferred<CmsDetail>>()
    private val warm = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val coverGate = Semaphore(2)
    /** False for prefetch / warm / background probe — never open the site-check UI. */
    private val interactiveGate = ThreadLocal.withInitial { true }
    private val lanes by lazy {
        PluginScriptLanes<Live>(dispatchers = scriptDispatchers) { catalogId -> openSession(catalogId) }
    }

    suspend fun summaries(): Map<String, String> {
        return db.plugins().sources().associate { it.catalogId to it.capabilities }
    }

    suspend fun installedIds(): Set<String> = db.plugins().sources().map { it.manifestId }.toSet()

    suspend fun probe(document: PluginDocument): String = withContext(scriptDispatchers.first()) {
        val facts = facts(document, "")
        val host = PluginHost(facts, MemoryPluginStorage(), wire, challenges, browser = browser)
        val runtime = runtimeOf(host)
        try {
            runtime.install(document.code, INIT_TIMEOUT)
            try {
                runtime.call("init", "{}", INIT_TIMEOUT)
            } catch (error: PluginInputException) {
                // The check is answered on first use, so it does not block installing.
                if (host.takeChallenge() == null) throw error
            }
            "可以安装。"
        } finally {
            runtime.close()
        }
    }

    suspend fun install(documents: List<PluginDocument>, sourceUrl: String): String = withContext(Dispatchers.IO) {
        if (documents.isEmpty()) return@withContext "没有勾选插件。"
        var added = 0
        var updated = 0
        val newcomers = mutableListOf<String>()
        documents.forEach { document ->
            val id = document.catalogId
            val existing = db.catalogs().get(id)
            val directory = File(root, id)
            directory.mkdirs()
            val pack = File(directory, "pack.json")
            val previous = File(directory, "previous.json")
            if (pack.exists()) pack.copyTo(previous, overwrite = true)
            val staging = File(directory, "pack.json.tmp")
            staging.writeText(document.rawJson)
            closeSession(id)
            try {
                staging.copyTo(pack, overwrite = true)
                probe(document)
                staging.delete()
            } catch (error: Exception) {
                if (previous.exists()) previous.copyTo(pack, overwrite = true) else pack.delete()
                staging.delete()
                throw PluginInputException(error.message ?: "插件初始化失败，没有安装。")
            }
            val now = System.currentTimeMillis()
            val stored = db.plugins().source(id)
            val previousVersion = stored?.version.orEmpty()
            if (existing == null) newcomers += id
            db.catalogs().upsert(
                CatalogEntity(
                    id = id,
                    name = document.name,
                    sourceKind = "imported",
                    fileName = document.version,
                    storedPath = pack.absolutePath,
                    importedAt = existing?.importedAt ?: now,
                    clipCount = 0,
                    playableCount = 0,
                    customName = existing?.customName.orEmpty(),
                    sourcePlatform = PLATFORM,
                    sourceAccounts = document.id,
                    refreshedAt = now,
                    listOrder = existing?.listOrder ?: 0,
                    coverUrl = document.poster.ifBlank { existing?.coverUrl.orEmpty() },
                ),
            )
            db.plugins().upsertSource(
                PluginSourceEntity(
                    catalogId = id,
                    manifestId = document.id,
                    version = document.version,
                    apiVersion = document.apiVersion,
                    capabilities = document.capabilities.summary(),
                    origins = document.origins.joinToString("\n"),
                    mediaOrigins = document.mediaOrigins.joinToString("\n"),
                    publishOrigins = document.publishOrigins.joinToString("\n"),
                    updateUrls = document.updateUrls.joinToString("\n"),
                    installedAt = existing?.importedAt ?: now,
                    sourceUrl = sourceUrl,
                    previousVersion = previousVersion,
                    activeOrigin = stored?.activeOrigin.orEmpty(),
                    coverAlgorithm = document.cover?.algorithm.orEmpty(),
                    coverKey = document.cover?.key.orEmpty(),
                    coverIv = document.cover?.iv.orEmpty(),
                ),
            )
            if (existing == null) {
                added += 1
            } else {
                updated += 1
                // Same id overwrite: drop stale list/detail/play warm for this source only.
                db.plugins().deleteListings(id)
                db.plugins().deleteDetails(id)
                methods.forgetAll(id)
                PluginInlinePlaylists.dropSource(id)
                CmsPlayPreheat.forgetSource(id)
                PluginCookieJars.forgetMemory(id)
            }
        }
        if (newcomers.isNotEmpty()) db.writeListOrder(CatalogListOrder.dense(db.catalogs().all(), newcomers))
        return@withContext "已安装 $added 个插件，更新 $updated 个。"
    }

    suspend fun categories(catalogId: String, force: Boolean): List<CmsCategory> = withContext(Dispatchers.IO) {
        if (force) closeSession(catalogId)
        val document = load(catalogId)
        val declared = PluginPages.categories(document)
        if (!document.capabilities.categories) return@withContext declared
        val runtime = try {
            when (val call = invoke(catalogId, "categories", "{}", interactive = true)) {
                is PluginCall.Missing -> emptyList()
                is PluginCall.Value -> PluginPages.runtimeCategories(call.json)
            }
        } catch (_: Exception) {
            emptyList()
        }
        if (runtime.isEmpty()) return@withContext declared
        val seen = linkedSetOf<String>()
        buildList {
            runtime.forEach {
                if (seen.add(it.typeId)) add(it)
            }
            declared.forEach {
                if (seen.add(it.typeId)) add(it)
            }
        }
    }

    fun browseFlow(catalogId: String, typeId: String?, page: Int, force: Boolean): Flow<CmsPage> = flow {
        val safePage = page.coerceAtLeast(1)
        if (typeId.isNullOrBlank()) {
            callPageFlow(catalogId, "home", "home", "", safePage, force) { pageNumber ->
                """{"page":$pageNumber,"size":20}"""
            }.collect { emit(it) }
            return@flow
        }
        val plan = PluginRoutes.plan(typeId)
        val channel = withContext(Dispatchers.IO) { load(catalogId).channel(plan.channelId) }
        val route = channel?.route?.ifBlank { plan.channelId } ?: plan.channelId
        callPageFlow(catalogId, plan.cacheKind, plan.method, plan.cacheQuery, safePage, force) { pageNumber ->
            PluginRoutes.args(plan.post, route, plan.sort, pageNumber, ::jsonQuote)
        }.collect { listed ->
            emit(
                if (plan.post) listed.copy(items = listed.items.map { it.copy(stream = PluginRoutes.POST) }) else listed,
            )
        }
    }

    suspend fun browse(catalogId: String, typeId: String?, page: Int, force: Boolean): CmsPage {
        return browseFlow(catalogId, typeId, page, force).first()
    }

    fun searchFlow(catalogId: String, word: String, page: Int, force: Boolean = false): Flow<CmsPage> = flow {
        val query = word.trim()
        if (query.isEmpty()) throw PluginInputException("空的搜索词不会发出请求。")
        val quoted = jsonQuote(query)
        callPageFlow(catalogId, "search", "search", query, page.coerceAtLeast(1), force) { pageNumber ->
            """{"q":$quoted,"page":$pageNumber,"size":20,"kind":""}"""
        }.collect { emit(it) }
    }

    suspend fun search(catalogId: String, word: String, page: Int): CmsPage = searchFlow(catalogId, word, page).first()

    fun detailFlow(catalogId: String, vodId: String, stream: String = "", force: Boolean = false): Flow<CmsDetail> = flow {
        val cached = if (force) null else withContext(Dispatchers.IO) { freshDetail(catalogId, vodId, stream) }
        CmsCacheFirst.updates(cached) { loadDetail(catalogId, vodId, stream) }.collect { emit(it) }
    }

    suspend fun comments(catalogId: String, vodId: String, episode: Int, page: Int = 1, size: Int = 20): CmsCommentPage? =
        withContext(Dispatchers.IO) {
            val ep = episode.coerceAtLeast(1)
            val pg = page.coerceAtLeast(1)
            val sz = size.coerceIn(1, 50)
            val quoted = jsonQuote(vodId)
            val args = buildString {
                append("{\"id\":")
                append(quoted)
                append(",\"ep\":")
                append(ep)
                append(",\"page\":")
                append(pg)
                append(",\"size\":")
                append(sz)
                append('}')
            }
            val payload = optionalRaw(catalogId, "comments", args) ?: return@withContext null
            PluginPages.comments(payload, ep)
        }

    suspend fun detail(catalogId: String, vodId: String, stream: String = ""): CmsDetail {
        return detailFlow(catalogId, vodId, stream).first()
    }

    fun prefetchDetail(catalogId: String, vodId: String, stream: String = "") {
        warm.launch {
            runCatching { warmDetail(catalogId, vodId, stream) }
        }
    }

    /** 可见预取与按下预热共用：已有未过期缓存则跳过，否则走 detailFlights 合并。 */
    suspend fun warmDetail(catalogId: String, vodId: String, stream: String = "") {
        withContext(Dispatchers.IO) {
            if (freshDetail(catalogId, vodId, stream) != null) return@withContext
            val previous = interactiveGate.get()
            interactiveGate.set(false)
            try {
                loadDetail(catalogId, vodId, stream)
            } finally {
                interactiveGate.set(previous)
            }
        }
    }

    fun tagsFlow(catalogId: String, force: Boolean = false): Flow<List<String>> = flow {
        val cached = if (force) null else withContext(Dispatchers.IO) { freshRaw(catalogId, "siteTags", "", 1) }
        val cachedTags = cached?.let { PluginPages.tags(it) }
        CmsCacheFirst.updates(cachedTags) {
            when (val call = invoke(catalogId, "tags", "{}")) {
                is PluginCall.Missing -> emptyList()
                is PluginCall.Value -> {
                    storeRaw(catalogId, "siteTags", "", 1, call.json)
                    PluginPages.tags(call.json)
                }
            }
        }.collect { emit(it) }
    }

    suspend fun tags(catalogId: String): List<String> = tagsFlow(catalogId).first()

    suspend fun document(catalogId: String): PluginDocument = withContext(Dispatchers.IO) {
        load(catalogId)
    }

    suspend fun hotTags(catalogId: String): List<String> = withContext(Dispatchers.IO) {
        val hit = methods.resolve(
            catalogId,
            "hotTags",
            PluginHostCompat.hotTags,
            force = false,
            parse = PluginPages::tags,
            hasItems = { it.isNotEmpty() },
        ) { method -> invoke(catalogId, method, "{}") }
        val parsed = if (hit == null) emptyList() else PluginPages.tags(hit.json)
        if (parsed.isNotEmpty()) parsed else tags(catalogId)
    }

    /**
     * Plugin searchHot rows. Missing export, failed call, or empty payload all
     * return an empty list so the host can hide the hot-search card.
     */
    suspend fun searchHot(catalogId: String, force: Boolean = false): List<PluginHotSearch> = withContext(Dispatchers.IO) {
        val hit = methods.resolve(
            catalogId,
            "searchHot",
            PluginHostCompat.searchHot,
            force,
            parse = PluginPages::searchHot,
            hasItems = { it.isNotEmpty() },
        ) { method -> invoke(catalogId, method, "{}") }
        if (hit == null) emptyList() else PluginPages.searchHot(hit.json)
    }

    fun tagVideosFlow(catalogId: String, tag: String, page: Int, force: Boolean = false, sort: String = ""): Flow<CmsPage> = flow {
        val safe = page.coerceAtLeast(1)
        val query = tag.trim()
        val order = sort.trim()
        val cacheKey = cacheQuery(query, order)
        val cached = if (force) null else freshPage(catalogId, "tag", cacheKey, safe) { PluginPages.page(it, safe) }
        CmsCacheFirst.updates(cached) { fetchTagVideos(catalogId, query, safe, order) }.collect { emit(it) }
    }

    suspend fun tagVideos(catalogId: String, tag: String, page: Int): CmsPage = tagVideosFlow(catalogId, tag, page).first()

    fun topicsFlow(catalogId: String, page: Int, force: Boolean = false): Flow<CmsPage?> = flow {
        val safe = page.coerceAtLeast(1)
        val cached = if (force) null else freshPage(catalogId, "topics", "", safe) { PluginPages.page(it, safe, albums = true) }
        CmsCacheFirst.updates(cached) { fetchTopics(catalogId, safe, force) }.collect { emit(it) }
    }

    suspend fun topics(catalogId: String, page: Int, force: Boolean = false): CmsPage? = topicsFlow(catalogId, page, force).first()

    fun topicVideosFlow(
        catalogId: String,
        topic: String,
        page: Int,
        force: Boolean = false,
        sort: String = "",
    ): Flow<CmsPage> = flow {
        val safe = page.coerceAtLeast(1)
        val order = sort.trim()
        val cacheKey = cacheQuery(topic, order)
        val cached = if (force) null else freshPage(catalogId, "topic", cacheKey, safe) { PluginPages.page(it, safe, albums = true) }
        CmsCacheFirst.updates(cached) { fetchTopicVideos(catalogId, topic, safe, force, order) }.collect { emit(it) }
    }

    suspend fun topicVideos(catalogId: String, topic: String, page: Int): CmsPage = topicVideosFlow(catalogId, topic, page).first()

    fun authorsFlow(catalogId: String, page: Int, force: Boolean = false): Flow<CmsPage?> = flow {
        val safe = page.coerceAtLeast(1)
        val cached = if (force) null else freshPage(catalogId, "authors", "", safe) { PluginPages.page(it, safe) }
        CmsCacheFirst.updates(cached) { fetchAuthors(catalogId, safe, force) }.collect { emit(it) }
    }

    suspend fun authors(catalogId: String, page: Int, force: Boolean = false): CmsPage? = authorsFlow(catalogId, page, force).first()

    /**
     * Page one is emitted before any later page is requested.
     * Later pages stay sequential so a partial directory is never dropped by a later failure.
     * A cached directory is shown first when it is still fresh.
     */
    fun authorDirectoryFlow(catalogId: String, force: Boolean = false): Flow<CmsAuthorDirectory> = flow {
        val cached = if (force) null else freshAuthorDirectory(catalogId)
        val floor = cached?.people?.size ?: 0
        if (cached != null) emit(cached)
        collectAuthorDirectory(catalogId, force, floor)
    }

    suspend fun authorDirectory(catalogId: String): CmsAuthorDirectory {
        var last = CmsAuthorDirectory(missing = true)
        authorDirectoryFlow(catalogId).collect { last = it }
        return last
    }

    private suspend fun FlowCollector<CmsAuthorDirectory>.collectAuthorDirectory(
        catalogId: String,
        force: Boolean,
        floor: Int,
    ) {
        var legacyWorks: CmsPage? = null
        var legacyRaw: String? = null
        val hit = withContext(Dispatchers.IO) {
            methods.resolve(
                catalogId,
                "authors",
                PluginHostCompat.authors,
                force,
                { payload ->
                    val directory = PluginPages.authorDirectory(payload)
                    if (directory.people.isEmpty() && legacyWorks == null) {
                        legacyWorks = PluginPages.works(payload, 1).takeIf(CmsHomePlan::videoList)
                        legacyRaw = payload
                    }
                    directory
                },
                { it.people.isNotEmpty() },
            ) { method ->
                invoke(catalogId, method, authorPageArgs(1))
            }
        }
        suspend fun emitKept(directory: CmsAuthorDirectory) {
            if (directory.people.size >= floor || !directory.pending || directory.missing) emit(directory)
            if (!directory.pending && !directory.missing) storeAuthorDirectory(catalogId, directory)
        }
        if (hit == null) {
            emitKept(CmsAuthorDirectory(missing = true))
            return
        }
        val method = hit.method
        val first = PluginPages.authorDirectory(hit.json)
        if (first.people.isEmpty()) {
            val works = legacyWorks
            val raw = legacyRaw
            val directory = if (works == null) {
                first
            } else {
                if (raw != null) storeRaw(catalogId, "authors", "", 1, raw)
                val videos = withContext(Dispatchers.IO) { finishPage(catalogId, "authors", 1, works).items }
                first.copy(videos = videos)
            }
            emitKept(presentAuthors(catalogId, directory, pending = false))
            return
        }
        storeRaw(catalogId, "authors", "", 1, hit.json)
        val limit = first.pages.coerceAtMost(AUTHOR_PAGES)
        val more = limit > 1
        emitKept(presentAuthors(catalogId, first, pending = more))
        if (!more) return
        var current = first
        var open = true
        for (page in 2..limit) {
            val payload = nextAuthorPage(catalogId, method, page) ?: break
            val parsed = runCatching { PluginPages.authorDirectory(payload) }.getOrNull() ?: break
            val merged = CmsAuthorCopy.absorb(current, parsed)
            if (merged.people.size == current.people.size) break
            current = merged
            open = page < limit
            emitKept(presentAuthors(catalogId, current, pending = open))
        }
        if (open && current.people.size >= floor) {
            emitKept(presentAuthors(catalogId, current, pending = false))
        }
    }

    /** Later directory pages. A failed page returns null and keeps what already loaded. */
    private suspend fun nextAuthorPage(catalogId: String, method: String, page: Int): String? {
        val call = try {
            withContext(Dispatchers.IO) { invoke(catalogId, method, authorPageArgs(page)) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return null
        }
        return (call as? PluginCall.Value)?.json
    }

    private suspend fun presentAuthors(
        catalogId: String,
        directory: CmsAuthorDirectory,
        pending: Boolean,
    ): CmsAuthorDirectory {
        val counted = directory.copy(
            total = CmsAuthorCopy.headcount(directory.total, directory.people.size),
            pending = pending,
        )
        if (counted.people.none { it.avatar.isNotBlank() }) return counted
        val origin = withContext(Dispatchers.IO) { coverOrigin(catalogId) }
        return counted.copy(people = counted.people.map { person ->
            if (person.avatar.isBlank()) person else person.copy(avatar = PluginCover.absolute(person.avatar, origin))
        })
    }

    private fun authorPageArgs(page: Int): String = """{"page":$page,"size":$AUTHOR_PAGE_SIZE}"""

    fun tagDirectoryFlow(catalogId: String, force: Boolean = false): Flow<CmsTagDirectory> = flow {
        val cached = if (force) null else freshTagDirectory(catalogId)
        CmsCacheFirst.updates(cached) { loadTagDirectory(catalogId, force) }.collect { emit(it) }
    }

    suspend fun tagDirectory(catalogId: String): CmsTagDirectory = tagDirectoryFlow(catalogId).first()

    fun authorVideosFlow(
        catalogId: String,
        author: String,
        page: Int,
        force: Boolean = false,
        sort: String = "",
    ): Flow<CmsPage> = flow {
        val safe = page.coerceAtLeast(1)
        val order = sort.trim()
        val cacheKey = cacheQuery(author, order)
        val cached = if (force) null else freshPage(catalogId, "authorVideos", cacheKey, safe) { PluginPages.works(it, safe) }
        CmsCacheFirst.updates(cached) { fetchAuthorVideos(catalogId, author, safe, order) }.collect { emit(it) }
    }

    suspend fun authorVideos(catalogId: String, author: String, page: Int): CmsPage {
        return authorVideosFlow(catalogId, author, page).first()
    }

    fun rankingsFlow(catalogId: String, page: Int, force: Boolean = false): Flow<CmsPage?> = flow {
        val safe = page.coerceAtLeast(1)
        val cached = if (force) null else freshPage(catalogId, "ranking", "", safe) { PluginPages.works(it, safe) }
        CmsCacheFirst.updates(cached) { fetchRankings(catalogId, safe, force) }.collect { emit(it) }
    }

    suspend fun rankings(catalogId: String, page: Int, force: Boolean = false): CmsPage? {
        return rankingsFlow(catalogId, page, force).first()
    }

    fun relatedFlow(catalogId: String, vodId: String, force: Boolean = false): Flow<List<com.holyvideo.app.cms.CmsItem>> = flow {
        val cached = if (force) null else freshRelated(catalogId, vodId)
        CmsCacheFirst.updates(cached) { fetchRelated(catalogId, vodId) }.collect { emit(it) }
    }

    suspend fun related(catalogId: String, vodId: String): List<com.holyvideo.app.cms.CmsItem> {
        return relatedFlow(catalogId, vodId).first()
    }

    suspend fun resolvePlayback(catalogId: String, vodId: String, episode: String, stream: String = ""): String {
        return resolvePlay(catalogId, vodId, episode, stream).url
    }

    suspend fun resolvePlay(catalogId: String, vodId: String, episode: String, stream: String = ""): PluginPlayResult {
        if (stream == PluginRoutes.POST) {
            val origin = coverOrigin(catalogId)
            val playback = when (val call = invoke(catalogId, "postPlayback", PluginPages.idArgs(vodId, ::jsonQuote))) {
                is PluginCall.Missing -> ""
                is PluginCall.Value -> call.json
            }
            val picked = PluginPages.segments(playback).let { segments ->
                segments.firstOrNull { it.token == episode.trim() } ?: segments.singleOrNull()
            }
            val parsed = if (playback.isNotBlank()) PluginPlayInfo.parse(playback, catalogId) else PluginPlayResult("")
            val fromPlayback = picked?.url?.takeIf { it.isNotBlank() } ?: parsed.url
            val resolved = PluginCover.absolute(fromPlayback, origin).ifBlank {
                val post = when (val call = invoke(catalogId, "post", PluginPages.idArgs(vodId, ::jsonQuote))) {
                    is PluginCall.Missing -> ""
                    is PluginCall.Value -> call.json
                }
                PluginCover.absolute(PluginPages.playbackUrl(post), origin)
            }
            return directRoutes(
                catalogId,
                PluginPlayResult(
                    url = acceptedPlaybackUrl(resolved),
                    headers = parsed.headers,
                    decrypt = parsed.decrypt,
                    qualities = parsed.qualities,
                    hevcUrl = parsed.hevcUrl,
                ),
            )
        }
        val quotedId = jsonQuote(vodId)
        val quotedEpisode = jsonQuote(episode)
        val args = """{"id":$quotedId,"ep":$quotedEpisode}"""
        val payload = callRaw(catalogId, "playback", args, "这个插件不能取播放地址。")
        val parsed = PluginPlayInfo.parse(payload, catalogId)
        return directRoutes(
            catalogId,
            PluginPlayResult(
                url = acceptedPlaybackUrl(parsed.url),
                headers = parsed.headers,
                decrypt = parsed.decrypt,
                qualities = parsed.qualities,
                hevcUrl = parsed.hevcUrl,
            ),
        )
    }

    /**
     * Marks this plugin's media hosts as direct (no system proxy) before the player
     * or preheat opens them: declared network/media origins, the play addresses,
     * and hosts inside its inline playlists (e.g. googlevideo segments).
     */
    private suspend fun directRoutes(catalogId: String, play: PluginPlayResult): PluginPlayResult {
        val declared = runCatching {
            withContext(Dispatchers.IO) { load(catalogId).let { it.origins + it.mediaOrigins } }
        }.getOrDefault(emptyList())
        val addresses = (listOf(play.url, play.hevcUrl) + play.qualities.map { it.url })
            .filter { it.startsWith("https://") && !PluginInlinePlaylists.isInlineUrl(it) }
        PluginDirectRoutes.remember(declared + addresses + PluginInlinePlaylists.mediaHosts(catalogId))
        return play
    }

    suspend fun originTargets(catalogId: String): List<String> = withContext(Dispatchers.IO) {
        load(catalogId).origins.filter { PluginCover.allowed(it) }
    }

    suspend fun activeOrigin(catalogId: String): String = withContext(Dispatchers.IO) {
        db.plugins().source(catalogId)?.activeOrigin.orEmpty()
    }

    /** The plugin's own site. Playback offers it as the Referer only after a plain request has failed. */
    suspend fun siteOrigin(catalogId: String): String = withContext(Dispatchers.IO) {
        try {
            coverOrigin(catalogId)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            ""
        }
    }

    fun timeOrigin(url: String): Int = PluginCover.timeHttps(url, wire)

    suspend fun lineNote(catalogId: String): String = withContext(Dispatchers.IO) {
        val targets = load(catalogId).origins.filter { PluginCover.allowed(it) }
        if (targets.isEmpty()) return@withContext "没有可检测的线路。"
        val first = invoke(catalogId, "probeLine", """{"baseUrl":${jsonQuote(targets.first())}}""")
        val raw = when (first) {
            is PluginCall.Missing -> {
                invoke(catalogId, "home", """{"page":1,"size":1}""")
                return@withContext "未实现线路探测，已改用首页检查。"
            }
            is PluginCall.Value -> first.json
        }
        PluginProbeText.summarize(raw, targets.size)
    }

    suspend fun mirrorTargets(catalogId: String): List<Pair<String, String>> = withContext(Dispatchers.IO) {
        when (val call = invoke(catalogId, "discoverMirrors", "{}")) {
            is PluginCall.Missing -> throw PluginInputException("这个插件没有镜像发现。")
            is PluginCall.Value -> PluginPages.mirrors(call.json).mapIndexed { index, (name, url) ->
                PluginProbeText.label(name, index, "镜像") to url
            }.filter { PluginCover.allowed(it.second) }
        }
    }

    suspend fun mirrors(catalogId: String): List<Pair<String, String>> = mirrorTargets(catalogId)

    suspend fun useMirror(catalogId: String, url: String) {
        if (!url.startsWith("https://")) throw PluginInputException("镜像只接受 HTTPS。")
        if (CmsUrls.blockedHost(CmsUrls.host(url))) throw PluginInputException("不能使用内网或本机地址。")
        val source = db.plugins().source(catalogId) ?: throw PluginInputException("这份插件已经不在了。")
        db.plugins().upsertSource(source.copy(activeOrigin = url))
        closeSession(catalogId)
    }

    suspend fun update(catalogId: String): String = withContext(Dispatchers.IO) {
        val source = db.plugins().source(catalogId) ?: return@withContext "这份插件已经不在了。"
        val urls = split(source.updateUrls)
        if (urls.isEmpty()) return@withContext "这个插件没有更新地址。"
        var last = "没有拉到更新。"
        urls.forEach { url ->
            val text = try {
                fetchText(url)
            } catch (error: Exception) {
                last = error.message ?: last
                return@forEach
            }
            val document = try {
                PluginPackageParser.parse(text)
            } catch (error: PluginInputException) {
                last = error.message ?: last
                return@forEach
            }
            if (document.id != source.manifestId) {
                last = "这不是同一个插件。"
                return@forEach
            }
            if (document.apiVersion != "1") {
                last = "更新包的接口或运行时不兼容。"
                return@forEach
            }
            when {
                PluginVersions.compare(document.version, source.version) == 0 -> return@withContext "已是最新 v${source.version}"
                PluginVersions.compare(document.version, source.version) < 0 -> return@withContext "远端版本更旧，没有更换。"
                else -> {
                    install(listOf(document), url)
                    return@withContext "已更新到 v${document.version}"
                }
            }
        }
        return@withContext last
    }

    suspend fun coverGeneration(catalogId: String): String = withContext(Dispatchers.IO) {
        PluginCover.generation(coverSpec(catalogId))
    }

    suspend fun coverSpec(catalogId: String): CoverCipherSpec? = withContext(Dispatchers.IO) {
        val source = db.plugins().source(catalogId) ?: return@withContext null
        if (source.coverAlgorithm.isBlank() || source.coverKey.isBlank() || source.coverIv.isBlank()) return@withContext null
        CoverCipherSpec(source.coverAlgorithm, source.coverKey, source.coverIv)
    }

    suspend fun coverBytes(catalogId: String, url: String): ByteArray? = withContext(Dispatchers.IO) {
        if (!PluginCover.allowed(url)) return@withContext null
        val spec = coverSpec(catalogId)
        val site = coverOrigin(catalogId)
        val key = PluginCover.cacheKey(catalogId, url, PluginCover.generation(spec))
        PluginCoverFlight.share(key) {
            PluginCoverPull.bytes(url, spec, site)
        }
    }

    fun cookieSummary(catalogId: String): String = PluginCookieJars.of(catalogId).redactedSummary()

    suspend fun importCookies(catalogId: String, paste: String): String = withContext(Dispatchers.IO) {
        load(catalogId)
        val parsed = PluginCookieImportParser.parse(paste)
        val document = load(catalogId)
        val host = parsed.hostHint.ifBlank {
            document.origins.firstOrNull()?.let { PluginCookieJar.hostOf(it) }.orEmpty()
        }
        if (host.isBlank()) throw PluginInputException("没有可用的站点域名来保存 Cookie。")
        val allowed = document.origins.any { origin ->
            val allowedHost = PluginCookieJar.hostOf(origin).orEmpty()
            host == allowedHost || host.endsWith("." + allowedHost)
        }
        if (!allowed) throw PluginInputException("Cookie 域名不在这个插件的授权来源里。")
        val jar = PluginCookieJars.of(catalogId)
        jar.replaceHost(host, parsed.cookies)
        "已保存 " + parsed.count + " 条 Cookie（仅显示名称，不含值）。"
    }

    suspend fun clearCookies(catalogId: String): String = withContext(Dispatchers.IO) {
        load(catalogId)
        PluginCookieJars.drop(catalogId)
        "已清除本源 Cookie。"
    }

    suspend fun authStatus(catalogId: String): PluginAuthStatus = withContext(Dispatchers.IO) {
        val document = load(catalogId)
        val storage = sharedStorage(catalogId)
        val token = storage.get(AUTH_TOKEN_KEY).orEmpty()
        PluginAuthStatus(
            accountEnabled = document.capabilities.account && document.accountLogin != null,
            loggedIn = token.isNotBlank(),
            loginFields = document.accountLogin?.fields.orEmpty(),
            submitLabel = document.accountLogin?.submitLabel?.ifBlank { "登录" } ?: "登录",
        )
    }

    suspend fun login(catalogId: String, fields: Map<String, String>): String = withContext(Dispatchers.IO) {
        val document = load(catalogId)
        if (!document.capabilities.account || document.accountLogin == null) {
            throw PluginInputException("这个源没有账号登录。")
        }
        val args = buildJsonObject {
            fields.forEach { (key, value) -> put(key, value) }
        }.toString()
        invoke(catalogId, "login", args)
        memories[catalogId]?.let { flushStorage(catalogId, it) }
        "已登录。"
    }

    suspend fun logout(catalogId: String): String = withContext(Dispatchers.IO) {
        load(catalogId)
        runCatching { invoke(catalogId, "logout", "{}") }
        withSession(catalogId) { live ->
            live.host.authToken = ""
            live.storage.set(AUTH_TOKEN_KEY, null)
        }
        memories[catalogId]?.let { flushStorage(catalogId, it) }
        "已退出登录。"
    }

    private fun captureChallengeCookies(catalogId: String, origin: String) {
        if (!origin.startsWith("https://")) return
        val host = PluginCookieJar.hostOf(origin) ?: return
        val header = try {
            android.webkit.CookieManager.getInstance().getCookie(origin).orEmpty()
        } catch (_: Exception) {
            ""
        }
        if (header.isBlank()) return
        val parsed = PluginCookieJar.parseExplicit(header)
            .mapNotNull { (name, value) ->
                if (PluginCookieJar.isEphemeralChallengeCookie(name)) return@mapNotNull null
                val text = value?.trim().orEmpty()
                if (text.isEmpty()) null else name to text
            }
            .toMap(linkedMapOf())
        if (parsed.isEmpty()) return
        PluginCookieJars.of(catalogId).putAll(host, parsed.mapValues { it.value })
    }

    /** Manual site check from the browse error card. Does not count as an automatic round. */
    suspend fun requestSiteVerify(catalogId: String): Boolean = withContext(Dispatchers.IO) {
        val origin = try { coverOrigin(catalogId) } catch (_: Exception) { "" }
        val page = origin.ifBlank {
            load(catalogId).origins.firstOrNull { it.startsWith("https://") }.orEmpty()
        }
        if (page.isBlank()) return@withContext false
        val challenge = PluginChallenge.of(page, "GET") ?: return@withContext false
        val ok = challenges.verify(challenge)
        if (ok) captureChallengeCookies(catalogId, challenge.origin)
        ok
    }

    suspend fun delete(catalogId: String) {
        closeSession(catalogId)
        PluginCookieJars.drop(catalogId)
        PluginInlinePlaylists.dropSource(catalogId)
        CmsPlayPreheat.forgetSource(catalogId)
        db.plugins().deleteSource(catalogId)
        db.plugins().deleteStorage(catalogId)
        db.plugins().deleteListings(catalogId)
        db.plugins().deleteDetails(catalogId)
        File(root, catalogId).deleteRecursively()
    }

    private suspend fun freshDetail(catalogId: String, vodId: String, stream: String): CmsDetail? {
        val cacheId = cacheVod(vodId, stream)
        val cached = db.plugins().detail(catalogId, cacheId) ?: return null
        if (!CmsCachePolicy.isFresh(System.currentTimeMillis(), cached.fetchedAt, DETAIL_TTL_MS, true)) return null
        val parsed = PluginPages.detail(cached.payload, vodId)
        val played = if (stream == PluginRoutes.POST) postPlayback(catalogId, vodId, cached.payload, parsed) else parsed
        return presentDetail(catalogId, played, stream)
    }

    private suspend fun loadDetail(catalogId: String, vodId: String, stream: String): CmsDetail {
        val cacheId = cacheVod(vodId, stream)
        val key = "$catalogId\u0000$cacheId"
        while (true) {
            val mine = CompletableDeferred<CmsDetail>()
            val prior = detailFlights.putIfAbsent(key, mine)
            if (prior != null) return prior.await()
            try {
                val quoted = jsonQuote(vodId)
                val fresh = if (stream == PluginRoutes.POST) {
                    when (val call = invoke(catalogId, "post", PluginPages.idArgs(vodId, ::jsonQuote))) {
                        is PluginCall.Missing -> callRaw(catalogId, "detail", """{"id":$quoted}""", "这个插件没有详情。")
                        is PluginCall.Value -> call.json
                    }
                } else {
                    callRaw(catalogId, "detail", """{"id":$quoted}""", "这个插件没有详情。")
                }
                db.plugins().upsertDetail(PluginDetailCacheEntity(catalogId, cacheId, fresh, System.currentTimeMillis()))
                val order = db.plugins().detailOrder(catalogId)
                CmsCachePolicy.overflowIds(order, DETAIL_CAP).forEach { id ->
                    db.plugins().deleteDetail(catalogId, id)
                }
                val parsed = PluginPages.detail(fresh, vodId)
                val played = if (stream == PluginRoutes.POST) postPlayback(catalogId, vodId, fresh, parsed) else parsed
                val ready = presentDetail(catalogId, played, stream)
                mine.complete(ready)
                return ready
            } catch (error: Throwable) {
                mine.completeExceptionally(error)
                throw error
            } finally {
                detailFlights.remove(key, mine)
            }
        }
    }

    private suspend fun freshRaw(catalogId: String, kind: String, query: String, page: Int): String? {
        val row = db.plugins().listing(catalogId, kind, query, page) ?: return null
        if (!CmsCachePolicy.isFresh(System.currentTimeMillis(), row.fetchedAt, LISTING_TTL_MS, true)) return null
        return row.payload
    }

    private suspend fun freshPage(
        catalogId: String,
        kind: String,
        query: String,
        page: Int,
        parse: (String) -> CmsPage,
    ): CmsPage? {
        val payload = freshRaw(catalogId, kind, query, page) ?: return null
        return finishPage(catalogId, kind, page, parse(payload))
    }

    private suspend fun storeRaw(catalogId: String, kind: String, query: String, page: Int, payload: String) {
        db.plugins().upsertListing(
            PluginListingCacheEntity(catalogId, kind, query, page, payload, System.currentTimeMillis()),
        )
    }

    private suspend fun fetchTagVideos(catalogId: String, tag: String, page: Int, sort: String = ""): CmsPage {
        val quoted = jsonQuote(tag)
        val tail = if (sort.isBlank()) "" else ",\"sort\":${jsonQuote(sort)}"
        val payload = optionalRaw(catalogId, "tagVideos", "{\"tag\":$quoted,\"page\":$page,\"size\":20$tail}")
        if (payload == null) return search(catalogId, tag, page)
        storeRaw(catalogId, "tag", cacheQuery(tag, sort), page, payload)
        return finishPage(catalogId, "tag", page, PluginPages.page(payload, page))
    }

    private suspend fun fetchTopics(catalogId: String, page: Int, force: Boolean): CmsPage? {
        val args = """{"page":$page,"size":20}"""
        val hit = methods.resolve(
            catalogId,
            "topics",
            PluginHostCompat.topicList,
            force,
            { PluginPages.page(it, page, albums = true) },
            { it.items.isNotEmpty() },
        ) { method -> invoke(catalogId, method, args) } ?: return null
        storeRaw(catalogId, "topics", "", page, hit.json)
        return finishPage(catalogId, "topics", page, PluginPages.page(hit.json, page, albums = true))
    }

    private suspend fun fetchTopicVideos(
        catalogId: String,
        topic: String,
        page: Int,
        force: Boolean,
        sort: String = "",
    ): CmsPage {
        val (id, slug) = com.holyvideo.app.cms.CmsTopicRef.unpack(topic)
        val tail = if (sort.isBlank()) "" else ",\"sort\":${jsonQuote(sort)}"
        val args = """{"topic":${jsonQuote(id)},"slug":${jsonQuote(slug)},"page":$page,"size":20$tail}"""
        val hit = methods.resolve(
            catalogId,
            "topic",
            PluginHostCompat.topicDetail,
            force,
            { PluginPages.page(it, page, albums = true) },
            { it.items.isNotEmpty() },
        ) { method -> invoke(catalogId, method, args) }
        if (hit == null) return CmsPage(emptyList(), page, 0, 0)
        storeRaw(catalogId, "topic", cacheQuery(topic, sort), page, hit.json)
        return finishPage(catalogId, "topic", page, PluginPages.page(hit.json, page, albums = true))
    }

    private suspend fun fetchAuthors(catalogId: String, page: Int, force: Boolean): CmsPage? {
        val args = """{"page":$page,"size":20}"""
        val hit = methods.resolve(
            catalogId,
            "authorList",
            PluginHostCompat.authors,
            force,
            { PluginPages.page(it, page) },
            { it.items.isNotEmpty() },
        ) { method -> invoke(catalogId, method, args) } ?: return null
        storeRaw(catalogId, "authors", "", page, hit.json)
        return finishPage(catalogId, "authors", page, PluginPages.page(hit.json, page))
    }

    private suspend fun freshAuthorDirectory(catalogId: String): CmsAuthorDirectory? {
        val payload = freshRaw(catalogId, "authorDirectory", "", 1) ?: return null
        return CmsDirectoryCache.readAuthors(payload)
    }

    private suspend fun storeAuthorDirectory(catalogId: String, directory: CmsAuthorDirectory) {
        storeRaw(catalogId, "authorDirectory", "", 1, CmsDirectoryCache.writeAuthors(directory))
    }

    private suspend fun freshTagDirectory(catalogId: String): CmsTagDirectory? {
        val payload = freshRaw(catalogId, "tagDirectory", "", 1) ?: return null
        return CmsDirectoryCache.readTags(payload)
    }

    private suspend fun loadTagDirectory(catalogId: String, force: Boolean): CmsTagDirectory {
        val fullHit = methods.resolve(
            catalogId,
            "tags",
            PluginHostCompat.tags,
            force,
            PluginPages::tagDirectory,
            { it.groups.isNotEmpty() },
        ) { method -> invoke(catalogId, method, "{}") }
        val full = fullHit?.let { PluginPages.tagDirectory(it.json) } ?: CmsTagDirectory(missing = true)
        val ready = if (full.names().isNotEmpty()) {
            full.copy(missing = false)
        } else {
            val hotHit = methods.resolve(
                catalogId,
                "hotTagDirectory",
                PluginHostCompat.hotTags,
                force,
                PluginPages::tagDirectory,
                { it.groups.isNotEmpty() },
            ) { method -> invoke(catalogId, method, "{}") }
            val hot = hotHit?.let { PluginPages.tagDirectory(it.json) } ?: CmsTagDirectory()
            CmsTagDirectory.mergeHot(full, hot)
        }
        storeRaw(catalogId, "tagDirectory", "", 1, CmsDirectoryCache.writeTags(ready))
        return ready
    }

    private suspend fun fetchAuthorVideos(
        catalogId: String,
        author: String,
        page: Int,
        sort: String = "",
    ): CmsPage {
        val (sourceId, name) = CmsAuthorRef.unpack(author)
        val tail = if (sort.isBlank()) "" else ",\"sort\":${jsonQuote(sort)}"
        if (sourceId.isNotBlank()) {
            val byId = optionalRaw(
                catalogId,
                "userVideos",
                """{"id":${PluginPages.idLiteral(sourceId, ::jsonQuote)},"page":$page,"size":20$tail}""",
            )
            if (byId != null) {
                storeRaw(catalogId, "authorVideos", cacheQuery(author, sort), page, byId)
                return finishPage(catalogId, "authorVideos", page, PluginPages.works(byId, page))
            }
        }
        val key = jsonQuote(name)
        val args = """{"author":$key,"username":$key,"page":$page,"size":20$tail}"""
        val payload = optionalRaw(catalogId, "authorVideos", args) ?: return search(catalogId, name, page)
        storeRaw(catalogId, "authorVideos", cacheQuery(author, sort), page, payload)
        return finishPage(catalogId, "authorVideos", page, PluginPages.works(payload, page))
    }

    private fun cacheQuery(raw: String, sort: String): String = pluginCacheQuery(raw, sort)

    private suspend fun fetchRankings(catalogId: String, page: Int, force: Boolean): CmsPage? {
        val hit = methods.resolveRank(
            catalogId,
            force,
            PluginHostCompat.rank,
            PluginHostCompat.rankKinds,
            { PluginPages.works(it, page) },
            { it.items.isNotEmpty() },
        ) { method, kind ->
            invoke(catalogId, method, """{"kind":"$kind","page":$page,"size":20}""")
        } ?: return null
        storeRaw(catalogId, "ranking", "", page, hit.json)
        return finishPage(catalogId, "ranking", page, PluginPages.works(hit.json, page))
    }

    private suspend fun freshRelated(catalogId: String, vodId: String): List<com.holyvideo.app.cms.CmsItem>? {
        val payload = freshRaw(catalogId, "related", vodId, 1) ?: return null
        return PluginPages.withCovers(PluginPages.related(payload), coverOrigin(catalogId))
    }

    private suspend fun fetchRelated(catalogId: String, vodId: String): List<com.holyvideo.app.cms.CmsItem> {
        val quoted = jsonQuote(vodId)
        val items = when (val call = invoke(catalogId, "related", """{"id":$quoted}""")) {
            is PluginCall.Missing -> emptyList()
            is PluginCall.Value -> {
                storeRaw(catalogId, "related", vodId, 1, call.json)
                PluginPages.related(call.json)
            }
        }
        return PluginPages.withCovers(items, coverOrigin(catalogId))
    }

    private fun callPageFlow(
        catalogId: String,
        kind: String,
        method: String,
        query: String,
        page: Int,
        force: Boolean,
        args: (Int) -> String,
    ): Flow<CmsPage> = flow {
        val missing = when (method) {
            "home" -> "这个插件没有首页。"
            "search" -> "这个插件不能搜索。"
            else -> "这个插件没有这个分类。"
        }
        // 缓存命中也要 withCovers，并在首页第 1 页非搜索时写卡片封面。
        // 不能只靠网络段的 finishPage：collector 若 .first() 取消，或 cancelInFlight 打断刷新，封面就不会落库。
        val cached = if (force) {
            null
        } else {
            withContext(Dispatchers.IO) {
                val payload = freshRaw(catalogId, kind, query, page) ?: return@withContext null
                val ready = PluginPages.withCovers(PluginPages.page(payload, page), coverOrigin(catalogId))
                if (page == 1 && kind != "search") {
                    rememberCardCover(catalogId, firstCardCover(ready.items))
                }
                ready
            }
        }
        CmsCacheFirst.updates(cached) {
            val payload = callRaw(catalogId, method, args(page), missing)
            storeRaw(catalogId, kind, query, page, payload)
            finishPage(catalogId, kind, page, PluginPages.page(payload, page))
        }.collect { emit(it) }
    }

    private suspend fun optionalRaw(catalogId: String, method: String, args: String): String? {
        return when (val call = invoke(catalogId, method, args)) {
            is PluginCall.Missing -> null
            is PluginCall.Value -> call.json
        }
    }

    private suspend fun callRaw(catalogId: String, method: String, args: String, missing: String): String {
        return when (val call = invoke(catalogId, method, args)) {
            is PluginCall.Missing -> throw PluginInputException(missing)
            is PluginCall.Value -> call.json
        }
    }

    private suspend fun finishPage(catalogId: String, kind: String, page: Int, parsed: CmsPage): CmsPage {
        val ready = PluginPages.withCovers(parsed, coverOrigin(catalogId))
        if (page == 1 && kind != "search") {
            rememberCardCover(catalogId, firstCardCover(ready.items))
        }
        return ready
    }

    /**
     * 资源卡片这张图已经失败。[failedUrl] 若是超限或解不出图，换成下一张候选。
     * 网络错误保留原地址，避免把慢但有效的封面换掉。
     */
    suspend fun repairCover(catalogId: String, failedUrl: String): String = withContext(Dispatchers.IO) {
        coverGate.withPermit {
            val catalog = db.catalogs().get(catalogId) ?: return@withPermit ""
            if (catalog.sourcePlatform != PLATFORM) return@withPermit ""
            val failed = failedUrl.trim()
            if (!PluginCover.allowed(failed)) return@withPermit ""
            if (coverReveals(catalogId, failed)) return@withPermit failed
            val origin = coverOrigin(catalogId)
            val cached = cardCoverCandidates(catalogId, origin).filter { it != failed }
            var pick = preferWorkingCover(catalogId, cached)
            if (pick.isEmpty() || pick == failed) {
                val payload = try {
                    callRaw(catalogId, "home", """{"page":1,"size":20}""", "这个插件没有首页。")
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    null
                }
                if (payload != null) {
                    storeRaw(catalogId, "home", "", 1, payload)
                    val ready = PluginPages.withCovers(PluginPages.page(payload, 1), origin)
                    pick = preferWorkingCover(catalogId, coverCandidates(ready.items).filter { it != failed })
                }
            }
            if (!PluginCover.allowed(pick) || pick == failed) return@withPermit failed
            val latest = db.catalogs().get(catalogId) ?: return@withPermit failed
            db.catalogs().upsert(latest.copy(coverUrl = pick))
            pick
        }
    }

    /** 能解出图，或失败原因不是体积超限时，视为这张地址仍可用。 */
    private suspend fun coverReveals(catalogId: String, url: String): Boolean {
        if (!PluginCover.allowed(url)) return false
        return when (
            val result = PluginCoverPull.fetch(url, coverSpec(catalogId), coverOrigin(catalogId))
        ) {
            is CoverFetch.Ready -> true
            CoverFetch.TooLarge, CoverFetch.NotImage -> false
            CoverFetch.Unavailable, is CoverFetch.Failed -> true
        }
    }

    /**
     * 资源页插件卡片的预览图。卡片只在 catalogs.coverUrl 是 http(s) 时才去拉图，
     * 而插件包一般不带 poster，所以要在浏览时或资源页主动补一张。
     *
     * 不要走 browse().first()：CmsCacheFirst 有缓存时先 emit，collector 取消后网络段
     * （含 finishPage 写封面）可能被掐掉；cancelInFlight 也有同样风险。
     * 这里用 listingsForCover + withCovers；没有可用封面再 callRaw(home) 并 finishPage。
     */
    suspend fun ensureCover(catalogId: String): String = withContext(Dispatchers.IO) {
        coverGate.withPermit {
            val catalog = db.catalogs().get(catalogId) ?: return@withPermit ""
            if (catalog.sourcePlatform != PLATFORM) return@withPermit ""
            if (PluginCover.allowed(catalog.coverUrl)) return@withPermit catalog.coverUrl.trim()
            val origin = coverOrigin(catalogId)
            val fromCache = cardCoverCandidates(catalogId, origin)
            val cachedPick = preferWorkingCover(catalogId, fromCache)
            if (cachedPick.isNotEmpty()) return@withPermit rememberCardCover(catalogId, cachedPick)
            val payload = try {
                callRaw(catalogId, "home", """{"page":1,"size":20}""", "这个插件没有首页。")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            } ?: return@withPermit db.catalogs().get(catalogId)?.coverUrl.orEmpty()
            storeRaw(catalogId, "home", "", 1, payload)
            // 先 withCovers + 探针再写入，避免 finishPage 用「第一张合法 URL」抢先落库后无法改成可解密的那张。
            val ready = PluginPages.withCovers(PluginPages.page(payload, 1), coverOrigin(catalogId))
            val pick = preferWorkingCover(catalogId, coverCandidates(ready.items))
            if (pick.isNotEmpty()) rememberCardCover(catalogId, pick) else db.catalogs().get(catalogId)?.coverUrl.orEmpty()
        }
    }

    private suspend fun cardCoverCandidates(catalogId: String, origin: String): List<String> {
        val out = ArrayList<String>()
        for (row in db.plugins().listingsForCover(catalogId)) {
            val cached = runCatching { PluginPages.page(row.payload, row.page.coerceAtLeast(1)) }.getOrNull() ?: continue
            out += coverCandidates(PluginPages.withCovers(cached, origin).items)
        }
        return out
    }

    /** 列表里第一张插件封面管线能拉的图（https 且非内网），连同备选图一起看。 */
    private fun firstCardCover(items: List<com.holyvideo.app.cms.CmsItem>): String {
        return coverCandidates(items).firstOrNull().orEmpty()
    }

    private fun coverCandidates(items: List<com.holyvideo.app.cms.CmsItem>): List<String> {
        val out = ArrayList<String>()
        val seen = LinkedHashSet<String>()
        for (item in items) {
            for (raw in listOf(item.pic) + item.pics) {
                val pic = raw.trim()
                if (!PluginCover.allowed(pic) || !seen.add(pic)) continue
                out += pic
            }
        }
        return out
    }

    /**
     * 优先挑能真正解出图的地址（黄果等 AES 封面是密文）。
     * 网络失败时退回第一张合法 https，避免单测和无网时完全不写。
     * 已经确认超过封面体积上限的地址不再退回，否则卡片会一直钉在一张拉不下来的图上。
     */
    private suspend fun preferWorkingCover(catalogId: String, candidates: List<String>): String {
        val allowed = candidates.map { it.trim() }.filter { PluginCover.allowed(it) }.distinct()
        if (allowed.isEmpty()) return ""
        // 只有一张时不联网探针，避免资源页补图被 CDN 超时拖住。
        if (allowed.size == 1) return allowed.first()
        val spec = coverSpec(catalogId)
        val oversized = LinkedHashSet<String>()
        for (url in allowed.take(3)) {
            val opened = try {
                val response = PluginCoverBridge.wire.exchange(
                    PluginHttpRequest(url, "GET", emptyMap(), ByteArray(0), 800),
                )
                PluginCoverPull.image(response.ok, response.body, spec)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (PluginCoverPull.tooLarge(error)) oversized += url
                null
            }
            if (opened != null && opened.isNotEmpty()) return url
        }
        // A body over the cover limit will fail again on the card. Keep a later address.
        return allowed.firstOrNull { it !in oversized }.orEmpty()
    }

    /** 卡片封面为空、或不是插件封面管线能拉的地址时写入；已有可用封面不覆盖。 */
    private suspend fun rememberCardCover(catalogId: String, pic: String): String {
        val catalog = db.catalogs().get(catalogId) ?: return ""
        if (PluginCover.allowed(catalog.coverUrl)) return catalog.coverUrl.trim()
        if (!PluginCover.allowed(pic)) return catalog.coverUrl
        db.catalogs().upsert(catalog.copy(coverUrl = pic))
        return pic
    }

    private suspend fun postPlayback(catalogId: String, vodId: String, postPayload: String, parsed: CmsDetail): CmsDetail {
        val playback = when (val call = invoke(catalogId, "postPlayback", PluginPages.idArgs(vodId, ::jsonQuote))) {
            is PluginCall.Missing -> ""
            is PluginCall.Value -> call.json
        }
        return PluginPages.attachPlayback(parsed, postPayload, playback, coverOrigin(catalogId))
    }

    private suspend fun presentDetail(catalogId: String, parsed: CmsDetail, stream: String): CmsDetail {
        val covered = PluginPages.withCovers(parsed, coverOrigin(catalogId))
        if (stream != PluginRoutes.POST) return covered
        return covered.copy(
            item = covered.item.copy(stream = PluginRoutes.POST),
            related = covered.related.map { it.copy(stream = PluginRoutes.POST) },
        )
    }

    private suspend fun coverOrigin(catalogId: String): String {
        val active = db.plugins().source(catalogId)?.activeOrigin.orEmpty()
        if (PluginCover.allowed(active)) return active.trimEnd('/')
        return load(catalogId).origins.firstOrNull { PluginCover.allowed(it) }.orEmpty().trimEnd('/')
    }

    private fun cacheVod(vodId: String, stream: String): String = pluginCacheVod(vodId, stream)

    /**
     * A call that meets a site check stops, the user answers the check outside the script
     * lane, and the same call runs again. Pages already shown stay where they are.
     */
    private suspend fun invoke(
        catalogId: String,
        method: String,
        args: String,
        interactive: Boolean = true,
    ): PluginCall {
        val allowUi = interactive && (interactiveGate.get() != false)
        var rounds = 0
        while (true) {
            val outcome = try {
                when (val attempt = withSession(catalogId) { live -> attempt(live, method, args) }) {
                    is Attempt.Done -> return attempt.call
                    is Attempt.Blocked -> AttemptGate.Challenge(attempt.challenge)
                    is Attempt.SiteSignal -> AttemptGate.Signal(attempt.signal)
                }
            } catch (blocked: PluginChallengeBlocked) {
                AttemptGate.Challenge(blocked.challenge)
            } catch (error: PluginInputException) {
                val signal = PluginSiteSignals.parse(error.message) ?: PluginSiteSignals.parse(error.userFacing)
                if (signal != null) AttemptGate.Signal(signal) else throw error
            }
            rounds += 1
            if (rounds > CHALLENGE_ROUNDS) {
                throw PluginInputException(
                    PluginSiteSignals.VERIFY_PREFIX + " 验证后站点仍在拦截，请稍后再试。",
                    "验证后站点仍在拦截，请稍后再试。",
                )
            }
            when (outcome) {
                is AttemptGate.Challenge -> {
                    if (!allowUi) {
                        throw PluginInputException(
                            PluginSiteSignals.VERIFY_PREFIX + " 后台加载遇到站点验证。",
                            "后台加载遇到站点验证。",
                        )
                    }
                    if (!challenges.verify(outcome.challenge)) {
                        throw PluginInputException(
                            PluginSiteSignals.VERIFY_PREFIX + " 需要先完成站点的人机验证才能加载。",
                            "需要先完成站点的人机验证才能加载。",
                        )
                    }
                    captureChallengeCookies(catalogId, outcome.challenge.origin)
                }
                is AttemptGate.Signal -> {
                    val message = outcome.signal.userMessage
                    if (!allowUi) {
                        throw PluginInputException(outcome.signal.raw, message)
                    }
                    when (outcome.signal.kind) {
                        PluginSiteSignalKind.SiteVerify -> {
                            val origin = try { coverOrigin(catalogId) } catch (_: Exception) { "" }
                            val page = origin.ifBlank {
                                load(catalogId).origins.firstOrNull { it.startsWith("https://") }.orEmpty()
                            }
                            if (page.isBlank()) throw PluginInputException(outcome.signal.raw, message)
                            val challenge = PluginChallenge.of(page, "GET")
                                ?: throw PluginInputException(outcome.signal.raw, message)
                            if (!challenges.verify(challenge)) {
                                throw PluginInputException(outcome.signal.raw, message)
                            }
                            captureChallengeCookies(catalogId, challenge.origin)
                        }
                        PluginSiteSignalKind.CookieRequired -> {
                            // Interactive callers surface the stripped reason; user can paste Cookie from the card.
                            throw PluginInputException(outcome.signal.raw, message)
                        }
                    }
                }
            }
        }
    }

    private sealed class AttemptGate {
        class Challenge(val challenge: PluginChallenge) : AttemptGate()
        class Signal(val signal: PluginSiteSignal) : AttemptGate()
    }

    private fun attempt(live: Live, method: String, args: String): Attempt {
        val call = try {
            live.runtime.call(method, args, CALL_TIMEOUT)
        } catch (error: PluginInputException) {
            live.host.takeChallenge()?.let { return Attempt.Blocked(it) }
            val signal = PluginSiteSignals.parse(error.message) ?: PluginSiteSignals.parse(error.userFacing)
            if (signal != null) return Attempt.SiteSignal(signal)
            val stripped = PluginSiteSignals.stripForDisplay(error.message ?: error.userFacing ?: "失败")
            throw PluginInputException(error.message ?: stripped, stripped)
        }
        val blocked = live.host.takeChallenge()
        if (blocked != null) return Attempt.Blocked(blocked)
        rememberAuth(live, method, call)
        return Attempt.Done(call)
    }

    private fun rememberAuth(live: Live, method: String, call: PluginCall) {
        when (method) {
            "login", "register" -> {
                val json = (call as? PluginCall.Value)?.json ?: return
                val token = readAuthToken(json)
                live.host.authToken = token
                if (token.isBlank()) live.storage.set(AUTH_TOKEN_KEY, null)
                else live.storage.set(AUTH_TOKEN_KEY, token)
            }
            "logout" -> {
                live.host.authToken = ""
                live.storage.set(AUTH_TOKEN_KEY, null)
            }
        }
    }

    private fun readAuthToken(raw: String): String {
        return try {
            val root = authJson.parseToJsonElement(raw) as? JsonObject ?: return ""
            (root["token"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }.orEmpty()
        } catch (_: Exception) {
            ""
        }
    }

    private sealed class Attempt {
        class Done(val call: PluginCall) : Attempt()
        class Blocked(val challenge: PluginChallenge) : Attempt()
        class SiteSignal(val signal: PluginSiteSignal) : Attempt()
    }

    private suspend fun <T> withSession(catalogId: String, block: suspend (Live) -> T): T {
        PluginSessionCancel.begin(catalogId)
        return lanes.use(catalogId) { live ->
            try {
                block(live)
            } finally {
                flushStorage(catalogId, live.storage)
            }
        }
    }

    private suspend fun openSession(catalogId: String): Live {
        val document = load(catalogId)
        val source = db.plugins().source(catalogId)
        val facts = facts(document, source?.activeOrigin.orEmpty())
        val storage = sharedStorage(catalogId)
        PluginSessionCancel.begin(catalogId)
        val host = PluginHost(
            facts,
            storage,
            wire,
            challenges,
            cookies = PluginCookieJars.of(catalogId),
            cancelled = { PluginSessionCancel.isCancelled(catalogId) },
            sourceKey = catalogId,
            browser = browser,
        ).also { it.authToken = storage.get(AUTH_TOKEN_KEY).orEmpty() }
        val runtime = runtimeOf(host)
        try {
            runtime.install(document.code, INIT_TIMEOUT)
            when (runtime.call("init", "{}", INIT_TIMEOUT)) {
                is PluginCall.Missing -> Unit
                is PluginCall.Value -> Unit
            }
        } catch (error: Exception) {
            runtime.close()
            host.takeChallenge()?.let { throw PluginChallengeBlocked(it) }
            throw error
        }
        host.takeChallenge()?.let { seen ->
            runtime.close()
            throw PluginChallengeBlocked(seen)
        }
        return Live(runtime, facts, storage, host)
    }

    private suspend fun sharedStorage(catalogId: String): MemoryPluginStorage {
        memories[catalogId]?.let { return it }
        return storageGate.withLock {
            memories[catalogId]?.let { return@withLock it }
            val created = MemoryPluginStorage()
            created.replace(db.plugins().storageAll(catalogId).associate { it.key to it.value })
            memories[catalogId] = created
            created
        }
    }

    private suspend fun flushStorage(catalogId: String, storage: MemoryPluginStorage) {
        storage.drain().forEach { (key, value) ->
            if (value.isNullOrEmpty()) {
                db.plugins().deleteStorageKey(catalogId, key)
            } else {
                db.plugins().upsertStorage(PluginStorageEntity(catalogId, key, value))
            }
        }
    }

    /**
     * Abort in-flight script/HTTP for this source. Next [withSession] starts a new epoch.
     * Call when leaving the source page or switching catalogs so a slow source cannot keep the slot.
     */
    fun cancelInFlight(catalogId: String) {
        PluginSessionCancel.cancel(catalogId)
    }

    private suspend fun closeSession(catalogId: String) {
        PluginSessionCancel.cancel(catalogId)
        lanes.close(catalogId)
        methods.forgetAll(catalogId)
        PluginCookieJars.forgetMemory(catalogId)
        PluginSessionCancel.drop(catalogId)
        val storage = memories.remove(catalogId) ?: return
        flushStorage(catalogId, storage)
    }

    private fun load(catalogId: String): PluginDocument {
        val file = File(root, "$catalogId/pack.json")
        if (!file.isFile) throw PluginInputException("这份插件已经不在了。")
        return PluginPackageParser.parse(file.readText())
    }

    private fun facts(document: PluginDocument, active: String): PluginFacts {
        return PluginFacts(
            id = document.id,
            version = document.version,
            origins = document.origins,
            mediaOrigins = document.mediaOrigins,
            publishOrigins = document.publishOrigins,
        ).also { facts ->
            if (active.isNotBlank()) {
                facts.baseUrl = active
                facts.extraOrigins += active
            }
        }
    }

    suspend fun fetchPackage(url: String): PluginDocument = PluginPackageParser.parse(fetchText(url))

    suspend fun fetchBody(url: String): String = fetchText(url)

    private suspend fun fetchText(url: String): String {
        if (!url.startsWith("https://")) throw PluginInputException("更新地址只接受 HTTPS。")
        if (CmsUrls.blockedHost(CmsUrls.host(url))) throw PluginInputException("不能访问内网或本机地址。")
        var current = url
        repeat(com.holyvideo.app.cms.SubscriptionFetcher.MAX_HOPS) {
            if (!current.startsWith("https://")) throw PluginInputException("更新地址只接受 HTTPS。")
            if (CmsUrls.blockedHost(CmsUrls.host(current))) throw PluginInputException("不能访问内网或本机地址。")
            val response = wire.exchange(
                PluginHttpRequest(current, "GET", emptyMap(), ByteArray(0), PluginHost.DEFAULT_TIMEOUT),
            )
            if (response.status in 300..399) {
                val location = response.headers.entries
                    .firstOrNull { it.key.equals("location", true) }
                    ?.value
                    .orEmpty()
                    .trim()
                if (location.isBlank()) throw PluginInputException("重定向没有目标地址。")
                val next = com.holyvideo.app.cms.SubscriptionFetcher.resolve(current, location)
                if (!next.startsWith("https://")) throw PluginInputException("重定向到了非 HTTPS 地址。")
                if (CmsUrls.blockedHost(CmsUrls.host(next))) throw PluginInputException("不能访问内网或本机地址。")
                current = next
                return@repeat
            }
            if (!response.ok) throw PluginInputException("更新请求失败（${response.status}）。")
            return response.body.toString(Charsets.UTF_8)
        }
        throw PluginInputException("重定向次数太多。")
    }

    private fun split(raw: String): List<String> = pluginSplitLines(raw)

    private fun jsonQuote(text: String): String = pluginJsonQuote(text)

    private class Live(
        val runtime: PluginRuntime,
        val facts: PluginFacts,
        val storage: MemoryPluginStorage,
        val host: PluginHost,
    ) : AutoCloseable {
        override fun close() = runtime.close()
    }

    companion object {
        private const val AUTH_TOKEN_KEY = "__hv.session.token"
        private const val SCRIPT_THREADS = 4
        private val scriptDispatchers: List<CoroutineDispatcher> = List(SCRIPT_THREADS) { index ->
            Executors.newSingleThreadExecutor { runnable ->
                Thread(runnable, "hv-plugin-script-${index + 1}").apply { isDaemon = true }
            }.asCoroutineDispatcher()
        }
        const val PLATFORM = "plugin"
        const val INIT_TIMEOUT = 6_000
        const val CALL_TIMEOUT = 45_000
        const val CHALLENGE_ROUNDS = 1
        const val LISTING_TTL_MS = 10L * 60L * 1000L
        const val DETAIL_TTL_MS = 30L * 60L * 1000L
        const val DETAIL_CAP = 16
        const val AUTHOR_PAGE_SIZE = 100
        const val AUTHOR_PAGES = 10
    }
}



internal fun pluginCacheQuery(raw: String, sort: String, caller: HostBusinessCaller = HostBusinessNative): String {
    if (caller === HostBusinessNative) return pluginCacheQueryLegacy(raw, sort)
    when (val result = caller.call("pluginRepo.cacheQuery", buildJsonObject {
        put("raw", raw)
        put("sort", sort)
    })) {
        is HostBusinessResult.Success -> {
            val mapped = result.strictMap("pluginRepo.cacheQuery") {
                expectStringValue(it, "pluginRepo.cacheQuery")
            }
            if (mapped.isSuccess) return mapped.getOrThrow()
        }
        is HostBusinessResult.Failure -> Unit
        HostBusinessResult.Unavailable -> Unit
    }
    return pluginCacheQueryLegacy(raw, sort)
}

internal fun pluginCacheQueryLegacy(raw: String, sort: String): String {
    val order = sort.trim()
    return if (order.isEmpty()) raw else raw + "\u001f" + order
}

internal fun pluginCacheVod(vodId: String, stream: String, caller: HostBusinessCaller = HostBusinessNative): String {
    if (caller === HostBusinessNative) return pluginCacheVodLegacy(vodId, stream)
    when (val result = caller.call("pluginRepo.cacheVod", buildJsonObject {
        put("vodId", vodId)
        put("stream", stream)
    })) {
        is HostBusinessResult.Success -> {
            val mapped = result.strictMap("pluginRepo.cacheVod") {
                expectStringValue(it, "pluginRepo.cacheVod")
            }
            if (mapped.isSuccess) return mapped.getOrThrow()
        }
        is HostBusinessResult.Failure -> Unit
        HostBusinessResult.Unavailable -> Unit
    }
    return pluginCacheVodLegacy(vodId, stream)
}

internal fun pluginCacheVodLegacy(vodId: String, stream: String): String {
    return if (stream == PluginRoutes.POST) "post:$vodId" else vodId
}

internal fun pluginJsonQuote(text: String, caller: HostBusinessCaller = HostBusinessNative): String {
    if (caller === HostBusinessNative) return pluginJsonQuoteLegacy(text)
    when (val result = caller.call("pluginRepo.jsonQuote", buildJsonObject {
        put("text", text)
    })) {
        is HostBusinessResult.Success -> {
            val mapped = result.strictMap("pluginRepo.jsonQuote") { data ->
                val value = expectStringValue(data, "pluginRepo.jsonQuote")
                if (value.length < 2 || value.first() != '"' || value.last() != '"') {
                    invalidShape("pluginRepo.jsonQuote 格式错误")
                }
                value
            }
            if (mapped.isSuccess) return mapped.getOrThrow()
        }
        is HostBusinessResult.Failure -> Unit
        HostBusinessResult.Unavailable -> Unit
    }
    return pluginJsonQuoteLegacy(text)
}

internal fun pluginJsonQuoteLegacy(text: String): String {
    val out = StringBuilder(text.length + 2)
    out.append('"')
    text.forEach { char ->
        when (char) {
            '\\' -> out.append("\\\\")
            '"' -> out.append("\\\"")
            '\n' -> out.append("\\n")
            '\r' -> out.append("\\r")
            '\t' -> out.append("\\t")
            '\b' -> out.append("\\b")
            '\u000C' -> out.append("\\f")
            else -> if (char.code < 0x20) {
                out.append("\\u%04x".format(char.code))
            } else {
                out.append(char)
            }
        }
    }
    out.append('"')
    return out.toString()
}

internal fun pluginSplitLines(raw: String, caller: HostBusinessCaller = HostBusinessNative): List<String> {
    if (caller === HostBusinessNative) return pluginSplitLinesLegacy(raw)
    when (val result = caller.call("pluginRepo.splitLines", buildJsonObject {
        put("raw", raw)
    })) {
        is HostBusinessResult.Success -> {
            val mapped = result.strictMap("pluginRepo.splitLines") { data ->
                expectStringList(data, "pluginRepo.splitLines")
            }
            if (mapped.isSuccess) return mapped.getOrThrow()
        }
        is HostBusinessResult.Failure -> Unit
        HostBusinessResult.Unavailable -> Unit
    }
    return pluginSplitLinesLegacy(raw)
}

internal fun pluginSplitLinesLegacy(raw: String): List<String> =
    raw.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()

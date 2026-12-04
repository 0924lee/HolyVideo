package com.holyvideo.app.plugin

import android.content.Context
import com.holyvideo.app.cms.CmsAuthorCopy
import com.holyvideo.app.cms.CmsAuthorDirectory
import com.holyvideo.app.cms.CmsAuthorRef
import com.holyvideo.app.cms.CmsCategory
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal fun acceptedPlaybackUrl(url: String): String {
    if (url.isBlank()) throw PluginInputException("没有可播地址。")
    if (!url.startsWith("https://")) throw PluginInputException("播放地址只接受 HTTPS。")
    if (CmsUrls.blockedHost(CmsUrls.host(url))) throw PluginInputException("播放地址不能指向内网或本机。")
    return url
}

class PluginRepository(
    context: Context,
    private val db: HolyVideoDatabase,
    private val wire: PluginWire = RustlsPluginWire(),
    private val runtimeOf: (PluginHost) -> PluginRuntime = { host -> QuickJsRuntime(host) },
) {
    private val root = File(context.applicationContext.filesDir, "plugin-packages")
    private val sessions = ConcurrentHashMap<String, Live>()
    private val locks = ConcurrentHashMap<String, Mutex>()

    suspend fun summaries(): Map<String, String> {
        return db.plugins().sources().associate { it.catalogId to it.capabilities }
    }

    suspend fun installedIds(): Set<String> = db.plugins().sources().map { it.manifestId }.toSet()

    suspend fun probe(document: PluginDocument): String = withContext(scriptDispatcher) {
        val facts = facts(document, "")
        val host = PluginHost(facts, MemoryPluginStorage(), wire)
        val runtime = runtimeOf(host)
        try {
            runtime.install(document.code, INIT_TIMEOUT)
            when (runtime.call("init", "{}", INIT_TIMEOUT)) {
                is PluginCall.Missing -> "可以安装。"
                is PluginCall.Value -> "可以安装。"
            }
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
            if (existing == null) added += 1 else updated += 1
        }
        if (newcomers.isNotEmpty()) db.writeListOrder(CatalogListOrder.dense(db.catalogs().all(), newcomers))
        return@withContext "已安装 $added 个插件，更新 $updated 个。"
    }

    suspend fun categories(catalogId: String, force: Boolean): List<CmsCategory> = withContext(Dispatchers.IO) {
        if (force) closeSession(catalogId)
        PluginPages.categories(load(catalogId))
    }

    suspend fun browse(catalogId: String, typeId: String?, page: Int, force: Boolean): CmsPage = withContext(Dispatchers.IO) {
        val safePage = page.coerceAtLeast(1)
        if (typeId.isNullOrBlank()) {
            return@withContext callPage(catalogId, "home", "home", "", safePage, force) { pageNumber ->
                """{"page":$pageNumber,"size":20}"""
            }
        }
        val plan = PluginRoutes.plan(typeId)
        val channel = load(catalogId).channel(plan.channelId)
        val route = channel?.route?.ifBlank { plan.channelId } ?: plan.channelId
        val listed = callPage(catalogId, plan.cacheKind, plan.method, plan.cacheQuery, safePage, force) { pageNumber ->
            PluginRoutes.args(plan.post, route, plan.sort, pageNumber, ::jsonQuote)
        }
        return@withContext if (plan.post) {
            listed.copy(items = listed.items.map { it.copy(stream = PluginRoutes.POST) })
        } else {
            listed
        }
    }

    suspend fun search(catalogId: String, word: String, page: Int): CmsPage = withContext(Dispatchers.IO) {
        val query = word.trim()
        if (query.isEmpty()) throw PluginInputException("空的搜索词不会发出请求。")
        val quoted = jsonQuote(query)
        return@withContext callPage(catalogId, "search", "search", query, page.coerceAtLeast(1), force = false) { pageNumber ->
            """{"q":$quoted,"page":$pageNumber,"size":20,"kind":""}"""
        }
    }

    suspend fun detail(catalogId: String, vodId: String, stream: String = ""): CmsDetail = withContext(Dispatchers.IO) {
        val cacheId = cacheVod(vodId, stream)
        val cached = db.plugins().detail(catalogId, cacheId)
        val payload = if (cached != null && System.currentTimeMillis() - cached.fetchedAt < DETAIL_TTL_MS) {
            cached.payload
        } else {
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
            if (order.size > DETAIL_CAP) {
                order.take(order.size - DETAIL_CAP).forEach { id -> db.plugins().deleteDetail(catalogId, id) }
            }
            fresh
        }
        val parsed = PluginPages.detail(payload, vodId)
        val played = if (stream == PluginRoutes.POST) postPlayback(catalogId, vodId, payload, parsed) else parsed
        return@withContext presentDetail(catalogId, played, stream)
    }

    suspend fun tags(catalogId: String): List<String> {
        return when (val call = invoke(catalogId, "tags", "{}")) {
            is PluginCall.Missing -> emptyList()
            is PluginCall.Value -> PluginPages.tags(call.json)
        }
    }

    suspend fun document(catalogId: String): PluginDocument = withContext(Dispatchers.IO) {
        load(catalogId)
    }

    suspend fun hotTags(catalogId: String): List<String> = withContext(Dispatchers.IO) {
        val payload = optionalRaw(catalogId, "hotTags", "{}")
        val parsed = if (payload == null) emptyList() else PluginPages.tags(payload)
        if (parsed.isNotEmpty()) parsed else tags(catalogId)
    }

    suspend fun tagVideos(catalogId: String, tag: String, page: Int): CmsPage = withContext(Dispatchers.IO) {
        val safe = page.coerceAtLeast(1)
        val quoted = jsonQuote(tag.trim())
        val payload = optionalRaw(catalogId, "tagVideos", """{"tag":$quoted,"page":$safe,"size":20}""")
        if (payload == null) return@withContext search(catalogId, tag, safe)
        finishPage(catalogId, "tag", safe, PluginPages.page(payload, safe))
    }

    suspend fun topics(catalogId: String, page: Int): CmsPage? = withContext(Dispatchers.IO) {
        val safe = page.coerceAtLeast(1)
        val args = """{"page":$safe,"size":20}"""
        val parsed = PluginHostCompat.firstValue(
            PluginHostCompat.topicList,
            { PluginPages.page(it, safe, albums = true) },
            { it.items.isNotEmpty() },
        ) { method ->
            invoke(catalogId, method, args)
        } ?: return@withContext null
        finishPage(catalogId, "topics", safe, parsed)
    }

    suspend fun topicVideos(catalogId: String, topic: String, page: Int): CmsPage = withContext(Dispatchers.IO) {
        val safe = page.coerceAtLeast(1)
        val (id, slug) = com.holyvideo.app.cms.CmsTopicRef.unpack(topic)
        val args = """{"topic":${jsonQuote(id)},"slug":${jsonQuote(slug)},"page":$safe,"size":20}"""
        val parsed = PluginHostCompat.firstValue(
            PluginHostCompat.topicDetail,
            { PluginPages.page(it, safe, albums = true) },
            { it.items.isNotEmpty() },
        ) { method ->
            invoke(catalogId, method, args)
        } ?: return@withContext CmsPage(emptyList(), safe, 0, 0)
        finishPage(catalogId, "topic", safe, parsed)
    }

    suspend fun authors(catalogId: String, page: Int): CmsPage? = withContext(Dispatchers.IO) {
        val safe = page.coerceAtLeast(1)
        val args = """{"page":$safe,"size":20}"""
        val parsed = PluginHostCompat.firstValue(
            PluginHostCompat.authors,
            { PluginPages.page(it, safe) },
            { it.items.isNotEmpty() },
        ) { method ->
            invoke(catalogId, method, args)
        } ?: return@withContext null
        finishPage(catalogId, "authors", safe, parsed)
    }

    /**
     * Page one is emitted before any later page is requested.
     * Later pages stay sequential: the script runtime is one thread and the
     * catalog session is mutex-locked, so overlapping calls are not safe.
     * A failed later page ends the flow and leaves the pages already emitted.
     */
    fun authorDirectoryFlow(catalogId: String): Flow<CmsAuthorDirectory> = flow {
        collectAuthorDirectory(catalogId)
    }

    suspend fun authorDirectory(catalogId: String): CmsAuthorDirectory {
        var last = CmsAuthorDirectory(missing = true)
        authorDirectoryFlow(catalogId).collect { last = it }
        return last
    }

    private suspend fun FlowCollector<CmsAuthorDirectory>.collectAuthorDirectory(catalogId: String) {
        var legacyWorks: CmsPage? = null
        val hit = withContext(Dispatchers.IO) {
            PluginHostCompat.firstHit(
                PluginHostCompat.authors,
                { payload ->
                    val directory = PluginPages.authorDirectory(payload)
                    if (directory.people.isEmpty() && legacyWorks == null) {
                        legacyWorks = PluginPages.works(payload, 1).takeIf(CmsHomePlan::videoList)
                    }
                    directory
                },
                { it.people.isNotEmpty() },
            ) { method ->
                invoke(catalogId, method, authorPageArgs(1))
            }
        }
        if (hit == null) {
            emit(CmsAuthorDirectory(missing = true))
            return
        }
        val (method, first) = hit
        if (first.people.isEmpty()) {
            val works = legacyWorks
            val directory = if (works == null) {
                first
            } else {
                val videos = withContext(Dispatchers.IO) { finishPage(catalogId, "authors", 1, works).items }
                first.copy(videos = videos)
            }
            emit(presentAuthors(catalogId, directory, pending = false))
            return
        }
        val limit = first.pages.coerceAtMost(AUTHOR_PAGES)
        val more = limit > 1
        emit(presentAuthors(catalogId, first, pending = more))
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
            emit(presentAuthors(catalogId, current, pending = open))
        }
        if (open) emit(presentAuthors(catalogId, current, pending = false))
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

    suspend fun tagDirectory(catalogId: String): CmsTagDirectory = withContext(Dispatchers.IO) {
        val full = PluginHostCompat.firstValue(
            PluginHostCompat.tags, PluginPages::tagDirectory, { it.groups.isNotEmpty() },
        ) { method ->
            invoke(catalogId, method, "{}")
        } ?: CmsTagDirectory(missing = true)
        if (full.names().isNotEmpty()) return@withContext full.copy(missing = false)
        val hot = PluginHostCompat.firstValue(
            PluginHostCompat.hotTags, PluginPages::tagDirectory, { it.groups.isNotEmpty() },
        ) { method ->
            invoke(catalogId, method, "{}")
        } ?: CmsTagDirectory()
        CmsTagDirectory.mergeHot(full, hot)
    }

    suspend fun authorVideos(catalogId: String, author: String, page: Int): CmsPage = withContext(Dispatchers.IO) {
        val safe = page.coerceAtLeast(1)
        val (sourceId, name) = CmsAuthorRef.unpack(author)
        if (sourceId.isNotBlank()) {
            val byId = optionalRaw(catalogId, "userVideos", """{"id":${PluginPages.idLiteral(sourceId, ::jsonQuote)},"page":$safe,"size":20}""")
            if (byId != null) return@withContext finishPage(catalogId, "authorVideos", safe, PluginPages.works(byId, safe))
        }
        val key = jsonQuote(name)
        val args = """{"author":$key,"username":$key,"page":$safe,"size":20}"""
        val payload = optionalRaw(catalogId, "authorVideos", args) ?: return@withContext search(catalogId, name, safe)
        finishPage(catalogId, "authorVideos", safe, PluginPages.works(payload, safe))
    }

    suspend fun rankings(catalogId: String, page: Int): CmsPage? = withContext(Dispatchers.IO) {
        val safe = page.coerceAtLeast(1)
        val parsed = PluginHostCompat.firstRank(
            PluginHostCompat.rank,
            PluginHostCompat.rankKinds,
            { PluginPages.works(it, safe) },
            { it.items.isNotEmpty() },
        ) { method, kind ->
            invoke(catalogId, method, """{"kind":"$kind","page":$safe,"size":20}""")
        } ?: return@withContext null
        finishPage(catalogId, "ranking", safe, parsed)
    }

    suspend fun related(catalogId: String, vodId: String): List<com.holyvideo.app.cms.CmsItem> {
        val quoted = jsonQuote(vodId)
        val items = when (val call = invoke(catalogId, "related", """{"id":$quoted}""")) {
            is PluginCall.Missing -> emptyList()
            is PluginCall.Value -> PluginPages.related(call.json)
        }
        return PluginPages.withCovers(items, coverOrigin(catalogId))
    }

    suspend fun resolvePlayback(catalogId: String, vodId: String, episode: String, stream: String = ""): String {
        if (stream == PluginRoutes.POST) {
            val origin = coverOrigin(catalogId)
            val playback = when (val call = invoke(catalogId, "postPlayback", PluginPages.idArgs(vodId, ::jsonQuote))) {
                is PluginCall.Missing -> ""
                is PluginCall.Value -> call.json
            }
            val picked = PluginPages.segments(playback).let { segments ->
                segments.firstOrNull { it.token == episode.trim() } ?: segments.singleOrNull()
            }
            val fromPlayback = picked?.url?.takeIf { it.isNotBlank() } ?: PluginPages.playbackUrl(playback)
            val resolved = PluginCover.absolute(fromPlayback, origin).ifBlank {
                val post = when (val call = invoke(catalogId, "post", PluginPages.idArgs(vodId, ::jsonQuote))) {
                    is PluginCall.Missing -> ""
                    is PluginCall.Value -> call.json
                }
                PluginCover.absolute(PluginPages.playbackUrl(post), origin)
            }
            return acceptedPlaybackUrl(resolved)
        }
        val quotedId = jsonQuote(vodId)
        val quotedEpisode = jsonQuote(episode)
        val args = """{"id":$quotedId,"ep":$quotedEpisode}"""
        val payload = callRaw(catalogId, "playback", args, "这个插件不能取播放地址。")
        return acceptedPlaybackUrl(PluginPages.playbackUrl(payload))
    }

    suspend fun originTargets(catalogId: String): List<String> = withContext(Dispatchers.IO) {
        load(catalogId).origins.filter { PluginCover.allowed(it) }
    }

    suspend fun activeOrigin(catalogId: String): String = withContext(Dispatchers.IO) {
        db.plugins().source(catalogId)?.activeOrigin.orEmpty()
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
        val key = PluginCover.cacheKey(catalogId, url, PluginCover.generation(spec))
        PluginCoverFlight.share(key) {
            PluginCoverPull.bytes(url, spec)
        }
    }

    suspend fun delete(catalogId: String) {
        closeSession(catalogId)
        db.plugins().deleteSource(catalogId)
        db.plugins().deleteStorage(catalogId)
        db.plugins().deleteListings(catalogId)
        db.plugins().deleteDetails(catalogId)
        File(root, catalogId).deleteRecursively()
    }

    private suspend fun callPage(
        catalogId: String,
        kind: String,
        method: String,
        query: String,
        page: Int,
        force: Boolean,
        args: (Int) -> String,
    ): CmsPage {
        val cached = db.plugins().listing(catalogId, kind, query, page)
        if (!force && cached != null && System.currentTimeMillis() - cached.fetchedAt < LISTING_TTL_MS) {
            return finishPage(catalogId, kind, page, PluginPages.page(cached.payload, page))
        }
        val missing = when (method) {
            "home" -> "这个插件没有首页。"
            "search" -> "这个插件不能搜索。"
            else -> "这个插件没有这个分类。"
        }
        val payload = callRaw(catalogId, method, args(page), missing)
        db.plugins().upsertListing(
            PluginListingCacheEntity(catalogId, kind, query, page, payload, System.currentTimeMillis()),
        )
        return finishPage(catalogId, kind, page, PluginPages.page(payload, page))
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
            val pic = ready.items.firstOrNull()?.pic.orEmpty()
            if (PluginCover.allowed(pic)) {
                val catalog = db.catalogs().get(catalogId)
                if (catalog != null && catalog.coverUrl.isBlank()) {
                    db.catalogs().upsert(catalog.copy(coverUrl = pic))
                }
            }
        }
        return ready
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

    private fun cacheVod(vodId: String, stream: String): String {
        return if (stream == PluginRoutes.POST) "post:$vodId" else vodId
    }

    private suspend fun invoke(catalogId: String, method: String, args: String): PluginCall {
        return withSession(catalogId) { live ->
            live.runtime.call(method, args, CALL_TIMEOUT)
        }
    }

    private suspend fun <T> withSession(catalogId: String, block: suspend (Live) -> T): T {
        return withContext(scriptDispatcher) {
            val mutex = locks.getOrPut(catalogId) { Mutex() }
            mutex.withLock {
                val live = sessions[catalogId] ?: openSession(catalogId).also { sessions[catalogId] = it }
                try {
                    block(live)
                } finally {
                    flushStorage(catalogId, live.storage)
                }
            }
        }
    }

    private suspend fun openSession(catalogId: String): Live {
        val document = load(catalogId)
        val source = db.plugins().source(catalogId)
        val facts = facts(document, source?.activeOrigin.orEmpty())
        val storage = MemoryPluginStorage()
        storage.replace(db.plugins().storageAll(catalogId).associate { it.key to it.value })
        val host = PluginHost(facts, storage, wire)
        val runtime = runtimeOf(host)
        try {
            runtime.install(document.code, INIT_TIMEOUT)
            when (runtime.call("init", "{}", INIT_TIMEOUT)) {
                is PluginCall.Missing -> Unit
                is PluginCall.Value -> Unit
            }
        } catch (error: Exception) {
            runtime.close()
            throw error
        }
        return Live(runtime, facts, storage)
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

    private suspend fun closeSession(catalogId: String) {
        withContext(scriptDispatcher) {
            val mutex = locks.getOrPut(catalogId) { Mutex() }
            mutex.withLock {
                val live = sessions.remove(catalogId) ?: return@withLock
                flushStorage(catalogId, live.storage)
                live.runtime.close()
            }
        }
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

    private suspend fun fetchText(url: String): String {
        if (!url.startsWith("https://")) throw PluginInputException("更新地址只接受 HTTPS。")
        if (CmsUrls.blockedHost(CmsUrls.host(url))) throw PluginInputException("不能访问内网或本机地址。")
        val response = wire.exchange(PluginHttpRequest(url, "GET", emptyMap(), ByteArray(0), PluginHost.DEFAULT_TIMEOUT))
        if (!response.ok) throw PluginInputException("更新请求失败（${response.status}）。")
        return response.body.toString(Charsets.UTF_8)
    }

    private fun split(raw: String): List<String> = raw.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()

    private fun jsonQuote(text: String): String {
        val out = StringBuilder(text.length + 2)
        out.append('"')
        text.forEach { char ->
            when (char) {
                '\\' -> out.append("\\\\")
                '"' -> out.append("\\\"")
                '\n' -> out.append("\\n")
                '\r' -> out.append("\\r")
                else -> out.append(char)
            }
        }
        out.append('"')
        return out.toString()
    }

    private class Live(val runtime: PluginRuntime, val facts: PluginFacts, val storage: MemoryPluginStorage)

    companion object {
        private val scriptDispatcher: CoroutineDispatcher = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "hv-plugin-script").apply { isDaemon = true }
        }.asCoroutineDispatcher()
        const val PLATFORM = "plugin"
        const val INIT_TIMEOUT = 6_000
        const val CALL_TIMEOUT = 12_000
        const val LISTING_TTL_MS = 10L * 60L * 1000L
        const val DETAIL_TTL_MS = 30L * 60L * 1000L
        const val DETAIL_CAP = 16
        const val AUTHOR_PAGE_SIZE = 100
        const val AUTHOR_PAGES = 10
    }
}


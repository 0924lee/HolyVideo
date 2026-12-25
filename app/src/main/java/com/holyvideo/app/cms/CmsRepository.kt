package com.holyvideo.app.cms

import androidx.room.withTransaction
import com.holyvideo.app.business.HostBusinessNative
import com.holyvideo.app.business.HostBusinessResult
import com.holyvideo.app.business.expectBooleanValue
import com.holyvideo.app.business.expectJsonArray
import com.holyvideo.app.business.expectJsonObject
import com.holyvideo.app.business.expectStringList
import com.holyvideo.app.business.expectStringValue
import com.holyvideo.app.business.invalidShape
import com.holyvideo.app.business.objString
import com.holyvideo.app.business.requiredField
import com.holyvideo.app.business.strictMap
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import com.holyvideo.app.data.CatalogEntity
import com.holyvideo.app.data.CatalogListOrder
import com.holyvideo.app.data.CmsCategoryEntity
import com.holyvideo.app.data.writeListOrder
import com.holyvideo.app.data.CmsDetailCacheEntity
import com.holyvideo.app.data.CmsListingCacheEntity
import com.holyvideo.app.data.CmsSourceEntity
import com.holyvideo.app.data.HolyVideoDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.UUID
import com.holyvideo.app.business.HostBusinessCaller

class CmsRepository(
    private val db: HolyVideoDatabase,
    private val transport: CmsTransport = OkHttpCmsTransport(),
    private val lists: SubscriptionWire = OkHttpSubscriptionWire(),
) {
    private val client = MacCmsClient(transport)
    private val covers = Semaphore(2)
    private val detailFlights = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.CompletableDeferred<CmsDetail>>()
    private val warm = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)

    suspend fun fetchList(raw: String): String = withContext(Dispatchers.IO) {
        SubscriptionFetcher.fetch(raw, lists)
    }

    suspend fun importSites(sites: List<SubscriptionSite>): String = withContext(Dispatchers.IO) {
        if (sites.isEmpty()) return@withContext "没有勾选站点。"
        val existingCatalogs = db.catalogs().all()
        val seeds = existingCatalogs.filter { it.sourcePlatform == CmsPlayRoute.PLATFORM }.map {
            CmsCardSeed(it.id, it.sourceAccounts.trim(), it.name, it.customName)
        }
        val writes = CmsImportPlan.plan(seeds, sites, existingCatalogs.map { it.id }.toSet())
        val batch = UUID.randomUUID().toString()
        val gate = Semaphore(4)
        val enriched = coroutineScope {
            writes.map { write ->
                async {
                    gate.withPermit {
                        val categories = runCatching { client.categories(write.site.api) }.getOrDefault(emptyList())
                        Triple(write, categories, "")
                    }
                }
            }.awaitAll()
        }
        val now = System.currentTimeMillis()
        val newcomers = mutableListOf<String>()
        db.withTransaction {
            enriched.forEach { (write, categories, cover) ->
                val id = write.catalogId()
                val previous = db.catalogs().get(id)
                val name = when (write) {
                    is CmsWrite.Insert -> write.site.name
                    is CmsWrite.Update -> if (write.keepName) write.previousName else write.site.name
                }
                if (previous == null) newcomers += id
                db.catalogs().upsert(
                    CatalogEntity(
                        id = id,
                        name = name,
                        sourceKind = "imported",
                        fileName = write.site.host,
                        storedPath = previous?.storedPath.orEmpty(),
                        importedAt = previous?.importedAt ?: now,
                        clipCount = 0,
                        playableCount = 0,
                        customName = previous?.customName.orEmpty(),
                        sourcePlatform = CmsPlayRoute.PLATFORM,
                        sourceAccounts = write.site.api,
                        refreshedAt = if (categories.isNotEmpty()) now else previous?.refreshedAt ?: 0L,
                        listOrder = previous?.listOrder ?: 0,
                        coverUrl = cover.ifBlank { previous?.coverUrl.orEmpty() },
                    ),
                )
                db.cms().upsertSource(
                    CmsSourceEntity(
                        catalogId = id,
                        apiUrl = write.site.api,
                        host = write.site.host,
                        probeStatus = "",
                        probedAt = 0L,
                        batchId = batch,
                    ),
                )
                if (categories.isNotEmpty()) storeCategories(id, categories, now)
            }
            if (newcomers.isNotEmpty()) db.writeListOrder(CatalogListOrder.dense(db.catalogs().all(), newcomers))
        }
        val added = writes.count { it is CmsWrite.Insert }
        val updated = writes.size - added
        "已导入 $added 个订阅，更新 $updated 个。资源来自你导入的站点。"
    }

    suspend fun probe(
        apis: List<String>,
        onEach: (CmsProbeResult) -> Unit = {},
    ): List<CmsProbeResult> = CmsProbe.run(apis, transport, onEach)

    suspend fun ensureCover(catalogId: String): String = withContext(Dispatchers.IO) {
        covers.withPermit {
            val catalog = db.catalogs().get(catalogId) ?: return@withPermit ""
            if (catalog.sourcePlatform != CmsPlayRoute.PLATFORM || catalog.coverUrl.isNotBlank()) return@withPermit catalog.coverUrl
            val source = db.cms().source(catalogId) ?: return@withPermit ""
            val cover = runCatching {
                client.browse(source.apiUrl, null, 1).items.firstOrNull()?.pic.orEmpty()
            }.getOrDefault("")
            if (cover.isNotBlank()) {
                val fresh = db.catalogs().get(catalogId)
                if (fresh != null && fresh.coverUrl.isBlank()) db.catalogs().upsert(fresh.copy(coverUrl = cover))
            }
            cover
        }
    }

    suspend fun refreshCategories(catalogId: String): String = withContext(Dispatchers.IO) {
        val source = db.cms().source(catalogId) ?: return@withContext "这份订阅已经不在了。"
        val categories = client.categories(source.apiUrl)
        val now = System.currentTimeMillis()
        db.withTransaction {
            storeCategories(catalogId, categories, now)
            val catalog = db.catalogs().get(catalogId)
            if (catalog != null) db.catalogs().upsert(catalog.copy(refreshedAt = now))
        }
        if (categories.isEmpty()) "没有读到分类。" else "已刷新 ${categories.size} 个分类。"
    }

    suspend fun categoryCounts(): Map<String, Int> = withContext(Dispatchers.IO) {
        db.cms().categoryCounts().associate { it.catalogId to it.n }
    }

    fun categoriesFlow(catalogId: String, force: Boolean): Flow<List<CmsCategory>> = flow {
        val cached = if (force) null else withContext(Dispatchers.IO) { freshCategories(catalogId) }
        CmsCacheFirst.updates(cached) { refreshCategoriesNow(catalogId) }.collect { emit(it) }
    }

    suspend fun categories(catalogId: String, force: Boolean): List<CmsCategory> = categoriesFlow(catalogId, force).first()

    fun browseFlow(catalogId: String, typeId: String?, page: Int, force: Boolean): Flow<CmsPage> {
        val plan = cmsBrowsePlanData(typeId, page)
        return loadPageFlow(catalogId, plan.kind, plan.query, page, force, plan.params)
    }

    suspend fun browse(catalogId: String, typeId: String?, page: Int, force: Boolean): CmsPage {
        return browseFlow(catalogId, typeId, page, force).first()
    }

    fun searchFlow(catalogId: String, word: String, page: Int, force: Boolean = false): Flow<CmsPage> {
        val plan = cmsSearchPlanData(word, page)
        return loadPageFlow(
            catalogId,
            "search",
            plan.word,
            page,
            force,
            plan.params,
        )
    }

    suspend fun search(catalogId: String, word: String, page: Int): CmsPage = searchFlow(catalogId, word, page).first()

    fun detailFlow(catalogId: String, vodId: String, force: Boolean = false): Flow<CmsDetail> = flow {
        val cached = if (force) null else withContext(Dispatchers.IO) { freshDetail(catalogId, vodId) }
        CmsCacheFirst.updates(cached) { loadDetail(catalogId, vodId) }.collect { emit(it) }
    }

    suspend fun detail(catalogId: String, vodId: String): CmsDetail = detailFlow(catalogId, vodId).first()

    fun prefetchDetail(catalogId: String, vodId: String) {
        warm.launch {
            runCatching { warmDetail(catalogId, vodId) }
        }
    }

    /** 可见预取与按下预热共用：已有未过期缓存则跳过，否则走 detailFlights 合并。 */
    suspend fun warmDetail(catalogId: String, vodId: String) {
        withContext(Dispatchers.IO) {
            if (freshDetail(catalogId, vodId) != null) return@withContext
            loadDetail(catalogId, vodId)
        }
    }

    suspend fun delete(catalogId: String) {
        db.cms().deleteSource(catalogId)
        db.cms().deleteCategories(catalogId)
        db.cms().deleteListings(catalogId)
        db.cms().deleteDetails(catalogId)
    }

    private fun loadPageFlow(
        catalogId: String,
        kind: String,
        query: String,
        page: Int,
        force: Boolean,
        params: Map<String, String>,
    ): Flow<CmsPage> = flow {
        val cached = if (force) null else withContext(Dispatchers.IO) { freshListing(catalogId, kind, query, page) }
        CmsCacheFirst.updates(cached) { fetchListing(catalogId, kind, query, page, params) }.collect { emit(it) }
    }

    private suspend fun freshCategories(catalogId: String): List<CmsCategory>? {
        val cached = db.cms().categories(catalogId)
        val fresh = cached.firstOrNull()?.fetchedAt ?: 0L
        if (!CmsCachePolicy.isFresh(System.currentTimeMillis(), fresh, CATEGORY_TTL_MS, cached.isNotEmpty())) return null
        return cached.map { CmsCategory(it.typeId, it.typeName) }
    }

    private suspend fun refreshCategoriesNow(catalogId: String): List<CmsCategory> = withContext(Dispatchers.IO) {
        val source = db.cms().source(catalogId) ?: throw CmsError.Protocol("这份订阅已经不在了。")
        val loaded = client.categories(source.apiUrl)
        db.withTransaction { storeCategories(catalogId, loaded, System.currentTimeMillis()) }
        loaded
    }

    private suspend fun freshDetail(catalogId: String, vodId: String): CmsDetail? {
        val source = db.cms().source(catalogId) ?: return null
        val cached = db.cms().detail(catalogId, vodId) ?: return null
        if (!CmsCachePolicy.isFresh(System.currentTimeMillis(), cached.fetchedAt, DETAIL_TTL_MS, true)) return null
        return MacCmsJson.detail(cached.payload, source.apiUrl, vodId)
    }

    private suspend fun loadDetail(catalogId: String, vodId: String): CmsDetail = withContext(Dispatchers.IO) {
        val source = db.cms().source(catalogId) ?: throw CmsError.Protocol("这份订阅已经不在了。")
        val key = "$catalogId\u0000$vodId"
        lateinit var ready: CmsDetail
        while (true) {
            val mine = kotlinx.coroutines.CompletableDeferred<CmsDetail>()
            val prior = detailFlights.putIfAbsent(key, mine)
            if (prior != null) {
                ready = prior.await()
                break
            }
            try {
                val payload = transport.get(
                    client.endpoint(source.apiUrl, mapOf("ac" to "detail", "ids" to vodId)),
                    10_000,
                )
                val parsed = MacCmsJson.detail(payload, source.apiUrl, vodId)
                db.withTransaction {
                    db.cms().upsertDetail(CmsDetailCacheEntity(catalogId, vodId, payload, System.currentTimeMillis()))
                    val order = db.cms().detailOrder(catalogId)
                    CmsCachePolicy.overflowIds(order, DETAIL_CAP).forEach { id ->
                        db.cms().deleteDetail(catalogId, id)
                    }
                }
                mine.complete(parsed)
                ready = parsed
                break
            } catch (error: Throwable) {
                mine.completeExceptionally(error)
                throw error
            } finally {
                detailFlights.remove(key, mine)
            }
        }
        ready
    }

    private suspend fun freshListing(catalogId: String, kind: String, query: String, page: Int): CmsPage? {
        val source = db.cms().source(catalogId) ?: return null
        val cached = db.cms().listing(catalogId, kind, query, page) ?: return null
        if (!CmsCachePolicy.isFresh(System.currentTimeMillis(), cached.fetchedAt, LISTING_TTL_MS, true)) return null
        return MacCmsJson.page(cached.payload, source.apiUrl)
    }

    private suspend fun fetchListing(
        catalogId: String,
        kind: String,
        query: String,
        page: Int,
        params: Map<String, String>,
    ): CmsPage = withContext(Dispatchers.IO) {
        val source = db.cms().source(catalogId) ?: throw CmsError.Protocol("这份订阅已经不在了。")
        val payload = transport.get(client.endpoint(source.apiUrl, params), 10_000)
        val parsed = MacCmsJson.page(payload, source.apiUrl)
        db.cms().upsertListing(
            CmsListingCacheEntity(catalogId, kind, query, page, payload, System.currentTimeMillis()),
        )
        if (kind == "latest" && page == 1) {
            val cover = parsed.items.firstOrNull()?.pic.orEmpty()
            if (cover.isNotBlank()) {
                val catalog = db.catalogs().get(catalogId)
                if (catalog != null && catalog.coverUrl.isBlank()) {
                    db.catalogs().upsert(catalog.copy(coverUrl = cover))
                }
            }
        }
        parsed
    }

    private suspend fun storeCategories(catalogId: String, categories: List<CmsCategory>, now: Long) {
        db.cms().deleteCategories(catalogId)
        if (categories.isEmpty()) return
        db.cms().upsertCategories(
            categories.mapIndexed { index, category ->
                CmsCategoryEntity(catalogId, category.typeId, category.typeName, index, now)
            },
        )
    }

    companion object {
        const val CATEGORY_TTL_MS = 24L * 60L * 60L * 1000L
        const val LISTING_TTL_MS = 10L * 60L * 1000L
        const val DETAIL_TTL_MS = 30L * 60L * 1000L
        const val DETAIL_CAP = 16
    }
}

private fun CmsWrite.catalogId(): String = when (this) {
    is CmsWrite.Insert -> id
    is CmsWrite.Update -> id
}


internal object CmsCachePolicy {
    fun isFresh(now: Long, fetchedAt: Long, ttl: Long, hasValue: Boolean, caller: HostBusinessCaller = HostBusinessNative): Boolean {
        if (caller === HostBusinessNative) return isFreshLegacy(now, fetchedAt, ttl, hasValue)
        when (val result = caller.call("cmsRepository.isFresh", buildJsonObject {
            put("now", now)
            put("fetchedAt", fetchedAt)
            put("ttl", ttl)
            put("hasValue", hasValue)
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("cmsRepository.isFresh") {
                    expectBooleanValue(it, "cmsRepository.isFresh")
                }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return isFreshLegacy(now, fetchedAt, ttl, hasValue)
    }

    fun isFreshLegacy(now: Long, fetchedAt: Long, ttl: Long, hasValue: Boolean): Boolean =
        hasValue && now - fetchedAt < ttl

    fun overflowIds(ids: List<String>, cap: Int, caller: HostBusinessCaller = HostBusinessNative): List<String> {
        if (caller === HostBusinessNative) return overflowIdsLegacy(ids, cap)
        when (val result = caller.call("cmsRepository.overflowIds", buildJsonObject {
            put("ids", buildJsonArray { ids.forEach { add(JsonPrimitive(it)) } })
            put("cap", cap)
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("cmsRepository.overflowIds") { data ->
                    val out = expectStringList(data, "cmsRepository.overflowIds")
                    val expectedCount = (ids.size - cap.coerceAtLeast(0)).coerceAtLeast(0)
                    if (out.size != expectedCount || out != ids.take(expectedCount)) {
                        invalidShape("cmsRepository.overflowIds 数量不符")
                    }
                    out
                }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return overflowIdsLegacy(ids, cap)
    }

    fun overflowIdsLegacy(ids: List<String>, cap: Int): List<String> {
        val keep = cap.coerceAtLeast(0)
        if (ids.size <= keep) return emptyList()
        return ids.take(ids.size - keep)
    }
}

internal data class CmsPagePlan(
    val kind: String,
    val query: String,
    val params: Map<String, String>,
)

internal data class CmsSearchPlanData(
    val word: String,
    val params: Map<String, String>,
)

private fun parseParams(element: kotlinx.serialization.json.JsonElement, what: String): Map<String, String> {
    val out = linkedMapOf<String, String>()
    expectJsonArray(element, what).forEachIndexed { index, item ->
        val row = expectJsonObject(item, "$what[$index]")
        val rowWhat = "$what[$index]"
        out[objString(row, "name", rowWhat)] = objString(row, "value", rowWhat)
    }
    return out
}

internal fun cmsBrowsePlanData(typeId: String?, page: Int, caller: HostBusinessCaller = HostBusinessNative): CmsPagePlan {
    if (caller === HostBusinessNative) return cmsBrowsePlanLegacy(typeId, page)
    when (val result = caller.call("cmsRepository.browsePlan", buildJsonObject {
        put("typeId", typeId?.let(::JsonPrimitive) ?: JsonNull)
        put("page", page)
    })) {
        is HostBusinessResult.Success -> {
            val mapped = result.strictMap("cmsRepository.browsePlan") { data ->
                val obj = expectJsonObject(data, "cmsRepository.browsePlan")
                val what = "cmsRepository.browsePlan"
                val kind = objString(obj, "kind", what)
                if (kind != "latest" && kind != "type") invalidShape("$what.kind=$kind")
                CmsPagePlan(
                    kind = kind,
                    query = objString(obj, "query", what),
                    params = parseParams(requiredField(obj, "params", what), "$what.params"),
                )
            }
            if (mapped.isSuccess) return mapped.getOrThrow()
        }
        is HostBusinessResult.Failure -> Unit
        HostBusinessResult.Unavailable -> Unit
    }
    return cmsBrowsePlanLegacy(typeId, page)
}

internal fun cmsBrowsePlanLegacy(typeId: String?, page: Int): CmsPagePlan {
    val query = if (typeId.isNullOrBlank()) "" else typeId
    val kind = if (typeId.isNullOrBlank()) "latest" else "type"
    val params = linkedMapOf("ac" to "detail", "pg" to page.coerceAtLeast(1).toString())
    if (query.isNotEmpty()) params["t"] = query
    return CmsPagePlan(kind, query, params)
}

internal fun cmsSearchPlanData(word: String, page: Int, caller: HostBusinessCaller = HostBusinessNative): CmsSearchPlanData {
    if (caller === HostBusinessNative) return cmsSearchPlanLegacy(word, page)
    when (val result = caller.call("cmsRepository.searchPlan", buildJsonObject {
        put("word", word)
        put("page", page)
    })) {
        is HostBusinessResult.Success -> {
            val mapped = result.strictMap("cmsRepository.searchPlan") { data ->
                val obj = expectJsonObject(data, "cmsRepository.searchPlan")
                val what = "cmsRepository.searchPlan"
                val trimmed = objString(obj, "word", what)
                if (trimmed.isBlank()) invalidShape("$what.word 为空")
                CmsSearchPlanData(
                    word = trimmed,
                    params = parseParams(requiredField(obj, "params", what), "$what.params"),
                )
            }
            if (mapped.isSuccess) return mapped.getOrThrow()
        }
        is HostBusinessResult.Failure -> if (result.kind == "cmsProtocol") {
            throw CmsError.Protocol(result.message)
        }
        HostBusinessResult.Unavailable -> Unit
    }
    return cmsSearchPlanLegacy(word, page)
}

internal fun cmsSearchPlanLegacy(word: String, page: Int): CmsSearchPlanData {
    val trimmed = word.trim()
    if (trimmed.isEmpty()) throw CmsError.Protocol("空的搜索词不会发出请求。")
    return CmsSearchPlanData(
        word = trimmed,
        params = linkedMapOf("ac" to "detail", "wd" to trimmed, "pg" to page.coerceAtLeast(1).toString()),
    )
}

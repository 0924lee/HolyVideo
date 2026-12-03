package com.holyvideo.app.cms

import androidx.room.withTransaction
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
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.UUID

class CmsRepository(
    private val db: HolyVideoDatabase,
    private val transport: CmsTransport = OkHttpCmsTransport(),
    private val lists: SubscriptionWire = OkHttpSubscriptionWire(),
) {
    private val client = MacCmsClient(transport)
    private val covers = Semaphore(2)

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

    suspend fun categories(catalogId: String, force: Boolean): List<CmsCategory> = withContext(Dispatchers.IO) {
        val cached = db.cms().categories(catalogId)
        val fresh = cached.firstOrNull()?.fetchedAt ?: 0L
        if (!force && cached.isNotEmpty() && System.currentTimeMillis() - fresh < CATEGORY_TTL_MS) {
            return@withContext cached.map { CmsCategory(it.typeId, it.typeName) }
        }
        val source = db.cms().source(catalogId) ?: throw CmsError.Protocol("这份订阅已经不在了。")
        val loaded = client.categories(source.apiUrl)
        db.withTransaction { storeCategories(catalogId, loaded, System.currentTimeMillis()) }
        loaded
    }

    suspend fun browse(catalogId: String, typeId: String?, page: Int, force: Boolean): CmsPage {
        val query = if (typeId.isNullOrBlank()) "" else typeId
        val kind = if (typeId.isNullOrBlank()) "latest" else "type"
        val params = linkedMapOf("ac" to "detail", "pg" to page.coerceAtLeast(1).toString())
        if (query.isNotEmpty()) params["t"] = query
        return loadPage(catalogId, kind, query, page, force, params)
    }

    suspend fun search(catalogId: String, word: String, page: Int): CmsPage {
        val trimmed = word.trim()
        if (trimmed.isEmpty()) throw CmsError.Protocol("空的搜索词不会发出请求。")
        return loadPage(
            catalogId,
            "search",
            trimmed,
            page,
            force = false,
            linkedMapOf("ac" to "detail", "wd" to trimmed, "pg" to page.coerceAtLeast(1).toString()),
        )
    }

    suspend fun detail(catalogId: String, vodId: String): CmsDetail = withContext(Dispatchers.IO) {
        val source = db.cms().source(catalogId) ?: throw CmsError.Protocol("这份订阅已经不在了。")
        val cached = db.cms().detail(catalogId, vodId)
        if (cached != null && System.currentTimeMillis() - cached.fetchedAt < DETAIL_TTL_MS) {
            return@withContext MacCmsJson.detail(cached.payload, source.apiUrl, vodId)
        }
        val payload = transport.get(
            client.endpoint(source.apiUrl, mapOf("ac" to "detail", "ids" to vodId)),
            10_000,
        )
        val parsed = MacCmsJson.detail(payload, source.apiUrl, vodId)
        db.withTransaction {
            db.cms().upsertDetail(CmsDetailCacheEntity(catalogId, vodId, payload, System.currentTimeMillis()))
            val order = db.cms().detailOrder(catalogId)
            if (order.size > DETAIL_CAP) {
                order.take(order.size - DETAIL_CAP).forEach { id -> db.cms().deleteDetail(catalogId, id) }
            }
        }
        parsed
    }

    suspend fun delete(catalogId: String) {
        db.cms().deleteSource(catalogId)
        db.cms().deleteCategories(catalogId)
        db.cms().deleteListings(catalogId)
        db.cms().deleteDetails(catalogId)
    }

    private suspend fun loadPage(
        catalogId: String,
        kind: String,
        query: String,
        page: Int,
        force: Boolean,
        params: Map<String, String>,
    ): CmsPage = withContext(Dispatchers.IO) {
        val source = db.cms().source(catalogId) ?: throw CmsError.Protocol("这份订阅已经不在了。")
        val cached = db.cms().listing(catalogId, kind, query, page)
        if (!force && cached != null && System.currentTimeMillis() - cached.fetchedAt < LISTING_TTL_MS) {
            return@withContext MacCmsJson.page(cached.payload, source.apiUrl)
        }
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

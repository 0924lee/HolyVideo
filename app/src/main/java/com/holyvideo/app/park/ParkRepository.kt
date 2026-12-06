package com.holyvideo.app.park

import android.content.Context
import android.graphics.Bitmap
import com.holyvideo.app.data.CatalogEntity
import com.holyvideo.app.data.CatalogListOrder
import com.holyvideo.app.data.HolyVideoDatabase
import com.holyvideo.app.data.writeListOrder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File

class ParkRepository(
    context: Context,
    private val db: HolyVideoDatabase,
) {
    private val app = context.applicationContext
    private val cookies = ParkCookies(File(app.filesDir, "park-cookies"))
    private val images = File(app.cacheDir, "park-images")
    private val engine by lazy { ParkEngine(app, cookies, File(app.filesDir, "park-store")) }
    private val scripts = HashMap<String, String>()

    val catalog: ParkIndex by lazy {
        ParkCatalog.parse(app.assets.open("park/sources/index.json").bufferedReader().use { it.readText() })
    }

    suspend fun install(key: String): String = withContext(Dispatchers.IO) {
        val entry = catalog.find(key) ?: throw ParkException("没有这个站点", "CONFIG")
        if (!ParkCatalog.enabled(entry.category)) throw ParkException("这个分类还没开放", "UNSUPPORTED")
        val id = catalogId(entry.key)
        val existing = db.catalogs().get(id)
        val now = System.currentTimeMillis()
        db.catalogs().upsert(
            CatalogEntity(
                id = id,
                name = entry.name,
                sourceKind = "imported",
                fileName = ParkCatalog.label(entry.category),
                storedPath = "asset:park/sources/${entry.file}",
                importedAt = existing?.importedAt ?: now,
                clipCount = 0,
                playableCount = 0,
                customName = existing?.customName.orEmpty(),
                sourcePlatform = ParkCatalog.PLATFORM,
                sourceAccounts = entry.key,
                refreshedAt = now,
                listOrder = existing?.listOrder ?: 0,
                coverUrl = existing?.coverUrl.orEmpty(),
            ),
        )
        if (existing == null) db.writeListOrder(CatalogListOrder.dense(db.catalogs().all(), listOf(id)))
        if (existing == null) "已加入资源" else "已在资源页"
    }

    fun forget(key: String) {
        val clean = key.trim()
        if (clean.isBlank()) return
        engine.forget(clean)
    }

    suspend fun manifestDocument(catalogId: String): kotlinx.serialization.json.JsonObject {
        val key = keyOf(catalogId)
        engine.document(key)?.let { return it }
        manifestFor(catalogId)
        return engine.document(key) ?: throw ParkException("站点没有声明有效的媒体权限", "CONFIG")
    }

    suspend fun manifestFor(catalogId: String): ParkManifest = withContext(Dispatchers.IO) {
        val key = keyOf(catalogId)
        val entry = catalog.find(key) ?: throw ParkException("没有这个站点", "CONFIG")
        engine.setup(key, script(entry))
    }

    suspend fun feed(
        catalogId: String,
        feed: String,
        page: Int,
        cursor: String?,
        options: Map<String, String> = emptyMap(),
    ): ParkPage = withContext(Dispatchers.IO) {
        val cacheKey = ParkHomeCache.key(catalogId, "feed", feed, page, cursor, options)
        ParkHomeCache.fresh(cacheKey)?.let { return@withContext it }
        try {
            val loaded = ParkModels.page(call(catalogId, "feed", jsonArray(feed, pageObject(page, cursor, options))), page)
            ParkHomeCache.save(cacheKey, loaded)
            loaded
        } catch (error: ParkException) {
            if (error.code == "LOGIN_REQUIRED" || error.code == "AUTH" || error.code == "NOT_FOUND") ParkHomeCache.drop(cacheKey)
            if (error.code == "NETWORK" || error.code == "TIMEOUT") ParkHomeCache.any(cacheKey)?.let { return@withContext it }
            throw error
        }
    }

    suspend fun search(
        catalogId: String,
        keyword: String,
        page: Int,
        cursor: String?,
        filters: Map<String, String> = emptyMap(),
    ): ParkPage = withContext(Dispatchers.IO) {
        val cacheKey = ParkHomeCache.key(catalogId, "search", keyword, page, cursor, filters)
        ParkHomeCache.fresh(cacheKey)?.let { return@withContext it }
        try {
            val value = call(
                catalogId,
                "search",
                jsonArray(
                    buildJsonObject {
                        put("keyword", keyword)
                        put("page", page)
                        if (!cursor.isNullOrBlank()) put("cursor", cursor)
                        if (filters.isNotEmpty()) {
                            put("filters", buildJsonObject { filters.forEach { (key, text) -> put(key, text) } })
                        }
                    },
                ),
            )
            val loaded = ParkModels.page(value, page)
            ParkHomeCache.save(cacheKey, loaded)
            loaded
        } catch (error: ParkException) {
            if (error.code == "LOGIN_REQUIRED" || error.code == "AUTH" || error.code == "NOT_FOUND") ParkHomeCache.drop(cacheKey)
            if (error.code == "NETWORK" || error.code == "TIMEOUT") ParkHomeCache.any(cacheKey)?.let { return@withContext it }
            throw error
        }
    }

    suspend fun filterOptions(
        catalogId: String,
        scope: String,
        filter: String,
        feed: String?,
        values: Map<String, String>,
    ): List<ParkChoice> = withContext(Dispatchers.IO) {
        val value = call(
            catalogId,
            "filterOptions",
            jsonArray(
                buildJsonObject {
                    put("scope", scope)
                    put("filter", filter)
                    if (!feed.isNullOrBlank()) put("feed", feed)
                    put("values", buildJsonObject { values.forEach { (key, text) -> put(key, text) } })
                },
            ),
        )
        ParkModels.choices(value)
    }

    suspend fun interaction(catalogId: String, id: String, favorite: Boolean) = withContext(Dispatchers.IO) {
        call(
            catalogId,
            "interaction",
            jsonArray(
                ParkIds.work(id),
                buildJsonObject {
                    put("type", "favorite")
                    put("value", favorite)
                },
            ),
        )
    }

    suspend fun detail(catalogId: String, id: String): ParkDetail = withContext(Dispatchers.IO) {
        val work = ParkIds.work(id)
        ParkModels.detail(call(catalogId, "detail", jsonArray(work)), work)
    }

    suspend fun related(catalogId: String, id: String): ParkPage = withContext(Dispatchers.IO) {
        val work = ParkIds.work(id)
        ParkModels.page(call(catalogId, "related", jsonArray(work, pageObject(1, null))), 1)
    }

    suspend fun chapter(catalogId: String, id: String, chapterId: String): ParkChapter = withContext(Dispatchers.IO) {
        ParkModels.chapter(call(catalogId, "chapter", jsonArray(id, chapterId)))
    }

    suspend fun resolveImage(catalogId: String, id: String, chapterId: String, index: Int, token: String, retry: Int): ParkPageImage =
        withContext(Dispatchers.IO) {
            val value = call(
                catalogId,
                "resolveImage",
                jsonArray(
                    buildJsonObject {
                        put("id", id)
                        put("chapterId", chapterId)
                        put("index", index)
                        put("token", token)
                        put("retry", retry)
                    },
                ),
            )
            ParkModels.imageResult(value)
        }

    suspend fun videos(catalogId: String, id: String, episodeId: String): List<ParkVideo> = withContext(Dispatchers.IO) {
        val rows = ParkModels.videos(call(catalogId, "videos", jsonArray(ParkIds.work(id), episodeId)))
        val key = keyOf(catalogId)
        ParkPlayback.remember(key, rows, cookies)
        rows
    }

    suspend fun bitmap(
        catalogId: String,
        url: String,
        headers: Map<String, String>,
        decrypt: ParkDecrypt?,
        segments: Int,
        maxEdge: Int,
        browserImages: Boolean,
        imageOrigin: String,
    ): Bitmap? = withContext(Dispatchers.IO) {
        val key = keyOf(catalogId)
        val merged = LinkedHashMap(headers)
        val cookie = cookies.header(key, url)
        if (cookie.isNotBlank() && merged.keys.none { it.equals("cookie", true) }) merged["Cookie"] = cookie
        val browser: (suspend (String, Map<String, String>) -> ByteArray?)? = if (browserImages || imageOrigin.startsWith("http")) {
            { target, hdrs -> engine.fetchBytes(key, target, hdrs, imageOrigin.ifBlank { ParkPlayback.origin(target) }) }
        } else {
            null
        }
        ParkImages.load(images, url, merged, decrypt, segments, maxEdge, browserImages, browser)
    }

    private suspend fun call(catalogId: String, path: String, args: String): JsonElement {
        val key = keyOf(catalogId)
        val entry = catalog.find(key) ?: throw ParkException("没有这个站点", "CONFIG")
        val result = engine.invoke(key, script(entry), path, args)
        return result["value"] ?: throw ParkException("站点没有返回结果", "PARSE")
    }

    private fun script(entry: ParkSourceEntry): String {
        return scripts.getOrPut(entry.key) {
            app.assets.open("park/sources/${entry.file}").bufferedReader().use { it.readText() }
        }
    }

    private suspend fun keyOf(catalogId: String): String {
        val row = db.catalogs().get(catalogId)
        val key = row?.sourceAccounts?.lineSequence()?.firstOrNull { it.isNotBlank() }?.trim().orEmpty()
        if (row?.sourcePlatform != ParkCatalog.PLATFORM || key.isBlank()) throw ParkException("这不是网站源", "CONFIG")
        return key
    }

    private fun jsonArray(vararg values: Any): String = buildJsonArray {
        values.forEach { value ->
            when (value) {
                is String -> add(kotlinx.serialization.json.JsonPrimitive(value))
                is Int -> add(kotlinx.serialization.json.JsonPrimitive(value))
                is Boolean -> add(kotlinx.serialization.json.JsonPrimitive(value))
                is kotlinx.serialization.json.JsonObject -> add(value)
                else -> add(kotlinx.serialization.json.JsonPrimitive(value.toString()))
            }
        }
    }.toString()

    private fun pageObject(page: Int, cursor: String?, options: Map<String, String> = emptyMap()) = buildJsonObject {
        put("page", page)
        if (!cursor.isNullOrBlank()) put("cursor", cursor)
        if (options.isNotEmpty()) {
            put("options", buildJsonObject { options.forEach { (key, text) -> put(key, text) } })
        }
    }

    companion object {
        fun catalogId(key: String): String = "park-$key"
    }
}

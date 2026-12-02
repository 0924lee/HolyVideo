package com.holyvideo.app.plugin

import android.content.Context
import com.holyvideo.app.cms.CmsCategory
import com.holyvideo.app.cms.CmsDetail
import com.holyvideo.app.cms.CmsPage
import com.holyvideo.app.cms.CmsUrls
import com.holyvideo.app.data.CatalogEntity
import com.holyvideo.app.data.HolyVideoDatabase
import com.holyvideo.app.data.PluginDetailCacheEntity
import com.holyvideo.app.data.PluginListingCacheEntity
import com.holyvideo.app.data.PluginSourceEntity
import com.holyvideo.app.data.PluginStorageEntity
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.concurrent.ConcurrentHashMap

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

    suspend fun probe(document: PluginDocument): String {
        val facts = facts(document, "")
        val host = PluginHost(facts, MemoryPluginStorage(), wire)
        val runtime = runtimeOf(host)
        return try {
            runtime.install(document.code, INIT_TIMEOUT)
            when (runtime.call("init", "{}", INIT_TIMEOUT)) {
                is PluginCall.Missing -> "可以安装。"
                is PluginCall.Value -> "可以安装。"
            }
        } finally {
            runtime.close()
        }
    }

    suspend fun install(documents: List<PluginDocument>, sourceUrl: String): String {
        if (documents.isEmpty()) return "没有勾选插件。"
        var added = 0
        var updated = 0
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
            val previousVersion = db.plugins().source(id)?.version.orEmpty()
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
                    coverUrl = existing?.coverUrl.orEmpty(),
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
                    activeOrigin = "",
                    coverAlgorithm = document.cover?.algorithm.orEmpty(),
                    coverKey = document.cover?.key.orEmpty(),
                    coverIv = document.cover?.iv.orEmpty(),
                ),
            )
            if (existing == null) added += 1 else updated += 1
        }
        return "已安装 $added 个插件，更新 $updated 个。"
    }

    suspend fun categories(catalogId: String, force: Boolean): List<CmsCategory> {
        if (force) closeSession(catalogId)
        return PluginPages.categories(load(catalogId))
    }

    suspend fun browse(catalogId: String, typeId: String?, page: Int, force: Boolean): CmsPage {
        val safePage = page.coerceAtLeast(1)
        return if (typeId.isNullOrBlank()) {
            callPage(catalogId, "home", "home", "", safePage, force) { pageNumber ->
                """{"page":$pageNumber,"size":20}"""
            }
        } else {
            val cate = jsonQuote(typeId.substringBefore('\u001f'))
            val sort = jsonQuote(typeId.substringAfter('\u001f', ""))
            callPage(catalogId, "category", "category", typeId, safePage, force) { pageNumber ->
                """{"cate":$cate,"page":$pageNumber,"size":20,"sort":$sort}"""
            }
        }
    }

    suspend fun search(catalogId: String, word: String, page: Int): CmsPage {
        val query = word.trim()
        if (query.isEmpty()) throw PluginInputException("空的搜索词不会发出请求。")
        val quoted = jsonQuote(query)
        return callPage(catalogId, "search", "search", query, page.coerceAtLeast(1), force = false) { pageNumber ->
            """{"q":$quoted,"page":$pageNumber,"size":20,"kind":""}"""
        }
    }

    suspend fun detail(catalogId: String, vodId: String): CmsDetail {
        val cached = db.plugins().detail(catalogId, vodId)
        if (cached != null && System.currentTimeMillis() - cached.fetchedAt < DETAIL_TTL_MS) {
            return PluginPages.detail(cached.payload, vodId)
        }
        val quoted = jsonQuote(vodId)
        val payload = callRaw(catalogId, "detail", """{"id":$quoted}""", "这个插件没有详情。")
        val parsed = PluginPages.detail(payload, vodId)
        db.plugins().upsertDetail(PluginDetailCacheEntity(catalogId, vodId, payload, System.currentTimeMillis()))
        val order = db.plugins().detailOrder(catalogId)
        if (order.size > DETAIL_CAP) {
            order.take(order.size - DETAIL_CAP).forEach { id -> db.plugins().deleteDetail(catalogId, id) }
        }
        return parsed
    }

    suspend fun tags(catalogId: String): List<String> {
        return when (val call = invoke(catalogId, "tags", "{}")) {
            is PluginCall.Missing -> emptyList()
            is PluginCall.Value -> PluginPages.tags(call.json)
        }
    }

    suspend fun related(catalogId: String, vodId: String): List<com.holyvideo.app.cms.CmsItem> {
        val quoted = jsonQuote(vodId)
        return when (val call = invoke(catalogId, "related", """{"id":$quoted}""")) {
            is PluginCall.Missing -> emptyList()
            is PluginCall.Value -> PluginPages.related(call.json)
        }
    }

    suspend fun resolvePlayback(catalogId: String, vodId: String, episode: String): String {
        val quotedId = jsonQuote(vodId)
        val quotedEpisode = jsonQuote(episode)
        val payload = callRaw(catalogId, "playback", """{"id":$quotedId,"ep":$quotedEpisode}""", "这个插件不能取播放地址。")
        val url = PluginPages.playbackUrl(payload)
        if (url.isBlank()) throw PluginInputException("没有可播地址。")
        if (!url.startsWith("https://")) throw PluginInputException("播放地址只接受 HTTPS。")
        val source = db.plugins().source(catalogId) ?: throw PluginInputException("这份插件已经不在了。")
        val allowed = split(source.mediaOrigins).ifEmpty { split(source.origins) }
        val host = PluginHost(facts(load(catalogId), source.activeOrigin), MemoryPluginStorage(), wire)
        if (allowed.isNotEmpty() && !host.hostAllowed(url, allowed)) {
            throw PluginInputException("播放地址不在允许的来源里。")
        }
        return url
    }

    suspend fun probeLines(catalogId: String, onEach: (String, String) -> Unit = { _, _ -> }): List<Pair<String, String>> {
        val document = load(catalogId)
        val targets = document.origins.ifEmpty { listOf(document.channels.firstOrNull()?.id.orEmpty()) }.filter { it.isNotBlank() }
        if (targets.isEmpty()) return emptyList()
        val first = invoke(catalogId, "probeLine", """{"baseUrl":${jsonQuote(targets.first())}}""")
        if (first is PluginCall.Missing) {
            invoke(catalogId, "home", """{"page":1,"size":1}""")
            val line = "未实现线路探测，已改用首页检查。"
            return targets.map { target ->
                onEach(target, line)
                target to line
            }
        }
        val rows = mutableListOf<Pair<String, String>>()
        targets.forEachIndexed { index, target ->
            val call = if (index == 0) first else invoke(catalogId, "probeLine", """{"baseUrl":${jsonQuote(target)}}""")
            val message = when (call) {
                is PluginCall.Missing -> "这个插件没有线路探测。"
                is PluginCall.Value -> call.json
            }
            onEach(target, message)
            rows += target to message
        }
        return rows
    }

    suspend fun mirrors(catalogId: String): List<Pair<String, String>> {
        return when (val call = invoke(catalogId, "discoverMirrors", "{}")) {
            is PluginCall.Missing -> throw PluginInputException("这个插件没有镜像发现。")
            is PluginCall.Value -> PluginPages.mirrors(call.json)
        }
    }

    suspend fun useMirror(catalogId: String, url: String) {
        if (!url.startsWith("https://")) throw PluginInputException("镜像只接受 HTTPS。")
        if (CmsUrls.blockedHost(CmsUrls.host(url))) throw PluginInputException("不能使用内网或本机地址。")
        val source = db.plugins().source(catalogId) ?: throw PluginInputException("这份插件已经不在了。")
        db.plugins().upsertSource(source.copy(activeOrigin = url))
        sessions[catalogId]?.facts?.apply {
            baseUrl = url
            if (url !in extraOrigins) extraOrigins += url
        }
    }

    suspend fun update(catalogId: String): String {
        val source = db.plugins().source(catalogId) ?: return "这份插件已经不在了。"
        val urls = split(source.updateUrls)
        if (urls.isEmpty()) return "这个插件没有更新地址。"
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
                PluginVersions.compare(document.version, source.version) == 0 -> return "已是最新。"
                PluginVersions.compare(document.version, source.version) < 0 -> return "远端版本更旧，没有更换。"
                else -> {
                    install(listOf(document), url)
                    return "已更新到 ${document.version}。"
                }
            }
        }
        return last
    }

    suspend fun coverBytes(catalogId: String, url: String): ByteArray? {
        val source = db.plugins().source(catalogId) ?: return null
        if (source.coverAlgorithm.isBlank()) return null
        if (!url.startsWith("https://")) return null
        val allowed = split(source.mediaOrigins).ifEmpty { split(source.origins) }
        val host = PluginHost(facts(load(catalogId), source.activeOrigin), MemoryPluginStorage(), wire)
        if (allowed.isNotEmpty() && !host.hostAllowed(url, allowed)) return null
        return try {
            val response = wire.exchange(
                PluginHttpRequest(url, "GET", emptyMap(), ByteArray(0), PluginHost.DEFAULT_TIMEOUT),
            )
            if (!response.ok) return null
            CoverCipher.decrypt(
                response.body,
                CoverCipherSpec(source.coverAlgorithm, source.coverKey, source.coverIv),
            )
        } catch (_: Exception) {
            null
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
            return PluginPages.page(cached.payload, page)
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
        return PluginPages.page(payload, page)
    }

    private suspend fun callRaw(catalogId: String, method: String, args: String, missing: String): String {
        return when (val call = invoke(catalogId, method, args)) {
            is PluginCall.Missing -> throw PluginInputException(missing)
            is PluginCall.Value -> call.json
        }
    }

    private suspend fun invoke(catalogId: String, method: String, args: String): PluginCall {
        return withSession(catalogId) { live ->
            live.runtime.call(method, args, CALL_TIMEOUT)
        }
    }

    private suspend fun <T> withSession(catalogId: String, block: suspend (Live) -> T): T {
        val mutex = locks.getOrPut(catalogId) { Mutex() }
        return mutex.withLock {
            val live = sessions[catalogId] ?: openSession(catalogId).also { sessions[catalogId] = it }
            block(live)
        }
    }

    private suspend fun openSession(catalogId: String): Live {
        val document = load(catalogId)
        val source = db.plugins().source(catalogId)
        val facts = facts(document, source?.activeOrigin.orEmpty())
        val host = PluginHost(facts, RoomPluginStorage(db, catalogId), wire)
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
        return Live(runtime, facts)
    }

    private fun closeSession(catalogId: String) {
        sessions.remove(catalogId)?.runtime?.close()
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

    private class Live(val runtime: PluginRuntime, val facts: PluginFacts)

    companion object {
        const val PLATFORM = "plugin"
        const val INIT_TIMEOUT = 6_000
        const val CALL_TIMEOUT = 12_000
        const val LISTING_TTL_MS = 10L * 60L * 1000L
        const val DETAIL_TTL_MS = 30L * 60L * 1000L
        const val DETAIL_CAP = 16
    }
}

private class RoomPluginStorage(
    private val db: HolyVideoDatabase,
    private val pluginId: String,
) : PluginStorage {
    override fun get(key: String): String? = kotlinx.coroutines.runBlocking {
        db.plugins().storage(pluginId, key)?.value
    }

    override fun set(key: String, value: String?) {
        kotlinx.coroutines.runBlocking {
            if (value.isNullOrEmpty()) {
                db.plugins().deleteStorageKey(pluginId, key)
                return@runBlocking
            }
            if (value.toByteArray(Charsets.UTF_8).size > PluginHost.VALUE_LIMIT) {
                throw PluginInputException("这条记录太长。")
            }
            val existing = db.plugins().storageKeys(pluginId)
            if (key !in existing && existing.size >= PluginHost.KEY_LIMIT) {
                throw PluginInputException("这个插件的记录已经满了。")
            }
            db.plugins().upsertStorage(PluginStorageEntity(pluginId, key, value))
        }
    }
}

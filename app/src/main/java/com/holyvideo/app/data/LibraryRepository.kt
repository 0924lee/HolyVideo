package com.holyvideo.app.data

import android.content.Context
import android.net.Uri
import com.holyvideo.app.business.HostBusinessNative
import com.holyvideo.app.business.HostBusinessResult
import com.holyvideo.app.business.clipEntityJson
import com.holyvideo.app.business.expectBooleanValue
import com.holyvideo.app.business.expectJsonArray
import com.holyvideo.app.business.expectStringValue
import com.holyvideo.app.business.strictMap
import com.holyvideo.app.business.toClipEntity
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import android.provider.OpenableColumns
import androidx.room.Room
import androidx.room.withTransaction
import com.holyvideo.app.cms.CmsRepository
import com.holyvideo.app.cms.SubscriptionParser
import com.holyvideo.app.plugin.ImportDecision
import com.holyvideo.app.plugin.ImportFormatRouter
import com.holyvideo.app.plugin.PluginDocument
import com.holyvideo.app.plugin.PluginRepository
import com.holyvideo.app.catalog.InstalledCatalog
import com.holyvideo.app.catalog.CatalogExport
import com.holyvideo.app.catalog.CatalogNames
import com.holyvideo.app.catalog.CatalogRefresh
import com.holyvideo.app.catalog.CatalogSource
import com.holyvideo.app.catalog.ListedCatalog
import com.holyvideo.app.catalog.CatalogChoice
import com.holyvideo.app.catalog.BundledSeed
import com.holyvideo.app.catalog.CatalogCover
import com.holyvideo.app.catalog.CatalogJoiner
import com.holyvideo.app.catalog.CatalogParsers
import com.holyvideo.app.catalog.FeedClip
import com.holyvideo.app.catalog.PostRecord
import com.holyvideo.app.catalog.RefreshItemResult
import com.holyvideo.app.catalog.RefreshKind
import com.holyvideo.app.catalog.ResolvedSource
import com.holyvideo.app.catalog.SourceDocument
import com.holyvideo.app.catalog.SourceKind
import com.holyvideo.app.catalog.SourceVariants
import com.holyvideo.app.catalog.VideoAsset
import com.holyvideo.app.xcollect.XCollectException
import com.holyvideo.app.xcollect.XCollectRequest
import com.holyvideo.app.xcollect.XCollector
import com.holyvideo.app.xcollect.XSession
import com.holyvideo.app.xcollect.XTransport
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import com.holyvideo.app.business.HostBusinessCaller

data class ImportFile(
    val displayName: String,
    val bytes: ByteArray,
)

data class ImportSummary(
    val files: Int,
    val added: Int,
    val playable: Int,
    val missing: Int,
    val duplicatesSkipped: Int,
    val rematched: Int,
    val catalogIds: List<String>,
    val errors: List<String>,
    val subscription: com.holyvideo.app.cms.SubscriptionDraft? = null,
) {
    fun message(): String {
        if (files == 0 && errors.isNotEmpty()) return errors.joinToString("\n")
        val parts = mutableListOf("已导入 $files 个文件，写入 $added 条，其中 $playable 条可播放，$missing 条暂无直链")
        if (duplicatesSkipped > 0) parts += "跳过重复 $duplicatesSkipped 条"
        if (rematched > 0) parts += "并为已有目录补上 $rematched 条直链"
        val head = parts.joinToString("，") + "。"
        return if (errors.isEmpty()) head else head + "\n" + errors.joinToString("\n")
    }
}

class LibraryRepository(
    context: Context,
    private val settings: SettingsStore,
    databaseName: String = "holyvideo.db",
    pluginChallenges: com.holyvideo.app.plugin.PluginChallengeGate = com.holyvideo.app.plugin.PluginChallengeGate.Off,
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val ready = CompletableDeferred<Unit>()
    private val db = Room.databaseBuilder(appContext, HolyVideoDatabase::class.java, databaseName)
        .addMigrations(
            HolyVideoDatabase.MIGRATION_1_2,
            HolyVideoDatabase.MIGRATION_2_3,
            HolyVideoDatabase.MIGRATION_3_4,
            HolyVideoDatabase.MIGRATION_4_5,
            HolyVideoDatabase.MIGRATION_5_6,
            HolyVideoDatabase.MIGRATION_6_7,
            HolyVideoDatabase.MIGRATION_7_8,
            HolyVideoDatabase.MIGRATION_8_9,
            HolyVideoDatabase.MIGRATION_9_10,
        )
        .build()

    val cms = CmsRepository(db)
    val plugins = PluginRepository(appContext, db, challenges = pluginChallenges)
    val dramaSpace = com.holyvideo.app.cms.DramaSpaceStore(db.dramaSpace())
    val park by lazy { com.holyvideo.app.park.ParkRepository(appContext, db) }
    private val _subscriptionArrival = MutableSharedFlow<com.holyvideo.app.cms.SubscriptionDraft>(extraBufferCapacity = 1)
    val subscriptionArrival: SharedFlow<com.holyvideo.app.cms.SubscriptionDraft> = _subscriptionArrival.asSharedFlow()
    private val _pluginArrival = MutableSharedFlow<List<PluginDocument>>(extraBufferCapacity = 1)
    val pluginArrival: SharedFlow<List<PluginDocument>> = _pluginArrival.asSharedFlow()

    val catalogs: Flow<List<CatalogEntity>> = db.catalogs().observe()

    fun start() {
        scope.launch {
            try {
                retireBundledSeeds()
                rememberResolvedSources()
            } finally {
                ready.complete(Unit)
            }
        }
    }

    suspend fun awaitReady() = ready.await()

    suspend fun clips(catalogId: String, account: String): List<ClipEntity> = withContext(Dispatchers.IO) {
        awaitReady()
        if (catalogId.isNotBlank() && catalogId != SettingsStore.ALL) {
            val catalog = db.catalogs().get(catalogId)
            if (sideShelf(catalog?.sourcePlatform.orEmpty())) return@withContext emptyList()
            val rows = db.clips().forCatalog(catalogId)
            return@withContext if (account.isBlank()) rows else rows.filter { it.account == account }
        }
        val hidden = db.catalogs().all().filter { sideShelf(it.sourcePlatform) }.map { it.id }.toSet()
        val rows = dedupe(db.clips().all()).filter { it.catalogId !in hidden }
        if (account.isBlank()) rows else rows.filter { it.account == account }
    }

    suspend fun catalog(id: String): CatalogEntity? = withContext(Dispatchers.IO) {
        awaitReady()
        db.catalogs().get(id)
    }

    suspend fun accounts(catalogId: String): List<String> = withContext(Dispatchers.IO) {
        awaitReady()
        val id = if (catalogId == SettingsStore.ALL) "" else catalogId
        db.clips().accounts(id)
    }

    suspend fun describe(catalogId: String): String = withContext(Dispatchers.IO) {
        awaitReady()
        when {
            catalogId.isBlank() || catalogId == SettingsStore.ALL -> "全部"
            else -> db.catalogs().get(catalogId)?.displayTitle() ?: "HolyVideo"
        }
    }

    suspend fun catalogList(): List<CatalogEntity> = withContext(Dispatchers.IO) {
        awaitReady()
        db.catalogs().all()
    }

    suspend fun readUri(uri: Uri): ImportFile = withContext(Dispatchers.IO) {
        val name = displayName(uri)
        val bytes = appContext.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: error("读不到文件")
        if (bytes.size > MAX_BYTES) error("文件超过 32MB")
        ImportFile(name, bytes)
    }

    suspend fun import(files: List<ImportFile>): ImportSummary = withContext(Dispatchers.IO) {
        awaitReady()
        if (files.isEmpty()) {
            return@withContext ImportSummary(0, 0, 0, 0, 0, 0, emptyList(), listOf("没有选择文件"))
        }
        val parsed = mutableListOf<Triple<ImportFile, String, com.holyvideo.app.catalog.ParsedFile>>()
        val subscriptionTexts = mutableListOf<String>()
        val pluginDocuments = mutableListOf<PluginDocument>()
        val earlyErrors = mutableListOf<String>()
        for (file in files) {
            val text = decode(file.bytes)
            if (SubscriptionParser.looksLike(text)) {
                subscriptionTexts += text
                continue
            }
            when (val decision = ImportFormatRouter.route(text)) {
                is ImportDecision.Plugin -> pluginDocuments += decision.document
                is ImportDecision.Plugins -> {
                    pluginDocuments += decision.documents
                    decision.skipped.forEach { reason ->
                        earlyErrors += "${file.displayName}：已跳过 $reason"
                    }
                }
                is ImportDecision.MacCms -> subscriptionTexts += decision.json
                is ImportDecision.Failed -> earlyErrors += "${file.displayName}：${decision.message}"
                is ImportDecision.Playlist, is ImportDecision.Plain, is ImportDecision.Fetch -> {
                    parsed += Triple(file, text, com.holyvideo.app.catalog.CatalogParsers.parseFile(file.displayName, text))
                }
            }
        }
        if (pluginDocuments.isNotEmpty()) _pluginArrival.tryEmit(pluginDocuments)
        val allowHttp = settings.allowHttpSources.first()
        val subscription = if (subscriptionTexts.isEmpty()) null else SubscriptionParser.merge(subscriptionTexts, allowHttp)
        if (subscription != null) _subscriptionArrival.tryEmit(subscription)
        if (parsed.isEmpty()) {
            return@withContext ImportSummary(0, 0, 0, 0, 0, 0, emptyList(), earlyErrors, subscription)
        }
        var added = 0
        var playable = 0
        var missing = 0
        var skipped = 0
        val ids = mutableListOf<String>()
        val newcomers = mutableListOf<String>()
        val errors = earlyErrors
        db.withTransaction {
            val jsonFirst = parsed.sortedByDescending { (_, _, parsedFile) -> if (parsedFile.format == "json") 1 else 0 }
            for ((file, text, parsedFile) in jsonFirst) {
                if (parsedFile.posts.isEmpty()) {
                    val reason = parsedFile.warnings.firstOrNull() ?: "没有读到条目"
                    errors += "${file.displayName}：$reason"
                    continue
                }
                if (parsedFile.format == "json") {
                    db.playables().upsertAll(playableRows(parsedFile.posts))
                }
                val index = playableIndex()
                val built = CatalogJoiner.build(parsedFile.posts, index)
                val (name, existing) = allocate(parsedFile.suggestedName, file.displayName)
                val id = existing?.id ?: "import:${System.currentTimeMillis().toString(16)}-${file.bytes.contentHashCode().toUInt().toString(16)}"
                if (existing != null) {
                    db.clips().deleteCatalog(existing.id)
                    if (existing.storedPath.isNotBlank()) File(existing.storedPath).delete()
                }
                val stored = storeCopy(id, file)
                val clips = built.clips.map { it.toEntity(id) }
                db.clips().upsertAll(clips)
                val playableCount = clips.count { it.canPlay() }
                val resolved = CatalogSource.resolve(
                    SourceDocument(
                        rawText = text,
                        posts = parsedFile.posts,
                        displayTitle = existing?.displayTitle() ?: name,
                        catalogName = name,
                        storedPlatform = existing?.sourcePlatform.orEmpty(),
                        storedAccounts = existing?.sourceAccounts.orEmpty(),
                    ),
                    preferStored = false,
                )
                if (existing == null) newcomers += id
                db.catalogs().upsert(
                    CatalogEntity(
                        id = id,
                        name = name,
                        sourceKind = "imported",
                        fileName = file.displayName,
                        storedPath = stored,
                        importedAt = existing?.importedAt ?: System.currentTimeMillis(),
                        clipCount = clips.size,
                        playableCount = playableCount,
                        customName = existing?.customName.orEmpty(),
                        sourcePlatform = resolved.platform,
                        sourceAccounts = CatalogSource.encodeAccounts(resolved.handles),
                        refreshedAt = existing?.refreshedAt ?: 0L,
                        listOrder = existing?.listOrder ?: 0,
                        coverUrl = CatalogCover.fromFirst(clips),
                    ),
                )
                added += clips.size
                playable += playableCount
                missing += clips.size - playableCount
                skipped += built.duplicatesSkipped
                ids += id
                if (parsedFile.warnings.isNotEmpty()) {
                    errors += "${file.displayName}：${parsedFile.warnings.take(3).joinToString("；")}"
                }
            }
            if (newcomers.isNotEmpty()) db.writeListOrder(CatalogListOrder.dense(db.catalogs().all(), newcomers))
        }
        val rematched = rematchUnresolved()
        refreshCounts()
        ImportSummary(
            files = ids.size,
            added = added,
            playable = playable,
            missing = missing,
            duplicatesSkipped = skipped,
            rematched = rematched,
            catalogIds = ids,
            errors = errors,
            subscription = subscription,
        )
    }

    suspend fun inspectSource(id: String): ResolvedSource = withContext(Dispatchers.IO) {
        awaitReady()
        val catalog = db.catalogs().get(id) ?: return@withContext ResolvedSource(
            SourceKind.NeedsConfig,
            emptyList(),
            "这份目录已经不在了。",
        )
        sourceOf(catalog)
    }

    suspend fun rememberSource(id: String, raw: String) = withContext(Dispatchers.IO) {
        awaitReady()
        val catalog = db.catalogs().get(id) ?: return@withContext
        val resolved = CatalogSource.configure(raw)
        db.catalogs().upsert(
            catalog.copy(
                sourcePlatform = resolved.platform,
                sourceAccounts = CatalogSource.encodeAccounts(resolved.handles),
            ),
        )
    }

    suspend fun refreshCatalog(
        id: String,
        session: XSession,
        transport: XTransport,
        shouldContinue: () -> Boolean = { true },
        onProgress: (String) -> Unit = {},
        sleeper: suspend (Long) -> Unit = {},
    ): RefreshItemResult = withContext(Dispatchers.IO) {
        awaitReady()
        if (!shouldContinue()) return@withContext RefreshItemResult(RefreshKind.Cancelled, "已取消，这份目录没有改。")
        val catalog = db.catalogs().get(id)
            ?: return@withContext RefreshItemResult(RefreshKind.Skipped, "这份目录已经不在了。")
        val resolved = sourceOf(catalog)
        when (resolved.kind) {
            SourceKind.Unsupported -> return@withContext RefreshItemResult(RefreshKind.Skipped, resolved.message)
            SourceKind.NeedsConfig -> return@withContext RefreshItemResult(RefreshKind.Skipped, resolved.message)
            SourceKind.Telegram -> return@withContext RefreshItemResult(RefreshKind.Skipped, "这份目录来自 Telegram，不会用 X 更新。")
            SourceKind.PikPak -> return@withContext RefreshItemResult(RefreshKind.Skipped, "这份目录来自网盘，不会用 X 更新。")
            SourceKind.MacCms -> return@withContext RefreshItemResult(RefreshKind.Skipped, "订阅源请在卡内刷新分类，或重新导入清单")
            SourceKind.Plugin -> return@withContext RefreshItemResult(RefreshKind.Skipped, "插件请在卡片上检查更新")
            SourceKind.Park -> return@withContext RefreshItemResult(RefreshKind.Skipped, resolved.message)
            SourceKind.X -> Unit
        }
        val existing = db.clips().forCatalog(catalog.id)
        val incoming = mutableListOf<ClipEntity>()
        val problems = mutableListOf<String>()
        var complete = true
        val collector = XCollector(transport)
        resolved.handles.forEachIndexed { index, handle ->
            if (!shouldContinue()) return@withContext RefreshItemResult(RefreshKind.Cancelled, "已取消，这份目录没有改。")
            if (index > 0) sleeper(CatalogRefresh.BETWEEN_ACCOUNTS_MS)
            onProgress("@$handle")
            when (val fetched = fetchAccount(collector, session, handle, shouldContinue, onProgress, sleeper)) {
                is AccountFetch.Ok -> incoming += clipsFromJson(catalog.id, fetched.json)
                is AccountFetch.Empty -> Unit
                is AccountFetch.Incomplete -> {
                    complete = false
                    problems += "@$handle：${fetched.message}"
                }
                is AccountFetch.Auth -> return@withContext RefreshItemResult(RefreshKind.Auth, fetched.message)
                is AccountFetch.Cancelled -> return@withContext RefreshItemResult(RefreshKind.Cancelled, "已取消，这份目录没有改。")
                is AccountFetch.Failed -> {
                    complete = false
                    problems += "@$handle：${fetched.message}"
                }
            }
        }
        if (!shouldContinue()) return@withContext RefreshItemResult(RefreshKind.Cancelled, "已取消，这份目录没有改。")
        val kind = if (complete) RefreshKind.Updated else if (problems.isEmpty()) RefreshKind.Retained else RefreshKind.Failed
        val write = CatalogRefresh.writeFor(existing, incoming, complete, kind)
        val replacement = write.clips
        if (replacement == null) {
            return@withContext RefreshItemResult(
                kind,
                "没有替换。原来的 ${existing.size} 条还在。\n" + problems.joinToString("\n"),
            )
        }
        val posts = CatalogExport.postsOf(replacement)
        val removedPosts = existing.map { it.postId }.toSet() - replacement.map { it.postId }.toSet()
        db.withTransaction {
            db.clips().deleteCatalog(catalog.id)
            if (replacement.isNotEmpty()) db.clips().upsertAll(replacement)
            val playable = playableRows(posts)
            if (playable.isNotEmpty()) db.playables().upsertAll(playable)
            for (postId in removedPosts) {
                if (db.clips().countForPost(postId) == 0) db.playables().deleteForPost(postId)
            }
            db.catalogs().upsert(CatalogRefresh.rowAfter(catalog, replacement, System.currentTimeMillis()))
        }
        val message = if (replacement.isEmpty()) {
            "这次已完整读完，没有可播放的视频。原来的 ${existing.size} 条已删除。"
        } else {
            "已换成这次读到的 ${replacement.size} 条，原来不在这次结果里的已删除。"
        }
        RefreshItemResult(RefreshKind.Updated, message)
    }

    suspend fun refreshTelegram(
        id: String,
        fetch: suspend (target: String, onProgress: (String) -> Unit, shouldContinue: () -> Boolean) -> com.holyvideo.app.telegram.TelegramCollectResult,
        shouldContinue: () -> Boolean = { true },
        onProgress: (String) -> Unit = {},
    ): RefreshItemResult = withContext(Dispatchers.IO) {
        awaitReady()
        if (!shouldContinue()) return@withContext RefreshItemResult(RefreshKind.Cancelled, "已取消，这份目录没有改。")
        val catalog = db.catalogs().get(id)
            ?: return@withContext RefreshItemResult(RefreshKind.Skipped, "这份目录已经不在了。")
        val resolved = sourceOf(catalog)
        if (resolved.kind != SourceKind.Telegram) {
            return@withContext RefreshItemResult(RefreshKind.Skipped, "这份目录不是 Telegram。")
        }
        val target = resolved.handles.firstOrNull().orEmpty()
        if (target.isBlank()) {
            return@withContext RefreshItemResult(RefreshKind.Skipped, "看不出要更新哪个 Telegram 频道。")
        }
        val existing = db.clips().forCatalog(catalog.id)
        val fetched = try {
            fetch(target, onProgress, shouldContinue)
        } catch (error: kotlinx.coroutines.CancellationException) {
            throw error
        } catch (error: Exception) {
            return@withContext RefreshItemResult(RefreshKind.Failed, error.message ?: "没有读完。原来的 ${existing.size} 条还在。")
        }
        if (!shouldContinue() || !fetched.complete) {
            return@withContext RefreshItemResult(
                if (!shouldContinue()) RefreshKind.Cancelled else RefreshKind.Failed,
                "没有替换。原来的 ${existing.size} 条还在。\n${fetched.message}",
            )
        }
        val incoming = clipsFromJson(catalog.id, fetched.json)
        val write = CatalogRefresh.writeFor(existing, incoming, complete = true, kind = RefreshKind.Updated)
        val replacement = write.clips ?: return@withContext RefreshItemResult(RefreshKind.Failed, "没有替换。原来的 ${existing.size} 条还在。")
        val posts = CatalogExport.postsOf(replacement)
        val removedPosts = existing.map { it.postId }.toSet() - replacement.map { it.postId }.toSet()
        db.withTransaction {
            db.clips().deleteCatalog(catalog.id)
            if (replacement.isNotEmpty()) db.clips().upsertAll(replacement)
            val playable = playableRows(posts)
            if (playable.isNotEmpty()) db.playables().upsertAll(playable)
            for (postId in removedPosts) {
                if (db.clips().countForPost(postId) == 0) db.playables().deleteForPost(postId)
            }
            db.catalogs().upsert(CatalogRefresh.rowAfter(catalog, replacement, System.currentTimeMillis()))
        }
        RefreshItemResult(RefreshKind.Updated, fetched.message.ifBlank { "已换成这次读到的 ${replacement.size} 条。" })
    }

    suspend fun refreshPikPak(
        id: String,
        fetch: suspend (folderId: String, onProgress: (String) -> Unit, shouldContinue: () -> Boolean) -> com.holyvideo.app.pikpak.PikPakCollectResult,
        shouldContinue: () -> Boolean = { true },
        onProgress: (String) -> Unit = {},
    ): RefreshItemResult = withContext(Dispatchers.IO) {
        awaitReady()
        if (!shouldContinue()) return@withContext RefreshItemResult(RefreshKind.Cancelled, "已取消，这份目录没有改。")
        val catalog = db.catalogs().get(id)
            ?: return@withContext RefreshItemResult(RefreshKind.Skipped, "这份目录已经不在了。")
        val resolved = sourceOf(catalog)
        if (resolved.kind != SourceKind.PikPak) {
            return@withContext RefreshItemResult(RefreshKind.Skipped, "这份目录不是网盘。")
        }
        val folderId = db.clips().forCatalog(catalog.id).firstNotNullOfOrNull { clip ->
            com.holyvideo.app.pikpak.PikPakRef.parse(clip.mediaKey)?.folderId?.takeIf { it.isNotBlank() }
        }.orEmpty()
        if (folderId.isBlank()) {
            return@withContext RefreshItemResult(RefreshKind.Skipped, "看不出要更新哪个文件夹。")
        }
        val existing = db.clips().forCatalog(catalog.id)
        val fetched = try {
            fetch(folderId, onProgress, shouldContinue)
        } catch (error: kotlinx.coroutines.CancellationException) {
            throw error
        } catch (error: Exception) {
            return@withContext RefreshItemResult(RefreshKind.Failed, error.message ?: "没有读完。原来的 ${existing.size} 条还在。")
        }
        if (!shouldContinue() || !fetched.complete) {
            return@withContext RefreshItemResult(
                if (!shouldContinue()) RefreshKind.Cancelled else RefreshKind.Failed,
                "没有替换。原来的 ${existing.size} 条还在。\n${fetched.message}",
            )
        }
        val incoming = clipsFromJson(catalog.id, fetched.json)
        val write = CatalogRefresh.writeFor(existing, incoming, complete = true, kind = RefreshKind.Updated)
        val replacement = write.clips ?: return@withContext RefreshItemResult(RefreshKind.Failed, "没有替换。原来的 ${existing.size} 条还在。")
        val posts = CatalogExport.postsOf(replacement)
        val removedPosts = existing.map { it.postId }.toSet() - replacement.map { it.postId }.toSet()
        db.withTransaction {
            db.clips().deleteCatalog(catalog.id)
            if (replacement.isNotEmpty()) db.clips().upsertAll(replacement)
            val playable = playableRows(posts)
            if (playable.isNotEmpty()) db.playables().upsertAll(playable)
            for (postId in removedPosts) {
                if (db.clips().countForPost(postId) == 0) db.playables().deleteForPost(postId)
            }
            db.catalogs().upsert(CatalogRefresh.rowAfter(catalog, replacement, System.currentTimeMillis()))
        }
        RefreshItemResult(RefreshKind.Updated, fetched.message.ifBlank { "已换成这次读到的 ${replacement.size} 条。" })
    }

    private suspend fun rememberResolvedSources() {
        for (catalog in db.catalogs().all()) {
            if (catalog.sourcePlatform.isNotBlank()) continue
            val resolved = sourceOf(catalog)
            if (resolved.kind == SourceKind.NeedsConfig) continue
            db.catalogs().upsert(
                catalog.copy(
                    sourcePlatform = resolved.platform,
                    sourceAccounts = CatalogSource.encodeAccounts(resolved.handles),
                ),
            )
        }
    }

    private suspend fun sourceOf(catalog: CatalogEntity): ResolvedSource {
        val clips = db.clips().forCatalog(catalog.id)
        val posts = CatalogExport.postsOf(clips)
        return CatalogSource.resolve(
            SourceDocument(
                posts = posts,
                displayTitle = catalog.displayTitle(),
                catalogName = catalog.name,
                storedPlatform = catalog.sourcePlatform,
                storedAccounts = catalog.sourceAccounts,
            ),
            preferStored = true,
        )
    }

    private suspend fun fetchAccount(
        collector: XCollector,
        session: XSession,
        handle: String,
        shouldContinue: () -> Boolean,
        onProgress: (String) -> Unit,
        sleeper: suspend (Long) -> Unit,
    ): AccountFetch {
        var attempt = 0
        while (true) {
            if (!shouldContinue()) return AccountFetch.Cancelled
            try {
                val outcome = collector.collect(
                    request = XCollectRequest(
                        handle = handle,
                        session = session,
                        includeRetweets = false,
                        skipReplies = false,
                        limit = 0,
                    ),
                    shouldContinue = shouldContinue,
                    onProgress = onProgress,
                )
                val limited = !outcome.complete && outcome.warnings.any { it.contains("限流") }
                if (limited && attempt < CatalogRefresh.RATE_LIMIT_RETRIES) {
                    attempt++
                    onProgress("X 限流，稍后再试 @$handle")
                    sleeper(CatalogRefresh.RATE_LIMIT_BACKOFF_MS)
                    continue
                }
                return when {
                    !outcome.complete -> AccountFetch.Incomplete(
                        outcome.warnings.firstOrNull { it.contains("限流") || it.contains("上限") }
                            ?: "时间线没有读完，不能确认这是全部视频。",
                    )
                    outcome.kept > 0 && outcome.json.isBlank() -> AccountFetch.Incomplete("结果是空的，不能确认已经读完。")
                    outcome.kept == 0 -> AccountFetch.Empty
                    else -> AccountFetch.Ok(outcome.json)
                }
            } catch (error: XCollectException) {
                if (error.cancelled) return AccountFetch.Cancelled
                if (error.invalidatesLogin) return AccountFetch.Auth(error.message ?: "登录已失效。请再贴一次新的 cookie。")
                val limited = error.message?.contains("限流") == true
                if (limited && attempt < CatalogRefresh.RATE_LIMIT_RETRIES) {
                    attempt++
                    onProgress("X 限流，稍后再试 @$handle")
                    sleeper(CatalogRefresh.RATE_LIMIT_BACKOFF_MS)
                    continue
                }
                return AccountFetch.Failed(error.message ?: "更新失败")
            } catch (error: Exception) {
                return AccountFetch.Failed(error.message ?: "更新失败")
            }
        }
    }

    private fun clipsFromJson(catalogId: String, json: String): List<ClipEntity> {
        val parsed = CatalogParsers.parseJson("refresh.json", json)
        return CatalogJoiner.build(parsed.posts).clips.map { it.toEntity(catalogId) }
    }

    suspend fun reorderCatalogs(ids: List<String>) = withContext(Dispatchers.IO) {
        awaitReady()
        db.withTransaction {
            db.writeListOrder(CatalogListOrder.arrange(db.catalogs().all(), ids))
        }
    }

    suspend fun renameCatalog(id: String, raw: String) = withContext(Dispatchers.IO) {
        awaitReady()
        val catalog = db.catalogs().get(id) ?: return@withContext
        db.catalogs().upsert(CatalogNames.apply(catalog, raw))
    }

    suspend fun exportListedZip(): ByteArray = withContext(Dispatchers.IO) {
        awaitReady()
        val all = db.catalogs().all()
        val listed = all
            .filter { !sideShelf(it.sourcePlatform) }
            .sortedWith(CatalogListOrder.ORDER)
            .map { catalog -> ListedCatalog(catalog, db.clips().forCatalog(catalog.id)) }
        if (listed.isEmpty()) {
            if (all.any { it.sourcePlatform == "maccms" }) error("订阅源不会放进片单压缩包。")
            if (all.any { it.sourcePlatform == "park" }) error("网站源不会放进片单压缩包。")
            error("还没有可导出的目录。")
        }
        CatalogExport.zip(listed)
    }

    suspend fun deleteCatalog(id: String) = withContext(Dispatchers.IO) {
        val catalog = db.catalogs().get(id) ?: return@withContext
        if (catalog.sourceKind == "bundled") settings.dismissBundled(catalog.id)
        if (catalog.sourcePlatform == PluginRepository.PLATFORM) plugins.delete(id)
        if (catalog.sourcePlatform == "park") park.forget(catalog.sourceAccounts)
        dramaSpace.clearSite(id)
        db.withTransaction {
            cms.delete(id)
            db.clips().deleteCatalog(id)
            db.catalogs().delete(id)
            db.writeListOrder(CatalogListOrder.dense(db.catalogs().all()))
        }
        if (catalog.storedPath.isNotBlank()) File(catalog.storedPath).delete()
        if (settings.current().catalogId == id) {
            val next = if (catalog.sourceKind == "bundled") {
                preferredCatalogId(db.catalogs().all())
            } else {
                SettingsStore.ALL
            }
            settings.setCatalog(next)
        }
    }

    suspend fun rematchPost(catalogId: String, postId: String): Int = withContext(Dispatchers.IO) {
        val assets = db.playables().forPost(postId).map { it.toAsset() }
        if (assets.isEmpty()) return@withContext 0
        val anchor = db.clips().forCatalog(catalogId).firstOrNull { it.postId == postId } ?: return@withContext 0
        val post = PostRecord(
            account = anchor.account,
            postId = postId,
            postUrl = anchor.postUrl,
            caption = anchor.caption,
            createdAtShanghai = anchor.createdAtShanghai,
            durationLabel = anchor.durationLabel,
            possiblySensitive = anchor.possiblySensitive,
        )
        val built = CatalogJoiner.build(listOf(post), mapOf(postId to assets))
        db.withTransaction {
            db.clips().deleteUnresolved(catalogId, postId)
            db.clips().upsertAll(built.clips.map { it.toEntity(catalogId) })
        }
        refreshCounts()
        built.clips.count { it.playable }
    }

    private suspend fun rematchUnresolved(): Int {
        val unresolved = db.clips().unresolved()
        if (unresolved.isEmpty()) return 0
        var filled = 0
        for (clip in unresolved) {
            val assets = db.playables().forPost(clip.postId).map { it.toAsset() }
            if (assets.isEmpty()) continue
            val post = PostRecord(
                account = clip.account,
                postId = clip.postId,
                postUrl = clip.postUrl,
                caption = clip.caption,
                createdAtShanghai = clip.createdAtShanghai,
                durationLabel = clip.durationLabel,
                possiblySensitive = clip.possiblySensitive,
            )
            val built = CatalogJoiner.build(listOf(post), mapOf(clip.postId to assets))
            db.clips().deleteUnresolved(clip.catalogId, clip.postId)
            db.clips().upsertAll(built.clips.map { it.toEntity(clip.catalogId) })
            filled += built.clips.count { it.playable }
        }
        return filled
    }

    private suspend fun refreshCounts() {
        for (catalog in db.catalogs().all()) {
            if (sideShelf(catalog.sourcePlatform)) continue
            val clips = db.clips().forCatalog(catalog.id)
            db.catalogs().upsert(
                catalog.copy(
                    clipCount = clips.size,
                    playableCount = clips.count { it.canPlay() },
                    coverUrl = CatalogCover.fromFirst(clips),
                ),
            )
        }
    }

    private suspend fun retireBundledSeeds() {
        val plan = BundledSeed.retire(db.catalogs().all().map { it.toInstalled() })
        if (!plan.idle) {
            db.withTransaction {
                for (id in plan.removeIds) dropBundled(id, purgeUnusedPlayables = true)
                for (id in plan.adoptIds) {
                    val row = db.catalogs().get(id) ?: continue
                    if (row.sourceKind == "bundled") {
                        db.catalogs().upsert(row.copy(sourceKind = "imported"))
                    }
                }
            }
        }
        ensureSelection()
    }

    private suspend fun dropBundled(id: String, purgeUnusedPlayables: Boolean) {
        val postIds = db.clips().forCatalog(id).map { it.postId }.toSet()
        db.clips().deleteCatalog(id)
        db.catalogs().delete(id)
        if (!purgeUnusedPlayables) return
        for (postId in postIds) {
            if (db.clips().countForPost(postId) == 0) db.playables().deleteForPost(postId)
        }
    }

    private suspend fun ensureSelection() {
        val current = settings.current()
        if (current.catalogId.isNotBlank()) {
            if (current.catalogId == SettingsStore.ALL || db.catalogs().get(current.catalogId) != null) return
        }
        settings.setCatalog(preferredCatalogId(db.catalogs().all()))
    }

    private suspend fun playableIndex(): Map<String, List<VideoAsset>> {
        val grouped = linkedMapOf<String, MutableList<VideoAsset>>()
        db.playables().all().forEach { row ->
            grouped.getOrPut(row.postId) { mutableListOf() } += row.toAsset()
        }
        return grouped
    }

    private fun sideShelf(platform: String): Boolean = librarySideShelf(platform)

    private suspend fun allocate(desired: String, fileName: String): Pair<String, CatalogEntity?> {
        val catalogs = db.catalogs().all()
        val sameName = catalogs.firstOrNull {
            it.sourceKind == "imported" && !sideShelf(it.sourcePlatform) && it.name == desired
        }
        if (sameName != null) return sameName.name to sameName
        var name = desired.ifBlank { fileName.substringBeforeLast('.') }
        var suffix = 2
        val taken = catalogs.map { it.name }.toMutableSet()
        while (name in taken) {
            name = "$desired ($suffix)"
            suffix++
        }
        return name to null
    }

    private fun storeCopy(id: String, file: ImportFile): String {
        val dir = File(appContext.filesDir, "imports").apply { mkdirs() }
        val safe = file.displayName.replace(Regex("""[^\w.\-\u4e00-\u9fff]+"""), "_").take(80)
        val dest = File(dir, "$id-$safe")
        dest.writeBytes(file.bytes)
        return dest.absolutePath
    }

    private fun displayName(uri: Uri): String {
        val resolver = appContext.contentResolver
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index >= 0) return cursor.getString(index) ?: "import"
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "import"
    }

    private fun CatalogEntity.toInstalled() = InstalledCatalog(
        id = id,
        sourceKind = sourceKind,
        customName = customName,
        refreshedAt = refreshedAt,
        storedPath = storedPath,
    )

    private fun preferredCatalogId(catalogs: List<CatalogEntity>): String =
        libraryPreferredCatalogId(catalogs)

    private fun dedupe(rows: List<ClipEntity>): List<ClipEntity> = libraryDedupeRows(rows)

    companion object {
        private const val MAX_BYTES = 32 * 1024 * 1024

        fun decode(bytes: ByteArray): String {
            val offset = if (
                bytes.size >= 3 &&
                bytes[0] == 0xEF.toByte() &&
                bytes[1] == 0xBB.toByte() &&
                bytes[2] == 0xBF.toByte()
            ) 3 else 0
            val slice = if (offset == 0) bytes else bytes.copyOfRange(offset, bytes.size)
            return try {
                val decoder = Charsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                decoder.decode(ByteBuffer.wrap(slice)).toString()
            } catch (_: CharacterCodingException) {
                slice.toString(Charset.forName("GB18030"))
            }
        }
    }
}

private sealed class AccountFetch {
    data class Ok(val json: String) : AccountFetch()
    data object Empty : AccountFetch()
    data class Incomplete(val message: String) : AccountFetch()
    data class Failed(val message: String) : AccountFetch()
    data class Auth(val message: String) : AccountFetch()
    data object Cancelled : AccountFetch()
}

private fun playableRows(posts: List<PostRecord>): List<PlayableEntity> {
    val now = System.currentTimeMillis()
    val index = CatalogJoiner.indexOf(posts)
    return index.flatMap { (postId, assets) ->
        assets.map { asset ->
            PlayableEntity(
                postId = postId,
                mediaKey = asset.mediaKey.ifBlank { asset.mp4Url },
                account = asset.account,
                postUrl = asset.postUrl,
                caption = asset.caption,
                createdAtShanghai = asset.createdAtShanghai,
                possiblySensitive = asset.possiblySensitive,
                mediaType = asset.mediaType,
                durationMs = asset.durationMs,
                durationLabel = asset.durationLabel,
                width = asset.width,
                height = asset.height,
                previewImageUrl = asset.previewImageUrl,
                mp4Url = asset.mp4Url,
                bitRate = asset.bitRate,
                updatedAt = now,
                variantsJson = SourceVariants.encode(asset.variants),
            )
        }
    }
}

private fun PlayableEntity.toAsset(): VideoAsset = VideoAsset(
    mediaKey = mediaKey,
    mediaType = mediaType,
    durationMs = durationMs,
    durationLabel = durationLabel,
    width = width,
    height = height,
    previewImageUrl = previewImageUrl,
    mp4Url = mp4Url,
    bitRate = bitRate,
    account = account,
    postUrl = postUrl,
    caption = caption,
    createdAtShanghai = createdAtShanghai,
    possiblySensitive = possiblySensitive,
    variants = SourceVariants.decode(variantsJson),
)

private fun FeedClip.toEntity(catalogId: String): ClipEntity = ClipEntity(
    catalogId = catalogId,
    itemKey = itemKey,
    postId = postId,
    mediaKey = mediaKey,
    account = account,
    postUrl = postUrl,
    caption = caption,
    createdAtShanghai = createdAtShanghai,
    createdAtEpochMs = createdAtEpochMs,
    possiblySensitive = possiblySensitive,
    mediaType = mediaType,
    durationMs = durationMs,
    durationLabel = durationLabel,
    width = width,
    height = height,
    previewImageUrl = previewImageUrl,
    mp4Url = mp4Url,
    bitRate = bitRate,
    sortIndex = sortIndex,
    variantsJson = SourceVariants.encode(variants),
)


internal fun libraryDedupeRows(rows: List<ClipEntity>, caller: HostBusinessCaller = HostBusinessNative): List<ClipEntity> {
    when (val result = caller.call("libraryRepository.dedupe", buildJsonObject {
        put("rows", buildJsonArray { rows.forEach { add(clipEntityJson(it)) } })
    })) {
        is HostBusinessResult.Success -> {
            val mapped = result.strictMap("libraryRepository.dedupe") { data ->
                expectJsonArray(data, "libraryRepository.dedupe").map { toClipEntity(it) }
            }
            if (mapped.isSuccess) return mapped.getOrThrow()
        }
        is HostBusinessResult.Failure -> Unit
        HostBusinessResult.Unavailable -> Unit
    }
    return libraryDedupeRowsLegacy(rows)
}

internal fun libraryDedupeRowsLegacy(rows: List<ClipEntity>): List<ClipEntity> {
    val best = linkedMapOf<String, ClipEntity>()
    val ordered = rows.sortedWith(
        compareByDescending<ClipEntity> { it.canPlay() }
            .thenByDescending { it.createdAtEpochMs },
    )
    for (row in ordered) {
        if (row.itemKey !in best) best[row.itemKey] = row
    }
    return best.values.sortedWith(
        compareByDescending<ClipEntity> { it.createdAtEpochMs }.thenBy { it.sortIndex },
    )
}

internal fun librarySideShelf(platform: String, caller: HostBusinessCaller = HostBusinessNative): Boolean {
    if (caller === HostBusinessNative) return librarySideShelfLegacy(platform)
    when (val result = caller.call("libraryRepository.sideShelf", buildJsonObject {
        put("platform", platform)
    })) {
        is HostBusinessResult.Success -> {
            val mapped = result.strictMap("libraryRepository.sideShelf") {
                expectBooleanValue(it, "libraryRepository.sideShelf")
            }
            if (mapped.isSuccess) return mapped.getOrThrow()
        }
        is HostBusinessResult.Failure -> Unit
        HostBusinessResult.Unavailable -> Unit
    }
    return librarySideShelfLegacy(platform)
}

internal fun librarySideShelfLegacy(platform: String): Boolean {
    return platform == "maccms" || platform == PluginRepository.PLATFORM || platform == "park"
}

internal fun libraryPreferredCatalogId(catalogs: List<CatalogEntity>, caller: HostBusinessCaller = HostBusinessNative): String {
    if (caller === HostBusinessNative) return libraryPreferredCatalogIdLegacy(catalogs)
    when (val result = caller.call("libraryRepository.preferredCatalogId", buildJsonObject {
        put("catalogs", buildJsonArray {
            catalogs.forEach {
                add(buildJsonObject {
                    put("id", it.id)
                    put("name", it.name)
                    put("fileName", it.fileName)
                    put("bundled", it.sourceKind == "bundled")
                })
            }
        })
    })) {
        is HostBusinessResult.Success -> {
            val mapped = result.strictMap("libraryRepository.preferredCatalogId") { data ->
                val value = expectStringValue(data, "libraryRepository.preferredCatalogId")
                if (value.isBlank()) com.holyvideo.app.business.invalidShape("libraryRepository.preferredCatalogId 为空")
                value
            }
            if (mapped.isSuccess) return mapped.getOrThrow()
        }
        is HostBusinessResult.Failure -> Unit
        HostBusinessResult.Unavailable -> Unit
    }
    return libraryPreferredCatalogIdLegacy(catalogs)
}

internal fun libraryPreferredCatalogIdLegacy(catalogs: List<CatalogEntity>): String {
    return BundledSeed.preferredId(
        catalogs.map {
            CatalogChoice(
                id = it.id,
                name = it.name,
                fileName = it.fileName,
                bundled = it.sourceKind == "bundled",
            )
        },
    )
}

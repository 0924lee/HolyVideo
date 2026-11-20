package com.holyvideo.app.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.room.Room
import androidx.room.withTransaction
import com.holyvideo.app.catalog.BundledSeed
import com.holyvideo.app.catalog.CatalogExport
import com.holyvideo.app.catalog.CatalogNames
import com.holyvideo.app.catalog.CatalogRefresh
import com.holyvideo.app.catalog.CatalogSource
import com.holyvideo.app.catalog.ListedCatalog
import com.holyvideo.app.catalog.CatalogChoice
import com.holyvideo.app.catalog.CatalogJoiner
import com.holyvideo.app.catalog.CatalogParsers
import com.holyvideo.app.catalog.FeedClip
import com.holyvideo.app.catalog.PostRecord
import com.holyvideo.app.catalog.RefreshItemResult
import com.holyvideo.app.catalog.RefreshKind
import com.holyvideo.app.catalog.ResolvedSource
import com.holyvideo.app.catalog.SourceDocument
import com.holyvideo.app.catalog.SourceKind
import com.holyvideo.app.catalog.SourceVariant
import com.holyvideo.app.catalog.SourceVariants
import com.holyvideo.app.catalog.VideoAsset
import com.holyvideo.app.youtube.YoutubeEngine
import com.holyvideo.app.youtube.YoutubeException
import com.holyvideo.app.youtube.YoutubeRung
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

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
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val ready = CompletableDeferred<Unit>()
    private val db = Room.databaseBuilder(appContext, HolyVideoDatabase::class.java, "holyvideo.db")
        .addMigrations(
            HolyVideoDatabase.MIGRATION_1_2,
            HolyVideoDatabase.MIGRATION_2_3,
            HolyVideoDatabase.MIGRATION_3_4,
        )
        .build()

    val catalogs: Flow<List<CatalogEntity>> = db.catalogs().observe()

    fun start() {
        scope.launch {
            try {
                seedBundledIfNeeded()
                rememberResolvedSources()
            } finally {
                ready.complete(Unit)
            }
        }
    }

    suspend fun awaitReady() = ready.await()

    suspend fun clips(catalogId: String, account: String): List<ClipEntity> = withContext(Dispatchers.IO) {
        awaitReady()
        val rows = if (catalogId.isBlank() || catalogId == SettingsStore.ALL) {
            dedupe(db.clips().all())
        } else {
            db.clips().forCatalog(catalogId)
        }
        if (account.isBlank()) rows else rows.filter { it.account == account }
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
        val parsed = files.map { file ->
            val text = decode(file.bytes)
            Triple(file, text, CatalogParsers.parseFile(file.displayName, text))
        }
        var added = 0
        var playable = 0
        var missing = 0
        var skipped = 0
        val ids = mutableListOf<String>()
        val errors = mutableListOf<String>()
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
                db.catalogs().upsert(
                    CatalogEntity(
                        id = id,
                        name = name,
                        sourceKind = "imported",
                        fileName = file.displayName,
                        storedPath = stored,
                        importedAt = System.currentTimeMillis(),
                        clipCount = clips.size,
                        playableCount = playableCount,
                        customName = existing?.customName.orEmpty(),
                        sourcePlatform = resolved.platform,
                        sourceAccounts = CatalogSource.encodeAccounts(resolved.handles),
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
            SourceKind.Youtube -> return@withContext RefreshItemResult(RefreshKind.Skipped, "这是 YouTube 目录，请用 YouTube 更新。")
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

    suspend fun refreshYoutube(
        id: String,
        shouldContinue: () -> Boolean = { true },
        onProgress: (String) -> Unit = {},
    ): RefreshItemResult = withContext(Dispatchers.IO) {
        awaitReady()
        if (!shouldContinue()) return@withContext RefreshItemResult(RefreshKind.Cancelled, "已取消，这份目录没有改。")
        val catalog = db.catalogs().get(id)
            ?: return@withContext RefreshItemResult(RefreshKind.Skipped, "这份目录已经不在了。")
        val resolved = sourceOf(catalog)
        if (resolved.kind != SourceKind.Youtube) {
            return@withContext RefreshItemResult(RefreshKind.Skipped, resolved.message)
        }
        val url = resolved.handles.firstOrNull { it.startsWith("http") }.orEmpty()
        if (url.isBlank()) return@withContext RefreshItemResult(RefreshKind.Skipped, resolved.message)
        val outcome = try {
            YoutubeEngine.collect(url, shouldContinue, onProgress)
        } catch (error: YoutubeException) {
            if (error.cancelled || !shouldContinue()) {
                return@withContext RefreshItemResult(RefreshKind.Cancelled, "已取消，这份目录没有改。")
            }
            if (error.needsVerification) {
                return@withContext RefreshItemResult(
                    RefreshKind.Retained,
                    "没有替换。原来的目录还在。\n${error.message}",
                    needsVerification = true,
                    verifyUrl = url,
                )
            }
            return@withContext RefreshItemResult(RefreshKind.Failed, "没有替换。原来的目录还在。\n${error.message}")
        }
        val existing = db.clips().forCatalog(catalog.id)
        if (!outcome.complete) {
            return@withContext RefreshItemResult(
                RefreshKind.Retained,
                "没有替换。原来的 ${existing.size} 条还在。\n${outcome.message}",
            )
        }
        val parsed = CatalogParsers.parseJson("youtube.json", outcome.json)
        val clips = CatalogJoiner.build(parsed.posts).clips.map { it.toEntity(catalog.id) }
        val write = CatalogRefresh.writeFor(existing, clips, complete = true, kind = RefreshKind.Updated)
        val replacement = write.clips ?: existing
        val removedPosts = existing.map { it.postId }.toSet() - replacement.map { it.postId }.toSet()
        db.withTransaction {
            db.clips().deleteCatalog(catalog.id)
            if (replacement.isNotEmpty()) db.clips().upsertAll(replacement)
            for (postId in removedPosts) {
                if (db.clips().countForPost(postId) == 0) db.playables().deleteForPost(postId)
            }
            db.catalogs().upsert(CatalogRefresh.rowAfter(catalog, replacement, System.currentTimeMillis()))
        }
        val message = if (replacement.isEmpty()) {
            "这次已完整读完，没有公开视频。原来的 ${existing.size} 条已删除。"
        } else {
            "已换成这次读到的 ${replacement.size} 条。${outcome.message}"
        }
        RefreshItemResult(RefreshKind.Updated, message)
    }

    suspend fun rememberYoutubeLadder(
        catalogId: String,
        itemKey: String,
        rungs: List<YoutubeRung>,
        width: Int,
        height: Int,
    ) = withContext(Dispatchers.IO) {
        awaitReady()
        val clips = db.clips().forCatalog(catalogId)
        val clip = clips.firstOrNull { it.itemKey == itemKey } ?: return@withContext
        val variants = rungs.map { rung ->
            SourceVariant(
                url = "",
                width = rung.width,
                height = rung.height,
                bitRate = rung.bitrate,
                contentType = "youtube",
                itag = rung.itag,
                fps = rung.fps,
                codec = rung.codec,
                videoOnly = rung.videoOnly,
                audioItag = rung.audioItag,
            )
        }
        db.clips().upsertAll(
            listOf(
                clip.copy(
                    width = width.takeIf { it > 0 } ?: clip.width,
                    height = height.takeIf { it > 0 } ?: clip.height,
                    variantsJson = SourceVariants.encode(variants),
                ),
            ),
        )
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

    suspend fun renameCatalog(id: String, raw: String) = withContext(Dispatchers.IO) {
        awaitReady()
        val catalog = db.catalogs().get(id) ?: return@withContext
        db.catalogs().upsert(CatalogNames.apply(catalog, raw))
    }

    suspend fun exportListedZip(): ByteArray = withContext(Dispatchers.IO) {
        awaitReady()
        val listed = db.catalogs().all()
            .sortedWith(compareBy<CatalogEntity> { if (it.sourceKind == "bundled") 0 else 1 }.thenByDescending { it.importedAt })
            .map { catalog -> ListedCatalog(catalog, db.clips().forCatalog(catalog.id)) }
        CatalogExport.zip(listed)
    }

    suspend fun deleteCatalog(id: String) = withContext(Dispatchers.IO) {
        val catalog = db.catalogs().get(id) ?: return@withContext
        if (catalog.sourceKind == "bundled") settings.dismissBundled(catalog.id)
        db.withTransaction {
            db.clips().deleteCatalog(id)
            db.catalogs().delete(id)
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
            val clips = db.clips().forCatalog(catalog.id)
            db.catalogs().upsert(
                catalog.copy(
                    clipCount = clips.size,
                    playableCount = clips.count { it.canPlay() },
                ),
            )
        }
    }

    private suspend fun seedBundledIfNeeded() {
        val names = appContext.assets.list("catalogs")?.sorted().orEmpty()
            .filter { it.endsWith(".json", ignoreCase = true) }
        val signature = names.joinToString("|") { name ->
            val size = appContext.assets.open("catalogs/$name").use { it.readBytes().size }
            "$name:$size"
        }
        val shipped = names.associateWith { BundledSeed.idFor(it) }
        val existing = db.catalogs().all().filter { it.sourceKind == "bundled" }.map { it.id }.toSet()
        val plan = BundledSeed.plan(
            shippedIds = shipped.values.toSet(),
            existingBundledIds = existing,
            dismissedIds = settings.dismissedBundled(),
            signatureMatches = signature == settings.seedSignature(),
        )
        if (!plan.idle) {
            db.withTransaction {
                for (id in plan.removeIds) {
                    dropBundled(id, purgeUnusedPlayables = id in plan.purgePlayablesFor)
                }
                for ((name, id) in shipped) {
                    if (id !in plan.upsertIds) continue
                    val previous = db.catalogs().get(id)
                    if (previous != null && CatalogRefresh.bundledContentStays(previous.refreshedAt)) continue
                    val text = appContext.assets.open("catalogs/$name").bufferedReader().use { it.readText() }
                    val parsed = CatalogParsers.parseFile(name, text)
                    if (parsed.format == "json") {
                        db.playables().upsertAll(playableRows(parsed.posts))
                    }
                    db.clips().deleteCatalog(id)
                    val clips = CatalogJoiner.build(parsed.posts, playableIndex()).clips.map { it.toEntity(id) }
                    db.clips().upsertAll(clips)
                    val resolved = CatalogSource.resolve(
                        SourceDocument(
                            rawText = text,
                            posts = parsed.posts,
                            displayTitle = previous?.displayTitle() ?: parsed.suggestedName,
                            catalogName = parsed.suggestedName,
                            storedPlatform = previous?.sourcePlatform.orEmpty(),
                            storedAccounts = previous?.sourceAccounts.orEmpty(),
                        ),
                        preferStored = true,
                    )
                    db.catalogs().upsert(
                        CatalogEntity(
                            id = id,
                            name = parsed.suggestedName,
                            sourceKind = "bundled",
                            fileName = name,
                            storedPath = "",
                            importedAt = previous?.importedAt ?: 0L,
                            clipCount = clips.size,
                            playableCount = clips.count { it.canPlay() },
                            customName = previous?.customName.orEmpty(),
                            sourcePlatform = resolved.platform,
                            sourceAccounts = CatalogSource.encodeAccounts(resolved.handles),
                            refreshedAt = previous?.refreshedAt ?: 0L,
                        ),
                    )
                }
            }
        }
        if (signature != settings.seedSignature()) settings.setSeedSignature(signature)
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

    private suspend fun allocate(desired: String, fileName: String): Pair<String, CatalogEntity?> {
        val catalogs = db.catalogs().all()
        val sameName = catalogs.firstOrNull { it.sourceKind == "imported" && it.name == desired }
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

    private fun preferredCatalogId(catalogs: List<CatalogEntity>): String {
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

    private fun dedupe(rows: List<ClipEntity>): List<ClipEntity> {
        val best = linkedMapOf<String, ClipEntity>()
        val ordered = rows.sortedWith(
            compareByDescending<ClipEntity> { it.mp4Url.startsWith("http") }
                .thenByDescending { it.createdAtEpochMs },
        )
        for (row in ordered) {
            if (row.itemKey !in best) best[row.itemKey] = row
        }
        return best.values.sortedWith(
            compareByDescending<ClipEntity> { it.createdAtEpochMs }.thenBy { it.sortIndex },
        )
    }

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

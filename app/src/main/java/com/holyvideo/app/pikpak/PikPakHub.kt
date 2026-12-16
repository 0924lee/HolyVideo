package com.holyvideo.app.pikpak

import android.content.Context
import io.github.nihildigit.pikpak.FileDetail
import io.github.nihildigit.pikpak.FileFilter
import io.github.nihildigit.pikpak.FileKind
import io.github.nihildigit.pikpak.FileStat
import io.github.nihildigit.pikpak.MediaVariant
import io.github.nihildigit.pikpak.PikPakClient
import io.github.nihildigit.pikpak.PikPakStreamReader
import io.github.nihildigit.pikpak.RangeAttempt
import io.github.nihildigit.pikpak.StreamRole
import io.github.nihildigit.pikpak.batchGetFileDetails
import io.github.nihildigit.pikpak.fetchHighAvailabilityConfig
import io.github.nihildigit.pikpak.fileHandle
import io.github.nihildigit.pikpak.getFile
import io.github.nihildigit.pikpak.listFilesPaged
import com.holyvideo.app.player.PlaybackDebug
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class PikPakBusyException : Exception("正在登录")

data class PikPakFolder(val id: String, val name: String)

data class PikPakWarm(
    val ref: PikPakRef,
    val mediaId: String?,
    val bytes: Long = 0L,
    val tier: PikPakWarmTier = PikPakWarmTier.FULL,
    val ahead: Boolean? = null,
)

/**
 * One process-wide client. Playback and import share it so a warmed block
 * cache is the same cache ExoPlayer reads. Signed CDN URLs stay inside the SDK.
 */
class PikPakHub private constructor(context: Context) {
    private val appContext = context.applicationContext
    private val secrets = PikPakCredentialStore(appContext)
    private val store = secrets.sessionStore()
    private val gate = PikPakLoginGate()
    private val mutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var client: PikPakClient? = null
    private var accountName: String = ""

    @Volatile
    private var restoredFor: String = ""
    private val restoring = SingleFlight<String, String?>(scope)
    private val qualities = ConcurrentHashMap<String, List<PikPakQuality>>()
    private val details = PikPakDetailCache(scope) { fileId ->
        requireClient().getFile(fileId).also { rememberQualities(fileId, it) }
    }
    private val thumbs = PikPakThumbBatch(scope)
    private val metadata = PikPakMetadataStore(
        File(appContext.noBackupFilesDir, "pikpak_playback_metadata.json"),
        scope,
    )
    private val blockStore = PikPakBlockStore(
        File(appContext.noBackupFilesDir, "pikpak_playback_cache"),
    )

    /** Access order, so the slot read last is the last to close. Guarded by itself. */
    private val sessions = LinkedHashMap<String, PikPakSession>(8, 0.75f, true)
    private val opening = SingleFlight<String, PikPakSession>(scope)
    private val warmLock = Any()
    private val warmSlots = LinkedHashMap<String, WarmSlot>()
    @Volatile
    private var activeKey: String? = null

    fun hasSavedSession(): Boolean = secrets.hasSession()

    fun account(): String = accountName

    /** Feed boot, the player, and the import screen share one restore. */
    suspend fun restore(): String? {
        val name = secrets.lastAccount()
        if (name.isBlank()) return null
        if (restoredFor == name && client != null) return name
        return restoring.join(name) {
            try {
                open(name)
                client?.login()
                accountName = name
                restoredFor = name
                runCatching { metadata.ensureLoaded() }
                runCatching { client?.setTransportMemoryBudgetBytes(256L * 1024 * 1024) }
                scope.launch {
                    runCatching { client?.fetchHighAvailabilityConfig() }
                }
                name
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                null
            }
        }
    }

    suspend fun login(account: String, password: String, remember: Boolean): String {
        val name = account.trim()
        if (name.isBlank() || password.isBlank()) throw IllegalArgumentException("账号和密码都要填")
        if (!gate.tryStart()) throw PikPakBusyException()
        try {
            cancelWarm()
            closeSessions()
            closeClient()
            val signing = clientFor(name, password)
            try {
                val session = signing.login()
                secrets.setLastAccount(name)
                if (remember) secrets.savePassword(name, password) else secrets.clearPassword(name)
                accountName = name
                closeClient()
                client = signing
                // The password supplier stays only when the user asked to remember it.
                if (!remember) {
                    signing.close()
                    client = null
                    open(name)
                    client?.login()
                }
                restoredFor = name
                runCatching { metadata.ensureLoaded() }
                runCatching { client?.setTransportMemoryBudgetBytes(256L * 1024 * 1024) }
                scope.launch { runCatching { client?.fetchHighAvailabilityConfig() } }
                return session.sub.ifBlank { name }
            } catch (error: Throwable) {
                if (client != null && client !== signing) closeClient()
                runCatching { signing.close() }
                if (client === signing) client = null
                throw error
            }
        } finally {
            gate.finish()
        }
    }

    fun loginInFlight(): Boolean = gate.isRunning()

    suspend fun logout() {
        val name = accountName.ifBlank { secrets.lastAccount() }
        cancelWarm()
        closeSessions()
        forgetLookups()
        if (name.isNotBlank()) store.clear(name)
        secrets.clearLastAccount()
        closeClient()
        accountName = ""
        withContext(Dispatchers.IO) {
            runCatching { blockStore.clear() }
            metadata.clear()
        }
    }

    suspend fun forget() {
        cancelWarm()
        closeSessions()
        forgetLookups()
        closeClient()
        secrets.forgetAll()
        accountName = ""
        withContext(Dispatchers.IO) {
            runCatching { blockStore.clear() }
            metadata.clear()
        }
    }

    suspend fun listFolders(
        parentId: String,
        onPage: (shown: List<PikPakFolder>, more: Boolean) -> Unit = { _, _ -> },
    ): List<PikPakFolder> {
        val current = ensureClient()
        val folderOnly = mapOf(FileFilter.kind(FileKind.FOLDER))
        return PikPakFolderPages.collect(
            load = { token ->
                val page = current.listFilesPaged(parentId, PikPakFolderPages.PAGE_SIZE, token, folderOnly)
                val folders = page.files.filter { it.isFolder && it.id.isNotBlank() }
                    .map { PikPakFolder(it.id, it.name.ifBlank { "未命名文件夹" }) }
                folders to page.nextPageToken
            },
            onPage = onPage,
        )
    }

    suspend fun collect(
        folderId: String,
        title: String,
        onProgress: (String) -> Unit,
        shouldContinue: () -> Boolean,
        folderPath: String = title,
    ): PikPakCollectResult {
        val current = ensureClient()
        val session = current.login()
        val accountId = session.sub.ifBlank { accountName }
        scan("start")
        val progress = PikPakProgress()
        onProgress(progress.line())
        val result = try {
            PikPakWalk.collect(
                rootId = folderId,
                list = { parent ->
                    if (!shouldContinue()) throw PikPakScanHalt(PikPakWalkStop.Cancelled)
                    pageNodes(current, parent, shouldContinue) { batch ->
                        progress.page(batch)
                        onProgress(progress.line())
                    }.also {
                        progress.folderDone()
                        onProgress(progress.line())
                    }
                },
                shouldContinue = shouldContinue,
            )
        } catch (error: CancellationException) {
            scan("cancel", "reason" to "scope")
            throw error
        } catch (error: Exception) {
            scan("error", "type" to scanDetail(error))
            throw error
        }
        val name = title.ifBlank { "网盘" }
        val path = folderPath.ifBlank { name }
        scan(
            "end",
            "stop" to (result.stop?.name ?: "done"),
            "videos" to result.videos.size.toString(),
            "folders" to result.foldersListed.toString(),
            "skipped" to result.skippedWithoutHash.toString(),
        )
        val json = if (result.stop == null && result.videos.isNotEmpty()) {
            PikPakCatalog.document(name, accountId, folderId, path, result.videos)
        } else {
            ""
        }
        return PikPakCollectResult(
            json = json,
            title = name,
            complete = result.stop == null,
            kept = result.videos.size,
            message = PikPakWalk.message(path, result),
            folderId = folderId,
            accountId = accountId,
            stop = result.stop,
        )
    }

    /** The quality list comes from the same detail request the SDK handle uses. */
    suspend fun loadQualities(fileId: String, gcid: String): List<PikPakQuality> {
        qualities[fileId]?.let { return it }
        details.get(fileId)
        return qualities[fileId] ?: listOf(PikPakQuality(null, "原文件", 0, 0, 0, true))
    }

    fun cachedQualities(fileId: String): List<PikPakQuality> = qualities[fileId].orEmpty()

    /** Returns the shared session for one content variant, opening it if needed. */
    internal suspend fun sessionFor(
        gcid: String,
        fileId: String,
        mediaId: String?,
        pin: Boolean = false,
    ): PikPakSession {
        val key = PikPakSlots.key(gcid, mediaId)
        synchronized(sessions) { sessions[key] }?.let { existing ->
            if (pin) existing.markPinned(true)
            if (activeKey == key && !existing.active) existing.activate()
            return existing
        }
        val session = opening.join(key) {
            synchronized(sessions) { sessions[key] }?.let { existing ->
                if (pin) existing.markPinned(true)
                if (activeKey == key && !existing.active) existing.activate()
                return@join existing
            }
            val current = ensureClient()
            metadata.ensureLoaded()
            val detail = details.get(fileId)
            val knownSize = metadata.knownStreamSize(gcid, mediaId)
                ?: current.knownStreamSize(gcid, mediaId?.takeIf { it.isNotBlank() } ?: "origin")
            val handle = current.fileHandle(
                detail = detail,
                mediaId = mediaId,
                streamSize = knownSize,
                onRangeAttempt = ::logRangeAttempt,
            )
            val cache = try {
                handle.openCache(blockStore = blockStore)
            } catch (error: Throwable) {
                handle.close()
                throw error
            }
            val demand = current.openTransferDemand(
                io.github.nihildigit.pikpak.ConsumerIntent(
                    epoch = 0L,
                    service = io.github.nihildigit.pikpak.ServiceIntent.PREFETCH,
                    bufferBudget = PikPakSession.PREFETCH_BUDGET,
                ),
            )
            val variant = detail.medias.firstOrNull { if (mediaId == null) it.isOrigin else it.mediaId == mediaId }
            val video = variant?.video
            val bitRate = video?.bitRate?.coerceAtMost(Int.MAX_VALUE.toLong())?.toInt() ?: 0
            val created = PikPakSession(
                gcid = gcid,
                fileId = fileId,
                mediaId = mediaId,
                handle = handle,
                cache = cache,
                demand = demand,
                bitRate = bitRate,
            )
            metadata.remember(
                gcid = gcid,
                fileId = fileId,
                mediaId = mediaId,
                size = cache.size,
                width = video?.width ?: 0,
                height = video?.height ?: 0,
                bitRate = bitRate,
                durationMs = (detail.params["duration"]?.toLongOrNull() ?: video?.duration ?: 0L)
                    .let { if (it > 0L && it < 100_000L) it * 1000L else it },
            )
            metadata.rememberStreamSize(gcid, mediaId, cache.size)
            if (pin) created.markPinned(true)
            if (activeKey == key) {
                created.activate()
            } else {
                created.prefetchIntent()
            }
            val closing = synchronized(sessions) {
                sessions[key] = created
                val keep = sessions.values
                    .filter { it.active || it.pinned || it.activeReaders > 0 }
                    .map { it.key }
                    .toSet() + key
                PikPakSlots.victims(sessions.keys.toList(), keep, max = PikPakSlots.SESSION_MAX)
                    .mapNotNull { sessions.remove(it) }
            }
            closing.forEach { item -> item.close() }
            created
        }
        if (pin) session.markPinned(true)
        if (activeKey == key && !session.active) session.activate()
        return session
    }

    private fun logRangeAttempt(attempt: RangeAttempt) {
        val outcome = attempt.outcome.toString()
        val reason = attempt.endReason?.toString().orEmpty()
        val ttfbMs = attempt.timeToFirstByte?.inWholeMilliseconds ?: 0L
        val slow = ttfbMs >= 1_500L
        val fault = outcome != "Complete" && outcome != "Cancelled" && reason != "Withdrawn" &&
            reason != "Preempted" && reason != "BoundaryStop" && reason != "OptimizedReplacement"
        if (!slow && !fault) return
        PlaybackDebug.note(
            "pp-range",
            "outcome" to outcome,
            "reason" to reason,
            "start" to attempt.start.toString(),
            "delivered" to attempt.delivered.toString(),
            "ttfb" to ttfbMs.toString(),
            "priority" to attempt.priority.toString(),
            "retries" to attempt.retries.toString(),
        )
    }

    /**
     * Diffs the warm window instead of cancelling every prefetch on each page.
     * Each slot keeps its own TransferDemand and prefetch tasks.
     */
    fun warmWindow(current: PikPakWarm?, items: List<PikPakWarm>) {
        val desired = LinkedHashMap<String, PikPakWarm>()
        current?.let { desired[PikPakSlots.key(it.ref.gcid, it.mediaId)] = it.copy(tier = PikPakWarmTier.FULL) }
        items.forEach { item -> desired[PikPakSlots.key(item.ref.gcid, item.mediaId)] = item }
        val removed = ArrayList<WarmSlot>()
        val added = ArrayList<WarmSlot>()
        synchronized(warmLock) {
            val iterator = warmSlots.entries.iterator()
            while (iterator.hasNext()) {
                val entry = iterator.next()
                val want = desired[entry.key]
                val existing = entry.value
                if (want == null || existing.tier != want.tier || existing.mediaId != want.mediaId ||
                    existing.ref.fileId != want.ref.fileId
                ) {
                    removed += existing
                    iterator.remove()
                } else {
                    desired.remove(entry.key)
                }
            }
            for ((key, want) in desired) {
                val slot = WarmSlot(key, want.ref, want.mediaId, want.tier, want.ahead)
                warmSlots[key] = slot
                added += slot
            }
        }
        removed.forEach { cancelSlot(it) }
        if (added.isEmpty()) return
        val batch = scope.async {
            runCatching { prefetchDetails(added.map { it.ref.fileId }) }
        }
        added.forEach { slot ->
            val job = scope.launch {
                if (!synchronized(warmLock) { warmSlots[slot.key] === slot }) return@launch
                runCatching { batch.await() }
                if (!isActive) return@launch
                val session = try {
                    sessionFor(slot.ref.gcid, slot.ref.fileId, slot.mediaId, pin = true)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    PlaybackDebug.note("pp-warm", "skip" to "open", "type" to scanDetail(error))
                    return@launch
                }
                val stillCurrent = synchronized(warmLock) { warmSlots[slot.key] === slot }
                if (!stillCurrent) return@launch
                slot.session = session
                session.markPinned(true)
                val size = session.size
                if (size <= 0L) {
                    PlaybackDebug.note("pp-warm", "skip" to "size-0")
                    return@launch
                }
                val transcode = slot.mediaId != null
                if (session.active) {
                    // A playing item already has a demand; only prioritize its trailing index while waiting.
                    if (session.state == PikPakSessionState.WAITING) {
                        PikPakWarmPlan.tailRange(size, transcode, slot.tier)?.let { tail ->
                            addTask(
                                slot,
                                session.cache.prefetch(
                                    listOf(tail),
                                    StreamRole.FOREGROUND,
                                    PikPakStreamReader.INDEX_PRIORITY,
                                ),
                            )
                        }
                    }
                    return@launch
                }
                session.prefetchIntent()
                val head = PikPakWarmPlan.headRange(size, transcode, slot.tier)
                val tail = PikPakWarmPlan.tailRange(size, transcode, slot.tier)
                if (head != null) {
                    addTask(slot, session.cache.prefetch(listOf(head), owner = session.demand))
                }
                if (tail != null && (head == null || tail.first > head.last)) {
                    addTask(
                        slot,
                        session.cache.prefetch(
                            listOf(tail),
                            StreamRole.FOREGROUND,
                            PikPakStreamReader.INDEX_PRIORITY,
                        ),
                    )
                }
            }
            val stillCurrentJob = synchronized(warmLock) {
                if (warmSlots[slot.key] === slot) {
                    slot.job = job
                    true
                } else {
                    false
                }
            }
            if (!stillCurrentJob) job.cancel()
        }
    }

    /** Legacy entry point used by older call sites. */
    fun warm(current: PikPakWarm?, items: List<PikPakWarm>) {
        warmWindow(current, items)
    }

    private fun addTask(slot: WarmSlot, task: Deferred<Unit>) {
        synchronized(slot.tasks) { slot.tasks += task }
    }

    fun cancelWarm() {
        val slots = synchronized(warmLock) {
            val copy = warmSlots.values.toList()
            warmSlots.clear()
            copy
        }
        slots.forEach { cancelSlot(it) }
    }

    private fun cancelSlot(slot: WarmSlot) {
        slot.job?.cancel()
        slot.job = null
        val tasks = synchronized(slot.tasks) {
            val copy = slot.tasks.toList()
            slot.tasks.clear()
            copy
        }
        tasks.forEach { runCatching { it.cancel() } }
        slot.session?.markPinned(false)
    }

    /** Promote an existing session immediately when its page becomes the target. */
    fun prioritize(gcid: String, fileId: String, mediaId: String?): Boolean {
        val key = PikPakSlots.key(gcid, mediaId)
        val existing = synchronized(sessions) { sessions[key] } ?: return false
        if (existing.fileId != fileId) return false
        activeKey = key
        val others = synchronized(sessions) { sessions.values.filter { it.key != key } }
        others.forEach { it.deactivate() }
        existing.activate()
        return true
    }

    fun activate(url: String) {
        val parsed = PikPakPlayback.parse(url) ?: return
        val key = PikPakSlots.key(parsed.first, parsed.third)
        activeKey = key
        val existing = synchronized(sessions) { sessions[key] }
        val others = synchronized(sessions) { sessions.values.filter { it.key != key } }
        others.forEach { it.deactivate() }
        existing?.activate()
    }

    fun deactivateAll() {
        activeKey = null
        val all = synchronized(sessions) { sessions.values.toList() }
        all.forEach { it.deactivate() }
    }

    fun pauseActive() {
        sessionForUrlKey(activeKey)?.paused()
    }

    fun markWaiting(url: String) {
        sessionForUrl(url)?.waiting()
    }

    fun markPlaying(url: String) {
        sessionForUrl(url)?.playing()
    }

    fun markPaused(url: String) {
        sessionForUrl(url)?.paused()
    }

    fun reportBuffer(url: String, positionMs: Long, bufferedMs: Long, durationMs: Long) {
        sessionForUrl(url)?.reportBuffer(positionMs, bufferedMs, durationMs)
    }

    private fun sessionForUrl(url: String): PikPakSession? {
        val parsed = PikPakPlayback.parse(url) ?: return null
        return sessionForUrlKey(PikPakSlots.key(parsed.first, parsed.third))
    }

    private fun sessionForUrlKey(key: String?): PikPakSession? {
        if (key.isNullOrBlank()) return null
        return synchronized(sessions) { sessions[key] }
    }

    private suspend fun prefetchDetails(fileIds: List<String>) {
        val ids = fileIds.filter { it.isNotBlank() }.distinct()
        if (ids.isEmpty()) return
        val current = ensureClient()
        for (chunk in ids.chunked(100)) {
            val loaded = current.batchGetFileDetails(chunk, usage = "PLAY")
            loaded.forEach { detail ->
                val id = detail.id
                if (id.isNotBlank()) {
                    details.put(id, detail)
                    rememberQualities(id, detail)
                }
            }
        }
    }

    /** One listing of the parent folder answers every expired cover in it. */
    suspend fun refreshThumbnail(mediaKey: String): String {
        val ref = PikPakRef.parse(mediaKey) ?: return ""
        val current = try {
            ensureClient()
        } catch (_: Exception) {
            return ""
        }
        return thumbs.link(ref.folderId, ref.fileId) { folderId -> folderThumbs(current, folderId) }
    }

    fun cachedThumbnail(mediaKey: String): String {
        val ref = PikPakRef.parse(mediaKey) ?: return ""
        return thumbs.cached(ref.folderId, ref.fileId)
    }

    private suspend fun folderThumbs(current: PikPakClient, folderId: String): Map<String, String> {
        val links = HashMap<String, String>()
        var token = ""
        repeat(PikPakThumbBatch.MAX_PAGES) {
            val page = current.listFilesPaged(folderId, pageToken = token)
            page.files.forEach { file ->
                val link = file.thumbnailLink
                if (file.id.isNotBlank() && (link.startsWith("http://") || link.startsWith("https://"))) {
                    links[file.id] = link
                }
            }
            token = page.nextPageToken
            if (token.isBlank()) return links
        }
        return links
    }

    private suspend fun pageNodes(
        current: PikPakClient,
        parentId: String,
        shouldContinue: () -> Boolean,
        onPage: (PikPakPageBatch) -> Unit,
    ): List<PikPakNode> {
        val gathered = PikPakPages.gather(
            load = { token ->
                val page = current.listFilesPaged(parentId, pageToken = token)
                PikPakPageBatch(page.files.map { it.toNode() }, page.nextPageToken)
            },
            shouldContinue = shouldContinue,
            onPage = onPage,
        )
        scan(
            "page",
            "pages" to gathered.pages.toString(),
            "folders" to gathered.folders.toString(),
            "videos" to gathered.videos.toString(),
            "other" to gathered.other.toString(),
            "stop" to (gathered.stop?.name ?: "more"),
        )
        if (gathered.stop != null) throw PikPakScanHalt(gathered.stop)
        return gathered.nodes
    }

    private fun scan(step: String, vararg fields: Pair<String, String>) {
        PlaybackDebug.note("pp-scan", "step" to step, *fields)
    }

    private fun rememberQualities(fileId: String, detail: FileDetail) {
        val drafts = detail.medias.mapNotNull { variant -> draftOf(variant) }
        qualities[fileId] = PikPakQualities.fromDrafts(drafts).ifEmpty {
            listOf(PikPakQuality(null, "原文件", 0, 0, 0, true))
        }
    }

    private fun forgetLookups() {
        details.clear()
        thumbs.clear()
        qualities.clear()
    }

    private suspend fun ensureClient(): PikPakClient {
        client?.let { return it }
        restore()
        return client ?: throw IllegalStateException("请先登录网盘")
    }

    private suspend fun open(account: String) {
        mutex.withLock {
            if (client != null && accountName == account) return
            closeClient()
            client = clientFor(account, secrets.password(account).takeIf { secrets.rememberPassword(account) })
            accountName = account
        }
    }

    private fun clientFor(account: String, password: String?): PikPakClient {
        val saved = password?.takeIf { it.isNotBlank() }
        return PikPakClient(
            account = account,
            passwordSupplier = saved?.let { value -> { value } },
            sessionStore = store,
            explicitDeviceId = secrets.deviceId(account),
            transportMemoryBudgetBytes = 256L * 1024 * 1024,
        )
    }

    private fun requireClient(): PikPakClient {
        return client ?: throw IllegalStateException("请先登录网盘")
    }

    private fun closeSessions() {
        val closing = synchronized(sessions) {
            val all = sessions.values.toList()
            sessions.clear()
            all
        }
        activeKey = null
        closing.forEach { session -> session.close() }
    }

    private fun closeClient() {
        restoredFor = ""
        client?.close()
        client = null
    }

    private class WarmSlot(
        val key: String,
        val ref: PikPakRef,
        val mediaId: String?,
        val tier: PikPakWarmTier,
        val ahead: Boolean?,
    ) {
        var job: Job? = null
        var session: PikPakSession? = null
        val tasks = ArrayList<Deferred<Unit>>()
    }

    companion object {
        @Volatile
        private var instance: PikPakHub? = null

        fun get(context: Context): PikPakHub {
            instance?.let { return it }
            return synchronized(this) {
                instance ?: PikPakHub(context.applicationContext).also { instance = it }
            }
        }
    }
}

private fun FileStat.toNode(): PikPakNode {
    val drafts = medias.mapNotNull { draftOf(it) }
    val video = medias.firstOrNull { it.video != null }?.video
    return PikPakNode(
        id = id,
        name = name,
        folder = isFolder,
        mime = mimeType,
        extension = fileExtension.ifBlank { name.substringAfterLast('.', "") },
        size = sizeBytes,
        hash = hash,
        thumbnail = thumbnailLink,
        durationSec = params["duration"]?.toLongOrNull() ?: video?.duration ?: 0L,
        width = params["width"]?.toIntOrNull() ?: video?.width ?: 0,
        height = params["height"]?.toIntOrNull() ?: video?.height ?: 0,
        variants = drafts,
    )
}

private fun draftOf(variant: MediaVariant): PikPakVariantDraft? {
    if (variant.isOrigin) {
        return PikPakVariantDraft(
            mediaId = null,
            label = "原文件",
            width = variant.video?.width ?: 0,
            height = variant.video?.height ?: 0,
            bitRate = variant.video?.bitRate?.coerceAtMost(Int.MAX_VALUE.toLong())?.toInt() ?: 0,
            original = true,
        )
    }
    val ready = variant.video != null && variant.link.url.isNotBlank() && variant.mediaId.isNotBlank()
    if (!ready) return null
    val video = variant.video ?: return null
    return PikPakVariantDraft(
        mediaId = variant.mediaId,
        label = variant.resolutionName.ifBlank { variant.mediaName },
        width = video.width,
        height = video.height,
        bitRate = video.bitRate.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
        original = false,
    )
}

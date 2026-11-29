package com.holyvideo.app.pikpak

import android.content.Context
import io.github.nihildigit.pikpak.FileDetail
import io.github.nihildigit.pikpak.FileFilter
import io.github.nihildigit.pikpak.FileKind
import io.github.nihildigit.pikpak.FileStat
import io.github.nihildigit.pikpak.MediaVariant
import io.github.nihildigit.pikpak.PikPakClient
import io.github.nihildigit.pikpak.PikPakFileCache
import io.github.nihildigit.pikpak.PikPakFileHandle
import io.github.nihildigit.pikpak.PikPakStreamReader
import io.github.nihildigit.pikpak.StreamRole
import io.github.nihildigit.pikpak.fileHandle
import io.github.nihildigit.pikpak.getFile
import com.holyvideo.app.player.PlaybackDebug
import io.github.nihildigit.pikpak.listFilesPaged
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class PikPakBusyException : Exception("正在登录")

data class PikPakFolder(val id: String, val name: String)

data class PikPakWarm(
    val ref: PikPakRef,
    val mediaId: String?,
    val bytes: Long,
)

/**
 * One process-wide client. Playback and import share it so a warmed block
 * cache is the same cache ExoPlayer reads. Signed CDN URLs stay inside the SDK.
 */
class PikPakHub private constructor(context: Context) {
    private val secrets = PikPakCredentialStore(context.applicationContext)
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

    /** Access order, so the slot read last is the last to close. Guarded by itself. */
    private val caches = LinkedHashMap<String, Opened>(8, 0.75f, true)
    private val opening = SingleFlight<String, Opened>(scope)

    @Volatile
    private var playingKey: String? = null

    @Volatile
    private var currentKey: String? = null
    private var warmJob: Job? = null
    private val warmTasks = mutableListOf<Deferred<Unit>>()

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
                name
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (_: Exception) {
                null
            }
        }
    }

    suspend fun login(account: String, password: String, remember: Boolean): String {
        val name = account.trim()
        if (name.isBlank() || password.isBlank()) throw IllegalArgumentException("账号和密码都要填。")
        if (!gate.tryStart()) throw PikPakBusyException()
        try {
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
        closeCaches()
        forgetLookups()
        if (name.isNotBlank()) store.clear(name)
        secrets.clearLastAccount()
        closeClient()
        accountName = ""
    }

    suspend fun forget() {
        cancelWarm()
        closeCaches()
        forgetLookups()
        closeClient()
        secrets.forgetAll()
        accountName = ""
    }

    suspend fun listFolders(
        parentId: String,
        onPage: (shown: List<PikPakFolder>, more: Boolean) -> Unit = { _, _ -> },
    ): List<PikPakFolder> {
        val current = requireClient()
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
        val current = requireClient()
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
        } catch (error: kotlinx.coroutines.CancellationException) {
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

    suspend fun openReader(gcid: String, fileId: String, mediaId: String?): PikPakStreamReader {
        playingKey = PikPakSlots.key(gcid, mediaId)
        val opened = cacheFor(gcid, fileId, mediaId)
        return opened.cache.openStream(StreamRole.FOREGROUND)
    }

    /**
     * Opens the playing item's handle first (the player shares it), then the
     * neighbors' handles and a head prefetch. Called right after the player is
     * handed the playing item, so the next item is ready before the swipe.
     */
    fun warm(current: PikPakWarm?, items: List<PikPakWarm>) {
        cancelWarm()
        currentKey = current?.let { PikPakSlots.key(it.ref.gcid, it.mediaId) }
        if (items.isEmpty()) return
        warmJob = scope.launch {
            if (current != null) {
                try {
                    cacheFor(current.ref.gcid, current.ref.fileId, current.mediaId)
                } catch (error: kotlinx.coroutines.CancellationException) {
                    throw error
                } catch (_: Exception) {
                }
            }
            for (item in items) {
                if (!isActive) return@launch
                val opened = try {
                    cacheFor(item.ref.gcid, item.ref.fileId, item.mediaId)
                } catch (error: kotlinx.coroutines.CancellationException) {
                    throw error
                } catch (error: Exception) {
                    PlaybackDebug.note("pp-warm", "skip" to "open", "type" to scanDetail(error))
                    continue
                }
                val bytes = PikPakWarmPlan.headBytes(item.bytes, opened.cache.size)
                if (bytes == null) {
                    PlaybackDebug.note("pp-warm", "skip" to "size-0")
                    continue
                }
                val task = opened.cache.prefetch(listOf(0L until bytes), StreamRole.BACKGROUND)
                synchronized(warmTasks) { warmTasks += task }
            }
        }
    }

    fun cancelWarm() {
        warmJob?.cancel()
        warmJob = null
        val tasks = synchronized(warmTasks) {
            val copy = warmTasks.toList()
            warmTasks.clear()
            copy
        }
        tasks.forEach { it.cancel() }
    }

    /** One listing of the parent folder answers every expired cover in it. */
    suspend fun refreshThumbnail(mediaKey: String): String {
        val ref = PikPakRef.parse(mediaKey) ?: return ""
        val current = client ?: return ""
        return thumbs.link(ref.folderId, ref.fileId) { folderId -> folderThumbs(current, folderId) }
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

    /**
     * No lock is held across the network: a neighbor's detail request and
     * length probe cannot make the playing item's first read wait.
     */
    private suspend fun cacheFor(gcid: String, fileId: String, mediaId: String?): Opened {
        val key = PikPakSlots.key(gcid, mediaId)
        synchronized(caches) { caches[key] }?.let { return it }
        return opening.join(key) {
            synchronized(caches) { caches[key] }?.let { return@join it }
            val current = requireClient()
            val detail = details.get(fileId)
            val handle = current.fileHandle(detail, mediaId = mediaId)
            val cache = try {
                handle.openCache()
            } catch (error: Throwable) {
                handle.close()
                throw error
            }
            val opened = Opened(handle, cache)
            val closing = synchronized(caches) {
                caches[key] = opened
                val keep = setOfNotNull(key, playingKey, currentKey)
                PikPakSlots.victims(caches.keys.toList(), keep).mapNotNull { caches.remove(it) }
            }
            closing.forEach { old ->
                old.cache.close()
                old.handle.close()
            }
            opened
        }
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
        )
    }

    private fun requireClient(): PikPakClient {
        return client ?: throw IllegalStateException("请先登录网盘。")
    }

    private fun closeCaches() {
        val closing = synchronized(caches) {
            val all = caches.values.toList()
            caches.clear()
            all
        }
        playingKey = null
        currentKey = null
        closing.forEach { opened ->
            opened.cache.close()
            opened.handle.close()
        }
    }

    private fun closeClient() {
        restoredFor = ""
        client?.close()
        client = null
    }

    private data class Opened(val handle: PikPakFileHandle, val cache: PikPakFileCache)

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

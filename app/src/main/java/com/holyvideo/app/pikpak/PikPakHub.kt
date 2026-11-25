package com.holyvideo.app.pikpak

import android.content.Context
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
import io.github.nihildigit.pikpak.listFiles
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
    private val cacheMutex = Mutex()
    private var client: PikPakClient? = null
    private var accountName: String = ""
    private val qualities = ConcurrentHashMap<String, List<PikPakQuality>>()
    private val thumbs = ConcurrentHashMap<String, String>()
    private val caches = LinkedHashMap<String, Opened>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var warmJob: Job? = null
    private val warmTasks = mutableListOf<Deferred<Unit>>()

    fun hasSavedSession(): Boolean = secrets.hasSession()

    fun account(): String = accountName

    suspend fun restore(): String? {
        val name = secrets.lastAccount()
        if (name.isBlank()) return null
        return try {
            open(name)
            client?.login()
            accountName = name
            name
        } catch (error: kotlinx.coroutines.CancellationException) {
            throw error
        } catch (_: Exception) {
            null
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
        if (name.isNotBlank()) store.clear(name)
        secrets.clearLastAccount()
        closeClient()
        accountName = ""
    }

    suspend fun forget() {
        cancelWarm()
        closeCaches()
        closeClient()
        secrets.forgetAll()
        accountName = ""
    }

    suspend fun listFolders(parentId: String): List<PikPakFolder> {
        val current = requireClient()
        val files = current.listFiles(parentId, extraFilters = mapOf(FileFilter.kind(FileKind.FOLDER)))
        return files.filter { it.isFolder && it.id.isNotBlank() }
            .map { PikPakFolder(it.id, it.name.ifBlank { "未命名文件夹" }) }
            .sortedBy { it.name.lowercase() }
    }

    suspend fun collect(
        folderId: String,
        title: String,
        onProgress: (String) -> Unit,
        shouldContinue: () -> Boolean,
    ): PikPakCollectResult {
        val current = requireClient()
        val session = current.login()
        val accountId = session.sub.ifBlank { accountName }
        scan("start")
        val result = try {
            PikPakWalk.collect(
                rootId = folderId,
                list = { parent ->
                    if (!shouldContinue()) throw PikPakScanHalt(PikPakWalkStop.Cancelled)
                    onProgress("正在列出")
                    pageNodes(current, parent, shouldContinue)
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
        val path = title.ifBlank { "网盘" }
        scan(
            "end",
            "stop" to (result.stop?.name ?: "done"),
            "videos" to result.videos.size.toString(),
            "folders" to result.foldersListed.toString(),
            "skipped" to result.skippedWithoutHash.toString(),
        )
        val json = if (result.stop == null && result.videos.isNotEmpty()) {
            PikPakCatalog.document(path, accountId, folderId, path, result.videos)
        } else {
            ""
        }
        return PikPakCollectResult(
            json = json,
            title = path,
            complete = result.stop == null,
            kept = result.videos.size,
            message = PikPakWalk.message(path, result),
            folderId = folderId,
            accountId = accountId,
            stop = result.stop,
        )
    }

    suspend fun loadQualities(fileId: String, gcid: String): List<PikPakQuality> {
        qualities[fileId]?.let { return it }
        val detail = requireClient().getFile(fileId)
        val drafts = detail.medias.mapNotNull { variant -> draftOf(variant) }
        val options = PikPakQualities.fromDrafts(drafts).ifEmpty {
            listOf(PikPakQuality(null, "原文件", 0, 0, 0, true))
        }
        qualities[fileId] = options
        if (gcid.isNotBlank() && detail.hash.isNotBlank() && !detail.hash.equals(gcid, true)) {
            // The file id moved. Playback still asks the SDK to heal from the stored gcid.
        }
        return options
    }

    fun cachedQualities(fileId: String): List<PikPakQuality> = qualities[fileId].orEmpty()

    suspend fun openReader(gcid: String, fileId: String, mediaId: String?): PikPakStreamReader {
        val opened = cacheFor(gcid, fileId, mediaId)
        return opened.cache.openStream(StreamRole.FOREGROUND)
    }

    fun warm(items: List<PikPakWarm>) {
        cancelWarm()
        if (items.isEmpty()) return
        val tasks = mutableListOf<Deferred<Unit>>()
        warmJob = scope.launch {
            for (item in items) {
                if (!isActive) return@launch
                val opened = runCatching { cacheFor(item.ref.gcid, item.ref.fileId, item.mediaId) }.getOrNull()
                    ?: continue
                val size = opened.cache.size
                if (size <= 0L) continue
                val bytes = item.bytes.coerceIn(1L, size)
                val task = opened.cache.prefetch(listOf(0L until bytes), StreamRole.BACKGROUND)
                synchronized(warmTasks) { warmTasks += task }
                tasks += task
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

    suspend fun refreshThumbnail(mediaKey: String): String {
        val ref = PikPakRef.parse(mediaKey) ?: return ""
        thumbs[ref.fileId]?.let { return it }
        val current = client ?: return ""
        var token = ""
        repeat(8) {
            val page = current.listFilesPaged(ref.folderId, pageToken = token)
            val match = page.files.firstOrNull { it.id == ref.fileId }
            val link = match?.thumbnailLink.orEmpty()
            if (link.startsWith("http://") || link.startsWith("https://")) {
                thumbs[ref.fileId] = link
                return link
            }
            token = page.nextPageToken
            if (token.isBlank()) return ""
        }
        return ""
    }

    private suspend fun pageNodes(
        current: PikPakClient,
        parentId: String,
        shouldContinue: () -> Boolean,
    ): List<PikPakNode> {
        val gathered = PikPakPages.gather(
            load = { token ->
                val page = current.listFilesPaged(parentId, pageToken = token)
                PikPakPageBatch(page.files.map { it.toNode() }, page.nextPageToken)
            },
            shouldContinue = shouldContinue,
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

    private suspend fun cacheFor(gcid: String, fileId: String, mediaId: String?): Opened {
        val key = gcid.lowercase() + "|" + (mediaId ?: PikPakRef.ORIGIN)
        return cacheMutex.withLock {
            caches[key]?.let { return@withLock it }
            val current = requireClient()
            val detail = current.getFile(fileId)
            val handle = current.fileHandle(detail, mediaId = mediaId)
            val cache = handle.openCache()
            val opened = Opened(handle, cache)
            caches[key] = opened
            while (caches.size > 4) {
                val eldest = caches.entries.firstOrNull { it.key != key } ?: break
                caches.remove(eldest.key)
                eldest.value.cache.close()
                eldest.value.handle.close()
            }
            opened
        }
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

    private suspend fun closeCaches() {
        cacheMutex.withLock {
            caches.values.forEach { opened ->
                opened.cache.close()
                opened.handle.close()
            }
            caches.clear()
        }
    }

    private fun closeClient() {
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

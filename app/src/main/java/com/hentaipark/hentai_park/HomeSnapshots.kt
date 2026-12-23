package com.hentaipark.hentai_park

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import android.util.AtomicFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import uniffi.park_ffi.ProgressStore
import java.io.File
import java.security.MessageDigest

/** 只存推荐首屏。站点的授权、图片文件和翻页游标不属于这份快照。 */
internal object HomeSnapshots {
    private const val budget = 32L * 1024 * 1024
    private const val entryLimit = 1024 * 1024
    private const val maxRows = 40
    // 票号/代次状态仅在 stateLock 内访问，保证主线程取票永不阻塞在磁盘 IO 上。
    private val stateLock = Any()
    private val diskLock = Any()
    private var generation = 0L
    private var serial = 0L
    var revision by androidx.compose.runtime.mutableIntStateOf(0)
        private set
    private val versions = mutableMapOf<String, Long>()
    private val fields = setOf(
        "id","title","subtitle","cover","coverAspect","coverBlurred","pages","rating","likes","views",
        "language","category","badge","duration","length","uploaded","workCode","uploader","author",
        "locked","previewOnly","commentsAvailable","presentation","mediaKind","tavernKind","voiceLanguageStatus",
        "voiceMediaForm","voiceNodeType","contentDomain","contentRating","coverRating","isNsfw","chapterCount",
    )

    private fun digest(text: String) = MessageDigest.getInstance("SHA-256")
        .digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

    private fun root(context: Context) = File(context.cacheDir, "park_cache/home_metadata")
    private fun file(context: Context, source: String) = File(root(context), "entry-" + digest(source) + ".json")

    data class Ticket(val source: String, val version: Long, val generation: Long, val identity: String)
    private fun current(ticket: Ticket) = synchronized(stateLock) {
        ticket.generation == generation && versions[ticket.source] == ticket.version
    }

    suspend fun ticket(context: Context, store: ProgressStore, source: String, args: String): Ticket? {
        val (epoch, version) = synchronized(stateLock) {
            generation to (++serial).also { versions[source] = it }
        }
        return try {
            sourceCall(context) { service, request ->
                service.homeFeedIdentity(store, source, request)?.let {
                    Ticket(source, version, epoch, digest(JSONArray(listOf(1, it, args)).toString()))
                }
            }
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { null }
    }

    // 从后台的站点写操作调用，失效后旧请求不能回写。
    fun invalidate(context: Context, source: String) {
        synchronized(stateLock) {
            versions.remove(source)
            revision++
        }
        synchronized(diskLock) {
            runCatching { AtomicFile(file(context, source)).delete() }
        }
    }

    fun clear(store: ProgressStore, cache: String) {
        synchronized(stateLock) {
            generation++
            versions.clear()
        }
        synchronized(diskLock) {
            store.clearStorageCache(cache, true)
        }
    }

    suspend fun read(context: Context, ticket: Ticket): List<JSONObject> = withContext(Dispatchers.IO) {
        if (!current(ticket)) return@withContext emptyList()
        val path = file(context, ticket.source)
        val rawBytes = synchronized(diskLock) {
            if (!current(ticket)) return@synchronized null
            if (!path.isFile) return@synchronized null
            val length = path.length()
            if (length !in 1..entryLimit.toLong()) {
                runCatching { AtomicFile(path).delete() }
                return@synchronized null
            }
            try {
                AtomicFile(path).readFully()
            } catch (_: Exception) {
                runCatching { AtomicFile(path).delete() }
                null
            }
        } ?: return@withContext emptyList()

        try {
            if (!current(ticket)) return@withContext emptyList()
            val doc = JSONObject(rawBytes.decodeToString())
            require(doc.getString("identity") == ticket.identity)
            val rows = doc.getJSONArray("items").objects()
            require(rows.size in 1..maxRows && rows.all { it.optString("id").isNotBlank() })
            if (current(ticket)) rows else emptyList()
        } catch (_: Exception) {
            synchronized(diskLock) {
                if (current(ticket)) runCatching { AtomicFile(path).delete() }
            }
            emptyList()
        }
    }

    private fun preview(row: JSONObject) = JSONObject().apply {
        for (key in fields) {
            val value = row.opt(key)
            if (value is String || value is Boolean || value is Number) put(key, value)
        }
        // 保留屏蔽规则依赖的完整标签、命名空间和作者，不写入任意插件字段。
        put("tags", JSONArray(row.filterTags()))
        put("authors", JSONArray(row.filterAuthors()))
        for (key in listOf("coverImages", "editions", "platforms")) {
            val list = row.optJSONArray(key) ?: continue
            put(key, JSONArray((0 until list.length()).mapNotNull { list.opt(it) as? String }))
        }
    }

    suspend fun save(context: Context, ticket: Ticket, rows: List<JSONObject>) = withContext(Dispatchers.IO) {
        try {
            if (!current(ticket)) return@withContext
            val path = file(context, ticket.source)
            val items = JSONArray(rows.take(maxRows).map(::preview))
            val data = JSONObject().put("identity", ticket.identity).put("items", items).toString().toByteArray()
            currentCoroutineContext().ensureActive()
            synchronized(diskLock) {
                if (!current(ticket)) return@synchronized
                val file = AtomicFile(path)
                if (items.length() == 0 || data.size > entryLimit) {
                    file.delete()
                    return@synchronized
                }
                val stream = file.startWrite()
                try {
                    stream.write(data)
                    file.finishWrite(stream)
                } catch (e: Exception) {
                    file.failWrite(stream)
                    throw e
                }
                val entries = root(context).listFiles().orEmpty().filter { it.isFile && it.name.startsWith("entry-") }
                var bytes = entries.sumOf { it.length() }
                for (old in entries.sortedBy { it.lastModified() }) {
                    if (bytes <= budget) break
                    val length = old.length()
                    if (old.delete()) bytes -= length
                }
            }
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { /* 缓存不可写时仍交付实时内容。 */ }
    }
}

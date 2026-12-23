package com.hentaipark.hentai_park

import android.content.Context
import androidx.compose.runtime.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import uniffi.park_ffi.ProgressStore
import uniffi.park_ffi.SourceFailure
import org.json.JSONArray
import org.json.JSONObject

internal class HomeFeed(val arguments: String, private val store: ProgressStore?) {
    private var snapshot: HomeSnapshots.Ticket? = null
    var restoring by mutableStateOf(store != null)
        private set
    val needsRefresh get() = page == 1 || previewing
    private var previewing = false

    internal fun discardPreview(bumpVersion: Boolean = true) {
        if (!previewing) return
        items.clear()
        firstBatchSize = 0
        previewing = false
        if (bumpVersion) batchVersion++
    }
    val items = mutableStateListOf<JSONObject>()
    var batchVersion by mutableIntStateOf(0)
        private set
    var demandRevision by mutableIntStateOf(0)
        private set
    private var pendingDemand = false
    private var pendingInteractive = false
    private var pendingRetryHint = false

    fun consumePendingRetry(): Boolean {
        val flag = pendingRetryHint
        pendingRetryHint = false
        return flag
    }

    var firstBatchSize by mutableIntStateOf(0)
        private set
    private val seen = mutableSetOf<String>()
    private val cursors = mutableSetOf<String>()
    private var page = 1
    private var offset = 0
    private var cursor: String? = null
    private var restartRequired = false
    var more by mutableStateOf(true)
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var automaticPaused by mutableStateOf(false)
        private set

    suspend fun load(
        context: Context, source: String, retry: Boolean, reader: ManualSiteReader,
        replacingPreview: () -> Unit,
    ) = loadWithFetcher(
        context = context,
        source = source,
        retry = retry,
        replacingPreview = replacingPreview,
        fetchPage = { ctx, src, args, interactive ->
            reader.homePage(ctx, src, args, interactive = interactive)
        },
    )

    internal suspend fun loadWithFetcher(
        context: Context, source: String, retry: Boolean,
        replacingPreview: () -> Unit,
        fetchPage: suspend (Context, String, String, Boolean) -> String,
    ) {
        if (loading) {
            // 旧任务正在退出（如快速回滑取消后的不可取消清理），记录新需求待其退出后由存活订阅者接手。
            pendingDemand = true
            pendingInteractive = pendingInteractive || retry
            return
        }
        if (!retry && (error != null || automaticPaused || !more)) return
        if (retry && (restartRequired || !more)) {
            page = 1
            offset = 0
            cursor = null
            seen.clear()
            cursors.clear()
            items.clear()
            firstBatchSize = 0
            more = true
            restartRequired = false
            batchVersion++
        }
        loading = true
        error = null
        automaticPaused = false
        try {
            if (page == 1 && store != null) {
                val ticket = HomeSnapshots.ticket(context, store, source, arguments)
                if (previewing && snapshot?.identity != ticket?.identity) discardPreview(bumpVersion = true)
                snapshot = ticket
                if (!previewing && ticket != null) {
                    val cached = HomeSnapshots.read(context, ticket)
                    if (cached.isNotEmpty()) {
                        // 快照只参与展示，不能影响新一轮分页、过滤和去重。
                        items.addAll(cached)
                        firstBatchSize = cached.size
                        previewing = true
                        batchVersion++
                    }
                }
                restoring = false
            }
            repeat(3) {
                val args = JSONArray(arguments)
                args.getJSONObject(1).put("page", page).put("offset", offset).put("cursor", cursor)
                val body = fetchPage(context, source, args.toString(), retry)
                val seenSnapshot = seen.toSet()
                // 页面不可见时允许取消解析结果；后台完成预去重，主线程复核 seen 并原子提交。
                val (result, rawCount, candidates) = withContext(Dispatchers.Default) {
                    val doc = JSONObject(body)
                    val rows = buildList {
                        for (section in doc.optJSONArray("sections").objects()) {
                            addAll(section.optJSONArray("items").objects())
                        }
                        addAll(doc.optJSONArray("items").objects())
                    }
                    val localSeen = HashSet<String>(seenSnapshot.size + rows.size)
                    localSeen.addAll(seenSnapshot)
                    val filtered = ArrayList<Pair<String, JSONObject>>(rows.size)
                    for (row in rows) {
                        val id = row.optString("id")
                        if (id.isNotBlank() && localSeen.add(id)) {
                            filtered.add(id to row)
                        }
                    }
                    Triple(doc, rows.size, filtered)
                }
                val fresh = ArrayList<JSONObject>(candidates.size)
                for ((id, row) in candidates) {
                    if (seen.add(id)) fresh.add(row)
                }
                val firstBatch = firstBatchSize == 0 || previewing
                var changed = false
                if (previewing && (fresh.isNotEmpty() || !result.optBoolean("hasNext"))) {
                    replacingPreview()
                    discardPreview(bumpVersion = false)
                    changed = true
                }
                if (fresh.isNotEmpty()) {
                    items.addAll(fresh)
                    changed = true
                }
                if (changed) batchVersion++
                if (firstBatchSize == 0) firstBatchSize = fresh.size
                more = result.optBoolean("hasNext")
                cursor = result.optString("cursor").takeUnless { result.isNull("cursor") }
                val next = cursor
                if (more && next != null && !cursors.add(next)) {
                    restartRequired = true
                    error = "分页链接无效"
                    return
                }
                offset += rawCount
                page++
                if (firstBatch && (!more || fresh.isNotEmpty())) {
                    snapshot?.let { HomeSnapshots.save(context, it, fresh) }
                }
                if (!more || fresh.isNotEmpty()) return
            }
            automaticPaused = true
        } catch (e: CancellationException) {
            throw e
        } catch (_: ManualReadDismissed) {
            error = "需要确认访问"
        } catch (e: Exception) {
            RuntimeJournal.sourceFailure(RuntimeJournal.Event.SourceFeed, e)
            if (e is SourceFailure.LoginRequired || e is SourceFailure.AccessDenied ||
                e is SourceFailure.Configuration || e is SourceFailure.Unsupported) {
                items.clear()
                firstBatchSize = 0
                previewing = false
                restartRequired = true
                batchVersion++
                snapshot?.let { HomeSnapshots.save(context, it, emptyList()) }
                snapshot = null
            }
            error = sourceMessage(e)
        } finally {
            loading = false
            if (pendingDemand) {
                val interactive = pendingInteractive
                pendingDemand = false
                pendingInteractive = false
                // 已成功交付首屏就满足了并发需求。重放 retry 会误取下一页，或清掉末页再请求。
                val served = error == null && !needsRefresh && (items.isNotEmpty() || !more)
                if (!served && (interactive || (error == null && !automaticPaused && more))) {
                    pendingRetryHint = interactive
                    demandRevision++
                }
            }
        }
    }
}

package com.holyvideo.app.leepark

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** 通用作品模型：来源 + 作品 id + 展示字段 + 原始 JSON。 */
data class ParkWork(
    val source: String,
    val id: String,
    val title: String,
    val cover: String,
    val mediaKind: String = "",
    val category: String = "",
    val favorite: Boolean = false,
    val favoritedAt: Long? = null,
    val summary: String = "",
    val tags: List<String> = emptyList(),
    val rawJson: String = "{}",
) {
    fun toJson(): JSONObject = runCatching { JSONObject(rawJson) }.getOrDefault(JSONObject())
        .put("id", id).put("title", title).put("cover", cover)

    companion object {
        fun fromLibrary(source: String, id: String, title: String, cover: String, json: String,
                        favorite: Boolean, favoritedAt: Long?): ParkWork {
            val obj = runCatching { JSONObject(json) }.getOrDefault(JSONObject())
            val kind = obj.optString("mediaKind").ifBlank { obj.optString("type") }
            val category = obj.optString("contentDomain").ifBlank { obj.optString("category") }
            return ParkWork(
                source = source, id = id, title = title, cover = cover, mediaKind = kind,
                category = category, favorite = favorite, favoritedAt = favoritedAt,
                summary = summaryOf(obj),
                tags = tagsOf(obj),
                rawJson = json,
            )
        }

        fun fromBrowse(source: String, obj: JSONObject): ParkWork? {
            val id = obj.optString("id").ifBlank { obj.optString("workId") }
            if (id.isBlank()) return null
            val title = obj.optString("title").ifBlank { obj.optString("name") }.ifBlank { id }
            val cover = obj.optString("cover").ifBlank {
                obj.optJSONArray("coverImages")?.optString(0)?.takeIf { it.isNotBlank() }
                    ?: obj.optString("thumbnail")
            }
            return ParkWork(
                source = source, id = id, title = title, cover = cover,
                mediaKind = obj.optString("mediaKind").ifBlank { obj.optString("type") },
                category = obj.optString("contentDomain").ifBlank { obj.optString("category") },
                summary = summaryOf(obj),
                tags = tagsOf(obj),
                rawJson = obj.toString(),
            )
        }

        private fun summaryOf(obj: JSONObject): String {
            for (key in listOf("desc", "description", "summary", "subtitle")) {
                val value = obj.optString(key)
                if (value.isNotBlank()) return value
            }
            return ""
        }

        private fun tagsOf(obj: JSONObject): List<String> {
            val out = mutableListOf<String>()
            for (key in listOf("tags", "artists", "authors", "tagGroups")) {
                val array = obj.optJSONArray(key) ?: continue
                for (i in 0 until array.length()) {
                    when (val item = array.opt(i)) {
                        is String -> out.add(item)
                        is JSONObject -> out.add(item.optString("name").ifBlank { item.optString("key") })
                    }
                }
            }
            return out.filter { it.isNotBlank() }.distinct().take(24)
        }
    }
}

data class ParkChapter(
    val id: String,
    val title: String,
    val sort: Int,
    val read: Boolean,
    val lastPage: Int,
    val pageCount: Int,
    val position: Int,
    val duration: Int,
)

data class ParkHistoryEntry(
    val work: ParkWork,
    val time: Long,
    val chapterId: String?,
    val chapterTitle: String?,
    val page: Int,
    val pageCount: Int,
    val position: Int?,
)

data class ParkDownloadEntry(
    val uid: String,
    val source: String,
    val title: String,
    val dir: String,
    val createdAt: Long,
    val rawJson: String,
) {
    val stateText: String
        get() = runCatching {
            val obj = JSONObject(rawJson)
            val status = obj.optString("status").ifBlank { obj.optString("state") }
            val total = obj.optInt("total").takeIf { it > 0 } ?: obj.optInt("pageCount")
            val done = obj.optInt("done").takeIf { it > 0 } ?: obj.optInt("completed")
            when {
                status.isNotBlank() && total > 0 -> "$status  $done/$total"
                status.isNotBlank() -> status
                total > 0 -> "$done/$total"
                else -> "已入队"
            }
        }.getOrDefault("已入队")
}

data class ParkCategory(val id: Long, val name: String, val sort: Int, val count: Int)

/**
 * 与旧 LeePark 相同的 `files.dir/park/park.db`（schema user_version 10）只读/轻写访问层。
 * Rust `ProgressStore` 同时打开该库用于进度/目录核心；这里的 UI 查询保持同步、简单，
 * 写操作使用短事务并遵循相同表结构。
 */
class ParkDb(context: Context) : AutoCloseable {
    private val file = File(context.filesDir, "park/park.db")
    private var db: SQLiteDatabase? = null
    val available: Boolean get() = db != null

    init {
        if (file.isFile) {
            db = runCatching {
                SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE).also {
                    it.execSQL("PRAGMA busy_timeout = 3000")
                    runCatching { it.execSQL("PRAGMA foreign_keys = ON") }
                }
            }.onFailure { android.util.Log.e("LeeParkNative", "open park.db failed", it) }.getOrNull()
        }
    }

    private fun <T> readOr(default: T, block: (SQLiteDatabase) -> T): T {
        val database = db ?: return default
        return runCatching { block(database) }.getOrElse {
            android.util.Log.e("LeeParkNative", "db read failed", it)
            default
        }
    }

    private fun write(block: (SQLiteDatabase) -> Unit): Boolean {
        val database = db ?: return false
        return runCatching {
            database.beginTransaction()
            try {
                block(database)
                database.setTransactionSuccessful()
                true
            } finally {
                database.endTransaction()
            }
        }.getOrElse {
            android.util.Log.e("LeeParkNative", "db write failed", it)
            false
        }
    }

    fun favorites(): List<ParkWork> = readOr(emptyList()) { db ->
        val out = mutableListOf<ParkWork>()
        db.rawQuery(
            "SELECT source,id,title,cover,json,favorited_at FROM works WHERE favorite=1 ORDER BY COALESCE(favorited_at,0) DESC",
            null,
        ).use { c ->
            while (c.moveToNext()) {
                out.add(ParkWork.fromLibrary(c.getString(0), c.getString(1), c.getString(2),
                    c.getString(3), c.getString(4), true, if (c.isNull(5)) null else c.getLong(5)))
            }
        }
        out
    }

    fun work(source: String, id: String): ParkWork? = readOr(null) { db ->
        db.rawQuery(
            "SELECT title,cover,json,favorite,favorited_at FROM works WHERE source=? AND id=? LIMIT 1",
            arrayOf(source, id),
        ).use { c ->
            if (c.moveToFirst()) ParkWork.fromLibrary(source, id, c.getString(0), c.getString(1),
                c.getString(2), c.getInt(3) == 1, if (c.isNull(4)) null else c.getLong(4)) else null
        }
    }

    fun search(query: String): List<ParkWork> {
        val q = "%${query.replace("%", "\\%").replace("_", "\\_")}%"
        return readOr(emptyList()) { db ->
            val out = mutableListOf<ParkWork>()
            db.rawQuery(
                "SELECT source,id,title,cover,json,favorited_at FROM works WHERE title LIKE ? ESCAPE '\\' ORDER BY last_update_check DESC LIMIT 120",
                arrayOf(q),
            ).use { c ->
                while (c.moveToNext()) out.add(ParkWork.fromLibrary(c.getString(0), c.getString(1),
                    c.getString(2), c.getString(3), c.getString(4), false,
                    if (c.isNull(5)) null else c.getLong(5)))
            }
            out
        }
    }

    fun history(limit: Int = 100): List<ParkHistoryEntry> = readOr(emptyList()) { db ->
        val out = mutableListOf<ParkHistoryEntry>()
        db.rawQuery(
            """SELECT h.source,h.work_id,h.time,h.chapter_id,h.chapter_title,h.page,h.page_count,h.position,
                      w.title,w.cover,w.json,w.favorite,w.favorited_at
               FROM history h LEFT JOIN works w ON w.source=h.source AND w.id=h.work_id
               ORDER BY h.time DESC LIMIT ?""",
            arrayOf(limit.toString()),
        ).use { c ->
            while (c.moveToNext()) {
                val source = c.getString(0)
                val id = c.getString(1)
                val work = if (c.isNull(8)) ParkWork(source, id, id, "") else ParkWork.fromLibrary(
                    source, id, c.getString(8), c.getString(9), c.optText(10) ?: "{}", c.getIntOrZero(11) == 1,
                    if (c.isNull(12)) null else c.getLong(12),
                )
                out.add(ParkHistoryEntry(work, c.getLong(2), c.optText(3), c.optText(4),
                    c.getInt(5), c.getInt(6), if (c.isNull(7)) null else c.getInt(7)))
            }
        }
        out
    }

    fun downloads(): List<ParkDownloadEntry> = readOr(emptyList()) { db ->
        val out = mutableListOf<ParkDownloadEntry>()
        db.rawQuery("SELECT uid,source,json,dir,created_at FROM download_tasks ORDER BY created_at DESC", null).use { c ->
            while (c.moveToNext()) {
                val raw = c.getString(2) ?: "{}"
                val title = runCatching { JSONObject(raw).optString("title") }.getOrDefault("")
                    .ifBlank { runCatching { JSONObject(raw).optString("name") }.getOrDefault("") }
                    .ifBlank { "下载任务" }
                out.add(ParkDownloadEntry(c.getString(0), c.getString(1), title, c.getString(3), c.getLong(4), raw))
            }
        }
        out
    }

    fun chapters(source: String, workId: String): List<ParkChapter> = readOr(emptyList()) { db ->
        val out = mutableListOf<ParkChapter>()
        db.rawQuery(
            "SELECT chapter_id,title,sort,read,last_page,page_count,position,duration FROM chapters WHERE source=? AND work_id=? ORDER BY sort ASC",
            arrayOf(source, workId),
        ).use { c ->
            while (c.moveToNext()) {
                out.add(ParkChapter(c.getString(0), c.getString(1), c.getInt(2), c.getInt(3) == 1,
                    c.getInt(4), c.getInt(5), c.getInt(6), c.getInt(7)))
            }
        }
        out
    }

    fun chapter(source: String, workId: String, chapterId: String): ParkChapter? =
        chapters(source, workId).firstOrNull { it.id == chapterId }

    fun categories(): List<ParkCategory> = readOr(emptyList()) { db ->
        val out = mutableListOf<ParkCategory>()
        db.rawQuery(
            "SELECT c.id,c.name,c.sort,(SELECT COUNT(*) FROM work_categories wc WHERE wc.category_id=c.id) FROM categories c ORDER BY c.sort ASC, c.id ASC",
            null,
        ).use { c ->
            while (c.moveToNext()) out.add(ParkCategory(c.getLong(0), c.getString(1), c.getInt(2), c.getInt(3)))
        }
        out
    }

    fun favoritesInCategory(categoryId: Long?): List<ParkWork> {
        if (categoryId == null) return favorites()
        return readOr(emptyList()) { db ->
            val out = mutableListOf<ParkWork>()
            db.rawQuery(
                """SELECT w.source,w.id,w.title,w.cover,w.json,w.favorited_at
                   FROM works w JOIN work_categories wc ON wc.source=w.source AND wc.work_id=w.id
                   WHERE wc.category_id=? ORDER BY COALESCE(w.favorited_at,0) DESC""",
                arrayOf(categoryId.toString()),
            ).use { c ->
                while (c.moveToNext()) out.add(ParkWork.fromLibrary(c.getString(0), c.getString(1),
                    c.getString(2), c.getString(3), c.getString(4), true,
                    if (c.isNull(5)) null else c.getLong(5)))
            }
            out
        }
    }

    fun counts(): Triple<Int, Int, Int> = readOr(Triple(0, 0, 0)) { db ->
        fun count(sql: String) = db.rawQuery(sql, null).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
        Triple(
            count("SELECT COUNT(*) FROM works WHERE favorite=1"),
            count("SELECT COUNT(*) FROM history"),
            count("SELECT COUNT(*) FROM download_tasks"),
        )
    }

    fun toggleFavorite(work: ParkWork, on: Boolean = !work.favorite): Boolean = write { db ->
        val existing = db.rawQuery(
            "SELECT favorite FROM works WHERE source=? AND id=?", arrayOf(work.source, work.id),
        ).use { c -> if (c.moveToFirst()) c.getInt(0) == 1 else null }
        if (existing == null) {
            db.execSQL(
                "INSERT OR IGNORE INTO works(source,id,title,cover,json,favorite,favorited_at) VALUES(?,?,?,?,?,?,?)",
                arrayOf<Any?>(work.source, work.id, work.title, work.cover, work.rawJson, if (on) 1 else 0,
                    if (on) System.currentTimeMillis() else null),
            )
            val changed = db.update("works", ContentValues().apply {
                put("title", work.title); put("cover", work.cover); put("json", work.rawJson)
                put("favorite", if (on) 1 else 0)
                if (on) put("favorited_at", System.currentTimeMillis())
            }, "source=? AND id=?", arrayOf(work.source, work.id))
            if (changed <= 0) throw IllegalStateException("works insert failed")
        } else {
            db.update("works", ContentValues().apply {
                put("favorite", if (on) 1 else 0)
                put("favorited_at", if (on) System.currentTimeMillis() else null)
            }, "source=? AND id=?", arrayOf(work.source, work.id))
        }
    }


    /** 把详情页拿到的作品概要写回 works（不改变收藏状态）。 */
    fun rememberWork(work: ParkWork, detailJson: String): Boolean = write { db ->
        db.execSQL(
            "INSERT OR IGNORE INTO works(source,id,title,cover,json) VALUES(?,?,?,?,?)",
            arrayOf<Any?>(work.source, work.id, work.title, work.cover, work.rawJson),
        )
        db.update(
            "works",
            ContentValues().apply {
                put("title", work.title); put("cover", work.cover); put("json", detailJson)
            },
            "source=? AND id=?",
            arrayOf(work.source, work.id),
        )
    }

    /** 保存章节阅读进度（对应 Rust ledger 的 chapters/history 表约定）。 */
    fun saveProgress(
        work: ParkWork, chapterId: String, chapterTitle: String,
        page: Int, pageCount: Int, read: Boolean, positionSeconds: Int? = null,
    ): Boolean = write { db ->
        val now = System.currentTimeMillis()
        db.execSQL(
            "INSERT OR IGNORE INTO chapters(source,work_id,chapter_id,title,last_page,page_count,read,date_fetch,progress_updated_at,date_read) VALUES(?,?,?,?,0,0,0,0,?,NULL)",
            arrayOf<Any?>(work.source, work.id, chapterId, chapterTitle, now),
        )
        val values = ContentValues().apply {
            put("last_page", page)
            put("page_count", pageCount)
            put("read", if (read) 1 else 0)
            put("progress_updated_at", now)
            if (read) put("date_read", now)
            if (positionSeconds != null) {
                put("position", positionSeconds)
                put("position_updated_at", now)
            }
        }
        db.update("chapters", values, "source=? AND work_id=? AND chapter_id=?",
            arrayOf(work.source, work.id, chapterId))
        db.execSQL(
            "INSERT OR REPLACE INTO history(source,work_id,time,chapter_id,chapter_title,page,page_count,position) VALUES(?,?,?,?,?,?,?,?)",
            arrayOf<Any?>(work.source, work.id, now, chapterId, chapterTitle, page, pageCount, positionSeconds),
        )
        db.execSQL(
            "INSERT OR IGNORE INTO works(source,id,title,cover,json) VALUES(?,?,?,?,?)",
            arrayOf<Any?>(work.source, work.id, work.title, work.cover, work.rawJson),
        )
    }

    /** 标记章节已读/未读（对齐 Rust markChaptersRead：未读时清零 last_page 与播放位置）。 */
    fun setChaptersRead(source: String, workId: String, chapterIds: List<String>, read: Boolean): Boolean = write { db ->
        if (chapterIds.isEmpty()) return@write
        val now = System.currentTimeMillis()
        val placeholders = chapterIds.joinToString(",") { "?" }
        val args = mutableListOf<Any?>(if (read) 1 else 0)
        args.add(if (read) now else null)
        if (!read) args.add(0)
        args.add(if (!read) 0 else null)
        args.add(source); args.add(workId)
        chapterIds.forEach { args.add(it) }
        db.execSQL(
            "UPDATE chapters SET read=?, date_read=?" +
                (if (!read) ", last_page=?" else "") +
                (if (!read) ", position=?" else "") +
                " WHERE source=? AND work_id=? AND chapter_id IN ($placeholders)",
            args.toTypedArray(),
        )
    }

    fun setChapterRead(source: String, workId: String, chapterId: String, read: Boolean): Boolean =
        setChaptersRead(source, workId, listOf(chapterId), read)

    fun saveDownload(entry: ParkDownloadEntry): Boolean = write { db ->
        db.execSQL(
            "INSERT OR REPLACE INTO download_tasks(uid,source,json,dir,created_at) VALUES(?,?,?,?,?)",
            arrayOf<Any?>(entry.uid, entry.source, entry.rawJson, entry.dir, entry.createdAt),
        )
    }



    data class TavernResourceRow(val uid: String, val kind: String, val title: String, val cardJson: String, val pinned: Boolean = false)
    data class TavernSessionRow(val id: String, val resourceUid: String, val title: String, val dataJson: String, val updatedAt: Long)

    fun tavernResources(): List<TavernResourceRow> = readOr(emptyList()) { db ->
        val out = mutableListOf<TavernResourceRow>()
        db.rawQuery(
            "SELECT uid,kind,COALESCE(json_extract(item_json,'$.title'),uid),card_json,COALESCE(json_extract(item_json,'$.tavernPinned')=1,0) FROM tavern_resources ORDER BY saved_at DESC",
            null,
        ).use { c ->
            while (c.moveToNext()) out.add(TavernResourceRow(c.getString(0), c.getString(1), c.getString(2) ?: c.getString(0), c.getString(3) ?: "{}", c.getInt(4) == 1))
        }
        out
    }

    data class TavernOriginalBlob(val format: String, val bytes: ByteArray)

    /** 读取 tavern_resources 的原始文件字节/格式（保存的 PNG 角色卡可还原原文件导出）。 */
    fun tavernResourceOriginal(uid: String): TavernOriginalBlob? = readOr(null) { db ->
        db.rawQuery("SELECT format, original FROM tavern_resources WHERE uid=? LIMIT 1", arrayOf(uid)).use { c ->
            if (!c.moveToFirst() || c.isNull(1)) null
            else TavernOriginalBlob(c.getString(0).orEmpty().ifBlank { "json" }, c.getBlob(1))
        }
    }

    fun updateTavernCard(uid: String, cardJson: String): Boolean = write { db ->
        db.execSQL("UPDATE tavern_resources SET card_json=?, saved_at=? WHERE uid=?", arrayOf<Any?>(cardJson, System.currentTimeMillis(), uid))
    }

    fun tavernSessionsFull(): List<TavernSessionRow> = readOr(emptyList()) { db ->
        val out = mutableListOf<TavernSessionRow>()
        db.rawQuery("SELECT id,resource_uid,data_json,updated_at FROM tavern_sessions ORDER BY updated_at DESC", null).use { c ->
            while (c.moveToNext()) {
                val data = c.getString(2) ?: "{}"
                val title = runCatching { JSONObject(data).optString("title") }.getOrDefault("").ifBlank { c.getString(0).take(12) }
                out.add(TavernSessionRow(c.getString(0), c.getString(1), title, data, c.getLong(3)))
            }
        }
        out
    }

    fun updateTavernSession(id: String, dataJson: String): Boolean = write { db ->
        db.execSQL("UPDATE tavern_sessions SET data_json=?, updated_at=? WHERE id=?", arrayOf<Any?>(dataJson, System.currentTimeMillis(), id))
    }

    fun upsertSubscription(source: String, dimension: String, target: String, label: String, notify: Boolean, identity: String): Boolean = write { db ->
        val now = System.currentTimeMillis()
        db.execSQL(
            "INSERT OR IGNORE INTO subscriptions(identity,source,dimension,target,label,enabled,notify,created_at) VALUES(?,?,?,?,?,1,?,?)",
            arrayOf<Any?>(identity, source, dimension, target, label, if (notify) 1 else 0, now),
        )
        db.execSQL(
            "UPDATE subscriptions SET label=?, notify=? WHERE identity=?",
            arrayOf<Any?>(label, if (notify) 1 else 0, identity),
        )
        db.execSQL("INSERT OR IGNORE INTO subscription_checks(identity) VALUES(?)", arrayOf<Any?>(identity))
    }

    fun updateSubscription(identity: String, label: String, enabled: Boolean, notify: Boolean): Boolean = write { db ->
        db.execSQL(
            "UPDATE subscriptions SET label=?, enabled=?, notify=? WHERE identity=?",
            arrayOf<Any?>(label, if (enabled) 1 else 0, if (notify) 1 else 0, identity),
        )
    }

    fun deleteSubscription(identity: String): Boolean = write { db ->
        db.execSQL("DELETE FROM subscription_event_targets WHERE identity=?", arrayOf<Any?>(identity))
        db.execSQL("DELETE FROM subscription_seen WHERE identity=?", arrayOf<Any?>(identity))
        db.execSQL("DELETE FROM subscription_checks WHERE identity=?", arrayOf<Any?>(identity))
        db.execSQL("DELETE FROM subscriptions WHERE identity=?", arrayOf<Any?>(identity))
    }

    fun deleteWorkTask(source: String, workId: String): Boolean = write { db ->
        db.execSQL("DELETE FROM download_tasks WHERE source=? AND uid=?", arrayOf<Any?>(source, workId))
    }

    data class TavernSummaryRow(val uid: String, val kind: String, val title: String, val format: String)

    fun tavernResourceList(): List<TavernSummaryRow> = readOr(emptyList()) { db ->
        val out = mutableListOf<TavernSummaryRow>()
        db.rawQuery("SELECT uid,kind,COALESCE(json_extract(item_json,'$.title'),uid),format FROM tavern_resources ORDER BY saved_at DESC", null).use { c ->
            while (c.moveToNext()) out.add(TavernSummaryRow(c.getString(0), c.getString(1), c.getString(2) ?: c.getString(0), c.getString(3) ?: ""))
        }
        out
    }


    /** 保存媒体播放位置（秒）到 chapters.position/duration 与 history.position，不覆盖阅读页码。 */
    fun saveMediaPosition(work: ParkWork, chapterId: String, chapterTitle: String, seconds: Int, durationSeconds: Int? = null): Boolean = write { db ->
        val now = System.currentTimeMillis()
        db.execSQL(
            "INSERT OR IGNORE INTO chapters(source,work_id,chapter_id,title,last_page,page_count,read,date_fetch,position,duration,position_updated_at) VALUES(?,?,?,?,0,0,0,0,0,0,?)",
            arrayOf<Any?>(work.source, work.id, chapterId, chapterTitle, now),
        )
        if (durationSeconds != null && durationSeconds > 0) {
            db.execSQL(
                "UPDATE chapters SET position=?, duration=?, position_updated_at=? WHERE source=? AND work_id=? AND chapter_id=?",
                arrayOf<Any?>(seconds, durationSeconds, now, work.source, work.id, chapterId),
            )
        } else {
            db.execSQL(
                "UPDATE chapters SET position=?, position_updated_at=? WHERE source=? AND work_id=? AND chapter_id=?",
                arrayOf<Any?>(seconds, now, work.source, work.id, chapterId),
            )
        }
        db.execSQL(
            "INSERT OR IGNORE INTO history(source,work_id,time,chapter_id,chapter_title,page,page_count,position) VALUES(?,?,?,?,?,0,0,?)",
            arrayOf<Any?>(work.source, work.id, now, chapterId, chapterTitle, seconds),
        )
        db.execSQL(
            "UPDATE history SET position=?, chapter_id=?, chapter_title=?, time=? WHERE source=? AND work_id=?",
            arrayOf<Any?>(seconds, chapterId, chapterTitle, now, work.source, work.id),
        )
        db.execSQL(
            "INSERT OR IGNORE INTO works(source,id,title,cover,json) VALUES(?,?,?,?,?)",
            arrayOf<Any?>(work.source, work.id, work.title, work.cover, work.rawJson),
        )
    }

    data class SubscriptionRow(
        val identity: String, val source: String, val dimension: String,
        val target: String, val label: String, val enabled: Boolean, val notify: Boolean = true,
    )

    fun subscriptions(): List<SubscriptionRow> = readOr(emptyList()) { db ->
        val out = mutableListOf<SubscriptionRow>()
        db.rawQuery(
            "SELECT identity,source,dimension,target,label,enabled,notify FROM subscriptions ORDER BY created_at DESC",
            null,
        ).use { c ->
            while (c.moveToNext()) out.add(SubscriptionRow(c.getString(0), c.getString(1),
                c.getString(2), c.getString(3), c.getString(4), c.getInt(5) == 1, c.getInt(6) == 1))
        }
        out
    }

    fun tavernSummary(): Pair<List<String>, List<String>> = readOr(emptyList<String>() to emptyList()) { db ->
        val resources = mutableListOf<String>()
        runCatching {
            db.rawQuery("SELECT kind,format,card_json FROM tavern_resources ORDER BY saved_at DESC", null).use { c ->
                while (c.moveToNext()) {
                    val card = c.getString(2) ?: "{}"
                    val name = runCatching {
                        val o = JSONObject(card)
                        o.optString("name").ifBlank { o.optString("title") }
                    }.getOrDefault("")
                    resources.add("${name.ifBlank { "角色卡资源" }} · ${c.getString(0)}/${c.getString(1)}")
                }
            }
        }
        val sessions = mutableListOf<String>()
        runCatching {
            db.rawQuery("SELECT id,data_json FROM tavern_sessions ORDER BY updated_at DESC LIMIT 30", null).use { c ->
                while (c.moveToNext()) {
                    val data = c.getString(1) ?: "{}"
                    val title = runCatching {
                        val o = JSONObject(data)
                        o.optString("title").ifBlank { o.optString("name") }
                    }.getOrDefault("")
                    sessions.add(title.ifBlank { c.getString(0).take(12) })
                }
            }
        }
        resources to sessions
    }

    fun clearHistory(): Boolean = write { db ->
        db.execSQL("DELETE FROM history")
    }

    fun setSubscriptionEnabled(identity: String, enabled: Boolean): Boolean = write { db ->
        db.execSQL("UPDATE subscriptions SET enabled=? WHERE identity=?", arrayOf<Any?>(if (enabled) 1 else 0, identity))
    }

    override fun close() {
        runCatching { db?.close() }
        db = null
    }
}

private fun android.database.Cursor.optText(index: Int): String? =
    if (isNull(index)) null else getString(index)

private fun android.database.Cursor.getIntOrZero(index: Int): Int =
    if (isNull(index)) 0 else getInt(index)

/** 把 browse 返回的 JSON 字符串里的作品列表抽出来（扁平列表，跳过 section 包装）。 */
fun parseBrowseItems(source: String, contentJson: String): List<ParkWork> {
    val root = runCatching { JSONObject(contentJson) }.getOrNull()
        ?: runCatching { JSONArray(contentJson) }.getOrNull()?.let { JSONObject().put("items", it) }
        ?: return emptyList()
    val out = mutableListOf<ParkWork>()
    fun consume(array: JSONArray?) {
        if (array == null) return
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val nested = item.optJSONArray("items")
            if (nested != null && item.optString("id").isBlank()) {
                consume(nested)
                continue
            }
            if (item.optString("id").isBlank() && item.optString("workId").isBlank()) continue
            ParkWork.fromBrowse(source, item)?.let(out::add)
        }
    }
    consume(root.optJSONArray("items"))
    val sections = root.optJSONArray("sections")
    if (sections != null) {
        for (i in 0 until sections.length()) consume(sections.optJSONObject(i)?.optJSONArray("items"))
    }
    return out.distinctBy { it.id }
}

fun String.truncate(max: Int): String = if (length <= max) this else take(max - 1) + "…"

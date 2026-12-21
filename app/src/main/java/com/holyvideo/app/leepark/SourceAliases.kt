package com.holyvideo.app.leepark

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * LeePark 与上游 Hentai-Park 的站点标识分叉映射。
 *
 * LeePark 的旧内置脚本把上游的 hentai* 标识改成了 Lee*（域名也按旧站修改）。
 * 移植的 Rust 核心与上游内置脚本使用上游标识，因此必须在打开原生核心前把
 * 旧书库、源注册表与设置中的标识一次性映射过去，否则收藏/进度/已安装源对不上。
 *
 * 映射为幂等：已经不存在旧 key 时不会修改任何数据。旧 key 的站点私有状态文件
 * （source_state_<key>.json）由 Rust 核心用“文件名”作为 AES-GCM 认证头加密，
 * 改名后无法解密，所以这里只把它归档为 legacy_source_state_<key>.json 保留原字节，
 * 对应站点会使用新的官方内置脚本重新初始化状态（详见交付报告）。
 */
object SourceAliases {
    val legacyToCurrent: Map<String, String> = linkedMapOf(
        "Leeasmr" to "hentaiasmr",
        "Leehaven" to "hentaihaven",
        "eLee" to "ehentai",
        "eLee_reverse" to "ehentai_reverse",
        "nLee" to "nhentai",
    )
    val currentToLegacy: Map<String, String> = legacyToCurrent.entries.associate { (k, v) -> v to k }

    fun normalize(source: String): String = legacyToCurrent[source] ?: source

    /** 幂等映射 SQLite 书库里的所有 source 列。返回更新过的行数（含冲突跳过的数量）。 */
    fun migrateDatabase(db: SQLiteDatabase): Int {
        var changed = 0
        db.beginTransaction()
        try {
            val tables = mutableSetOf<String>()
            db.rawQuery("SELECT name FROM sqlite_master WHERE type='table'", null).use { cursor ->
                while (cursor.moveToNext()) tables.add(cursor.getString(0))
            }
            fun columns(table: String): Set<String> {
                val result = mutableSetOf<String>()
                db.rawQuery("PRAGMA table_info($table)", null).use { c ->
                    while (c.moveToNext()) result.add(c.getString(1))
                }
                return result
            }
            // 含 source 列的表。subscription_checks 只有 identity 没有 source。
            for (table in listOf(
                "works", "chapters", "history", "download_tasks", "work_categories",
                "subscriptions", "subscription_events",
            )) {
                if (table !in tables) continue
                val cols = columns(table)
                if ("source" !in cols) continue
                for ((old, new) in legacyToCurrent) {
                    // 主键冲突时保留新记录，旧记录留待用户处理，不静默删除任何数据。
                    changed += db.compileStatement("UPDATE OR IGNORE $table SET source=? WHERE source=?")
                        .use { it.bindString(1, new); it.bindString(2, old); it.executeUpdateDelete() }
                }
                val leftovers = db.rawQuery(
                    "SELECT COUNT(*) FROM $table WHERE source IN (${legacyToCurrent.keys.joinToString(",") { "?" }})",
                    legacyToCurrent.keys.toTypedArray(),
                ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
                if (leftovers > 0) {
                    android.util.Log.w("LeeParkNative", "source map conflict: $table kept $leftovers legacy rows")
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return changed
    }

    /** 纯数据层：映射 sources.json 对象，原地修改并返回是否有变化。 */
    fun migrateRegistry(root: JSONObject, archiveRemovedScripts: (String) -> Unit = {}): Boolean {
        var changed = false
        val sources = root.optJSONArray("sources") ?: JSONArray()
        val keep = mutableListOf<JSONObject>()
        val seen = mutableSetOf<String>()
        for (i in 0 until sources.length()) {
            val row = sources.optJSONObject(i) ?: continue
            val oldKey = row.optString("key")
            val mapped = legacyToCurrent[oldKey]
            if (mapped != null) {
                changed = true
                // 让 Rust `load_bundled_plugins` 用官方脚本重新 seed 该站点；
                // 已删除官方源的记录在 removedOfficial 里保留，seed 会尊重它。
                archiveRemovedScripts(oldKey)
                continue
            }
            val key = row.optString("key")
            if (key.isNotEmpty() && seen.add(key)) keep.add(row)
        }
        if (changed) {
            val merged = JSONArray()
            keep.forEach { merged.put(it) }
            root.put("sources", merged)
        }
        val removed = root.optJSONArray("removedOfficial")
        if (removed != null) {
            val next = JSONArray()
            val mappedSeen = mutableSetOf<String>()
            var removedChanged = false
            for (i in 0 until removed.length()) {
                val key = removed.optString(i)
                val mapped = legacyToCurrent[key]
                if (mapped != null) removedChanged = true
                val finalKey = mapped ?: key
                if (finalKey.isNotEmpty() && mappedSeen.add(finalKey)) next.put(finalKey)
            }
            if (removedChanged) {
                changed = true
                root.put("removedOfficial", next)
            }
        }
        return changed
    }

    /** 把 settings.json 等 JSON 中的站点引用按映射表替换（不触碰作品标题/用户输入字段）。 */
    fun migrateReferences(json: JSONObject): Boolean {
        var changed = false
        val listKeys = setOf(
            "homeHiddenSources", "homeExpandedSources", "libraryFilterSources", "aggregateExcluded",
            "tagDownloadIgnoredSources", "replyWithoutAsking", "aggregateSites", "searchSites",
        )
        for (key in listKeys) {
            val arr = json.optJSONArray(key) ?: continue
            val next = JSONArray()
            var local = false
            for (i in 0 until arr.length()) {
                val value = arr.optString(i)
                val mapped = legacyToCurrent[value] ?: value
                if (mapped != value) local = true
                next.put(mapped)
            }
            if (local) {
                json.put(key, next)
                changed = true
            }
        }
        val ignored = json.optJSONObject("ignoredSourceUpdates")
        if (ignored != null) {
            val next = JSONObject()
            var local = false
            for (key in ignored.keys().asSequence().toList()) {
                val mapped = legacyToCurrent[key] ?: key
                if (mapped != key) local = true
                next.put(mapped, ignored.get(key))
            }
            if (local) {
                json.put("ignoredSourceUpdates", next)
                changed = true
            }
        }
        for (key in listOf("homeSources", "sourceOptions", "rememberedFilters")) {
            val obj = json.optJSONObject(key) ?: continue
            val next = JSONObject()
            var local = false
            for (entry in obj.keys().asSequence().toList()) {
                val mapped = legacyToCurrent[entry] ?: entry
                if (mapped != entry) local = true
                next.put(mapped, obj.get(entry))
            }
            if (local) {
                json.put(key, next)
                changed = true
            }
        }
        return changed
    }

    /**
     * 文件层迁移：`<filesDir>/park` 下的 sources.json、插件脚本、设置引用与源私有状态归档。
     * 返回是否做了修改。任何损坏的 JSON 都保持原文件不动，宁可不迁也不破坏用户数据。
     */
    fun migrateFiles(root: File): Boolean {
        var changed = false
        val registry = File(root, "sources.json")
        if (registry.isFile) {
            runCatching {
                val json = JSONObject(registry.readText())
                val scriptsDir = File(root, "sources")
                val modified = migrateRegistry(json) { oldKey ->
                    val oldScript = File(scriptsDir, "$oldKey.js")
                    val mappedKey = legacyToCurrent.getValue(oldKey)
                    val newScript = File(scriptsDir, "$mappedKey.js")
                    val archiveDir = File(root, "legacy_sources")
                    archiveDir.mkdirs()
                    // 旧脚本由官方内置脚本取代：删除而不是改名，避免旧 key 断言失败。
                    if (oldScript.isFile) {
                        oldScript.copyTo(File(archiveDir, "$oldKey.js"), overwrite = true)
                        oldScript.delete()
                    }
                    if (newScript.isFile && newScript.readText().contains(oldKey)) {
                        newScript.copyTo(File(archiveDir, "$mappedKey.js"), overwrite = true)
                        newScript.delete()
                    }
                }
                if (modified) {
                    registry.writeText(json.toString())
                    changed = true
                }
            }
        }
        for ((oldKey, newKey) in legacyToCurrent) {
            val oldScript = File(root, "sources/$oldKey.js")
            if (oldScript.isFile) {
                val archiveDir = File(root, "legacy_sources")
                archiveDir.mkdirs()
                oldScript.copyTo(File(archiveDir, "$oldKey.js"), overwrite = true)
                oldScript.delete()
                changed = true
            }
            // Rust state 的 AES-GCM AAD 是文件名，不能改名沿用；归档保留原字节。
            val state = File(root, "source_state_$oldKey.json")
            if (state.isFile) {
                val archive = File(root, "legacy_source_state_$oldKey.json")
                if (!archive.exists()) state.renameTo(archive) else state.delete()
                changed = true
            }
        }
        val settings = File(root, "settings.json")
        if (settings.isFile) {
            runCatching {
                val json = JSONObject(settings.readText())
                if (migrateReferences(json)) {
                    settings.writeText(json.toString())
                    changed = true
                }
            }
        }
        return changed
    }

    /** 手动重新执行映射（幂等，不写 marker 判断）。 */
    @Synchronized
    fun forceMigrate(context: Context): Boolean {
        val root = File(context.filesDir, "park")
        var changed = false
        if (root.isDirectory) {
            changed = migrateFiles(root) || changed
            val dbFile = File(root, "park.db")
            if (dbFile.isFile) {
                runCatching {
                    val db = SQLiteDatabase.openDatabase(dbFile.path, null, SQLiteDatabase.OPEN_READWRITE)
                    try { changed = migrateDatabase(db) > 0 || changed } finally { db.close() }
                }.onFailure { android.util.Log.e("LeeParkNative", "source db migration failed", it) }
            }
        }
        return changed
    }

    /** Activity 启动、Rust 开库前调用；按 marker 保证只迁移一次。 */
    @Synchronized
    fun migrateIfNeeded(context: Context): Boolean {
        val root = File(context.filesDir, "park")
        val marker = File(context.filesDir, "leepark_native_source_map_v1.done")
        if (marker.isFile) return false
        var changed = false
        if (root.isDirectory) {
            changed = migrateFiles(root) || changed
            val dbFile = File(root, "park.db")
            if (dbFile.isFile) {
                runCatching {
                    val db = SQLiteDatabase.openDatabase(dbFile.path, null, SQLiteDatabase.OPEN_READWRITE)
                    try {
                        changed = migrateDatabase(db) > 0 || changed
                    } finally {
                        db.close()
                    }
                }.onFailure { android.util.Log.e("LeeParkNative", "source db migration failed", it) }
            }
        }
        if (!root.exists()) root.mkdirs()
        marker.writeText(JSONObject().put("at", System.currentTimeMillis()).put("changed", changed).toString())
        return changed
    }
}

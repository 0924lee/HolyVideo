package com.holyvideo.app.leepark

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * 在线游戏资源本地缓存（可缓存的部分）：经 Rust GameLinks.download 取得的资源文件
 * 按 source/work/resource/version/channel 复制到应用私有目录并记录索引，离线/资源列表
 * 过期时仍可再次导出。Ruffle 播放器脚本与游戏页面内动态拉取的 CDN 资源不在此缓存范围
 * （由页面直接网络请求、受原站权限与跨域/CSP 约束）。
 */
object GameResourceCache {
    private const val PREFS = "leepark_game_cache"
    private const val INDEX_KEY = "resource_cache_index_v1"

    data class Entry(val path: String, val filename: String)

    fun key(source: String, work: String, resourceId: String, version: String, channelId: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(listOf(source, work, resourceId, version, channelId).joinToString("|").toByteArray())
        return digest.take(16).joinToString("") { "%02x".format(it) }
    }

    private fun readIndex(context: Context): JSONObject =
        runCatching {
            JSONObject(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(INDEX_KEY, "{}") ?: "{}")
        }.getOrDefault(JSONObject())

    private fun writeIndex(context: Context, index: JSONObject) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(INDEX_KEY, index.toString()).apply()
    }

    fun store(
        context: Context,
        source: String,
        work: String,
        resourceId: String,
        version: String,
        channelId: String,
        sourceFile: File,
        filename: String,
    ): Entry? = runCatching {
        require(sourceFile.isFile) { "资源文件不存在" }
        val dir = File(File(context.filesDir, "park/online_game_cache"), key(source, work, resourceId, version, channelId))
            .apply { mkdirs() }
        val safe = filename.replace(Regex("[\\\\/:*?\"<>|]"), "_").take(96).ifBlank { "leepark-game.bin" }
        val dest = File(dir, safe)
        if (sourceFile.canonicalPath != dest.canonicalPath) sourceFile.copyTo(dest, overwrite = true)
        val index = readIndex(context)
        val id = key(source, work, resourceId, version, channelId)
        index.put(id, JSONObject().put("source", source).put("work", work).put("resource", resourceId)
            .put("version", version).put("channel", channelId).put("path", dest.absolutePath).put("filename", safe))
        writeIndex(context, index)
        Entry(dest.absolutePath, safe)
    }.getOrNull()

    fun find(context: Context, source: String, work: String, resourceId: String, version: String, channelId: String): Entry? {
        val id = key(source, work, resourceId, version, channelId)
        val row = readIndex(context).optJSONObject(id) ?: return null
        val path = row.optString("path")
        val filename = row.optString("filename").ifBlank { "leepark-game.bin" }
        if (path.isBlank() || !File(path).isFile) return null
        return Entry(path, filename)
    }

    /** 返回当前作品所有缓存条目：resourceId|version|channelId -> Entry。 */
    fun allForWork(context: Context, source: String, work: String, entries: List<JSONObject>): Map<String, Entry> {
        val out = LinkedHashMap<String, Entry>()
        val index = readIndex(context)
        for (entry in entries) {
            val resourceId = entry.optString("id")
            val version = entry.optString("version")
            val channels = entry.optJSONArray("channels")?.let { arr ->
                (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
            }.orEmpty()
            for (ch in channels) {
                val channelId = ch.optString("id")
                val id = key(source, work, resourceId, version, channelId)
                val row = index.optJSONObject(id) ?: continue
                val path = row.optString("path")
                if (path.isNotBlank() && File(path).isFile) {
                    out["$resourceId|$version|$channelId"] = Entry(path, row.optString("filename").ifBlank { "leepark-game.bin" })
                }
            }
        }
        return out
    }

    fun exportTo(context: Context, entry: Entry, directory: File): File? = runCatching {
        directory.mkdirs()
        val src = File(entry.path)
        require(src.isFile)
        val dest = File(directory, entry.filename)
        if (src.canonicalPath != dest.canonicalPath) src.copyTo(dest, overwrite = true)
        dest
    }.getOrNull()
}

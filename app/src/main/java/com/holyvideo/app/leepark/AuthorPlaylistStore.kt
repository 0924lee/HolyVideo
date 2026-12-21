package com.holyvideo.app.leepark

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 作者播单的本地持久化（`<filesDir>/park/author_playlists.json`）。
 * 旧 LeePark 用 `author_playlists.json` 记录 `source + url` 的已收集条目与当前播放位置，
 * 这里保持相同的语义：按 `source|url` 存取条目列表、作者名与当前索引。
 */
data class AuthorPlaylistData(
    val source: String,
    val url: String,
    val author: String,
    val items: List<ParkWork>,
    val currentIndex: Int = 0,
    val updatedAt: Long = 0L,
) {
    val key: String get() = storeKey(source, url, author)

    companion object {
        fun storeKey(source: String, url: String, author: String): String =
            "$source|${url.ifBlank { "author:$author" }}"
    }
}

object AuthorPlaylistStore {
    const val FILE_NAME = "author_playlists.json"

    fun encodePlaylist(data: AuthorPlaylistData): JSONObject = JSONObject().apply {
        put("source", data.source)
        put("url", data.url)
        put("author", data.author)
        put("currentIndex", data.currentIndex.coerceAtLeast(0))
        put("updatedAt", data.updatedAt)
        put("items", JSONArray().apply {
            data.items.forEach { work ->
                put(JSONObject().apply {
                    put("id", work.id)
                    put("title", work.title)
                    put("cover", work.cover)
                    put("mediaKind", work.mediaKind)
                    put("category", work.category)
                    put("rawJson", work.rawJson)
                })
            }
        })
    }

    fun decodePlaylist(obj: JSONObject?): AuthorPlaylistData? {
        obj ?: return null
        val source = obj.optString("source")
        if (source.isBlank()) return null
        val author = obj.optString("author")
        val url = obj.optString("url")
        val items = ArrayList<ParkWork>()
        val array = obj.optJSONArray("items") ?: JSONArray()
        for (i in 0 until array.length()) {
            val row = array.optJSONObject(i) ?: continue
            val id = row.optString("id")
            if (id.isBlank()) continue
            items.add(
                ParkWork(
                    source = source, id = id,
                    title = row.optString("title").ifBlank { id },
                    cover = row.optString("cover"),
                    mediaKind = row.optString("mediaKind"),
                    category = row.optString("category"),
                    rawJson = row.optString("rawJson").ifBlank { "{}" },
                )
            )
        }
        val index = obj.optInt("currentIndex", 0).coerceIn(0, (items.size - 1).coerceAtLeast(0))
        return AuthorPlaylistData(source, url, author, items, index, obj.optLong("updatedAt", 0L))
    }

    /** 在整份 store JSON 中 upsert 一个播单，返回新的 store JSON（纯函数，便于测试）。 */
    fun upsert(root: JSONObject, data: AuthorPlaylistData): JSONObject {
        val lists = root.optJSONObject("lists") ?: JSONObject().also { root.put("lists", it) }
        lists.put(data.key, encodePlaylist(data))
        root.put("version", 1)
        return root
    }

    fun remove(root: JSONObject, key: String): JSONObject {
        root.optJSONObject("lists")?.remove(key)
        return root
    }

    fun read(root: JSONObject, key: String): AuthorPlaylistData? =
        decodePlaylist(root.optJSONObject("lists")?.optJSONObject(key))

    /** 全部已保存播单（总览页按最近更新倒序）。 */
    fun all(root: JSONObject): List<AuthorPlaylistData> {
        val lists = root.optJSONObject("lists") ?: return emptyList()
        val out = ArrayList<AuthorPlaylistData>()
        val keys = lists.keys()
        while (keys.hasNext()) {
            decodePlaylist(lists.optJSONObject(keys.next()))?.let(out::add)
        }
        return out.sortedByDescending { it.updatedAt }
    }

    fun load(root: File): JSONObject = runCatching {
        if (root.isFile) JSONObject(root.readText()) else JSONObject()
    }.getOrDefault(JSONObject())

    fun save(file: File, json: JSONObject) {
        runCatching {
            file.parentFile?.mkdirs()
            file.writeText(json.toString())
        }
    }

    fun refresh(context: Context, data: AuthorPlaylistData, update: (JSONObject) -> AuthorPlaylistData) {
        val file = File(File(context.filesDir, "park"), FILE_NAME)
        val root = load(file)
        val next = update(root)
        save(file, upsert(root, next))
    }
}

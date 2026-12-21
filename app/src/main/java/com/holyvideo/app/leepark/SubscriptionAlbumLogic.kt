package com.holyvideo.app.leepark

import org.json.JSONArray
import org.json.JSONObject

internal data class SubscriptionAlbumPage(
    val works: List<ParkWork>,
    val nextCursor: String?,
    val hasNext: Boolean,
)

/** SUBSCRIPTION_MEDIA 调用参数：`[{"target": target}, {"page": page, "cursor": cursor}]`（对齐旧版 subscriptionAlbum）。 */
internal fun buildSubscriptionAlbumArgs(target: String, page: Int, cursor: String?): String =
    JSONArray()
        .put(JSONObject().put("target", target))
        .put(JSONObject().put("page", page).put("cursor", cursor ?: JSONObject.NULL))
        .toString()

/** 解析 Rust BrowseMethod.SUBSCRIPTION_MEDIA 返回的分页 JSON（items/cursor/hasNext）。 */
internal fun parseSubscriptionAlbumPage(source: String, content: String): SubscriptionAlbumPage {
    val root = runCatching { JSONObject(content) }.getOrNull()
        ?: return SubscriptionAlbumPage(emptyList(), null, false)
    val arr = root.optJSONArray("items") ?: JSONArray()
    val list = (0 until arr.length()).mapNotNull { i ->
        val obj = arr.optJSONObject(i) ?: return@mapNotNull null
        val id = obj.optString("id")
        if (id.isBlank()) return@mapNotNull null
        ParkWork(
            source = source,
            id = id,
            title = obj.optString("title").ifBlank { obj.optString("text") }.ifBlank { id },
            cover = obj.optString("cover").ifBlank {
                obj.optJSONArray("media")?.optJSONObject(0)?.optString("preview").orEmpty()
            },
            mediaKind = "album",
            category = obj.optString("category"),
            summary = obj.optString("text"),
            rawJson = obj.toString(),
        )
    }
    val next = root.optString("cursor").takeIf { it.isNotBlank() && !root.isNull("cursor") }
    return SubscriptionAlbumPage(list, next, root.optBoolean("hasNext", false))
}

/** 合并订阅相册分页：同 id 作品保留旧字段补新字段，媒体数组按 id 去重并以 order 排序（对齐旧 AlbumController）。 */
internal fun mergeSubscriptionAlbumWorks(
    source: String,
    existing: List<ParkWork>,
    incoming: List<ParkWork>,
): List<ParkWork> {
    val map = LinkedHashMap<String, JSONObject>()
    for (work in existing) map[work.id] = runCatching { JSONObject(work.rawJson) }.getOrDefault(JSONObject())
    for (work in incoming) {
        val fresh = runCatching { JSONObject(work.rawJson) }.getOrDefault(JSONObject())
        val old = map[work.id]
        if (old == null) {
            map[work.id] = fresh
        } else {
            val merged = JSONObject(old.toString())
            for (key in fresh.keys()) {
                if (!fresh.isNull(key) &&
                    (fresh.opt(key).toString().isNotEmpty() || !merged.has(key))
                ) {
                    merged.put(key, fresh.get(key))
                }
            }
            val media = LinkedHashMap<String, JSONObject>()
            old.optJSONArray("media")?.let { arr ->
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let { media[it.optString("id").ifBlank { "old-$i" }] = it }
                }
            }
            fresh.optJSONArray("media")?.let { arr ->
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let { media[it.optString("id").ifBlank { "fresh-$i" }] = it }
                }
            }
            val mediaArray = JSONArray()
            val ordered = media.values.toList().let { list ->
                if (list.isNotEmpty() && list.all { it.opt("order") is Number }) {
                    list.sortedBy { it.optDouble("order") }
                } else list
            }
            ordered.forEach { mediaArray.put(it) }
            merged.put("media", mediaArray)
            map[work.id] = merged
        }
    }
    return map.map { (id, json) ->
        ParkWork(
            source = source,
            id = id,
            title = json.optString("title").ifBlank { json.optString("text") }.ifBlank { id },
            cover = json.optString("cover").ifBlank {
                json.optJSONArray("media")?.optJSONObject(0)?.optString("preview").orEmpty()
            },
            mediaKind = "album",
            category = json.optString("category"),
            summary = json.optString("text"),
            rawJson = json.toString(),
        )
    }
}

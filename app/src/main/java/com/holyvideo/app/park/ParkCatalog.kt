package com.holyvideo.app.park

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class ParkException(
    message: String,
    val code: String = "PARSE",
    val status: Int? = null,
    val url: String = "",
    val diagnostics: Map<String, String> = emptyMap(),
    val params: Map<String, String> = emptyMap(),
) : Exception(message)

/**
 * Official LeePark catalog. Every script is bundled. The first release only
 * turns on video and image categories (comics, galleries, illustrations).
 */
data class ParkSourceEntry(
    val key: String,
    val name: String,
    val version: String,
    val type: String,
    val category: String,
    val file: String,
    val description: String,
)

data class ParkGroup(
    val id: String,
    val label: String,
    val sources: List<ParkSourceEntry>,
)

data class ParkIndex(
    val name: String,
    val apiVersion: Int,
    val sources: List<ParkSourceEntry>,
) {
    fun find(key: String): ParkSourceEntry? = sources.firstOrNull { it.key == key }

    fun groups(): List<ParkGroup> = ParkCatalog.phaseOrder.mapNotNull { category ->
        val rows = sources.filter { it.category == category }
        if (rows.isEmpty()) null else ParkGroup(category, ParkCatalog.label(category), rows)
    }
}

object ParkCatalog {
    const val PLATFORM = "park"

    val imageCategories = setOf("doujin", "gallery", "illustration")
    val videoCategories = setOf("anime", "aiDrama", "jav", "adult", "shortvideo", "recording", "live")

    /** Discovery order for the first release. Later categories stay in the bundle. */
    val phaseOrder = listOf(
        "gallery",
        "illustration",
        "doujin",
        "anime",
        "jav",
        "adult",
        "shortvideo",
        "aiDrama",
        "recording",
        "live",
    )

    private val labels = mapOf(
        "gallery" to "三次元美图",
        "illustration" to "二次元美图",
        "doujin" to "漫画",
        "anime" to "里番",
        "jav" to "JAV",
        "adult" to "成人视频",
        "shortvideo" to "短视频",
        "aiDrama" to "AI短剧",
        "recording" to "录播",
        "live" to "直播",
        "feed" to "吃瓜",
        "asmr" to "音声",
        "novel" to "小说",
        "tavern" to "酒馆",
        "onlineGame" to "在线游戏",
        "game" to "游戏资源",
        "other" to "其他",
    )

    fun enabled(category: String): Boolean = category in imageCategories || category in videoCategories

    fun label(category: String): String = labels[category] ?: "其他"

    fun imageSource(type: String, category: String): Boolean {
        return type == "comic" || category in imageCategories
    }

    fun parse(text: String): ParkIndex {
        val root = Json.parseToJsonElement(text).jsonObject
        val rows = root["sources"]?.jsonArray.orEmpty().mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val key = obj.str("key")
            val file = obj.str("file")
            if (!key.matches(KEY) || !file.matches(FILE)) return@mapNotNull null
            ParkSourceEntry(
                key = key,
                name = obj.str("name").ifBlank { key },
                version = obj.str("version").ifBlank { "0" },
                type = obj.str("type").ifBlank { "comic" },
                category = obj.str("category").ifBlank { "other" },
                file = file,
                description = obj.str("description"),
            )
        }
        val api = root["apiVersion"]?.jsonPrimitive?.content?.toIntOrNull() ?: 0
        return ParkIndex(root.str("name").ifBlank { "网站" }, api, rows)
    }

    private val KEY = Regex("[A-Za-z0-9_-]{1,100}")
    private val FILE = Regex("[A-Za-z0-9_.-]{1,120}\\.js")
}

internal fun JsonObject.str(name: String): String {
    val value = this[name] ?: return ""
    return runCatching { value.jsonPrimitive.content }.getOrDefault("")
}

package com.holyvideo.app.park

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

data class ParkChoice(val value: String, val label: String)

data class ParkOption(
    val key: String,
    val label: String,
    val dynamic: Boolean = false,
    val values: List<ParkChoice> = emptyList(),
)

data class ParkFeed(
    val key: String,
    val label: String,
    val options: List<ParkOption> = emptyList(),
)

data class ParkDecrypt(val type: String, val key: String, val iv: String)

data class ParkManifest(
    val key: String,
    val name: String,
    val type: String,
    val category: String,
    val description: String,
    val homepage: String,
    val color: String,
    val feeds: List<ParkFeed>,
    val defaultFeed: String,
    val imageHeaders: Map<String, String>,
    val imageDecrypt: ParkDecrypt?,
    val imageBrowser: Boolean = false,
    val imageOrigin: String = "",
    val canSearch: Boolean,
    val canVideos: Boolean,
    val canChapter: Boolean,
    val browseLayout: String = "",
    val canRelated: Boolean = false,
    val hasAccount: Boolean = false,
    val accountRequired: Boolean = false,
    val accountLoginUrl: String = "",
    val searchHint: String = "",
    val searchFilters: List<ParkOption> = emptyList(),
    val canFilterOptions: Boolean = false,
    val canInteraction: Boolean = false,
) {
    fun openingFeed(): String {
        val keys = feeds.map { it.key }
        if (defaultFeed in keys) return defaultFeed
        val prefer = listOf("promote", "recommend", "featured", "rank", "toplist", "popular", "hot", "trending")
        return prefer.firstOrNull { it in keys } ?: keys.firstOrNull().orEmpty()
    }

    fun imageSource(): Boolean = ParkCatalog.imageSource(type, category)
}

data class ParkWork(
    val id: String,
    val title: String,
    val cover: String,
    val subtitle: String,
    val presentation: String = "work",
    val duration: String = "",
    val badge: String = "",
    val uploaded: String = "",
    val workCode: String = "",
    val editions: List<String> = emptyList(),
    val coverAspect: Float? = null,
)

data class ParkSection(val title: String, val items: List<ParkWork>)

data class ParkPage(
    val items: List<ParkWork>,
    val page: Int,
    val hasNext: Boolean,
    val cursor: String?,
    val sections: List<ParkSection> = emptyList(),
)

data class ParkChapterInfo(val id: String, val title: String)

data class ParkDetail(
    val id: String,
    val title: String,
    val cover: String,
    val description: String,
    val chapters: List<ParkChapterInfo>,
    val singleChapterId: String,
    val tags: List<String>,
    val pageUrl: String,
    val related: List<ParkWork> = emptyList(),
    val relatedSections: List<ParkSection> = emptyList(),
    val uploaded: String = "",
    val workCode: String = "",
    val editions: List<String> = emptyList(),
    val variants: List<ParkWork> = emptyList(),
    val duration: String = "",
) {
    fun readId(chapter: ParkChapterInfo? = null): String {
        if (chapter != null && chapter.id.isNotBlank()) return chapter.id
        if (chapters.isNotEmpty()) return chapters.first().id
        return singleChapterId.ifBlank { "_" }
    }
}

data class ParkPageImage(
    val url: String,
    val headers: Map<String, String>,
    val token: String,
    val segments: Int,
    val fallbacks: List<String>,
)

data class ParkChapter(val pages: List<ParkPageImage>)

data class ParkVideo(
    val url: String,
    val label: String,
    val quality: Int?,
    val format: String,
    val preferred: Boolean,
    val headers: Map<String, String>,
)

object ParkModels {
    fun manifest(element: JsonElement?): ParkManifest {
        val obj = element as? JsonObject ?: throw ParkException("站点信息无效", "PARSE")
        val feeds = obj["feeds"]?.jsonArray.orEmpty().mapNotNull { row ->
            val feed = row as? JsonObject ?: return@mapNotNull null
            val key = feed.str("key")
            if (key.isBlank()) return@mapNotNull null
            ParkFeed(key, feed.str("label").ifBlank { key }, options(feed["options"]))
        }
        val decrypt = obj["imageDecrypt"] as? JsonObject
        val parsedDecrypt = decrypt?.let {
            val type = it.str("type")
            val key = it.str("key")
            val iv = it.str("iv")
            if (type == "aes-cbc" && key.isNotBlank() && iv.isNotBlank()) ParkDecrypt(type, key, iv) else null
        }
        val caps = obj["capabilities"] as? JsonObject
        val imageNetwork = obj["imageNetwork"] as? JsonObject
        val account = obj["account"] as? JsonObject
        return ParkManifest(
            key = obj.str("key"),
            name = obj.str("name"),
            type = obj.str("type").ifBlank { "comic" },
            category = obj.str("category").ifBlank { "other" },
            description = obj.str("description"),
            homepage = obj.str("homepage"),
            color = obj.str("color").ifBlank { "#7C4DFF" },
            feeds = feeds,
            defaultFeed = obj.str("defaultFeed"),
            imageHeaders = stringMap(obj["imageHeaders"]),
            imageDecrypt = parsedDecrypt,
            imageBrowser = imageNetwork?.str("mode") == "browser",
            imageOrigin = imageNetwork?.str("origin").orEmpty(),
            canSearch = caps.flag("search"),
            canVideos = caps.flag("videos"),
            canChapter = caps.flag("chapter"),
            browseLayout = obj.str("browseLayout"),
            canRelated = caps.flag("related"),
            hasAccount = account != null,
            accountRequired = account.flag("required"),
            accountLoginUrl = account?.str("loginUrl").orEmpty(),
            searchHint = obj.str("searchHint"),
            searchFilters = options(obj["searchFilters"]),
            canFilterOptions = caps.flag("filterOptions"),
            canInteraction = caps.flag("interaction"),
        )
    }

    fun page(element: JsonElement?, requestedPage: Int): ParkPage {
        val obj = element as? JsonObject ?: return ParkPage(emptyList(), requestedPage, false, null)
        val direct = obj["items"] as? JsonArray
        val raw = when {
            direct != null && direct.isNotEmpty() -> direct
            else -> flatten(obj["sections"] as? JsonArray)
        }
        val items = raw.mapNotNull { work(it) }
        val page = (obj["page"] as? JsonPrimitive)?.intOrNull ?: requestedPage
        val hasNext = (obj["hasNext"] as? JsonPrimitive)?.booleanOrNull == true
        return ParkPage(items, page, hasNext, cursor(obj["cursor"]), sections(obj["sections"]))
    }

    fun detail(element: JsonElement?, fallbackId: String): ParkDetail {
        val obj = element as? JsonObject ?: throw ParkException("详情无效", "PARSE")
        val chapters = (obj["chapters"] as? JsonArray).orEmpty().mapNotNull { row ->
            val chapter = row as? JsonObject ?: return@mapNotNull null
            val id = primitive(chapter["id"])
            if (id.isBlank()) return@mapNotNull null
            ParkChapterInfo(id, chapter.str("title").ifBlank { id })
        }
        return ParkDetail(
            id = primitive(obj["id"]).ifBlank { fallbackId },
            title = obj.str("title").ifBlank { fallbackId },
            cover = obj.str("cover"),
            description = obj.str("description"),
            chapters = chapters,
            singleChapterId = primitive(obj["singleChapterId"]),
            tags = tags(obj["tags"]),
            pageUrl = obj.str("url"),
            related = works(obj["related"]),
            relatedSections = sections(obj["relatedSections"]),
            uploaded = obj.str("uploaded"),
            workCode = obj.str("workCode"),
            editions = strings(obj["editions"]),
            variants = works(obj["variants"]),
            duration = obj.str("duration"),
        )
    }

    fun choices(element: JsonElement?): List<ParkChoice> {
        val rows = element as? JsonArray ?: return emptyList()
        return rows.mapNotNull { choice(it) }
    }

    fun chapter(element: JsonElement?): ParkChapter {
        val obj = element as? JsonObject ?: return ParkChapter(emptyList())
        val pages = (obj["pages"] as? JsonArray).orEmpty().mapNotNull { image(it) }
        return ParkChapter(pages)
    }

    fun imageResult(element: JsonElement?): ParkPageImage {
        val obj = element as? JsonObject ?: throw ParkException("图片地址无效", "PARSE")
        return image(obj) ?: throw ParkException("图片地址无效", "PARSE")
    }

    fun videos(element: JsonElement?): List<ParkVideo> {
        val rows = when (element) {
            is JsonArray -> element
            is JsonObject -> element["videos"] as? JsonArray ?: return emptyList()
            else -> return emptyList()
        }
        return rows.mapNotNull { row ->
            val obj = row as? JsonObject ?: return@mapNotNull null
            val url = obj.str("url")
            if (!url.startsWith("http://") && !url.startsWith("https://")) return@mapNotNull null
            val quality = (obj["quality"] as? JsonPrimitive)?.intOrNull
            ParkVideo(
                url = url,
                label = obj.str("label").ifBlank { quality?.let { "${it}P" }.orEmpty() },
                quality = quality,
                format = obj.str("format"),
                preferred = (obj["preferred"] as? JsonPrimitive)?.booleanOrNull == true,
                headers = stringMap(obj["headers"]),
            )
        }
    }

    private fun work(element: JsonElement): ParkWork? {
        val obj = element as? JsonObject ?: return null
        val id = primitive(obj["id"])
        if (id.isBlank()) return null
        val aspect = obj.str("coverAspect").toFloatOrNull()?.takeIf { it > 0f }
        return ParkWork(
            id = id,
            title = obj.str("title").ifBlank { id },
            cover = obj.str("cover"),
            subtitle = obj.str("subtitle"),
            presentation = obj.str("presentation").ifBlank { "work" },
            duration = obj.str("duration"),
            badge = obj.str("badge"),
            uploaded = obj.str("uploaded"),
            workCode = obj.str("workCode"),
            editions = strings(obj["editions"]),
            coverAspect = aspect,
        )
    }

    private fun sections(element: JsonElement?): List<ParkSection> {
        val rows = element as? JsonArray ?: return emptyList()
        return rows.mapNotNull { row ->
            val section = row as? JsonObject ?: return@mapNotNull null
            val items = ((section["items"] as? JsonArray) ?: return@mapNotNull null).mapNotNull { work(it) }
            if (items.isEmpty()) return@mapNotNull null
            ParkSection(section.str("title"), items)
        }
    }

    private fun works(element: JsonElement?): List<ParkWork> {
        val rows = when (element) {
            is JsonArray -> element
            is JsonObject -> element["items"] as? JsonArray
            else -> null
        } ?: return emptyList()
        return rows.mapNotNull { work(it) }
    }

    private fun image(element: JsonElement): ParkPageImage? {
        val obj = element as? JsonObject ?: return null
        val token = primitive(obj["token"])
        val url = obj.str("url")
        if (url.isBlank() && token.isBlank()) return null
        val transform = obj["transform"] as? JsonObject
        val segments = if (transform?.str("type") == "unscramble-strips") {
            (transform["segments"] as? JsonPrimitive)?.intOrNull ?: 0
        } else {
            0
        }
        val fallbacks = (obj["fallbacks"] as? JsonArray).orEmpty().mapNotNull { primitive(it).takeIf { text -> text.startsWith("http") } }
        return ParkPageImage(url, stringMap(obj["headers"]), token, segments, fallbacks)
    }

    private fun options(element: JsonElement?): List<ParkOption> {
        val rows = element as? JsonArray ?: return emptyList()
        return rows.mapNotNull { row ->
            val obj = row as? JsonObject ?: return@mapNotNull null
            val key = obj.str("key")
            if (key.isBlank()) return@mapNotNull null
            val values = (obj["values"] as? JsonArray).orEmpty().mapNotNull { choice(it) }
            val dynamic = (obj["dynamic"] as? JsonPrimitive)?.booleanOrNull == true
            ParkOption(key, obj.str("label").ifBlank { key }, dynamic, values)
        }
    }

    private fun choice(element: JsonElement): ParkChoice? {
        val obj = element as? JsonObject ?: return null
        val value = obj.str("value")
        val label = obj.str("label").ifBlank { value }
        if (label.isBlank() && value.isBlank()) return null
        return ParkChoice(value, label.ifBlank { value })
    }

    private fun strings(element: JsonElement?): List<String> {
        val rows = element as? JsonArray ?: return emptyList()
        return rows.mapNotNull { primitive(it).takeIf { text -> text.isNotBlank() } }
    }

    private fun tags(element: JsonElement?): List<String> {
        val rows = element as? JsonArray ?: return emptyList()
        val names = mutableListOf<String>()
        rows.forEach { row ->
            val obj = row as? JsonObject ?: return@forEach
            val nested = obj["tags"] as? JsonArray
            if (nested == null) {
                obj.str("name").takeIf { it.isNotBlank() }?.let { names += it }
            } else {
                nested.forEach { tag ->
                    val name = (tag as? JsonObject)?.str("name").orEmpty()
                    if (name.isNotBlank()) names += name
                }
            }
        }
        return names.distinct()
    }

    private fun flatten(sections: JsonArray?): JsonArray {
        if (sections == null) return JsonArray(emptyList())
        val items = mutableListOf<JsonElement>()
        sections.forEach { section ->
            val rows = (section as? JsonObject)?.get("items") as? JsonArray ?: return@forEach
            items.addAll(rows)
        }
        return JsonArray(items)
    }

    private fun stringMap(element: JsonElement?): Map<String, String> {
        val obj = element as? JsonObject ?: return emptyMap()
        return obj.mapNotNull { (key, value) ->
            val text = (value as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
            key to text
        }.toMap()
    }

    private fun cursor(element: JsonElement?): String? {
        val primitive = element as? JsonPrimitive ?: return null
        val text = primitive.content
        return text.takeIf { it.isNotBlank() && it != "null" }
    }

    private fun primitive(element: JsonElement?): String {
        val primitive = element as? JsonPrimitive ?: return ""
        return primitive.content
    }

    private fun JsonObject?.flag(name: String): Boolean {
        val value = this?.get(name) as? JsonPrimitive ?: return false
        return value.booleanOrNull == true
    }
}

package com.holyvideo.app.plugin

import com.holyvideo.app.cms.CmsCategory
import com.holyvideo.app.cms.CmsDetail
import com.holyvideo.app.cms.CmsEpisode
import com.holyvideo.app.cms.CmsItem
import com.holyvideo.app.cms.CmsLine
import com.holyvideo.app.cms.CmsPage
import com.holyvideo.app.cms.PlayUrlParser
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

object PluginPages {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun page(text: String, fallbackPage: Int): CmsPage {
        val root = objectOf(text)
        val list = array(root, "items", "list", "videos")
        val items = list.mapNotNull { element -> (element as? JsonObject)?.let(::item) }.take(20)
        val pagination = root["pagination"] as? JsonObject
        val page = number(root, "page", "pg").takeIf { it > 0 }
            ?: pagination?.let { number(it, "page", "current") }?.takeIf { it > 0 }
            ?: fallbackPage.coerceAtLeast(1)
        val pageCount = number(root, "pagecount", "pageCount", "pages").takeIf { it > 0 }
            ?: pagination?.let { number(it, "pageCount", "pages", "pagecount") }?.takeIf { it > 0 }
            ?: 1
        val total = number(root, "total").takeIf { it > 0 }
            ?: pagination?.let { number(it, "total") }?.takeIf { it > 0 }
            ?: 0
        return CmsPage(items, page, pageCount, total)
    }

    fun detail(text: String, vodId: String): CmsDetail {
        val root = objectOf(text)
        val data = (root["data"] as? JsonObject) ?: root
        val parsed = item(data).let { if (it.vodId.isBlank()) it.copy(vodId = vodId) else it }
        val lines = lines(data)
        val tags = strings(data, "tags", "tag")
        val related = array(data, "related", "recommends").mapNotNull { element ->
            (element as? JsonObject)?.let(::item)
        }
        val index = lines.indexOfFirst { line -> line.name.isNotBlank() }.coerceAtLeast(0)
        return CmsDetail(parsed, if (lines.isEmpty()) listOf(CmsLine("播放", listOf(CmsEpisode("播放", "", vodId)))) else lines, index, tags, related)
    }

    fun playbackUrl(text: String): String {
        val root = objectOf(text)
        val data = (root["data"] as? JsonObject) ?: root
        val streams = data["streams"] as? JsonObject
        val main = scalar(streams?.get("main")).ifBlank { scalar(data["video_url"]) }.ifBlank { scalar(data["url"]) }
        val hevc = scalar(streams?.get("hevc")).ifBlank { scalar(data["video_url_hevc"]) }
        return main.ifBlank { hevc }
    }

    fun categories(document: PluginDocument): List<CmsCategory> {
        val chips = mutableListOf<CmsCategory>()
        document.shortcuts.forEach { chips += CmsCategory(it.id, it.label) }
        document.channels.forEach { channel ->
            if (channel.sorts.isEmpty()) {
                chips += CmsCategory(PluginRoutes.chip(channel, ""), channel.label)
            } else {
                channel.sorts.forEach { sort ->
                    chips += CmsCategory(PluginRoutes.chip(channel, sort.key), "${channel.label} · ${sort.name}")
                }
            }
        }
        return chips
    }

    fun tags(text: String): List<String> {
        val root = objectOf(text)
        if (root.isEmpty()) return emptyList()
        return strings(root, "items", "tags")
    }

    fun related(text: String): List<CmsItem> {
        val root = objectOf(text)
        return array(root, "items", "related").mapNotNull { element -> (element as? JsonObject)?.let(::item) }
    }

    fun mirrors(text: String): List<Pair<String, String>> {
        val root = objectOf(text)
        return array(root, "items", "mirrors").mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val url = scalar(obj["url"]).ifBlank { scalar(obj["baseUrl"]) }
            if (url.isBlank()) return@mapNotNull null
            val name = scalar(obj["name"]).ifBlank { url }
            name to url
        }
    }

    private fun lines(data: JsonObject): List<CmsLine> {
        val from = scalar(data["vod_play_from"])
        val urls = scalar(data["vod_play_url"])
        if (from.isNotBlank() || urls.isNotBlank()) {
            val parsed = PlayUrlParser.parse(from, urls)
            if (parsed.isNotEmpty()) return parsed
        }
        val raw = array(data, "lines", "playLines")
        if (raw.isEmpty()) {
            val episodes = episodes(data["episodes"])
            return if (episodes.isEmpty()) emptyList() else listOf(CmsLine("播放", episodes))
        }
        return raw.mapIndexedNotNull { index, element ->
            val obj = element as? JsonObject ?: return@mapIndexedNotNull null
            val name = scalar(obj["name"]).ifBlank { scalar(obj["label"]) }.ifBlank { "线路${index + 1}" }
            val episodes = episodes(obj["episodes"] ?: obj["items"])
            if (episodes.isEmpty()) null else CmsLine(name, episodes)
        }
    }

    private fun episodes(value: JsonElement?): List<CmsEpisode> {
        val array = value as? JsonArray ?: return emptyList()
        return array.mapIndexedNotNull { index, element ->
            when (element) {
                is JsonPrimitive -> {
                    val title = element.contentOrNull?.trim().orEmpty().ifBlank { "第${index + 1}集" }
                    CmsEpisode(title, "", title)
                }
                is JsonObject -> {
                    val title = scalar(element["name"]).ifBlank { scalar(element["title"]) }.ifBlank { "第${index + 1}集" }
                    val token = scalar(element["ep"]).ifBlank { scalar(element["ep_num"]) }
                        .ifBlank { scalar(element["id"]) }.ifBlank { "${index + 1}" }
                    val url = scalar(element["url"]).ifBlank { scalar(element["video_url"]) }
                    CmsEpisode(title, url, token)
                }
                else -> null
            }
        }
    }

    private fun item(obj: JsonObject): CmsItem {
        return CmsItem(
            vodId = scalar(obj["id"]).ifBlank { scalar(obj["vod_id"]) },
            name = scalar(obj["name"]).ifBlank { scalar(obj["title"]) }.ifBlank { scalar(obj["vod_name"]) },
            pic = picture(obj),
            blurb = scalar(obj["blurb"]).ifBlank { scalar(obj["vod_blurb"]) }
                .ifBlank { scalar(obj["desc"]) }.ifBlank { scalar(obj["description"]) },
            typeName = scalar(obj["type"]).ifBlank { scalar(obj["type_name"]) }.ifBlank { scalar(obj["vod_type"]) },
            year = scalar(obj["year"]).ifBlank { scalar(obj["vod_year"]) },
            area = scalar(obj["area"]).ifBlank { scalar(obj["vod_area"]) },
            remarks = scalar(obj["remarks"]).ifBlank { scalar(obj["vod_remarks"]) }.ifBlank { scalar(obj["episode"]) },
        )
    }

    fun withCovers(page: CmsPage, origin: String): CmsPage {
        return page.copy(items = page.items.map { withCover(it, origin) })
    }

    fun withCovers(detail: CmsDetail, origin: String): CmsDetail {
        return detail.copy(
            item = withCover(detail.item, origin),
            related = detail.related.map { withCover(it, origin) },
        )
    }

    fun withCovers(items: List<CmsItem>, origin: String): List<CmsItem> = items.map { withCover(it, origin) }

    private fun withCover(item: CmsItem, origin: String): CmsItem {
        val pic = PluginCover.absolute(item.pic, origin)
        return if (pic == item.pic) item else item.copy(pic = pic)
    }

    private fun picture(obj: JsonObject): String {
        val media = obj["media"] as? JsonObject
        val images = obj["images"] as? JsonObject
        return scalar(obj["pic"])
            .ifBlank { scalar(obj["cover"]) }
            .ifBlank { scalar(obj["vod_pic"]) }
            .ifBlank { scalar(obj["image"]) }
            .ifBlank { scalar(obj["poster"]) }
            .ifBlank { scalar(obj["thumb"]) }
            .ifBlank { scalar(obj["thumbnail"]) }
            .ifBlank { scalar(media?.get("image")) }
            .ifBlank { scalar(media?.get("poster")) }
            .ifBlank { scalar(media?.get("thumb")) }
            .ifBlank { scalar(images?.get("poster")) }
            .ifBlank { scalar(images?.get("thumb")) }
    }

    private fun strings(obj: JsonObject, vararg keys: String): List<String> {
        val array = array(obj, *keys)
        return array.mapNotNull { element ->
            when (element) {
                is JsonPrimitive -> element.contentOrNull?.trim()?.ifBlank { null }
                is JsonObject -> scalar(element["name"]).ifBlank { scalar(element["label"]) }.ifBlank { null }
                else -> null
            }
        }
    }

    private fun array(obj: JsonObject, vararg keys: String): JsonArray {
        keys.forEach { key ->
            val value = obj[key]
            if (value is JsonArray) return value
        }
        return JsonArray(emptyList())
    }

    private fun number(obj: JsonObject, vararg keys: String): Int {
        keys.forEach { key ->
            val primitive = obj[key] as? JsonPrimitive ?: return@forEach
            primitive.intOrNull?.let { return it }
            primitive.contentOrNull?.toIntOrNull()?.let { return it }
        }
        return 0
    }

    private fun scalar(value: JsonElement?): String {
        return (value as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
    }

    private fun objectOf(text: String): JsonObject {
        val body = text.trim()
        if (body.isBlank()) return JsonObject(emptyMap())
        return try {
            when (val parsed = json.parseToJsonElement(body)) {
                is JsonObject -> parsed
                is JsonArray -> JsonObject(mapOf("items" to parsed))
                else -> JsonObject(emptyMap())
            }
        } catch (_: Exception) {
            throw PluginInputException("插件返回的内容不是 JSON。")
        }
    }
}

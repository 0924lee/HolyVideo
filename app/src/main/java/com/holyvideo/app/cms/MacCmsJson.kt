package com.holyvideo.app.cms

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

data class CmsCategory(val typeId: String, val typeName: String)

data class CmsItem(
    val vodId: String,
    val name: String,
    val pic: String,
    val blurb: String,
    val typeName: String,
    val year: String,
    val area: String,
    val remarks: String,
    val playFrom: String = "",
    val playUrl: String = "",
    val stream: String = "",
)

data class CmsPage(
    val items: List<CmsItem>,
    val page: Int,
    val pageCount: Int,
    val total: Int,
)

data class CmsDetail(
    val item: CmsItem,
    val lines: List<CmsLine>,
    val lineIndex: Int,
    val tags: List<String> = emptyList(),
    val related: List<CmsItem> = emptyList(),
    val bodyImages: List<String> = emptyList(),
)

object MacCmsJson {
    const val PAGE_SIZE = 20

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun categories(text: String): List<CmsCategory> {
        val root = objectOrThrow(text)
        val array = root["class"] as? JsonArray ?: return emptyList()
        return array.mapIndexedNotNull { index, element ->
            val obj = element as? JsonObject ?: return@mapIndexedNotNull null
            val id = scalar(obj["type_id"])
            val name = scalar(obj["type_name"]).ifBlank { "分类${index + 1}" }
            if (id.isBlank()) null else CmsCategory(id, name)
        }
    }

    fun page(text: String, api: String): CmsPage {
        val root = objectOrThrow(text)
        val list = root["list"] as? JsonArray ?: throw CmsError.Protocol("响应里没有 list。")
        val items = list.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            item(obj, api)
        }.take(PAGE_SIZE)
        return CmsPage(
            items = items,
            page = number(root["page"]).coerceAtLeast(1),
            pageCount = number(root["pagecount"]).coerceAtLeast(1),
            total = number(root["total"]),
        )
    }

    fun detail(text: String, api: String, vodId: String): CmsDetail {
        val root = objectOrThrow(text)
        val list = root["list"] as? JsonArray ?: throw CmsError.Protocol("响应里没有 list。")
        val match = list.mapNotNull { it as? JsonObject }.firstOrNull { item ->
            vodId.isBlank() || scalar(item["vod_id"]) == vodId
        } ?: throw CmsError.Protocol("没有这部片子的详情。")
        val parsed = item(match, api)
        val lines = PlayUrlParser.parse(parsed.playFrom, parsed.playUrl)
        if (lines.isEmpty()) {
            throw CmsError.NoPlayable("没有可播地址。有的站只在单独的 detail 接口给地址，这里不会去解。")
        }
        return CmsDetail(parsed, lines, PlayUrlParser.preferred(lines).coerceAtLeast(0))
    }

    private fun item(obj: JsonObject, api: String): CmsItem {
        val blurb = scalar(obj["vod_blurb"]).ifBlank { strip(scalar(obj["vod_content"])) }
        return CmsItem(
            vodId = scalar(obj["vod_id"]),
            name = scalar(obj["vod_name"]).ifBlank { "未命名" },
            pic = CmsUrls.resolveCover(api, scalar(obj["vod_pic"])),
            blurb = blurb,
            typeName = scalar(obj["type_name"]),
            year = scalar(obj["vod_year"]),
            area = scalar(obj["vod_area"]),
            remarks = scalar(obj["vod_remarks"]),
            playFrom = scalar(obj["vod_play_from"]),
            playUrl = scalar(obj["vod_play_url"]),
        )
    }

    private fun objectOrThrow(text: String): JsonObject {
        val body = text.removePrefix("\uFEFF").trim()
        if (body.isBlank()) throw CmsError.NotJson("响应是空的。")
        if (SubscriptionFetcher.looksLikeHtml("", body)) throw CmsError.NotJson("响应不是 JSON。")
        val root = try {
            json.parseToJsonElement(body)
        } catch (_: Exception) {
            throw CmsError.NotJson()
        }
        return root as? JsonObject ?: throw CmsError.NotJson()
    }

    private fun scalar(value: kotlinx.serialization.json.JsonElement?): String {
        val primitive = value as? JsonPrimitive ?: return ""
        return primitive.contentOrNull?.trim().orEmpty()
    }

    private fun number(value: kotlinx.serialization.json.JsonElement?): Int {
        val primitive = value as? JsonPrimitive ?: return 0
        return primitive.intOrNull ?: primitive.longOrNull?.toInt() ?: primitive.contentOrNull?.toIntOrNull() ?: 0
    }

    private fun strip(html: String): String {
        return html.replace(Regex("<[^>]+>"), " ").replace("&nbsp;", " ").replace(Regex("\\s+"), " ").trim()
    }
}

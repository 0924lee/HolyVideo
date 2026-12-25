package com.holyvideo.app.cms

import com.holyvideo.app.business.HostBusinessNative
import com.holyvideo.app.business.HostBusinessResult
import com.holyvideo.app.business.expectJsonArray
import com.holyvideo.app.business.strictMap
import com.holyvideo.app.business.toCmsCategory
import com.holyvideo.app.business.toCmsDetail
import com.holyvideo.app.business.toCmsPage
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import com.holyvideo.app.business.HostBusinessCaller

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
    val pics: List<String> = emptyList(),
    val score: String = "",
    val hits: String = "",
    val tag: String = "",
    val marks: List<String> = emptyList(),
    val slug: String = "",
    val duration: String = "",
    /** Optional card kind: "post" for a mixed post card, blank for older sources. */
    val kind: String = "",
    /** Same-source series metadata from SourceVideoCard. */
    val seriesId: String = "",
    val season: Int = 0,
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
    val counts: CmsCounts = CmsCounts(),
    /** -1 unknown, 0 updating, 1 finished. Prefer detail over list cards. */
    val finished: Int = -1,
    val totalEpisodes: Int = 0,
    /** Same-source season metadata from SourceVideoDetail. */
    val seriesId: String = "",
    val season: Int = 0,
    val seasons: List<CmsItem> = emptyList(),
)

object MacCmsJson {
    const val PAGE_SIZE = 20

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun categories(text: String, caller: HostBusinessCaller = HostBusinessNative): List<CmsCategory> {
        when (val result = caller.call("macCms.categories", buildJsonObject { put("text", text) })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("macCms.categories") { data ->
                    expectJsonArray(data, "macCms.categories").map(::toCmsCategory)
                }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> throwCmsFailureOrFallback(result)
            HostBusinessResult.Unavailable -> Unit
        }
        return categoriesLegacy(text)
    }

    internal fun categoriesLegacy(text: String): List<CmsCategory> {
        val root = objectOrThrow(text)
        val array = root["class"] as? JsonArray
        reject(root, array?.isNotEmpty() == true)
        if (array == null) return emptyList()
        return array.mapIndexedNotNull { index, element ->
            val obj = element as? JsonObject ?: return@mapIndexedNotNull null
            val id = scalar(obj["type_id"])
            val name = scalar(obj["type_name"]).ifBlank { "分类${index + 1}" }
            if (id.isBlank()) null else CmsCategory(id, name)
        }
    }

    fun page(text: String, api: String, caller: HostBusinessCaller = HostBusinessNative): CmsPage {
        when (val result = caller.call("macCms.page", buildJsonObject {
            put("text", text)
            put("api", api)
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("macCms.page") { toCmsPage(it) }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> throwCmsFailureOrFallback(result)
            HostBusinessResult.Unavailable -> Unit
        }
        return pageLegacy(text, api)
    }

    internal fun pageLegacy(text: String, api: String): CmsPage {
        val root = objectOrThrow(text)
        val list = root["list"] as? JsonArray
        reject(root, list?.isNotEmpty() == true)
        if (list == null) throw CmsError.Protocol("响应里没有 list。")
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

    fun detail(text: String, api: String, vodId: String, caller: HostBusinessCaller = HostBusinessNative): CmsDetail {
        when (val result = caller.call("macCms.detail", buildJsonObject {
            put("text", text)
            put("api", api)
            put("vodId", vodId)
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("macCms.detail") { toCmsDetail(it) }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> throwCmsFailureOrFallback(result)
            HostBusinessResult.Unavailable -> Unit
        }
        return detailLegacy(text, api, vodId)
    }

    internal fun detailLegacy(text: String, api: String, vodId: String): CmsDetail {
        val root = objectOrThrow(text)
        val list = root["list"] as? JsonArray
        reject(root, list?.isNotEmpty() == true)
        if (list == null) throw CmsError.Protocol("响应里没有 list。")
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

    private fun throwCmsFailureOrFallback(result: HostBusinessResult.Failure) {
        when (result.kind) {
            "cmsNotJson" -> throw CmsError.NotJson(result.message)
            "cmsHtml" -> throw CmsError.Html(result.message)
            "cmsProtocol" -> throw CmsError.Protocol(result.message)
            "cmsNoPlayable" -> throw CmsError.NoPlayable(result.message)
            "cmsRejected" -> throw CmsError.Rejected(result.message)
            else -> Unit
        }
    }

    private fun item(obj: JsonObject, api: String): CmsItem {
        val blurb = scalar(obj["vod_blurb"]).ifBlank { strip(scalar(obj["vod_content"])) }
        val pics = pictures(obj).map { CmsUrls.resolveCover(api, it) }.filter { it.isNotBlank() }.distinct()
        return CmsItem(
            vodId = scalar(obj["vod_id"]),
            name = scalar(obj["vod_name"]).ifBlank { "未命名" },
            pic = pics.firstOrNull().orEmpty(),
            blurb = blurb,
            typeName = scalar(obj["type_name"]),
            year = scalar(obj["vod_year"]),
            area = scalar(obj["vod_area"]),
            remarks = scalar(obj["vod_remarks"]),
            playFrom = scalar(obj["vod_play_from"]),
            playUrl = scalar(obj["vod_play_url"]),
            pics = pics,
            score = scalar(obj["vod_score"]).ifBlank { scalar(obj["score"]) },
            hits = scalar(obj["vod_hits"]).ifBlank { scalar(obj["hits"]) },
            tag = scalar(obj["vod_tag"]).ifBlank { scalar(obj["tag"]) },
            marks = cornerMarks(obj),
        )
    }

    /** Corner text only when the payload actually carries it. */
    private fun cornerMarks(obj: JsonObject): List<String> {
        val found = mutableListOf<String>()
        fun add(raw: String) {
            val text = raw.trim()
            if (text.isNotBlank() && text.length <= 8 && text !in found) found += text
        }
        listOf("vod_badge", "badge", "mark", "corner").forEach { key -> add(scalar(obj[key])) }
        listOf("badges", "marks").forEach { key ->
            (obj[key] as? JsonArray)?.forEach { element -> add(scalar(element)) }
        }
        if (truth(obj, "isNew") || truth(obj, "new")) add("新片")
        if (truth(obj, "original")) add("原创")
        if (truth(obj, "hot")) add("热播")
        return found
    }

    private fun truth(obj: JsonObject, key: String): Boolean {
        if (!obj.containsKey(key)) return false
        val primitive = obj[key] as? JsonPrimitive ?: return false
        return primitive.booleanOrNull == true || primitive.contentOrNull == "true" || primitive.intOrNull == 1
    }

    private fun pictures(obj: JsonObject): List<String> {
        val ordered = mutableListOf<String>()
        fun add(raw: String) {
            CoverUrls.pieces(raw).forEach { piece ->
                if (piece.isNotBlank() && piece !in ordered) ordered += piece
            }
        }
        listOf("vod_pic", "vod_pic_thumb", "vod_pic_slide", "vod_pic_screenshot").forEach { key ->
            add(scalar(obj[key]))
        }
        add(scalar(obj["pic"]))
        (obj["pics"] as? JsonArray)?.forEach { element -> add(scalar(element)) }
        return ordered
    }

    /**
     * A failure code with nothing to show is the site's own reason.
     * A successful empty list is not a failure, and a list that already has rows is kept.
     */
    private fun reject(root: JsonObject, hasRows: Boolean) {
        if (hasRows) return
        val code = intCode(root)
        val failed = (root["ok"] as? JsonPrimitive)?.booleanOrNull == false ||
            (root["success"] as? JsonPrimitive)?.booleanOrNull == false ||
            (code != null && code != 1 && code != 200)
        if (!failed) return
        val msg = listOf("msg", "message", "error").firstNotNullOfOrNull { key ->
            cleanReason(scalar(root[key])).ifBlank { null }
        }
        val text = msg ?: if (code != null) "站点拒绝了这次请求（$code）。" else "站点拒绝了这次请求。"
        throw CmsError.Protocol(text)
    }

    private fun intCode(root: JsonObject): Int? {
        listOf("code", "status", "errcode", "error_code").forEach { key ->
            val primitive = root[key] as? JsonPrimitive ?: return@forEach
            if (primitive.booleanOrNull != null) return@forEach
            primitive.intOrNull?.let { return it }
            primitive.longOrNull?.let { return it.toInt() }
            primitive.contentOrNull?.trim()?.toIntOrNull()?.let { return it }
        }
        return null
    }

    private fun objectOrThrow(text: String): JsonObject {
        val body = text.removePrefix("\uFEFF").trim()
        if (body.isBlank()) throw CmsError.NotJson("响应是空的。")
        if (looksLikePage(body)) throw CmsError.Html(pageMessage(body))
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

    private fun looksLikePage(body: String): Boolean {
        if (SubscriptionFetcher.looksLikeHtml("", body)) return true
        val start = body.trimStart()
        if (!start.startsWith("<")) return false
        val head = start.take(800).lowercase()
        return "<html" in head || "<head" in head || "<title" in head || "<body" in head || "<!doctype" in head
    }

    private fun pageMessage(body: String): String {
        val title = Regex("(?is)<title[^>]*>(.*?)</title>").find(body)?.groupValues?.getOrNull(1).orEmpty()
        val heading = Regex("(?is)<h1[^>]*>(.*?)</h1>").find(body)?.groupValues?.getOrNull(1).orEmpty()
        val reason = cleanReason(title.ifBlank { heading })
        return if (reason.isBlank()) "站点返回了网页，不是节目数据。" else "站点返回了网页：$reason"
    }

    private fun cleanReason(raw: String): String {
        return raw
            .replace(Regex("(?is)<[^>]+>"), " ")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace(Regex("https?://\\S+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(40)
    }
}

/** Empty search copy stays separate from a real failure reason. */
object CmsListCopy {
    fun placeholder(searching: Boolean): String = if (searching) "没有找到。" else "这个分类是空的。"

    fun shown(searching: Boolean, failure: String): String {
        val reason = failure.trim()
        if (reason.isNotBlank()) return reason
        return placeholder(searching)
    }
}

/** Splits a field only when it already holds more than one http(s) address. */
internal object CoverUrls {
    fun pieces(raw: String): List<String> {
        val text = raw.trim()
        if (text.isEmpty()) return emptyList()
        val found = Regex("https?://[^\\s,;|#]+").findAll(text).map { it.value }.toList()
        return if (found.size >= 2) found else listOf(text)
    }
}

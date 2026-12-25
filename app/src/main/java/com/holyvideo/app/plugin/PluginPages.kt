package com.holyvideo.app.plugin

import com.holyvideo.app.business.HostBusinessNative
import com.holyvideo.app.business.HostBusinessResult
import com.holyvideo.app.business.cmsDetailJson
import com.holyvideo.app.business.cmsItemJson
import com.holyvideo.app.business.cmsPageJson
import com.holyvideo.app.business.expectJsonArray
import com.holyvideo.app.business.expectJsonObject
import com.holyvideo.app.business.expectStringList
import com.holyvideo.app.business.expectStringValue
import com.holyvideo.app.business.objString
import com.holyvideo.app.business.strictMap
import com.holyvideo.app.business.toCmsAuthorDirectory
import com.holyvideo.app.business.toCmsCategory
import com.holyvideo.app.business.toCmsCommentPage
import com.holyvideo.app.business.toCmsDetail
import com.holyvideo.app.business.toCmsEpisode
import com.holyvideo.app.business.toCmsItem
import com.holyvideo.app.business.toCmsPage
import com.holyvideo.app.business.toCmsTagDirectory
import com.holyvideo.app.business.toPluginHotSearch
import com.holyvideo.app.business.toPostBody
import com.holyvideo.app.cms.CmsAuthor
import com.holyvideo.app.cms.CmsAuthorDirectory
import com.holyvideo.app.cms.CmsCategory
import com.holyvideo.app.cms.CmsPosterCopy
import com.holyvideo.app.cms.CoverUrls
import com.holyvideo.app.cms.CmsComment
import com.holyvideo.app.cms.CmsCommentPage
import com.holyvideo.app.cms.CmsCounts
import com.holyvideo.app.cms.CmsDetail
import com.holyvideo.app.cms.CmsEpisode
import com.holyvideo.app.cms.CmsItem
import com.holyvideo.app.cms.CmsLine
import com.holyvideo.app.cms.CmsPage
import com.holyvideo.app.cms.CmsTagChip
import com.holyvideo.app.cms.CmsTagDirectory
import com.holyvideo.app.cms.CmsTagGroup
import com.holyvideo.app.cms.PlayUrlParser
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import com.holyvideo.app.business.HostBusinessCaller

data class PostBody(val text: String, val images: List<String>)

object PluginPages {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun page(text: String, fallbackPage: Int, albums: Boolean = false, caller: HostBusinessCaller = HostBusinessNative): CmsPage {
        when (val result = caller.call("pluginPages.page", buildJsonObject {
            put("text", text)
            put("fallbackPage", fallbackPage)
            put("albums", albums)
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("pluginPages.page") { toCmsPage(it) }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return pageLegacy(text, fallbackPage, albums)
    }

    internal fun pageLegacy(text: String, fallbackPage: Int, albums: Boolean = false): CmsPage =
        listingLegacy(text, fallbackPage, albums, requireId = false, limit = 20)

    fun works(text: String, fallbackPage: Int, caller: HostBusinessCaller = HostBusinessNative): CmsPage {
        when (val result = caller.call("pluginPages.works", buildJsonObject {
            put("text", text)
            put("fallbackPage", fallbackPage)
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("pluginPages.works") { toCmsPage(it) }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return worksLegacy(text, fallbackPage)
    }

    internal fun worksLegacy(text: String, fallbackPage: Int): CmsPage =
        listingLegacy(text, fallbackPage, albums = false, requireId = true, limit = null)

    private fun listingLegacy(text: String, fallbackPage: Int, albums: Boolean, requireId: Boolean, limit: Int?): CmsPage {
        val top = objectOf(text)
        // A topic answers with its own card beside a nested page of works.
        val root = (top["videos"] as? JsonObject)
            ?: ((top["data"] as? JsonObject)?.get("videos") as? JsonObject)
            ?: top
        val (scope, parsed) = directoryItems(root, "items", "list", "videos") { obj ->
            item(obj, albums).takeIf { it.name.isNotBlank() && (!requireId || it.vodId.isNotBlank()) }
        }
        val items = if (limit == null) parsed else parsed.take(limit)
        val pagination = scope["pagination"] as? JsonObject
        val page = number(scope, "page", "pg").takeIf { it > 0 }
            ?: pagination?.let { number(it, "page", "current") }?.takeIf { it > 0 }
            ?: fallbackPage.coerceAtLeast(1)
        val pageCount = number(scope, "pagecount", "pageCount", "pages").takeIf { it > 0 }
            ?: pagination?.let { number(it, "pageCount", "pages", "pagecount") }?.takeIf { it > 0 }
            ?: 1
        val total = number(scope, "total").takeIf { it > 0 }
            ?: pagination?.let { number(it, "total") }?.takeIf { it > 0 }
            ?: 0
        return CmsPage(items, page, pageCount, total)
    }

    fun detail(text: String, vodId: String, caller: HostBusinessCaller = HostBusinessNative): CmsDetail {
        when (val result = caller.call("pluginPages.detail", buildJsonObject {
            put("text", text)
            put("vodId", vodId)
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("pluginPages.detail") { toCmsDetail(it) }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return detailLegacy(text, vodId)
    }

    internal fun detailLegacy(text: String, vodId: String): CmsDetail {
        val root = objectOf(text)
        val data = (root["data"] as? JsonObject) ?: root
        val parsed = item(data).let { if (it.vodId.isBlank()) it.copy(vodId = vodId) else it }
        val lines = lines(data)
        val tags = strings(data, "tags", "tag")
        val related = array(data, "related", "recommends").mapNotNull { element ->
            (element as? JsonObject)?.let(::item)
        }
        val index = lines.indexOfFirst { line -> line.name.isNotBlank() }.coerceAtLeast(0)
        val body = bodyLegacy(scalar(data["content"]).ifBlank { scalar(data["vod_content"]) })
        val shown = parsed.copy(blurb = proseLegacy(parsed.blurb, body.text))
        val counts = countsOf(data)
        val finished = finishedFlag(data)
        val totalEpisodes = number(data, "total_episodes", "totalEpisodes").takeIf { it > 0 }
            ?: lines.maxOfOrNull { it.episodes.size }?.takeIf { it > 0 }
            ?: 0
        val seasons = array(data, "seasons").mapNotNull { element ->
            (element as? JsonObject)?.let(::item)
        }.filter { season ->
            season.vodId.isNotBlank() && season.name.isNotBlank() && season.kind != PluginRoutes.POST
        }
        return CmsDetail(
            shown,
            if (lines.isEmpty()) listOf(CmsLine("播放", listOf(CmsEpisode("播放", "", vodId)))) else lines,
            index,
            tags,
            related,
            body.images,
            counts,
            finished,
            totalEpisodes,
            seriesId = parsed.seriesId,
            season = parsed.season,
            seasons = seasons,
        )
    }

    fun comments(text: String, episode: Int = 1, caller: HostBusinessCaller = HostBusinessNative): CmsCommentPage {
        when (val result = caller.call("pluginPages.comments", buildJsonObject {
            put("text", text)
            put("episode", episode)
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("pluginPages.comments") { toCmsCommentPage(it) }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return commentsLegacy(text, episode)
    }

    internal fun commentsLegacy(text: String, episode: Int = 1): CmsCommentPage {
        val root = objectOf(text)
        val data = (root["data"] as? JsonObject) ?: root
        val ep = number(data, "ep", "episode").takeIf { it > 0 } ?: episode.coerceAtLeast(1)
        val pagination = data["pagination"] as? JsonObject
        val page = number(data, "page").takeIf { it > 0 }
            ?: pagination?.let { number(it, "page") }?.takeIf { it > 0 }
            ?: 1
        val pages = number(data, "pages", "pageCount", "pagecount").takeIf { it > 0 }
            ?: pagination?.let { number(it, "pages", "pageCount", "pagecount") }?.takeIf { it > 0 }
            ?: 1
        val total = number(data, "total").takeIf { it >= 0 }
            ?: pagination?.let { number(it, "total") }?.takeIf { it >= 0 }
            ?: 0
        val items = array(data, "items", "comments", "list").mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            commentItem(obj)
        }
        return CmsCommentPage(ep, items, page, pages, total)
    }

    private fun commentItem(obj: JsonObject): CmsComment? {
        val text = scalar(obj["text"]).ifBlank { scalar(obj["content"]) }.ifBlank { scalar(obj["body"]) }
        if (text.isBlank()) return null
        val id = scalar(obj["id"]).ifBlank { scalar(obj["comment_id"]) }.ifBlank { text.hashCode().toString() }
        val nickname = scalar(obj["nickname"]).ifBlank { scalar(obj["user"]) }
            .ifBlank { scalar(obj["author"]) }.ifBlank { scalar(obj["user_name"]) }.ifBlank { "观众" }
        val avatar = scalar(obj["avatar"]).ifBlank { scalar(obj["user_avatar"]) }
        val time = scalar(obj["time"]).ifBlank { scalar(obj["created_at"]) }.ifBlank { scalar(obj["date"]) }
        val like = longCount(obj, "like_count", "like", "digg_count")
        val pinned = truth(obj, "is_pinned") || truth(obj, "pinned")
        return CmsComment(id, nickname, avatar, text, time, like, pinned)
    }

    private fun countsOf(obj: JsonObject): CmsCounts {
        val nested = obj["counts"] as? JsonObject
        val like = longCount(obj, "like_count", "like").takeIf { it > 0L }
            ?: nested?.let { longCount(it, "like", "like_count") }
            ?: 0L
        val collect = longCount(obj, "collect_count", "collect", "favorite_count").takeIf { it > 0L }
            ?: nested?.let { longCount(it, "collect", "collect_count", "favorite") }
            ?: 0L
        val comment = longCount(obj, "comment_count", "comment", "comments").takeIf { it > 0L }
            ?: nested?.let { longCount(it, "comment", "comment_count", "comments") }
            ?: 0L
        return CmsCounts(like = like, collect = collect, comment = comment)
    }

    private fun finishedFlag(obj: JsonObject): Int {
        return when {
            obj.containsKey("is_finished") -> if (truth(obj, "is_finished")) 1 else 0
            obj.containsKey("finished") -> if (truth(obj, "finished")) 1 else 0
            else -> -1
        }
    }

    private fun longCount(obj: JsonObject, vararg keys: String): Long {
        for (key in keys) {
            val raw = present(obj, key) ?: continue
            val digits = raw.replace(",", "").trim()
            val asLong = digits.toLongOrNull()
            if (asLong != null && asLong >= 0L) return asLong
            val cn = parseCnCount(digits)
            if (cn > 0L) return cn
        }
        return 0L
    }

    private fun parseCnCount(raw: String): Long {
        val text = raw.trim()
        if (text.isEmpty()) return 0L
        return when {
            text.endsWith("亿") -> ((text.dropLast(1).toDoubleOrNull() ?: 0.0) * 100_000_000.0).toLong()
            text.endsWith("万") -> ((text.dropLast(1).toDoubleOrNull() ?: 0.0) * 10_000.0).toLong()
            else -> text.filter { it.isDigit() }.toLongOrNull() ?: 0L
        }
    }
    /** Integer ids stay unquoted. Anything that is not a plain integer stays a JSON string. */
    fun idLiteral(id: String, quote: (String) -> String): String {
        val trimmed = id.trim()
        val number = trimmed.toLongOrNull()
        return if (number != null && number.toString() == trimmed) trimmed else quote(trimmed)
    }

    fun idArgs(id: String, quote: (String) -> String): String = """{"id":${idLiteral(id, quote)}}"""

    fun segments(text: String, caller: HostBusinessCaller = HostBusinessNative): List<CmsEpisode> {
        when (val result = caller.call("pluginPages.segments", buildJsonObject { put("text", text) })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("pluginPages.segments") { data ->
                    expectJsonArray(data, "pluginPages.segments").map(::toCmsEpisode)
                }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return segmentsLegacy(text)
    }

    internal fun segmentsLegacy(text: String): List<CmsEpisode> {
        val data = payload(text)
        val raw = array(data, "videos", "video_list", "segments")
        return raw.mapIndexedNotNull { position, element ->
            when (element) {
                is JsonPrimitive -> {
                    val url = scalar(element)
                    if (url.isBlank()) null else CmsEpisode("第${position + 1}集", url, "${position + 1}")
                }
                is JsonObject -> {
                    val url = scalar(element["url"]).ifBlank { scalar(element["video_url"]) }
                        .ifBlank { scalar(element["src"]) }.ifBlank { scalar(element["play_url"]) }
                        .ifBlank { scalar(element["playUrl"]) }
                    if (url.isBlank()) return@mapIndexedNotNull null
                    val index = number(element, "index", "idx").takeIf { it > 0 } ?: (position + 1)
                    val title = scalar(element["name"]).ifBlank { scalar(element["title"]) }.ifBlank { "第${index}集" }
                    CmsEpisode(title, url, index.toString())
                }
                else -> null
            }
        }.sortedBy { it.token.toIntOrNull() ?: Int.MAX_VALUE }
    }

    /**
     * Post segments become one line of episodes. A direct url is used only when no segment can be played.
     * An empty placeholder line is left in place when nothing here is playable.
     */
    fun attachPlayback(detail: CmsDetail, postPayload: String, playbackPayload: String, origin: String, caller: HostBusinessCaller = HostBusinessNative): CmsDetail {
        when (val result = caller.call("pluginPages.attachPlayback", buildJsonObject {
            put("detail", cmsDetailJson(detail))
            put("postPayload", postPayload)
            put("playbackPayload", playbackPayload)
            put("origin", origin)
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("pluginPages.attachPlayback") { toCmsDetail(it) }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return attachPlaybackLegacy(detail, postPayload, playbackPayload, origin)
    }

    internal fun attachPlaybackLegacy(detail: CmsDetail, postPayload: String, playbackPayload: String, origin: String): CmsDetail {
        val segments = segmentsLegacy(playbackPayload).mapNotNull { episode ->
            val url = PluginCover.absolute(episode.url, origin)
            if (url.isBlank()) null else episode.copy(url = url)
        }
        if (segments.isNotEmpty()) {
            return detail.copy(lines = listOf(CmsLine("播放", segments)), lineIndex = 0)
        }
        val direct = listOf(playbackPayload, postPayload).firstNotNullOfOrNull { payload ->
            if (payload.isBlank()) return@firstNotNullOfOrNull null
            PluginCover.absolute(playbackUrlLegacy(payload), origin).ifBlank { null }
        }
        if (direct != null) {
            val title = detail.lines.firstOrNull()?.episodes?.firstOrNull()?.title?.ifBlank { null } ?: "播放"
            val token = detail.item.vodId.ifBlank { "1" }
            return detail.copy(lines = listOf(CmsLine("播放", listOf(CmsEpisode(title, direct, token)))), lineIndex = 0)
        }
        val kept = detail.lines.map { line ->
            line.copy(episodes = line.episodes.mapNotNull { episode ->
                val url = PluginCover.absolute(episode.url, origin)
                if (url.isBlank()) null else episode.copy(url = url)
            })
        }.filter { it.episodes.isNotEmpty() }
        return if (kept.isNotEmpty()) detail.copy(lines = kept, lineIndex = 0) else detail
    }

    fun body(html: String, caller: HostBusinessCaller = HostBusinessNative): PostBody {
        when (val result = caller.call("pluginPages.body", buildJsonObject { put("html", html) })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("pluginPages.body") { toPostBody(it) }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return bodyLegacy(html)
    }

    internal fun bodyLegacy(html: String): PostBody {
        if (html.isBlank()) return PostBody("", emptyList())
        val source = html
            .replace(Regex("(?is)<script\\b[^>]*>.*?</script>"), " ")
            .replace(Regex("(?is)<style\\b[^>]*>.*?</style>"), " ")
            .replace(Regex("(?s)<!--.*?-->"), " ")
        val images = mutableListOf<String>()
        Regex("(?is)<img\\b[^>]*>").findAll(source).forEach { match ->
            val chosen = imageSource(match.value)
            if (chosen.isNotBlank()) images += chosen
        }
        val text = source
            .replace(Regex("(?i)<br\\s*/?>"), "\n")
            .replace(Regex("(?i)</p>"), "\n")
            .replace(Regex("(?i)</div>"), "\n")
            .replace(Regex("(?i)</li>"), "\n")
            .replace(Regex("<[^>]+>"), " ")
        val plain = decodeBasic(text)
            .replace('\u00a0', ' ')
            .replace(Regex("[ \\t\\x0B\\f\\r]+"), " ")
            .replace(Regex(" *\\n *"), "\n")
            .replace(Regex("\\n{3,}"), "\n\n")
            .trim()
        return PostBody(plain, images.distinct())
    }

    fun prose(blurb: String, body: String, caller: HostBusinessCaller = HostBusinessNative): String {
        when (val result = caller.call("pluginPages.prose", buildJsonObject {
            put("blurb", blurb)
            put("body", body)
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("pluginPages.prose") {
                    expectStringValue(it, "pluginPages.prose")
                }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return proseLegacy(blurb, body)
    }

    internal fun proseLegacy(blurb: String, body: String): String {
        val intro = blurb.trim()
        val article = body.trim()
        if (intro.isBlank()) return article
        if (article.isBlank()) return intro
        val left = intro.replace(Regex("\\s+"), " ")
        val right = article.replace(Regex("\\s+"), " ")
        return when {
            left == right -> article
            right.contains(left) -> article
            left.contains(right) -> intro
            else -> "$intro\n\n$article"
        }
    }

    fun playbackUrl(text: String, caller: HostBusinessCaller = HostBusinessNative): String {
        when (val result = caller.call("pluginPages.playbackUrl", buildJsonObject { put("text", text) })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("pluginPages.playbackUrl") {
                    expectStringValue(it, "pluginPages.playbackUrl")
                }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return playbackUrlLegacy(text)
    }

    internal fun playbackUrlLegacy(text: String): String {
        val root = objectOf(text)
        val data = (root["data"] as? JsonObject) ?: root
        val streams = data["streams"] as? JsonObject
        val main = scalar(streams?.get("main")).ifBlank { scalar(data["video_url"]) }.ifBlank { scalar(data["url"]) }
        val hevc = scalar(streams?.get("hevc")).ifBlank { scalar(data["video_url_hevc"]) }
        return main.ifBlank { hevc }
    }

    fun runtimeCategories(text: String, caller: HostBusinessCaller = HostBusinessNative): List<CmsCategory> {
        when (val result = caller.call("pluginPages.runtimeCategories", buildJsonObject { put("text", text) })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("pluginPages.runtimeCategories") { data ->
                    expectJsonArray(data, "pluginPages.runtimeCategories").map(::toCmsCategory)
                }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return runtimeCategoriesLegacy(text)
    }

    internal fun runtimeCategoriesLegacy(text: String): List<CmsCategory> {
        val root = objectOf(text)
        if (root.isEmpty()) return emptyList()
        val items = (root["items"] as? JsonArray)
            ?: (root["categories"] as? JsonArray)
            ?: (root["list"] as? JsonArray)
            ?: return emptyList()
        val out = ArrayList<CmsCategory>(items.size)
        items.forEach { element ->
            val obj = element as? JsonObject ?: return@forEach
            val id = scalar(obj["id"]).ifBlank { scalar(obj["type_id"]) }.ifBlank { scalar(obj["cate"]) }
            val name = scalar(obj["name"]).ifBlank { scalar(obj["type_name"]) }.ifBlank { scalar(obj["label"]) }.ifBlank { id }
            if (id.isBlank() || name.isBlank()) return@forEach
            out += CmsCategory(id, name)
        }
        return out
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

    fun tags(text: String, caller: HostBusinessCaller = HostBusinessNative): List<String> {
        when (val result = caller.call("pluginPages.tags", buildJsonObject { put("text", text) })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("pluginPages.tags") { data ->
                    expectStringList(data, "pluginPages.tags")
                }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return tagsLegacy(text)
    }

    internal fun tagsLegacy(text: String): List<String> {
        val root = objectOf(text)
        if (root.isEmpty()) return emptyList()
        return strings(root, "items", "tags")
    }

    /** Hot search titles from searchHot / api_search_hot. Missing method payloads stay empty. */
    fun searchHot(text: String, caller: HostBusinessCaller = HostBusinessNative): List<PluginHotSearch> {
        when (val result = caller.call("pluginPages.searchHot", buildJsonObject { put("text", text) })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("pluginPages.searchHot") { data ->
                    expectJsonArray(data, "pluginPages.searchHot").map(::toPluginHotSearch)
                }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return searchHotLegacy(text)
    }

    internal fun searchHotLegacy(text: String): List<PluginHotSearch> {
        val root = objectOf(text)
        if (root.isEmpty()) return emptyList()
        val items = array(root, "items", "list", "rankList")
        if (items.isEmpty()) return emptyList()
        val out = ArrayList<PluginHotSearch>(items.size.coerceAtMost(40))
        items.forEach { element ->
            val obj = element as? JsonObject ?: return@forEach
            val title = scalar(obj["title"]).ifBlank { scalar(obj["name"]) }.ifBlank { scalar(obj["keyword"]) }
            if (title.isBlank()) return@forEach
            val id = scalar(obj["video_id"]).ifBlank { scalar(obj["vod_id"]) }.ifBlank { scalar(obj["id"]) }
            val plays = scalar(obj["plays"]).ifBlank { scalar(obj["heat"]) }.ifBlank { scalar(obj["hot"]) }
            out += PluginHotSearch(videoId = id, title = title, plays = plays)
        }
        return out
    }

    /** Author rows from fields the payload actually carries. Media rows are not renamed into people. */
    fun authorDirectory(text: String, caller: HostBusinessCaller = HostBusinessNative): CmsAuthorDirectory {
        when (val result = caller.call("pluginPages.authorDirectory", buildJsonObject { put("text", text) })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("pluginPages.authorDirectory") { toCmsAuthorDirectory(it) }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return authorDirectoryLegacy(text)
    }

    internal fun authorDirectoryLegacy(text: String): CmsAuthorDirectory {
        val (scope, people) = directoryItems(objectOf(text), "authors", "items", "list") { obj ->
            val username = scalar(obj["username"])
            val name = present(obj, "name", "nickname", "username", "title", "author") ?: return@directoryItems null
            val fans = fansOf(obj)
            val group = present(obj, "group", "groupName", "letter")
            val playback = present(obj, "video_id", "vod_id", "playUrl", "vod_play_url", "vod_play_from") != null
            val person = username.isNotBlank() || fans != null || group != null
            val avatar = portrait(obj, *AUTHOR_PORTRAITS)
                ?: if (person && !playback) portrait(obj, "pic", "cover", "image").orEmpty() else ""
            val video = pictures(obj).isNotEmpty() || playback
            if (video && username.isBlank() && avatar.isBlank() && fans == null && group == null) return@directoryItems null
            val id = present(obj, "id", "user_id", "uid", "authorId", "username") ?: name
            val counts = obj["counts"] as? JsonObject
            val works = (present(obj, *WORK_COUNTS) ?: counts?.let { present(it, *WORK_COUNTS) })
                ?.let(::countText)?.takeIf { it != "0" }
            val bio = present(obj, "sign", "desc", "intro", "bio").orEmpty()
            CmsAuthor(id = id, name = name, fans = fans, group = group, username = username, avatar = avatar, works = works, bio = bio)
        }
        val pagination = scope["pagination"] as? JsonObject
        val total = number(scope, "total", "count").takeIf { it > 0 }
            ?: pagination?.let { number(it, "total", "count") }?.takeIf { it > 0 }
        val pages = number(scope, "pagecount", "pageCount", "pages").takeIf { it > 0 }
            ?: pagination?.let { number(it, "pages", "pageCount", "pagecount", "total_pages", "page_count", "last_page") }
                ?.takeIf { it > 0 }
            ?: 1
        return CmsAuthorDirectory(people = people, total = total, pages = pages)
    }

    private val WORK_COUNTS = arrayOf("video_count", "videoCount", "videos", "works", "works_count", "workCount")

    /**
     * Person pictures only. Poster fields (pic, cover, image) are read by the
     * caller when the row is already a person and is not a playable item.
     */
    private val AUTHOR_PORTRAITS = arrayOf(
        "avatar", "avatarUrl", "avatar_url", "avatarURL",
        "head", "headimg", "headImg", "head_img", "headimgurl", "headImgUrl", "head_url",
        "face", "faceUrl", "face_url",
        "photo", "photoUrl", "photo_url",
        "logo", "logoUrl", "logo_url",
        "icon", "iconUrl", "icon_url",
        "user_pic", "userPic", "user_avatar", "userAvatar",
        "profileImage", "profile_image", "profile_pic", "profilePic",
    )

    /** A string or `{url|src|path}` that can be resolved as a picture. Tokens like "true" are not. */
    private fun portrait(obj: JsonObject, vararg keys: String): String? {
        keys.forEach { key ->
            val raw = when (val value = obj[key]) {
                is JsonPrimitive -> scalar(value)
                is JsonObject -> present(value, "url", "src", "path").orEmpty()
                else -> ""
            }
            if (looksLikePicture(raw)) return raw
        }
        return null
    }

    private fun looksLikePicture(raw: String): Boolean {
        val text = raw.trim()
        if (text.isEmpty()) return false
        if (text.startsWith("https://") || text.startsWith("http://") || text.startsWith("//") || text.startsWith("/")) {
            return true
        }
        return '.' in text && ' ' !in text && ':' !in text
    }

    private fun <T : Any> directoryItems(
        root: JsonObject,
        vararg keys: String,
        parse: (JsonObject) -> T?,
    ): Pair<JsonObject, List<T>> {
        val nested = root["data"] as? JsonObject
        for (scope in listOfNotNull(root, nested)) {
            for (key in keys) {
                val array = scope[key] as? JsonArray ?: continue
                val items = array.mapNotNull { (it as? JsonObject)?.let(parse) }
                if (items.isNotEmpty()) return scope to items
            }
        }
        return (nested ?: root) to emptyList()
    }

    /** Grouped tag catalog. Heat and totals stay hidden unless the payload has them. */
    fun tagDirectory(text: String, caller: HostBusinessCaller = HostBusinessNative): CmsTagDirectory {
        when (val result = caller.call("pluginPages.tagDirectory", buildJsonObject { put("text", text) })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("pluginPages.tagDirectory") { toCmsTagDirectory(it) }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return tagDirectoryLegacy(text)
    }

    internal fun tagDirectoryLegacy(text: String): CmsTagDirectory {
        val root = payload(text)
        val explicit = (root["groups"] as? JsonArray) ?: (root["categories"] as? JsonArray)
        if (explicit != null) {
            val groups = explicit.mapNotNull { element ->
                val obj = element as? JsonObject ?: return@mapNotNull null
                val title = scalar(obj["name"]).ifBlank { scalar(obj["title"]) }.ifBlank { scalar(obj["group"]) }
                    .ifBlank { scalar(obj["cate_name"]) }
                val tags = tagChips(obj["tags"] ?: obj["items"]).map { it.chip }
                if (title.isBlank() || tags.isEmpty()) null else CmsTagGroup(title, tags)
            }
            return CmsTagDirectory(
                groups = groups,
                total = number(root, "total", "count").takeIf { it > 0 },
                groupCount = number(root, "groupCount", "groupsCount").takeIf { it > 0 } ?: groups.size.takeIf { groups.isNotEmpty() },
            )
        }
        val loose = tagChips(root["items"] ?: root["tags"] ?: root["list"])
        if (loose.isEmpty()) return CmsTagDirectory(total = number(root, "total", "count").takeIf { it > 0 })
        val titled = loose.filter { !it.group.isNullOrBlank() }
        val groups = if (titled.size == loose.size) {
            loose.groupBy { it.group.orEmpty() }.map { (title, tags) -> CmsTagGroup(title, tags.map { it.chip }) }
        } else {
            listOf(CmsTagGroup("", loose.map { it.chip }))
        }
        return CmsTagDirectory(
            groups = groups,
            total = number(root, "total", "count").takeIf { it > 0 },
            groupCount = if (titled.size == loose.size) groups.size else null,
        )
    }

    fun related(text: String, caller: HostBusinessCaller = HostBusinessNative): List<CmsItem> {
        when (val result = caller.call("pluginPages.related", buildJsonObject { put("text", text) })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("pluginPages.related") { data ->
                    expectJsonArray(data, "pluginPages.related").map(::toCmsItem)
                }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return relatedLegacy(text)
    }

    internal fun relatedLegacy(text: String): List<CmsItem> {
        val root = objectOf(text)
        return array(root, "items", "related").mapNotNull { element -> (element as? JsonObject)?.let(::item) }
    }

    fun mirrors(text: String, caller: HostBusinessCaller = HostBusinessNative): List<Pair<String, String>> {
        when (val result = caller.call("pluginPages.mirrors", buildJsonObject { put("text", text) })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("pluginPages.mirrors") { data ->
                    expectJsonArray(data, "pluginPages.mirrors").mapIndexed { index, entry ->
                        val obj = expectJsonObject(entry, "pluginPages.mirrors[$index]")
                        val what = "pluginPages.mirrors[$index]"
                        objString(obj, "name", what) to objString(obj, "url", what)
                    }
                }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return mirrorsLegacy(text)
    }

    internal fun mirrorsLegacy(text: String): List<Pair<String, String>> {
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

    private fun item(obj: JsonObject, albums: Boolean = false): CmsItem {
        val pics = pictures(obj)
        val remarks = scalar(obj["remarks"]).ifBlank { scalar(obj["vod_remarks"]) }.ifBlank { scalar(obj["episode"]) }
            .ifBlank { if (albums) albumCount(obj) else episodeCount(obj) }
        val rawKind = scalar(obj["kind"]).trim().lowercase()
        val kind = if (rawKind == PluginRoutes.POST) PluginRoutes.POST else rawKind
        val seriesId = scalar(obj["series_id"]).ifBlank { scalar(obj["seriesId"]) }
        val season = number(obj, "season").takeIf { it > 0 } ?: 0
        return CmsItem(
            vodId = scalar(obj["id"]).ifBlank { scalar(obj["vod_id"]) }.ifBlank { scalar(obj["video_id"]) },
            name = scalar(obj["name"]).ifBlank { scalar(obj["title"]) }.ifBlank { scalar(obj["vod_name"]) },
            pic = pics.firstOrNull().orEmpty(),
            blurb = scalar(obj["blurb"]).ifBlank { scalar(obj["vod_blurb"]) }
                .ifBlank { scalar(obj["desc"]) }.ifBlank { scalar(obj["description"]) },
            typeName = scalar(obj["type"]).ifBlank { scalar(obj["type_name"]) }.ifBlank { scalar(obj["vod_type"]) }
                .ifBlank { scalar(obj["cate_name"]) },
            year = scalar(obj["year"]).ifBlank { scalar(obj["vod_year"]) },
            area = scalar(obj["area"]).ifBlank { scalar(obj["vod_area"]) },
            remarks = remarks,
            pics = pics,
            stream = if (kind == PluginRoutes.POST) PluginRoutes.POST else "",
            score = scalar(obj["score"]).ifBlank { scalar(obj["vod_score"]) }.ifBlank { scalar(obj["rating"]) },
            hits = scalar(obj["hits"]).ifBlank { scalar(obj["vod_hits"]) }.ifBlank { scalar(obj["views"]) }
                .ifBlank { scalar(obj["playCount"]) }.ifBlank { heat(obj) },
            tag = scalar(obj["vod_tag"]).ifBlank { scalar(obj["tag"]) }.ifBlank { strings(obj, "tags").joinToString(",") },
            marks = cornerMarks(obj),
            slug = scalar(obj["slug"]),
            duration = present(obj, "duration", "vod_duration").orEmpty(),
            kind = kind,
            seriesId = seriesId,
            season = season,
        )
    }

    /** A numeric heat or play count. A `hot` flag of true or 1 is a mark, not a count. */
    private fun heat(obj: JsonObject): String {
        val hot = (obj["hot"] as? JsonPrimitive)?.contentOrNull?.toLongOrNull()
        if (hot != null && hot > 1L) return hot.toString()
        val metrics = obj["metrics"] as? JsonObject
        return scalar(metrics?.get("play")).ifBlank { scalar(obj["plays"]) }
    }

    /** Episode fields become the same remark text subscription sources use. */
    private fun episodeCount(obj: JsonObject): String {
        val total = number(obj, "total_episodes", "totalEpisodes")
        val current = number(obj, "episode_count", "episodeCount")
        val flag = listOf("is_finished", "finished").firstOrNull { obj.containsKey(it) }
        if (flag != null && !truth(obj, flag)) return if (current > 0) "更新至 $current 集" else ""
        return when {
            total > 0 -> "全 $total 集"
            current > 0 -> "$current 集"
            else -> ""
        }
    }

    private fun albumCount(obj: JsonObject): String {
        if (scalar(obj["playUrl"]).isNotBlank() || scalar(obj["vod_play_url"]).isNotBlank()) return ""
        val raw = present(obj, "works", "partCount", "parts", "video_count", "videoCount") ?: return ""
        val count = raw.filter { it.isDigit() }.toLongOrNull() ?: return ""
        if (count <= 0L) return ""
        return "$count 部"
    }

    private fun fansOf(obj: JsonObject): String? {
        present(obj, *FAN_COUNTS)?.let { return countText(it) }
        val counts = obj["counts"] as? JsonObject ?: return null
        present(counts, *FAN_COUNTS)?.let { return countText(it) }
        val nested = counts.entries.firstOrNull { (key, _) ->
            val token = key.lowercase()
            token.contains("fan") || token.contains("follower")
        }?.value
        return nested?.let { countText(scalar(it)) }
    }

    private val FAN_COUNTS = arrayOf(
        "fans", "followers", "followerCount", "fansCount", "follower_count", "followers_count", "fans_count",
    )

    private fun cornerMarks(obj: JsonObject): List<String> {
        val found = mutableListOf<String>()
        fun add(raw: String) {
            val text = raw.trim()
            if (text.isNotBlank() && text.length <= 8 && text !in found) found += text
        }
        listOf("badge", "vod_badge", "mark", "corner").forEach { key -> add(scalar(obj[key])) }
        listOf("badges", "marks").forEach { key ->
            (obj[key] as? JsonArray)?.forEach { element ->
                when (element) {
                    is JsonPrimitive -> add(scalar(element))
                    is JsonObject -> add(scalar(element["name"]).ifBlank { scalar(element["label"]) })
                    else -> Unit
                }
            }
        }
        if (truth(obj, "isNew") || truth(obj, "new")) add("新片")
        if (truth(obj, "original") || truth(obj, "is_original")) add("原创")
        if (truth(obj, "hot") || truth(obj, "is_hot")) add("热播")
        return found
    }

    private fun truth(obj: JsonObject, key: String): Boolean {
        if (!obj.containsKey(key)) return false
        val primitive = obj[key] as? JsonPrimitive ?: return false
        return primitive.booleanOrNull == true || primitive.contentOrNull == "true" || primitive.intOrNull == 1
    }

    fun withCovers(page: CmsPage, origin: String, caller: HostBusinessCaller = HostBusinessNative): CmsPage {
        when (val result = caller.call("pluginPages.withCoversPage", buildJsonObject {
            put("page", cmsPageJson(page))
            put("origin", origin)
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("pluginPages.withCoversPage") { toCmsPage(it) }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return withCoversPageLegacy(page, origin)
    }

    internal fun withCoversPageLegacy(page: CmsPage, origin: String): CmsPage {
        return page.copy(items = page.items.map { withCover(it, origin) })
    }

    fun withCovers(detail: CmsDetail, origin: String, caller: HostBusinessCaller = HostBusinessNative): CmsDetail {
        when (val result = caller.call("pluginPages.withCoversDetail", buildJsonObject {
            put("detail", cmsDetailJson(detail))
            put("origin", origin)
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("pluginPages.withCoversDetail") { toCmsDetail(it) }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return withCoversDetailLegacy(detail, origin)
    }

    internal fun withCoversDetailLegacy(detail: CmsDetail, origin: String): CmsDetail {
        return detail.copy(
            item = withCover(detail.item, origin),
            related = detail.related.map { withCover(it, origin) },
            seasons = detail.seasons.map { withCover(it, origin) },
            bodyImages = detail.bodyImages.map { PluginCover.absolute(it, origin) }.filter { it.isNotBlank() }.distinct(),
        )
    }

    fun withCovers(items: List<CmsItem>, origin: String, caller: HostBusinessCaller = HostBusinessNative): List<CmsItem> {
        when (val result = caller.call("pluginPages.withCoversItems", buildJsonObject {
            put("items", buildJsonArray { items.forEach { add(cmsItemJson(it)) } })
            put("origin", origin)
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("pluginPages.withCoversItems") { data ->
                    expectJsonArray(data, "pluginPages.withCoversItems").map(::toCmsItem)
                }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return withCoversItemsLegacy(items, origin)
    }

    internal fun withCoversItemsLegacy(items: List<CmsItem>, origin: String): List<CmsItem> = items.map { withCover(it, origin) }

    private fun withCover(item: CmsItem, origin: String): CmsItem {
        val pics = (listOf(item.pic) + item.pics)
            .flatMap { CoverUrls.pieces(it) }
            .map { PluginCover.absolute(it, origin) }
            .filter { it.isNotBlank() }
            .distinct()
        val pic = pics.firstOrNull().orEmpty()
        return if (pic == item.pic && pics == item.pics) item else item.copy(pic = pic, pics = pics)
    }

    private fun pictures(obj: JsonObject): List<String> {
        val ordered = mutableListOf<String>()
        fun add(raw: String) {
            CoverUrls.pieces(raw).forEach { piece ->
                if (piece.isNotBlank() && piece !in ordered) ordered += piece
            }
        }
        fun addElement(element: JsonElement?) {
            when (element) {
                is JsonPrimitive -> add(scalar(element))
                is JsonObject -> {
                    listOf("url", "src", "pic", "image", "cover", "poster", "thumb").forEach { key ->
                        add(scalar(element[key]))
                    }
                }
                is JsonArray -> element.forEach { addElement(it) }
                else -> Unit
            }
        }
        val media = obj["media"] as? JsonObject
        val images = obj["images"] as? JsonObject
        listOf(
            "pic", "cover", "vod_pic", "image", "poster", "thumb", "thumbnail",
            "vod_pic_thumb", "vod_pic_slide", "vod_pic_screenshot",
            "pic_thumb", "pic_slide", "pic_screenshot", "cover_thumb", "backdrop",
        ).forEach { key -> add(scalar(obj[key])) }
        listOf("image", "poster", "thumb", "cover", "url").forEach { key ->
            add(scalar(media?.get(key)))
            add(scalar(images?.get(key)))
        }
        listOf("pics", "covers", "cover_fallbacks", "posters", "thumbs", "thumbnails", "screenshots", "pic_list").forEach { key ->
            addElement(obj[key])
        }
        addElement(media?.get("images"))
        if (obj["images"] is JsonArray) addElement(obj["images"])
        return ordered
    }

    private data class LooseTag(val chip: CmsTagChip, val group: String?)

    private fun tagChips(value: JsonElement?): List<LooseTag> {
        val array = value as? JsonArray ?: return emptyList()
        return array.mapNotNull { element ->
            when (element) {
                is JsonPrimitive -> {
                    val name = element.contentOrNull?.trim().orEmpty()
                    if (name.isBlank()) null else LooseTag(CmsTagChip(name), null)
                }
                is JsonObject -> {
                    val name = scalar(element["name"]).ifBlank { scalar(element["label"]) }.ifBlank { scalar(element["tag"]) }
                        .ifBlank { scalar(element["slug"]) }
                    if (name.isBlank()) return@mapNotNull null
                    val heat = present(element, "heat", "hot", "count", "value", "hot_score", "video_count")?.let(::countText)
                    val group = present(element, "group", "groupName")
                    LooseTag(CmsTagChip(name, heat), group)
                }
                else -> null
            }
        }
    }

    private fun present(obj: JsonObject, vararg keys: String): String? {
        keys.forEach { key ->
            scalar(obj[key]).takeIf { it.isNotBlank() }?.let { return it }
        }
        return null
    }

    private fun countText(raw: String): String? {
        return CmsPosterCopy.hitsText(raw) ?: raw.trim().ifBlank { null }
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

    private fun payload(text: String): JsonObject {
        val root = objectOf(text)
        return (root["data"] as? JsonObject) ?: root
    }

    private fun imageSource(tag: String): String {
        val attrs = linkedMapOf<String, String>()
        Regex("(?i)\\b(data-src|data-original|data-lazy-src|src)\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s>]+))")
            .findAll(tag)
            .forEach { found ->
                val key = found.groupValues[1].lowercase()
                val value = decodeBasic(found.groupValues.drop(2).firstOrNull { it.isNotBlank() }.orEmpty()).trim()
                if (value.isNotBlank() && key !in attrs) attrs[key] = value
            }
        return attrs["data-src"] ?: attrs["data-original"] ?: attrs["data-lazy-src"] ?: attrs["src"].orEmpty()
    }

    private fun decodeBasic(text: String): String {
        val numeric = Regex("&#(x?[0-9a-fA-F]+);").replace(text) { match ->
            val raw = match.groupValues[1]
            val code = if (raw.startsWith("x", ignoreCase = true)) raw.drop(1).toIntOrNull(16) else raw.toIntOrNull()
            if (code == null || code !in 1..0x10FFFF) match.value else Character.toChars(code).concatToString()
        }
        return numeric
            .replace("&nbsp;", " ")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&amp;", "&")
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

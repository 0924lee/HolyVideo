package com.holyvideo.app.leepark

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** 内容屏蔽规则匹配（对应旧 LeePark TagBlocklist 的常见规则：标签、分类:标签、title:、regex:、已屏蔽作品/作者）。 */
object ParkBlocklist {
    fun settingsFile(context: Context) = File(context.filesDir, "park/settings.json")

    fun readSettings(context: Context): JSONObject =
        runCatching { JSONObject(settingsFile(context).readText()) }.getOrDefault(JSONObject())

    /** 把一条规则写入 park/settings.json 的 blockedTags（去重），保留其它键。 */
    fun addBlockedTag(context: Context, entry: String): Boolean {
        val value = entry.trim()
        if (value.isEmpty()) return false
        return runCatching {
            val file = settingsFile(context)
            val root = if (file.isFile) runCatching { JSONObject(file.readText()) }.getOrDefault(JSONObject()) else JSONObject()
            val arr = root.optJSONArray("blockedTags") ?: JSONArray()
            val merged = LinkedHashSet<String>()
            for (i in 0 until arr.length()) arr.optString(i).trim().takeIf { it.isNotEmpty() }?.let(merged::add)
            merged.add(value)
            root.put("blockedTags", JSONArray(merged.toList()))
            file.parentFile?.mkdirs()
            file.writeText(root.toString())
            true
        }.getOrDefault(false)
    }

    fun rules(settings: JSONObject): List<String> {
        val arr = settings.optJSONArray("blockedTags") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { arr.optString(it).trim().takeIf { s -> s.isNotEmpty() } }
    }

    private fun parseWildcardSimple(rule: String): Regex {
        val sb = StringBuilder()
        for (ch in rule) {
            when (ch) {
                '*' -> sb.append(".*")
                '?' -> sb.append('.')
                else -> sb.append(Regex.escape(ch.toString()))
            }
        }
        return Regex(sb.toString(), RegexOption.IGNORE_CASE)
    }

    private fun matchRule(rule: String, title: String, tags: List<String>, authors: List<String>): Boolean {
        var r = rule.trim()
        if (r.isEmpty()) return false
        var scope = "any"
        when {
            r.startsWith("title:", true) -> { scope = "title"; r = r.substringAfter(':').trim() }
            r.startsWith("tag:", true) -> { scope = "tag"; r = r.substringAfter(':').trim() }
            r.startsWith("author:", true) -> { scope = "author"; r = r.substringAfter(':').trim() }
        }
        if (r.isEmpty()) return false
        val namespaceFilter = if (':' in r && scope == "any" && !r.startsWith("regex:", true)) {
            r.substringBefore(':').trim() to r.substringAfter(':').trim()
        } else null
        val pattern = when {
            r.startsWith("regex:", true) -> runCatching { Regex(r.substringAfter(':'), RegexOption.IGNORE_CASE) }.getOrNull()
            r == "*" -> Regex(".*")
            else -> parseWildcardSimple(r)
        } ?: return false
        if (namespaceFilter != null) {
            val (ns, tag) = namespaceFilter
            val pattern2 = parseWildcardSimple(tag)
            return tags.any { t ->
                val parts = t.split(':', limit = 2)
                parts.size == 2 && parts[0].equals(ns, true) && pattern2.containsMatchIn(parts[1])
            }
        }
        val textTargets: List<String> = when (scope) {
            "title" -> listOf(title)
            "author" -> authors
            "tag" -> tags.flatMap { t -> listOf(t) + t.split(':', limit = 2).last() }
            else -> listOf(title) + tags + tags.flatMap { it.split(':', limit = 2) } + authors
        }
        return textTargets.any { pattern.containsMatchIn(it) }
    }

    private fun addTagName(out: MutableList<String>, namespace: String, name: String) {
        val n = name.trim()
        if (n.isEmpty()) return
        if (namespace.isNotBlank() && !n.contains(':')) out.add("$namespace:$n")
        out.add(n)
    }

    private fun tagsFromArray(arr: JSONArray?, out: MutableList<String>) {
        arr ?: return
        for (i in 0 until arr.length()) {
            when (val item = arr.opt(i)) {
                is String -> {
                    val s = item.trim()
                    if (s.isNotEmpty()) out.add(s)
                }
                is JSONObject -> {
                    val nested = item.optJSONArray("tags")
                    if (nested != null) {
                        val ns = item.optString("namespace").trim()
                        for (j in 0 until nested.length()) {
                            when (val child = nested.opt(j)) {
                                is String -> addTagName(out, ns, child)
                                is JSONObject -> addTagName(out, ns, child.optString("name").ifBlank { child.optString("key") })
                            }
                        }
                    } else {
                        val ns = item.optString("namespace").trim()
                        addTagName(out, ns, item.optString("name").ifBlank { item.optString("key") })
                    }
                }
            }
        }
    }

    /** 从作品/详情 JSON 收集标签（支持字符串数组、扁平标签对象与分组 tagGroups/tags 分组格式）。 */
    fun tagNamesOf(obj: JSONObject): List<String> {
        val out = ArrayList<String>()
        tagsFromArray(obj.optJSONArray("tags"), out)
        tagsFromArray(obj.optJSONArray("tagGroups"), out)
        return out.distinct()
    }

    fun authorsOf(obj: JSONObject): List<String> {
        val out = ArrayList<String>()
        fun add(v: String?) { v?.trim()?.takeIf { it.isNotEmpty() && it != "null" }?.let(out::add) }
        fun addAny(value: Any?) {
            when (value) {
                is String -> add(value)
                is JSONArray -> for (i in 0 until value.length()) addAny(value.opt(i))
                is JSONObject -> add(value.optString("name").ifBlank { value.optString("author") })
            }
        }
        addAny(obj.opt("authors"))
        addAny(obj.opt("author"))
        addAny(obj.opt("uploader"))
        val groups = obj.optJSONArray("tags") ?: obj.optJSONArray("tagGroups")
        if (groups != null) {
            for (i in 0 until groups.length()) {
                val g = groups.optJSONObject(i) ?: continue
                val ns = g.optString("namespace").lowercase()
                if (ns in setOf("artist", "author", "group", "circle", "creator", "uploader")) {
                    val arr = g.optJSONArray("tags") ?: continue
                    for (j in 0 until arr.length()) {
                        val t = arr.opt(j)
                        add(if (t is JSONObject) t.optString("name").ifBlank { t.optString("key") } else t?.toString())
                    }
                }
            }
        }
        return out.distinct()
    }

    fun isBlocked(settings: JSONObject, source: String, id: String, title: String, tags: List<String>, authors: List<String>): Boolean {
        val uid = "$source:$id"
        val blockedWorks = settings.optJSONObject("blockedWorks")
        if (blockedWorks != null && (blockedWorks.has(uid) || blockedWorks.has(id) || blockedWorks.has(source))) return true
        val blockedAuthors = settings.optJSONObject("blockedAuthors")
        if (blockedAuthors != null && authors.any { blockedAuthors.has(it) || blockedAuthors.has("$source:${it.lowercase()}") || blockedAuthors.optString(it) == it }) return true
        return rules(settings).any { matchRule(it, title, tags, authors) }
    }

    fun isBlocked(settings: JSONObject, work: ParkWork): Boolean {
        val obj = runCatching { JSONObject(work.rawJson) }.getOrDefault(JSONObject())
        val tags = (work.tags + tagNamesOf(obj)).distinct()
        val authors = authorsOf(obj)
        return isBlocked(settings, work.source, work.id, work.title, tags, authors)
    }

    /** 详情页命中列表（规则/标签/已屏蔽作品/作者），用于旧版同款“包含已屏蔽的内容：…”提示。 */
    fun matchDetail(settings: JSONObject, source: String, id: String, title: String, detailJson: String): List<String> {
        val obj = runCatching { JSONObject(detailJson) }.getOrDefault(JSONObject())
        val hits = LinkedHashSet<String>()
        val uid = "$source:$id"
        val blockedWorks = settings.optJSONObject("blockedWorks")
        if (blockedWorks != null && (blockedWorks.has(uid) || blockedWorks.has(id) || blockedWorks.has(source))) hits.add("已屏蔽作品")
        val authors = authorsOf(obj)
        val blockedAuthors = settings.optJSONObject("blockedAuthors")
        if (blockedAuthors != null && authors.any { blockedAuthors.has(it) || blockedAuthors.has("$source:${it.lowercase()}") || blockedAuthors.optString(it) == it }) hits.add("已屏蔽作者")
        val tags = tagNamesOf(obj)
        for (rule in rules(settings)) {
            if (matchRule(rule, title, tags, authors)) hits.add(rule)
        }
        return hits.toList()
    }
}

/** 详情页扩展纯逻辑：版本、关联作品、章节已读状态合并、版本标签。 */
object ParkDetailExtras {
    fun parseVariantWorks(source: String, rootId: String, variants: JSONArray?): List<ParkWork> {
        if (variants == null) return emptyList()
        val out = ArrayList<ParkWork>()
        for (i in 0 until variants.length()) {
            val obj = variants.optJSONObject(i) ?: continue
            val id = obj.optString("id")
            if (id.isBlank() || id == rootId) continue
            val work = ParkWork.fromBrowse(source, obj) ?: continue
            out.add(work)
        }
        return out
    }

    fun parseRelatedWorks(source: String, array: JSONArray?): List<ParkWork> {
        if (array == null) return emptyList()
        return (0 until array.length()).mapNotNull { i ->
            array.optJSONObject(i)?.let { ParkWork.fromBrowse(source, it) }
        }
    }

    fun parseRelatedSections(source: String, array: JSONArray?): List<Pair<String, List<ParkWork>>> {
        if (array == null) return emptyList()
        val out = ArrayList<Pair<String, List<ParkWork>>>()
        for (i in 0 until array.length()) {
            val sec = array.optJSONObject(i) ?: continue
            val title = sec.optString("title").ifBlank { sec.optString("name") }
            val items = parseRelatedWorks(source, sec.optJSONArray("items"))
            if (items.isNotEmpty()) out.add((title.ifBlank { "相关推荐" }) to items)
        }
        return out
    }

    fun mergeChapterReadStates(remote: List<ParkChapter>, local: List<ParkChapter>): List<ParkChapter> {
        if (local.isEmpty()) return remote
        val byId = local.associateBy { it.id }
        return remote.map { ch ->
            val l = byId[ch.id] ?: return@map ch
            ch.copy(
                read = l.read || ch.read,
                lastPage = maxOf(ch.lastPage, l.lastPage),
                pageCount = maxOf(ch.pageCount, l.pageCount),
                position = maxOf(ch.position, l.position),
                duration = maxOf(ch.duration, l.duration),
            )
        }
    }

    fun editionLabel(work: ParkWork): String {
        val obj = runCatching { JSONObject(work.rawJson) }.getOrDefault(JSONObject())
        val arr = obj.optJSONArray("editions") ?: return work.title
        val labels = (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.isNotBlank() } }
        return if (labels.isEmpty()) work.title else labels.joinToString(" · ")
    }

    data class ParkTagRef(
        val name: String,
        val keyword: String,
        val filtersJson: String?,
        val count: Int?,
        val searchTerm: String?,
    )

    data class ParkTagGroupRef(val namespace: String, val label: String, val tags: List<ParkTagRef>)

    /** 解析详情标签：兼容旧版分组 `tags:[{namespace,label,tags:[...]}]` 与扁平字符串/对象数组。 */
    fun parseTagGroups(detail: JSONObject): List<ParkTagGroupRef> {
        val arr = detail.optJSONArray("tags") ?: return emptyList()
        val groups = ArrayList<ParkTagGroupRef>()
        val flat = ArrayList<ParkTagRef>()
        for (i in 0 until arr.length()) {
            when (val item = arr.opt(i)) {
                is String -> if (item.isNotBlank()) flat.add(ParkTagRef(item.trim(), item.trim(), null, null, item.trim()))
                is JSONObject -> {
                    val nested = item.optJSONArray("tags")
                    if (nested != null) {
                        val ns = item.optString("namespace")
                        val label = item.optString("label").ifBlank { ns.ifBlank { "标签" } }
                        val tags = ArrayList<ParkTagRef>()
                        for (j in 0 until nested.length()) {
                            when (val child = nested.opt(j)) {
                                is String -> if (child.isNotBlank()) tags.add(ParkTagRef(child.trim(), child.trim(), null, null, child.trim()))
                                is JSONObject -> {
                                    val name = child.optString("name").ifBlank { child.optString("key") }.trim()
                                    if (name.isBlank()) continue
                                    val keyword = child.optString("keyword").ifBlank { child.optString("search") }.ifBlank { name }
                                    tags.add(ParkTagRef(
                                        name = name,
                                        keyword = keyword,
                                        filtersJson = child.optJSONObject("filters")?.toString(),
                                        count = (child.opt("count") as? Number)?.toInt(),
                                        searchTerm = child.optString("searchTerm").takeIf { it.isNotBlank() } ?: keyword,
                                    ))
                                }
                            }
                        }
                        if (tags.isNotEmpty()) groups.add(ParkTagGroupRef(ns, label, tags))
                    } else {
                        val ns = item.optString("namespace")
                        val name = item.optString("name").ifBlank { item.optString("key") }.trim()
                        if (name.isNotBlank()) {
                            val keyword = item.optString("keyword").ifBlank { name }
                            flat.add(ParkTagRef(name, keyword, item.optJSONObject("filters")?.toString(), (item.opt("count") as? Number)?.toInt(), item.optString("searchTerm").takeIf { it.isNotBlank() } ?: keyword))
                            if (ns.isNotBlank() && !name.contains(':')) flat[flat.lastIndex] = flat.last().copy(name = "$ns:$name")
                        }
                    }
                }
            }
        }
        if (flat.isNotEmpty()) groups.add(0, ParkTagGroupRef("", "标签", flat))
        return groups
    }

    fun parseAuthors(detail: JSONObject): List<String> = ParkBlocklist.authorsOf(detail)

    data class ParkThumb(
        val url: String,
        val index: Int?,
        val width: Double?,
        val height: Double?,
        val offsetX: Double,
        val offsetY: Double,
        val sprite: Boolean,
    )

    fun parseThumbArray(arr: JSONArray?): List<ParkThumb> {
        arr ?: return emptyList()
        val out = ArrayList<ParkThumb>()
        for (i in 0 until arr.length()) {
            val t = arr.opt(i) ?: continue
            if (t is String) {
                if (t.isNotBlank()) out.add(ParkThumb(t, null, null, null, 0.0, 0.0, false))
                continue
            }
            val o = t as? JSONObject ?: continue
            val url = o.optString("url")
            if (url.isBlank()) continue
            val w = (o.opt("width") as? Number)?.toDouble()
            val h = (o.opt("height") as? Number)?.toDouble()
            val ox = (o.opt("offsetX") as? Number)?.toDouble() ?: 0.0
            val oy = (o.opt("offsetY") as? Number)?.toDouble() ?: 0.0
            out.add(ParkThumb(
                url = url,
                index = (o.opt("index") as? Number)?.toInt(),
                width = w,
                height = h,
                offsetX = ox,
                offsetY = oy,
                sprite = w != null && h != null && (ox != 0.0 || oy != 0.0 || o.has("offsetX")),
            ))
        }
        return out
    }

    /** 解析 BrowseMethod.THUMBNAILS 响应（thumbnails + hasNext）。 */
    fun parseThumbnailsPage(content: String): Pair<List<ParkThumb>, Boolean> {
        val obj = runCatching { JSONObject(content) }.getOrNull() ?: return emptyList<ParkThumb>() to false
        return parseThumbArray(obj.optJSONArray("thumbnails") ?: obj.optJSONArray("items")) to obj.optBoolean("hasNext", false)
    }

    fun thumbnailsFromDetail(detail: JSONObject): List<ParkThumb> = parseThumbArray(detail.optJSONArray("thumbnails"))

    /** 旧版 `searchableTitle`：去掉嵌套方括号圈社/译注噪声（最多 4 层），空则回退原标题。 */
    fun searchableTitle(title: String): String {
        val innermost = Regex("[\\[\\(【（{「『〔][^\\[\\(【（{「『〔\\]\\)】）}」』〕]*[\\]\\)】）}」』〕]")
        var s = title
        repeat(4) {
            val next = s.replace(innermost, " ")
            if (next == s) return@repeat
            s = next
        }
        val stripped = s.replace(Regex("\\s+"), " ").trim()
        return stripped.ifEmpty { title.trim() }
    }

    fun tagSubscriptionTarget(tag: ParkTagRef): String = JSONObject()
        .put("keyword", tag.keyword)
        .put("filters", runCatching { JSONObject(tag.filtersJson ?: "{}") }.getOrDefault(JSONObject()))
        .toString()

    fun variantLabel(work: ParkWork): String {
        val obj = runCatching { JSONObject(work.rawJson) }.getOrDefault(JSONObject())
        val editions = obj.optJSONArray("editions")
        val labels = editions?.let { arr -> (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.isNotBlank() } } }.orEmpty()
        return if (labels.isNotEmpty()) labels.joinToString(" · ") else work.title
    }
}

/** 订阅帖子短视频模式：把帖子的 video 媒体展开为可竖滑条目。 */
object SubscriptionExtras {
    fun flattenPostVideos(source: String, posts: List<ParkWork>): List<ParkWork> {
        val out = ArrayList<ParkWork>()
        var videoIndex = 0
        for (post in posts) {
            val obj = runCatching { JSONObject(post.rawJson) }.getOrDefault(JSONObject())
            val media = obj.optJSONArray("media") ?: continue
            for (i in 0 until media.length()) {
                val m = media.optJSONObject(i) ?: continue
                if (!m.optString("type").equals("video", true)) continue
                val url = m.optString("url")
                val episode = m.optString("episodeId")
                val resource = m.optJSONObject("resource")
                if (url.isBlank() && episode.isBlank() && resource == null) continue
                val item = JSONObject()
                    .put("id", post.id)
                    .put("postId", post.id)
                    .put("postVideoMediaIndex", i)
                    .put("postVideoIndex", videoIndex++)
                    .put("mediaKind", "video")
                    .put("title", post.title)
                    .put("cover", m.optString("preview").ifBlank { post.cover })
                    .put("media", JSONArray().put(JSONObject(m.toString())))
                    .put("url", obj.optString("url"))
                out.add(
                    ParkWork(
                        source = source,
                        id = "${post.id}:video:$i",
                        title = post.title,
                        cover = m.optString("preview").ifBlank { post.cover },
                        mediaKind = "video",
                        category = "shortvideo",
                        summary = post.summary,
                        rawJson = item.toString(),
                    ),
                )
            }
        }
        return out
    }

    fun isPreviewOnlyPost(post: ParkWork): Boolean {
        val obj = runCatching { JSONObject(post.rawJson) }.getOrDefault(JSONObject())
        if (obj.optBoolean("previewOnly", false) || obj.optBoolean("locked", false)) return true
        val media = obj.optJSONArray("media") ?: return false
        for (i in 0 until media.length()) {
            if (media.optJSONObject(i)?.optBoolean("previewOnly", false) == true) return true
        }
        return false
    }
}

/** 评论展示纯逻辑：解析正文 parts、徽章、链接/引用/图片，不触碰只读协议。 */
data class CommentDisplayPart(val kind: String, val text: String, val url: String?)

object CommentDisplayLogic {
    fun parseParts(row: JSONObject): List<CommentDisplayPart> {
        val body = row.optJSONArray("body")
        if (body != null && body.length() > 0) {
            val out = ArrayList<CommentDisplayPart>()
            for (i in 0 until body.length()) {
                val p = body.optJSONObject(i) ?: continue
                val type = p.optString("type").ifBlank { "text" }
                out.add(CommentDisplayPart(type, p.optString("text").ifBlank { p.optString("value") }, p.optString("url").takeIf { it.isNotBlank() }))
            }
            return out
        }
        val fallback = row.optString("content").ifBlank { row.optString("text") }
        return if (fallback.isBlank()) emptyList() else listOf(CommentDisplayPart("text", fallback, null))
    }

    fun badges(row: JSONObject): List<String> {
        val arr = row.optJSONArray("badges") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { idx ->
            when (val v = arr.opt(idx)) {
                is String -> v.takeIf { it.isNotBlank() }
                is JSONObject -> v.optString("label").ifBlank { v.optString("text") }.takeIf { it.isNotBlank() }
                else -> null
            }
        }
    }

    fun plainText(parts: List<CommentDisplayPart>): String =
        parts.joinToString(" ") { p ->
            when (p.kind) {
                "image" -> "[图片]"
                "link" -> (p.text.ifBlank { p.url.orEmpty() })
                else -> p.text
            }
        }.trim()

    fun previewImages(parts: List<CommentDisplayPart>): List<String> =
        parts.filter { it.kind == "image" }.mapNotNull { it.url?.takeIf { u -> u.startsWith("http://") || u.startsWith("https://") } }
}

/** 游戏资源结构化链接解析：对应旧 GameResourceLinks（逐条链接、提取码、解压密码、直链标记）。 */
data class GameLinkDetails(
    val urls: List<String>,
    val extractionCodes: List<String>,
    val extractionCode: String,
    val archivePassword: String,
    val direct: Boolean,
) {
    fun codeAt(index: Int): String =
        extractionCodes.getOrNull(index)?.takeIf { it.isNotBlank() } ?: extractionCode

    fun allText(title: String): String = buildString {
        append(title)
        urls.forEachIndexed { i, url ->
            append("\n\n链接 ${i + 1}: $url")
            val code = codeAt(i)
            if (code.isNotBlank()) append("\n提取码: $code")
        }
        if (archivePassword.isNotBlank()) append("\n\n解压密码: $archivePassword")
    }
}

object GameLinkLogic {
    /** 只有直链渠道才允许进入下载队列/导出；非直链与解析不到链接时只能复制或打开。 */
    fun canDownload(details: GameLinkDetails): Boolean = details.direct && details.urls.isNotEmpty()

    fun parse(detailsJson: String): GameLinkDetails {
        val obj = runCatching { JSONObject(detailsJson) }.getOrNull()
            ?: return GameLinkDetails(emptyList(), emptyList(), "", "", false)
        val urlsArr = obj.optJSONArray("urls")
        val urls = if (urlsArr != null) {
            (0 until urlsArr.length()).mapNotNull { urlsArr.optString(it).takeIf { s -> s.isNotBlank() } }
        } else listOfNotNull(obj.optString("url").takeIf { it.isNotBlank() })
        val codesArr = obj.optJSONArray("extractionCodes")
        val codes = if (codesArr != null) {
            (0 until codesArr.length()).map { codesArr.optString(it) }
        } else emptyList()
        return GameLinkDetails(
            urls = urls,
            extractionCodes = codes,
            extractionCode = obj.optString("extractionCode"),
            archivePassword = obj.optString("archivePassword"),
            direct = obj.optBoolean("direct", false),
        )
    }
}

/** 音声拼接播放时间轴（纯逻辑）：把多集时长拼成累计时间轴并支持定位。 */
data class VoiceTimelinePosition(val trackIndex: Int, val trackOffsetMs: Long, val totalPositionMs: Long)

object VoiceTimelineLogic {
    fun offsets(durationsMs: List<Long>): List<Long> {
        val out = ArrayList<Long>(durationsMs.size)
        var acc = 0L
        for (d in durationsMs) {
            out.add(acc)
            acc += d.coerceAtLeast(0L)
        }
        return out
    }

    fun total(durationsMs: List<Long>): Long = durationsMs.sumOf { it.coerceAtLeast(0L) }

    fun position(trackIndex: Int, trackPositionMs: Long, durationsMs: List<Long>): Long {
        val offsets = offsets(durationsMs)
        return (offsets.getOrNull(trackIndex) ?: 0L) + trackPositionMs.coerceAtLeast(0L)
    }

    data class EffectiveTimeline(
        val joinedActive: Boolean,
        val positionMs: Long,
        val durationMs: Long,
        val preparing: Boolean,
    )

    /** 拼接时间轴仅在全部轨道时长已知时启用；否则退回当前轨时间并标记“拼接准备”。 */
    fun effective(
        joined: Boolean,
        durationsMs: List<Long>,
        trackIndex: Int,
        trackPositionMs: Long,
        trackDurationMs: Long,
    ): EffectiveTimeline {
        val allKnown = durationsMs.isNotEmpty() && durationsMs.all { it > 0L }
        return if (joined && allKnown) {
            EffectiveTimeline(
                joinedActive = true,
                positionMs = position(trackIndex.coerceAtLeast(0), trackPositionMs, durationsMs),
                durationMs = total(durationsMs),
                preparing = false,
            )
        } else {
            EffectiveTimeline(
                joinedActive = false,
                positionMs = trackPositionMs.coerceAtLeast(0L),
                durationMs = trackDurationMs.coerceAtLeast(0L),
                preparing = joined,
            )
        }
    }

    fun locate(joinedPositionMs: Long, durationsMs: List<Long>): VoiceTimelinePosition {
        var acc = 0L
        for (i in durationsMs.indices) {
            val d = durationsMs[i].coerceAtLeast(0L)
            if (joinedPositionMs < acc + d || i == durationsMs.lastIndex) {
                return VoiceTimelinePosition(i, (joinedPositionMs - acc).coerceAtLeast(0L), joinedPositionMs.coerceAtLeast(0L))
            }
            acc += d
        }
        return VoiceTimelinePosition(0, 0L, 0L)
    }
}

/** 小说字体/排版映射纯逻辑（旧设置值 → Compose 参数）。 */
object NovelStyleLogic {
    fun fontFamilyName(font: String): String = when (font) {
        "serif" -> "serif"
        "monospace" -> "monospace"
        else -> "sans-serif"
    }

    fun textAlign(justify: Boolean): Int = if (justify) 1 else 0 // 1=justify, 0=start（测试用）

    /** 首行缩进（全角空格）与段间距近似：不改 Markdown/HTML 图片标记和空行。 */
    fun formatParagraphs(text: String, indent: Boolean, paragraphGap: Float): String {
        if (!indent && paragraphGap < 18f) return text
        val lines = text.split('\n')
        val out = ArrayList<String>(lines.size)
        for ((index, raw) in lines.withIndex()) {
            val line = if (raw.isBlank()) raw else {
                val trimmed = raw.trimStart()
                val isImage = trimmed.startsWith("![") || trimmed.startsWith("<img", true)
                if (indent && !isImage) "\u3000\u3000$raw" else raw
            }
            out.add(line)
            val next = lines.getOrNull(index + 1)
            if (paragraphGap >= 18f && raw.isNotBlank() && next != null && next.isNotBlank()) out.add("")
        }
        return out.joinToString("\n")
    }
}

/** 短视频有界播放池窗口纯逻辑：当前项 + 后向预加载 + 最近保留，控制同时存在播放器数。 */
object ShortVideoPoolLogic {
    fun window(currentIndex: Int, itemCount: Int, preloadCount: Int, retainedCount: Int): Set<Int> {
        if (itemCount <= 0) return emptySet()
        val current = currentIndex.coerceIn(0, itemCount - 1)
        val preload = preloadCount.coerceIn(0, 6)
        val retained = retainedCount.coerceIn(0, 5)
        val out = LinkedHashSet<Int>()
        out.add(current)
        for (i in 1..preload) if (current + i < itemCount) out.add(current + i)
        for (i in 1..retained) if (current - i >= 0) out.add(current - i)
        return out
    }
}

/** 酒馆角色卡内嵌世界书提取：返回可保存为 lorebook 的 JSON（entries 数组，带名称）。 */
object TavernRelatedLogic {
    fun extractEmbeddedLorebook(cardJson: String): String? {
        val root = runCatching { JSONObject(cardJson) }.getOrNull() ?: return null
        val fields = root.optJSONObject("data") ?: root
        val book = fields.optJSONObject("character_book") ?: return null
        val rawEntries = book.opt("entries")
        val entries = JSONArray()
        when (rawEntries) {
            is JSONArray -> {
                for (i in 0 until rawEntries.length()) rawEntries.optJSONObject(i)?.let { entries.put(it) }
            }
            is JSONObject -> {
                val keys = rawEntries.keys()
                while (keys.hasNext()) rawEntries.optJSONObject(keys.next())?.let { entries.put(it) }
            }
        }
        if (entries.length() == 0) return null
        return JSONObject(book.toString()).apply {
            put("name", book.optString("name").ifBlank { fields.optString("name").ifBlank { "关联世界书" } })
            put("entries", entries)
        }.toString()
    }

    data class EmbeddedBook(val title: String, val json: String, val entryCount: Int)

    private fun entryCountOf(entries: Any?): Int = when (entries) {
        is JSONArray -> (0 until entries.length()).count { entries.opt(it) is JSONObject }
        is JSONObject -> entries.keys().asSequence().count { entries.opt(it) is JSONObject }
        else -> 0
    }

    fun embeddedBook(cardJson: String): EmbeddedBook? {
        val json = extractEmbeddedLorebook(cardJson) ?: return null
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return null
        val count = entryCountOf(root.opt("entries"))
        if (count == 0) return null
        return EmbeddedBook(root.optString("name").ifBlank { "关联世界书" }, json, count)
    }

    fun cardTitle(cardJson: String, fallback: String): String {
        val root = runCatching { JSONObject(cardJson) }.getOrNull() ?: return fallback
        val fields = root.optJSONObject("data") ?: root
        return fields.optString("name").ifBlank { root.optString("name") }.ifBlank { fallback }
    }

    fun cardGreetings(cardJson: String): List<String> {
        val root = runCatching { JSONObject(cardJson) }.getOrNull() ?: return emptyList()
        val fields = root.optJSONObject("data") ?: root
        val out = ArrayList<String>()
        fields.optString("first_mes").takeIf { it.isNotBlank() }?.let(out::add)
        fields.optJSONArray("alternate_greetings")?.let { arr ->
            for (i in 0 until arr.length()) arr.optString(i).takeIf { it.isNotBlank() }?.let(out::add)
        }
        return out
    }

    fun lorebookEntryCount(contentJson: String, kind: String): Int {
        val root = runCatching { JSONObject(contentJson) }.getOrNull() ?: return 0
        val container = if (kind == "character") root.optJSONObject("data")?.optJSONObject("character_book") ?: root.optJSONObject("character_book") else root
        return entryCountOf(container?.opt("entries"))
    }

    fun buildSummarySource(doc: JSONObject): String {
        val memory = doc.optString("memory")
        val messages = doc.optJSONArray("messages")
        val lines = ArrayList<String>()
        if (memory.isNotBlank()) lines.add(memory)
        if (messages != null) {
            for (i in 0 until messages.length()) {
                val m = messages.optJSONObject(i) ?: continue
                val name = m.optString("name").ifBlank { m.optString("role") }
                val content = m.optString("content")
                if (content.isNotBlank()) lines.add("$name: $content")
            }
        }
        return lines.joinToString("\n")
    }
}

/** 站点测速结果（对齐旧 source_display_order.dart 的状态/耗时排序，不持久化）。 */
data class ParkProbeResult(val state: String, val elapsedMs: Long?, val label: String)

object ParkProbeLogic {
    fun sortWithinGroups(
        keys: List<String>,
        groupOf: (String) -> String?,
        results: Map<String, ParkProbeResult>,
    ): List<String> {
        val groups = LinkedHashMap<String, MutableList<String>>()
        val ungrouped = ArrayList<String>()
        for (key in keys) {
            val group = groupOf(key)
            if (group == null) ungrouped.add(key) else groups.getOrPut(group) { ArrayList() }.add(key)
        }
        fun priority(r: ParkProbeResult?): Int = when (r?.state) {
            "available" -> 0
            "login", "verification", "unsupported" -> 1
            null -> 1
            else -> 2
        }
        fun sorted(list: List<String>): List<String> = list.sortedWith(
            compareBy<String>({ priority(results[it]) }, { results[it]?.elapsedMs ?: Long.MAX_VALUE }, { keys.indexOf(it) }),
        )
        val out = ArrayList<String>(keys.size)
        for (list in groups.values) out.addAll(sorted(list))
        out.addAll(ungrouped)
        return out
    }
}


/** 列表拖拽/上移下移纯逻辑（插件管理分类顺序等）。 */
object ParkOrderLogic {
    fun move(items: List<String>, from: Int, to: Int): List<String> {
        if (from !in items.indices) return items
        val target = to.coerceIn(0, items.lastIndex)
        if (target == from) return items
        val out = items.toMutableList()
        val item = out.removeAt(from)
        out.add(target, item)
        return out
    }

    fun shift(items: List<String>, index: Int, delta: Int): List<String> =
        if (index !in items.indices) items else move(items, index, index + delta)
}


/** 作者播单屏蔽过滤（对应旧 AuthorPlaylist.visible()：屏蔽作者整单隐藏、屏蔽作品从队列剔除）。 */
object AuthorPlaylistVisibleLogic {
    fun visible(settings: JSONObject, data: AuthorPlaylistData): AuthorPlaylistData? {
        val blockedAuthors = settings.optJSONObject("blockedAuthors")
        if (blockedAuthors != null) {
            val key = "${data.source}:${data.author.lowercase()}"
            if (blockedAuthors.has(key) || blockedAuthors.has("$data.source:${data.author}")) return null
        }
        val kept = data.items.filterNot { ParkBlocklist.isBlocked(settings, it) }
        if (kept.isEmpty()) return null
        if (kept.size == data.items.size) return data
        val current = data.items.getOrNull(data.currentIndex.coerceIn(0, (data.items.lastIndex).coerceAtLeast(0)))
        val newIndex = current?.let { c -> kept.indexOfFirst { it.id == c.id } }?.takeIf { it >= 0 } ?: 0
        return data.copy(items = kept, currentIndex = newIndex)
    }
}

package com.holyvideo.app.catalog

import com.holyvideo.app.business.HostBusinessNative
import com.holyvideo.app.business.HostBusinessResult
import com.holyvideo.app.business.expectJsonArray
import com.holyvideo.app.business.expectStringList
import com.holyvideo.app.business.expectStringValue
import com.holyvideo.app.business.invalidShape
import com.holyvideo.app.business.postJson
import com.holyvideo.app.business.strictMap
import com.holyvideo.app.business.toParsedFile
import com.holyvideo.app.pikpak.PikPakPlayback
import com.holyvideo.app.pikpak.PikPakRef
import com.holyvideo.app.telegram.TelegramRef
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import com.holyvideo.app.business.HostBusinessCaller

object CatalogParsers {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val markdownLink = Regex("""\[([^]]*)]\(([^)\s]+)\)""")
    private val bareUrl = Regex("""https?://[^\s<>)\]]+""", RegexOption.IGNORE_CASE)
    private val statusPattern = Regex(
        """(?i)https?://(?:www\.)?(?:mobile\.)?(?:x|twitter|fxtwitter|vxtwitter)\.com/(?:i/(?:web/)?)?status/(\d+)|""" +
            """(?i)https?://(?:www\.)?(?:mobile\.)?(?:x|twitter|fxtwitter|vxtwitter)\.com/([^/\s?#)]+)/status/(\d+)""",
    )

    fun parseFile(fileName: String, text: String, caller: HostBusinessCaller = HostBusinessNative): ParsedFile {
        when (val result = caller.call("catalog.parseFile", buildJsonObject {
            put("fileName", fileName)
            put("text", text)
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("catalog.parse") { toParsedFile(it) }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return parseFileLegacy(fileName, text)
    }

    internal fun parseFileLegacy(fileName: String, text: String): ParsedFile {
        val body = text.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n')
        val trimmed = body.trim()
        val ext = fileName.substringAfterLast('.', "").lowercase()
        return try {
            when {
                ext == "json" || trimmed.startsWith("{") || trimmed.startsWith("[") ->
                    parseJsonLegacy(fileName, trimmed)
                ext == "csv" || looksLikeCsv(trimmed) ->
                    parseCsvLegacy(fileName, body)
                else ->
                    parseMarkdownLegacy(fileName, body)
            }
        } catch (error: Exception) {
            ParsedFile(
                suggestedName = suggestNameLegacy(fileName, emptyList(), ""),
                format = ext.ifBlank { "unknown" },
                posts = emptyList(),
                warnings = listOf("无法解析：${error.message ?: error.javaClass.simpleName}"),
            )
        }
    }

    fun parseJson(fileName: String, text: String, caller: HostBusinessCaller = HostBusinessNative): ParsedFile {
        when (val result = caller.call("catalog.parseJson", buildJsonObject {
            put("fileName", fileName)
            put("text", text)
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("catalog.parse") { toParsedFile(it) }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return parseJsonLegacy(fileName, text)
    }

    internal fun parseJsonLegacy(fileName: String, text: String): ParsedFile {
        val warnings = mutableListOf<String>()
        val root = json.parseToJsonElement(text)
        val postsElement: JsonArray = when (root) {
            is JsonArray -> root
            is JsonObject -> {
                root.array("posts")
                    ?: root.array("items")
                    ?: root.array("data")
                    ?: JsonArray(emptyList())
            }
            else -> JsonArray(emptyList())
        }
        if (postsElement.isEmpty()) {
            warnings += "JSON 里没有 posts。"
        }
        val metaName = (root as? JsonObject)?.obj("meta")?.let { meta ->
            meta.string("name")
                ?: meta.string("title")
                ?: meta.string("label")
                ?: ""
        }.orEmpty()
        val posts = mutableListOf<PostRecord>()
        postsElement.forEachIndexed { index, element ->
            val obj = element as? JsonObject
            if (obj == null) {
                warnings += "第 ${index + 1} 条不是对象，已跳过。"
                return@forEachIndexed
            }
            val url = obj.string("url", "post_url", "link").orEmpty()
            val status = parseStatusLegacy(url)
            val postId = obj.string("id", "post_id", "status_id").orEmpty().ifBlank { status?.second.orEmpty() }
            if (postId.isBlank()) {
                warnings += "第 ${index + 1} 条没有帖子 id，已跳过。"
                return@forEachIndexed
            }
            val account = obj.string("account", "screen_name", "user", "username").orEmpty()
                .ifBlank { status?.first.orEmpty() }
                .cleanAccount()
            val caption = obj.string("caption", "text", "title", "full_text").orEmpty().cleanCaption()
            val created = obj.string("created_at_shanghai", "created_at", "time").orEmpty()
            val sensitive = obj.bool("possibly_sensitive", "sensitive")
            val videos = (obj.array("videos") ?: obj.array("media") ?: JsonArray(emptyList()))
                .mapIndexedNotNull { videoIndex, videoElement ->
                    val video = videoElement as? JsonObject ?: return@mapIndexedNotNull null
                    val mp4 = video.string("best_mp4_url", "mp4_url", "url").orEmpty()
                    val durationLabel = video.string("duration").orEmpty()
                    val durationMs = video.long("duration_ms", "durationMs").takeIf { it > 0 }
                        ?: durationLabelToMillis(durationLabel)
                    val width = video.long("width").toInt().coerceAtLeast(0)
                    val height = video.long("height").toInt().coerceAtLeast(0)
                    val bitRate = video.long("best_mp4_bit_rate", "bitrate", "bit_rate").toInt().coerceAtLeast(0)
                    val telegram = telegramRef(video.obj("telegram"))
                    val pikpak = video.obj("pikpak")
                    val declared = video.string("media_type", "type").orEmpty()
                    val telegramItem = telegram != null || declared.equals("telegram", true)
                    val pikpakItem = !telegramItem && (pikpak != null || declared.equals("pikpak", true))
                    val rawVariants = if (pikpakItem) {
                        readPikPakVariants(video, pikpak)
                    } else {
                        video.variantArrays().flatMap { array ->
                            array.mapNotNull { element -> (element as? JsonObject)?.let(::readVariant) }
                        }
                    }
                    val variants = SourceVariants.normalizeLegacy(rawVariants, if (pikpakItem) "" else mp4, width, height, bitRate)
                    val playback = if (telegramItem || pikpakItem) {
                        ""
                    } else if (mp4.startsWith("http://") || mp4.startsWith("https://")) {
                        mp4
                    } else {
                        variants.firstOrNull()?.url.orEmpty()
                    }
                    val mediaKey = video.string("media_key", "key").orEmpty().ifBlank {
                        when {
                            telegram != null -> TelegramRef.mediaKey(telegram.first, telegram.second)
                            pikpakItem -> pikpakMediaKey(pikpak)
                            else -> ""
                        }
                    }
                    VideoAsset(
                        mediaKey = mediaKey,
                        mediaType = when {
                            telegramItem -> "telegram"
                            pikpakItem -> "pikpak"
                            else -> declared.ifBlank { "video" }
                        },
                        durationMs = durationMs,
                        durationLabel = durationLabel.ifBlank { formatClock(durationMs) }.takeIf { durationMs > 0 || durationLabel.isNotBlank() }.orEmpty(),
                        width = width,
                        height = height,
                        previewImageUrl = video.string("preview_image_url", "preview", "poster", "thumb").orEmpty(),
                        mp4Url = playback,
                        bitRate = bitRate,
                        account = account,
                        postUrl = canonicalPostUrlLegacy(account, postId, url),
                        caption = caption,
                        createdAtShanghai = created,
                        possiblySensitive = sensitive,
                        variants = variants,
                    ).takeUnless { videoIndex < 0 }
                }
            posts += PostRecord(
                account = account,
                postId = postId,
                postUrl = canonicalPostUrlLegacy(account, postId, url),
                caption = caption,
                createdAtShanghai = created,
                possiblySensitive = sensitive,
                videos = videos,
            )
        }
        return ParsedFile(
            suggestedName = suggestNameLegacy(fileName, posts, metaName),
            format = "json",
            posts = posts,
            warnings = warnings,
        )
    }

    fun parseMarkdown(fileName: String, text: String, caller: HostBusinessCaller = HostBusinessNative): ParsedFile {
        when (val result = caller.call("catalog.parseMarkdown", buildJsonObject {
            put("fileName", fileName)
            put("text", text)
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("catalog.parse") { toParsedFile(it) }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return parseMarkdownLegacy(fileName, text)
    }

    internal fun parseMarkdownLegacy(fileName: String, text: String): ParsedFile {
        val warnings = mutableListOf<String>()
        val posts = mutableListOf<PostRecord>()
        val lines = text.lines()
        var index = 0
        var tables = 0
        while (index < lines.size) {
            val cells = splitMarkdownRow(lines[index])
            val roles = cells.map { columnRole(it) }
            val header = roles.any { it == "account" } && roles.any { it == "post" || it == "title" || it == "url" }
            if (!header) {
                index++
                continue
            }
            tables++
            index++
            if (index < lines.size && isSeparator(splitMarkdownRow(lines[index]))) {
                index++
            }
            while (index < lines.size) {
                val row = splitMarkdownRow(lines[index])
                if (row.isEmpty()) break
                if (isSeparator(row)) {
                    index++
                    continue
                }
                val record = rowToPost(row, roles, warnings, posts.size + 1)
                if (record != null) posts += record
                index++
            }
        }
        if (tables == 0) warnings += "没有找到目录表格。"
        return ParsedFile(
            suggestedName = suggestNameLegacy(fileName, posts, ""),
            format = "markdown",
            posts = posts,
            warnings = warnings,
        )
    }

    fun parseCsv(fileName: String, text: String, caller: HostBusinessCaller = HostBusinessNative): ParsedFile {
        when (val result = caller.call("catalog.parseCsv", buildJsonObject {
            put("fileName", fileName)
            put("text", text)
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("catalog.parse") { toParsedFile(it) }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return parseCsvLegacy(fileName, text)
    }

    internal fun parseCsvLegacy(fileName: String, text: String): ParsedFile {
        val warnings = mutableListOf<String>()
        val rows = parseCsvRowsLegacy(text)
        if (rows.isEmpty()) {
            return ParsedFile(suggestNameLegacy(fileName, emptyList(), ""), "csv", emptyList(), listOf("CSV 是空的。"))
        }
        val roles = rows.first().map { columnRole(it) }
        if (roles.none { it == "account" } || roles.none { it == "post" || it == "title" || it == "url" }) {
            warnings += "CSV 表头里没有账号和帖子链接列。"
        }
        val posts = mutableListOf<PostRecord>()
        rows.drop(1).forEachIndexed { index, row ->
            if (row.all { it.isBlank() }) return@forEachIndexed
            val record = rowToPost(row, roles, warnings, index + 2)
            if (record != null) posts += record
        }
        return ParsedFile(
            suggestedName = suggestNameLegacy(fileName, posts, ""),
            format = "csv",
            posts = posts,
            warnings = warnings,
        )
    }

    fun suggestName(fileName: String, posts: List<PostRecord>, metaName: String, caller: HostBusinessCaller = HostBusinessNative): String {
        when (val result = caller.call("catalog.suggestName", buildJsonObject {
            put("fileName", fileName)
            put("posts", buildJsonArray { posts.forEach { add(postJson(it)) } })
            put("metaName", metaName)
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("catalog.string") { expectStringValue(it, "catalog.string") }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return suggestNameLegacy(fileName, posts, metaName)
    }

    internal fun suggestNameLegacy(fileName: String, posts: List<PostRecord>, metaName: String): String {
        val meta = metaName.trim()
        val grouped = groupNameLegacy(posts)
        val base = fileName.substringBeforeLast('.').ifBlank { fileName }.trim()
        if (
            base.equals("videos", true) ||
            base.equals("video", true) ||
            base.equals("naimi", true) ||
            base.equals("fxhmrw", true) ||
            base.startsWith("attached-")
        ) {
            return grouped.ifBlank { meta.ifBlank { base } }
        }
        if (meta.isNotBlank() && !meta.equals(base, true) && grouped.isBlank()) return meta
        return base.ifBlank { grouped.ifBlank { "未命名目录" } }
    }

    fun groupName(posts: List<PostRecord>, caller: HostBusinessCaller = HostBusinessNative): String {
        when (val result = caller.call("catalog.groupName", buildJsonObject {
            put("posts", buildJsonArray { posts.forEach { add(postJson(it)) } })
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("catalog.string") { expectStringValue(it, "catalog.string") }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return groupNameLegacy(posts)
    }

    internal fun groupNameLegacy(posts: List<PostRecord>): String {
        val accounts = posts.map { it.account.lowercase() }.filter { it.isNotBlank() }.toSet()
        if (accounts.isEmpty()) return ""
        return when {
            accounts.all { it.startsWith("anaimiya") || it.contains("奶咪") || it == "naimi" } -> "奶咪"
            accounts.all { it == "fxhmrw" } -> "FXHMRW"
            else -> ""
        }
    }

    fun canonicalPostUrl(account: String, postId: String, raw: String, caller: HostBusinessCaller = HostBusinessNative): String {
        when (val result = caller.call("catalog.canonicalPostUrl", buildJsonObject {
            put("account", account)
            put("postId", postId)
            put("raw", raw)
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("catalog.string") { expectStringValue(it, "catalog.string") }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return canonicalPostUrlLegacy(account, postId, raw)
    }

    internal fun canonicalPostUrlLegacy(account: String, postId: String, raw: String): String {
        val status = parseStatusLegacy(raw)
        val id = status?.second?.takeIf { it.isNotBlank() }
            ?: postId.takeIf { it.isNotBlank() && it.all(Char::isDigit) }
        if (id.isNullOrBlank()) return raw.trim()
        val user = account.cleanAccount().ifBlank { status?.first.orEmpty() }
        return if (user.isBlank()) {
            "https://x.com/i/status/$id"
        } else {
            "https://x.com/$user/status/$id"
        }
    }

    fun parseStatus(raw: String, caller: HostBusinessCaller = HostBusinessNative): Pair<String, String>? {
        when (val result = caller.call("catalog.parseStatus", buildJsonObject { put("raw", raw) })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("catalog.parseStatus") { data ->
                    when (data) {
                        is JsonNull -> null
                        is JsonArray -> {
                            if (data.size != 2) invalidShape("catalog.parseStatus 应为两项数组")
                            expectStringValue(data[0], "catalog.parseStatus[0]") to
                                expectStringValue(data[1], "catalog.parseStatus[1]")
                        }
                        else -> invalidShape("catalog.parseStatus 形状")
                    }
                }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return parseStatusLegacy(raw)
    }

    internal fun parseStatusLegacy(raw: String): Pair<String, String>? {
        if (raw.isBlank()) return null
        val match = statusPattern.find(raw) ?: return null
        val shortId = match.groupValues[1]
        if (shortId.isNotBlank()) return "" to shortId
        val user = match.groupValues[2]
        val id = match.groupValues[3]
        if (id.isBlank()) return null
        return user to id
    }

    private fun rowToPost(
        row: List<String>,
        roles: List<String?>,
        warnings: MutableList<String>,
        lineNo: Int,
    ): PostRecord? {
        fun values(role: String): List<String> =
            row.mapIndexedNotNull { index, cell ->
                if (roles.getOrNull(index) == role) cell else null
            }
        val account = values("account").firstOrNull().orEmpty().cleanAccount()
        val time = values("time").firstOrNull().orEmpty().trim()
        val duration = values("duration").firstOrNull().orEmpty().trim()
        val titleCell = values("title").joinToString(" ").trim()
        val postCell = values("post").joinToString(" ").trim()
        val urlCell = values("url").joinToString(" ").trim()
        val fromPost = extractLink(postCell.ifBlank { titleCell })
        val fromUrl = extractLink(urlCell)
        val rawUrl = fromUrl.second.ifBlank { fromPost.second }
        val status = parseStatusLegacy(rawUrl)
        if (status == null) {
            if (row.any { it.isNotBlank() }) {
                warnings += "第 $lineNo 行没有 x.com / twitter.com 帖子链接，已跳过。"
            }
            return null
        }
        val (urlUser, postId) = status
        val caption = listOf(fromUrl.first, titleCell.withoutLink(), fromPost.first)
            .firstOrNull { it.isNotBlank() }
            .orEmpty()
            .cleanCaption()
        return PostRecord(
            account = account.ifBlank { urlUser.cleanAccount() },
            postId = postId,
            postUrl = canonicalPostUrlLegacy(account.ifBlank { urlUser }, postId, rawUrl),
            caption = caption,
            createdAtShanghai = time,
            durationLabel = duration,
            videos = emptyList(),
        )
    }

    private fun extractLink(cell: String): Pair<String, String> {
        val cleaned = cell.replace("<br>", " ", ignoreCase = true).trim()
        val markdown = markdownLink.find(cleaned)
        if (markdown != null) {
            return markdown.groupValues[1].cleanCaption() to markdown.groupValues[2].trim()
        }
        val url = bareUrl.find(cleaned)?.value?.trimEnd('.', ',', '，', '。', ')') ?: ""
        val caption = if (url.isBlank()) cleaned else cleaned.replace(url, " ")
        return caption.cleanCaption() to url
    }

    private fun String.withoutLink(): String = extractLink(this).first

    private fun looksLikeCsv(text: String): Boolean {
        val first = text.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty()
        return first.contains(",") && !first.trimStart().startsWith("|") &&
            (first.contains("账号") || first.contains("原帖") || first.contains("标题"))
    }

    private fun columnRole(header: String): String? {
        val text = header.cleanHeader()
        return when {
            text.contains("账号") || text == "account" || text == "user" || text.contains("作者") -> "account"
            text.contains("时间") || text.contains("created") -> "time"
            text.contains("时长") || text == "duration" -> "duration"
            text.contains("原帖") || text == "url" || text == "link" || (text.contains("链接") && !text.contains("标题")) -> "url"
            text.contains("标题") || text.contains("caption") || text.contains("文案") || text.contains("内容") -> "title"
            text.contains("帖子") || text == "post" -> "post"
            else -> null
        }
    }

    private fun splitMarkdownRow(line: String): List<String> {
        val trimmed = line.trim()
        if (!trimmed.startsWith("|")) return emptyList()
        val body = trimmed.removePrefix("|").removeSuffix("|")
        return splitPipes(body).map { decodeEntities(it).trim() }
    }

    private fun splitPipes(body: String): List<String> {
        val cells = mutableListOf<String>()
        val current = StringBuilder()
        var escaped = false
        for (char in body) {
            when {
                escaped -> {
                    current.append(char)
                    escaped = false
                }
                char == '\\' -> escaped = true
                char == '|' -> {
                    cells += current.toString()
                    current.clear()
                }
                else -> current.append(char)
            }
        }
        cells += current.toString()
        return cells
    }

    private fun isSeparator(cells: List<String>): Boolean {
        if (cells.isEmpty()) return false
        return cells.all { cell ->
            val text = cell.trim()
            text.isEmpty() || text.matches(Regex(""":?-+:?"""))
        }
    }

    fun parseCsvRows(text: String, caller: HostBusinessCaller = HostBusinessNative): List<List<String>> {
        when (val result = caller.call("catalog.parseCsvRows", buildJsonObject { put("text", text) })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("catalog.parseCsvRows") { data ->
                    expectJsonArray(data, "catalog.parseCsvRows").mapIndexed { rowIndex, row ->
                        expectStringList(row, "catalog.parseCsvRows[$rowIndex]")
                    }
                }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return parseCsvRowsLegacy(text)
    }

    internal fun parseCsvRowsLegacy(text: String): List<List<String>> {
        val source = text.removePrefix("\uFEFF")
        val rows = mutableListOf<List<String>>()
        val row = mutableListOf<String>()
        val cell = StringBuilder()
        var quoted = false
        var index = 0
        while (index < source.length) {
            val char = source[index]
            if (quoted) {
                if (char == '"') {
                    if (index + 1 < source.length && source[index + 1] == '"') {
                        cell.append('"')
                        index += 2
                        continue
                    }
                    quoted = false
                } else {
                    cell.append(char)
                }
            } else {
                when (char) {
                    '"' -> quoted = true
                    ',' -> {
                        row += cell.toString()
                        cell.clear()
                    }
                    '\n' -> {
                        row += cell.toString()
                        cell.clear()
                        rows += row.toList()
                        row.clear()
                    }
                    '\r' -> Unit
                    else -> cell.append(char)
                }
            }
            index++
        }
        if (cell.isNotEmpty() || row.isNotEmpty()) {
            row += cell.toString()
            rows += row.toList()
        }
        return rows.filterNot { it.all { cellText -> cellText.isBlank() } }
    }

    private fun JsonObject.variantArrays(): List<JsonArray> = listOfNotNull(
        array("variants"),
        array("mp4_variants"),
        array("sources"),
        obj("video_info")?.array("variants"),
    )

    private fun pikpakMediaKey(pikpak: JsonObject?): String {
        val gcid = pikpak?.string("gcid", "hash").orEmpty()
        val fileId = pikpak?.string("file_id", "fileId").orEmpty()
        if (gcid.isBlank() || fileId.isBlank()) return ""
        val media = pikpak?.string("media_id", "mediaId").orEmpty()
        val folder = pikpak?.string("folder_id", "folderId").orEmpty()
        return PikPakRef(gcid, fileId, media.ifBlank { null }, folder).mediaKey()
    }

    private fun readPikPakVariants(video: JsonObject, pikpak: JsonObject?): List<SourceVariant> {
        val ref = PikPakRef.parse(video.string("media_key", "key").orEmpty())
            ?: PikPakRef.parse(pikpakMediaKey(pikpak))
            ?: return emptyList()
        val rows = video.array("variants") ?: JsonArray(emptyList())
        val built = rows.mapNotNull { element ->
            val row = element as? JsonObject ?: return@mapNotNull null
            val media = row.string("media_id", "mediaId").orEmpty()
            val original = row.bool("original") || media.isBlank() && row.string("label", "name").orEmpty() == "原文件"
            val label = row.string("label", "name", "quality_label").orEmpty().ifBlank {
                if (original) "原文件" else ""
            }
            SourceVariant(
                url = PikPakPlayback.streamUrl(ref.gcid, ref.fileId, media.ifBlank { null }),
                width = row.long("width").toInt().coerceAtLeast(0),
                height = row.long("height").toInt().coerceAtLeast(0),
                bitRate = row.long("bit_rate", "bitrate", "bitRate").toInt().coerceAtLeast(0),
                contentType = if (original) "video/mp4" else "video/mp2t",
                label = SourceVariants.cleanLabelLegacy(label).ifBlank { label.take(24) },
            )
        }
        if (built.isNotEmpty()) return built
        return listOf(
            SourceVariant(
                url = PikPakPlayback.streamUrl(ref.gcid, ref.fileId, ref.mediaId),
                width = video.long("width").toInt().coerceAtLeast(0),
                height = video.long("height").toInt().coerceAtLeast(0),
                label = "原文件",
            ),
        )
    }

    private fun readVariant(video: JsonObject): SourceVariant? {
        val url = video.string("url", "mp4_url", "src", "playback_url").orEmpty()
        if (url.isBlank()) return null
        var width = video.long("width").toInt().coerceAtLeast(0)
        var height = video.long("height").toInt().coerceAtLeast(0)
        if (width == 0 || height == 0) {
            val resolution = video.string("resolution", "size", "dimensions").orEmpty()
            val match = Regex("""(\d{2,5})\s*[xX×]\s*(\d{2,5})""").find(resolution)
            if (match != null) {
                if (width == 0) width = match.groupValues[1].toIntOrNull() ?: 0
                if (height == 0) height = match.groupValues[2].toIntOrNull() ?: 0
            }
        }
        val rawType = video.string("content_type", "contentType", "mime_type", "mime").orEmpty()
        return SourceVariant(
            url = url,
            width = width,
            height = height,
            bitRate = video.long("bit_rate", "bitrate", "bitRate").toInt().coerceAtLeast(0),
            contentType = rawType.takeIf { '/' in it }.orEmpty(),
            label = SourceVariants.cleanLabelLegacy(video.string("label", "name", "quality_label").orEmpty()),
        )
    }

    private fun String.cleanHeader(): String =
        trim().trim('*', ' ').replace(" ", "").replace("\u3000", "").lowercase()

    private fun String.cleanAccount(): String = trim().removePrefix("@").trim()

    private fun String.cleanCaption(): String =
        decodeEntities(this)
            .replace(Regex("""\s+"""), " ")
            .trim()

    private fun decodeEntities(value: String): String =
        value.replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&nbsp;", " ")

    private fun JsonObject.string(vararg keys: String): String? {
        for (key in keys) {
            val value = this[key] ?: continue
            val text = value.asText()
            if (text.isNotBlank()) return text
        }
        return null
    }

    private fun JsonObject.bool(vararg keys: String): Boolean {
        for (key in keys) {
            val value = this[key] as? JsonPrimitive ?: continue
            value.booleanOrNull?.let { return it }
            if (value.contentOrNull == "1" || value.contentOrNull.equals("true", true)) return true
        }
        return false
    }

    private fun JsonObject.long(vararg keys: String): Long {
        for (key in keys) {
            val value = this[key] as? JsonPrimitive ?: continue
            value.longOrNull?.let { return it }
            value.contentOrNull?.toLongOrNull()?.let { return it }
            value.contentOrNull?.toDoubleOrNull()?.let { return it.toLong() }
        }
        return 0L
    }

    private fun JsonObject.array(key: String): JsonArray? = this[key] as? JsonArray

    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject

    private fun telegramRef(node: JsonObject?): Pair<Long, Long>? {
        if (node == null) return null
        val chat = node.long("chat_id", "chatId")
        val message = node.long("message_id", "messageId")
        if (message <= 0L) return null
        return chat to message
    }

    private fun JsonElement.asText(): String = when (this) {
        is JsonNull -> ""
        is JsonPrimitive -> contentOrNull.orEmpty()
        is JsonObject -> ""
        is JsonArray -> ""
    }
}

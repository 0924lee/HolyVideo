package com.holyvideo.app.catalog

import com.holyvideo.app.youtube.YoutubeLinks
import com.holyvideo.app.youtube.YoutubeTarget
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

enum class SourceKind {
    X,
    Youtube,
    Unsupported,
    NeedsConfig,
}

data class ResolvedSource(
    val kind: SourceKind,
    val handles: List<String>,
    val message: String,
) {
    val platform: String
        get() = when (kind) {
            SourceKind.X -> "x"
            SourceKind.Youtube -> "youtube"
            SourceKind.Unsupported -> "unsupported"
            SourceKind.NeedsConfig -> ""
        }
}

data class SourceDocument(
    val rawText: String = "",
    val posts: List<PostRecord> = emptyList(),
    val displayTitle: String = "",
    val catalogName: String = "",
    val storedPlatform: String = "",
    val storedAccounts: String = "",
)

/**
 * Source accounts come from stored configuration, meta.account, or x.com status URLs.
 * [SourceDocument.displayTitle] and [SourceDocument.catalogName] are never candidates.
 */
object CatalogSource {
    private val json = Json { ignoreUnknownKeys = true }
    private val handlePattern = Regex("[A-Za-z0-9_]{1,15}")
    private val urlPattern = Regex("""https?://[^\s"'<>\\]+""", RegexOption.IGNORE_CASE)
    private val xPost = Regex(
        """(?i)https?://(?:www\.)?(?:mobile\.)?(?:x|twitter|fxtwitter|vxtwitter)\.com/([A-Za-z0-9_]{1,15})/status/\d+""",
    )

    fun resolve(document: SourceDocument, preferStored: Boolean): ResolvedSource {
        val stored = storedSource(document.storedPlatform, document.storedAccounts)
        if (preferStored && stored != null) return stored
        val inferred = infer(document)
        if (!preferStored && inferred.kind != SourceKind.NeedsConfig) return inferred
        if (stored != null && stored.kind == SourceKind.X) return stored
        if (preferStored && document.storedPlatform == "unsupported") {
            return unsupported(document.rawText)
        }
        return inferred
    }

    fun configure(raw: String): ResolvedSource {
        val handles = splitHandles(raw)
        if (handles.isEmpty()) {
            throw IllegalArgumentException("用户名不符合 X 账号格式。显示名不会被当成用户名。")
        }
        if (handles.size > 8) throw IllegalArgumentException("一次最多填写 8 个 X 用户名。")
        return ResolvedSource(SourceKind.X, handles, "")
    }

    fun label(platform: String, handles: List<String>): String = when {
        platform == "unsupported" -> "不是 X 目录，无法更新"
        platform == "youtube" -> "来源 YouTube"
        platform == "x" && handles.isNotEmpty() -> {
            val shown = handles.take(3).joinToString(" ") { "@$it" }
            val extra = if (handles.size > 3) " 等${handles.size}个" else ""
            "来源 $shown$extra"
        }
        else -> "未识别来源"
    }

    fun encodeAccounts(handles: List<String>): String = handles.map { it.trim() }
        .filter { value ->
            value.startsWith("http://") || value.startsWith("https://") ||
                value.removePrefix("@").matches(handlePattern)
        }
        .distinct()
        .joinToString("\n")

    fun decodeAccounts(raw: String): List<String> =
        raw.split('\n', ',', ' ', '，').map { it.trim().removePrefix("@") }.filter { it.matches(handlePattern) }
            .distinctBy { it.lowercase() }

    private fun storedSource(platform: String, accounts: String): ResolvedSource? {
        if (platform == "youtube") {
            val url = accounts.lineSequence().map { it.trim() }.firstOrNull { it.startsWith("http") }.orEmpty()
            return if (url.isBlank()) {
                ResolvedSource(SourceKind.Youtube, emptyList(), "这份 YouTube 目录没有保存来源地址，不能更新。")
            } else {
                ResolvedSource(SourceKind.Youtube, listOf(url), "")
            }
        }
        val handles = decodeAccounts(accounts)
        if (platform == "x" && handles.isNotEmpty()) {
            return ResolvedSource(SourceKind.X, handles, "")
        }
        return null
    }

    private fun infer(document: SourceDocument): ResolvedSource {
        youtubeCatalog(document)?.let { return it }
        val urls = linkedSetOf<String>()
        urlPattern.findAll(document.rawText).forEach { urls += it.value.trimEnd('.', ',', ';') }
        document.posts.forEach { post ->
            if (post.postUrl.isNotBlank()) urls += post.postUrl
            post.videos.forEach { video ->
                if (video.mp4Url.isNotBlank()) urls += video.mp4Url
                if (video.previewImageUrl.isNotBlank()) urls += video.previewImageUrl
            }
        }
        var otherPage = false
        var otherMedia = false
        var xMedia = false
        val handles = linkedMapOf<String, String>()
        fun add(handle: String) {
            val cleaned = handle.trim().removePrefix("@")
            if (!cleaned.matches(handlePattern)) return
            handles.putIfAbsent(cleaned.lowercase(), cleaned)
        }
        for (url in urls) {
            when (classify(url)) {
                UrlKind.OtherPage -> otherPage = true
                UrlKind.OtherMedia -> otherMedia = true
                UrlKind.XMedia -> xMedia = true
                UrlKind.XPost -> xPost.find(url)?.groupValues?.getOrNull(1)?.let(::add)
                UrlKind.Neutral -> Unit
            }
        }
        val sample = urls.joinToString(" ")
        if (otherMedia && !xMedia) return unsupported(sample)
        if ((otherMedia || otherPage) && !xMedia && handles.isEmpty()) return unsupported(sample)
        if (otherMedia || otherPage) {
            return ResolvedSource(
                SourceKind.NeedsConfig,
                emptyList(),
                "这份目录里既有 X 又有其它网站的地址，不能猜账号。显示名不会被当成用户名。",
            )
        }
        metaHandles(document.rawText).forEach(::add)
        if (handles.isEmpty()) {
            document.posts.map { it.account }.forEach(::add)
        }
        if (handles.isEmpty()) {
            return ResolvedSource(
                SourceKind.NeedsConfig,
                emptyList(),
                "看不出这份目录对应哪个 X 账号。显示名不会被当成用户名。如果它来自 X，请填写用户名。",
            )
        }
        return ResolvedSource(SourceKind.X, handles.values.toList(), "")
    }

    private fun youtubeCatalog(document: SourceDocument): ResolvedSource? {
        val meta = metaObject(document.rawText)
        val source = (meta?.get("source") as? JsonPrimitive)?.contentOrNull.orEmpty()
        val account = (meta?.get("account") as? JsonPrimitive)?.contentOrNull.orEmpty()
        if (source == "youtube") {
            val url = account.takeIf { it.startsWith("http") }
                ?: document.posts.firstNotNullOfOrNull { YoutubeLinks.canonicalWatch(it.postUrl) }
                ?: ""
            return if (url.isBlank()) {
                ResolvedSource(SourceKind.Youtube, emptyList(), "这份 YouTube 目录没有保存来源地址，不能更新。")
            } else {
                ResolvedSource(SourceKind.Youtube, listOf(url), "")
            }
        }
        val pages = document.posts.map { it.postUrl }.filter { it.startsWith("http") }
        if (pages.isEmpty() || pages.any { YoutubeLinks.parse(it)?.kind != YoutubeTarget.Kind.Video }) {
            return null
        }
        val hasDirect = document.posts.any { post -> post.videos.any { it.mp4Url.startsWith("http") } }
        if (hasDirect) return null
        return ResolvedSource(SourceKind.Youtube, listOf(pages.first()), "")
    }

    private fun metaObject(rawText: String): JsonObject? {
        if (rawText.isBlank() || !rawText.trimStart().startsWith("{")) return null
        val root = try {
            json.parseToJsonElement(rawText) as? JsonObject
        } catch (_: Exception) {
            null
        } ?: return null
        return root["meta"] as? JsonObject
    }

    private fun unsupported(sample: String): ResolvedSource {
        val bili = sample.contains("bilibili", ignoreCase = true) ||
            sample.contains("bilivideo", ignoreCase = true) ||
            sample.contains("hdslb", ignoreCase = true) ||
            sample.contains("b23.tv", ignoreCase = true)
        val message = if (bili) {
            "这份目录的地址来自哔哩哔哩，不是 X 账号。显示名不会被当成用户名，也不能用 X 更新。"
        } else {
            "这份目录的地址不是 X，不能用 X 更新。显示名不会被当成用户名。"
        }
        return ResolvedSource(SourceKind.Unsupported, emptyList(), message)
    }

    private fun metaHandles(rawText: String): List<String> {
        if (rawText.isBlank() || !rawText.trimStart().startsWith("{")) return emptyList()
        val root = try {
            json.parseToJsonElement(rawText) as? JsonObject
        } catch (_: Exception) {
            null
        } ?: return emptyList()
        val meta = root["meta"] as? JsonObject ?: return emptyList()
        val found = mutableListOf<String>()
        (meta["account"] as? JsonPrimitive)?.contentOrNull?.let { found += it }
        when (val accounts = meta["accounts"]) {
            is JsonArray -> accounts.forEach { element ->
                when (element) {
                    is JsonPrimitive -> element.contentOrNull?.let { found += it }
                    is JsonObject -> (element["username"] as? JsonPrimitive)?.contentOrNull?.let { found += it }
                    else -> Unit
                }
            }
            is JsonObject -> accounts.forEach { (key, value) ->
                found += key
                val username = (value as? JsonObject)?.get("username") as? JsonPrimitive
                username?.contentOrNull?.let { found += it }
            }
            else -> Unit
        }
        return found
    }

    private fun splitHandles(raw: String): List<String> {
        val found = linkedMapOf<String, String>()
        raw.split(Regex("""[\s,，]+""")).forEach { piece ->
            val cleaned = piece.trim().removePrefix("@")
            if (cleaned.matches(handlePattern)) found.putIfAbsent(cleaned.lowercase(), cleaned)
        }
        return found.values.toList()
    }

    private fun classify(url: String): UrlKind {
        val host = runCatching { java.net.URI(url).host?.lowercase().orEmpty() }.getOrDefault("")
        if (host.isBlank()) return UrlKind.Neutral
        val bare = host.removePrefix("www.").removePrefix("mobile.")
        if (bare == "t.co") return UrlKind.Neutral
        if (bare == "video.twimg.com" || bare == "pbs.twimg.com") return UrlKind.XMedia
        if (bare == "x.com" || bare == "twitter.com" || bare == "fxtwitter.com" || bare == "vxtwitter.com") {
            return if (xPost.containsMatchIn(url)) UrlKind.XPost else UrlKind.Neutral
        }
        if (bare.endsWith("bilivideo.com") || bare.endsWith("hdslb.com")) return UrlKind.OtherMedia
        return UrlKind.OtherPage
    }

    private enum class UrlKind { XPost, XMedia, OtherMedia, OtherPage, Neutral }
}

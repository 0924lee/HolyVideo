package com.holyvideo.app.catalog

import com.holyvideo.app.business.HostBusinessNative
import com.holyvideo.app.business.HostBusinessResult
import com.holyvideo.app.business.expectStringList
import com.holyvideo.app.business.expectStringValue
import com.holyvideo.app.business.sourceDocumentJson
import com.holyvideo.app.business.strictMap
import com.holyvideo.app.business.toResolvedSource
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import com.holyvideo.app.business.HostBusinessCaller

enum class SourceKind {
    X,
    Telegram,
    PikPak,
    MacCms,
    Plugin,
    Park,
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
            SourceKind.Telegram -> "telegram"
            SourceKind.PikPak -> "pikpak"
            SourceKind.MacCms -> "maccms"
            SourceKind.Plugin -> "plugin"
            SourceKind.Park -> "park"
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

    fun resolve(document: SourceDocument, preferStored: Boolean, caller: HostBusinessCaller = HostBusinessNative): ResolvedSource {
        when (val result = caller.call("catalogSource.resolve", buildJsonObject {
            put("document", sourceDocumentJson(document))
            put("preferStored", preferStored)
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("catalogSource.resolve") { toResolvedSource(it) }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return resolveLegacy(document, preferStored)
    }

    internal fun resolveLegacy(document: SourceDocument, preferStored: Boolean): ResolvedSource {
        val stored = storedSource(document.storedPlatform, document.storedAccounts)
        if (preferStored && stored != null) return stored
        val inferred = infer(document)
        if (!preferStored && inferred.kind != SourceKind.NeedsConfig) return inferred
        if (stored != null && (stored.kind == SourceKind.X || stored.kind == SourceKind.Telegram || stored.kind == SourceKind.PikPak || stored.kind == SourceKind.MacCms || stored.kind == SourceKind.Plugin || stored.kind == SourceKind.Park)) return stored
        if (preferStored && document.storedPlatform == "unsupported") {
            return unsupported(document.rawText)
        }
        return inferred
    }

    fun configure(raw: String, caller: HostBusinessCaller = HostBusinessNative): ResolvedSource {
        when (val result = caller.call("catalogSource.configure", buildJsonObject { put("raw", raw) })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("catalogSource.configure") { toResolvedSource(it) }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> if (result.kind == "illegalArgument") {
                throw IllegalArgumentException(result.message)
            }
            HostBusinessResult.Unavailable -> Unit
        }
        return configureLegacy(raw)
    }

    internal fun configureLegacy(raw: String): ResolvedSource {
        val handles = splitHandles(raw)
        if (handles.isEmpty()) {
            throw IllegalArgumentException("用户名不符合 X 账号格式。显示名不会被当成用户名。")
        }
        if (handles.size > 8) throw IllegalArgumentException("一次最多填写 8 个 X 用户名。")
        return ResolvedSource(SourceKind.X, handles, "")
    }

    fun label(platform: String, handles: List<String>, caller: HostBusinessCaller = HostBusinessNative): String {
        if (caller === HostBusinessNative) return labelLegacy(platform, handles)
        when (val result = caller.call("catalogSource.label", buildJsonObject {
            put("platform", platform)
            put("handles", buildJsonArray { handles.forEach { add(JsonPrimitive(it)) } })
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("catalogSource.label") { expectStringValue(it, "catalogSource.label") }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return labelLegacy(platform, handles)
    }

    internal fun labelLegacy(platform: String, handles: List<String>): String = when {
        platform == "park" -> "来源 网站"
        platform == "plugin" -> "来源 插件"
        platform == "maccms" -> {
            val host = com.holyvideo.app.cms.CmsUrls.host(handles.firstOrNull().orEmpty())
            if (host.isBlank()) "来源 订阅" else "来源 订阅 $host"
        }
        platform == "unsupported" -> "不是 X 目录，无法更新"
        platform == "telegram" && handles.isNotEmpty() -> "来源 Telegram ${handles.first()}"
        platform == "pikpak" && handles.isNotEmpty() -> "来源 PikPak ${handles.first()}"
        platform == "pikpak" -> "来源 PikPak"
        platform == "x" && handles.isNotEmpty() -> {
            val shown = handles.take(3).joinToString(" ") { "@$it" }
            val extra = if (handles.size > 3) " 等${handles.size}个" else ""
            "来源 $shown$extra"
        }
        else -> "未识别来源"
    }

    fun encodeAccounts(handles: List<String>, caller: HostBusinessCaller = HostBusinessNative): String {
        if (caller === HostBusinessNative) return encodeAccountsLegacy(handles)
        when (val result = caller.call("catalogSource.encodeAccounts", buildJsonObject {
            put("handles", buildJsonArray { handles.forEach { add(JsonPrimitive(it)) } })
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("catalogSource.encodeAccounts") {
                    expectStringValue(it, "catalogSource.encodeAccounts")
                }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return encodeAccountsLegacy(handles)
    }

    internal fun encodeAccountsLegacy(handles: List<String>): String = handles.joinToString("\n")

    fun decodeAccounts(raw: String, caller: HostBusinessCaller = HostBusinessNative): List<String> {
        if (caller === HostBusinessNative) return decodeAccountsLegacy(raw)
        when (val result = caller.call("catalogSource.decodeAccounts", buildJsonObject { put("raw", raw) })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("catalogSource.decodeAccounts") {
                    expectStringList(it, "catalogSource.decodeAccounts")
                }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return decodeAccountsLegacy(raw)
    }

    internal fun decodeAccountsLegacy(raw: String): List<String> =
        raw.split('\n', ',', ' ', '，').map { it.trim().removePrefix("@") }.filter { it.matches(handlePattern) }
            .distinctBy { it.lowercase() }

    private fun storedSource(platform: String, accounts: String): ResolvedSource? {
        val handles = decodeAccountsLegacy(accounts)
        if (platform == "park") {
            val key = accounts.lineSequence().map { it.trim() }.firstOrNull { it.isNotBlank() }.orEmpty()
            if (key.isBlank()) return null
            return ResolvedSource(SourceKind.Park, listOf(key), "网站源随应用更新，打开站点即可。")
        }
        if (platform == "plugin") {
            val id = accounts.lineSequence().map { it.trim() }.firstOrNull { it.isNotBlank() }.orEmpty()
            if (id.isBlank()) return null
            return ResolvedSource(SourceKind.Plugin, listOf(id), "插件请在卡片上检查更新")
        }
        if (platform == "maccms") {
            val api = accounts.lineSequence().map { it.trim() }.firstOrNull { it.isNotBlank() }.orEmpty()
            if (api.isBlank()) return null
            return ResolvedSource(
                SourceKind.MacCms,
                listOf(api),
                "订阅源请在卡内刷新分类，或重新导入清单",
            )
        }
        if (platform == "x" && handles.isNotEmpty()) {
            return ResolvedSource(SourceKind.X, handles, "")
        }
        if (platform == "telegram" && accounts.isNotBlank()) {
            return ResolvedSource(SourceKind.Telegram, listOf(accounts.trim()), "")
        }
        if (platform == "pikpak" && accounts.isNotBlank()) {
            val account = accounts.lineSequence().firstOrNull { it.isNotBlank() }?.trim().orEmpty()
            if (account.isBlank()) return null
            return ResolvedSource(SourceKind.PikPak, listOf(account), "")
        }
        return null
    }

    private fun infer(document: SourceDocument): ResolvedSource {
        pikpakSource(document)?.let { return it }
        telegramSource(document)?.let { return it }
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

    private fun pikpakSource(document: SourceDocument): ResolvedSource? {
        val declared = metaField(document.rawText, "source")
        val pikpakPosts = document.posts.any { post -> post.videos.any { it.mediaType.equals("pikpak", true) } }
        if (declared != "pikpak" && !pikpakPosts) return null
        val account = metaField(document.rawText, "account").ifBlank {
            document.posts.firstOrNull { it.account.isNotBlank() }?.account.orEmpty()
        }.ifBlank { "pikpak" }
        return ResolvedSource(SourceKind.PikPak, listOf(account), "")
    }

    private fun telegramSource(document: SourceDocument): ResolvedSource? {
        val declared = metaField(document.rawText, "source")
        val telegramPosts = document.posts.any { post -> post.videos.any { it.mediaType.equals("telegram", true) } }
        if (declared != "telegram" && !telegramPosts) return null
        val account = metaField(document.rawText, "account").ifBlank {
            document.posts.firstOrNull { it.account.isNotBlank() }?.account.orEmpty()
        }.ifBlank { "telegram" }
        return ResolvedSource(SourceKind.Telegram, listOf(account), "")
    }

    private fun metaField(rawText: String, key: String): String {
        if (rawText.isBlank() || !rawText.trimStart().startsWith("{")) return ""
        val root = try {
            json.parseToJsonElement(rawText) as? JsonObject
        } catch (_: Exception) {
            null
        } ?: return ""
        val meta = root["meta"] as? JsonObject ?: return ""
        return (meta[key] as? JsonPrimitive)?.contentOrNull.orEmpty()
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

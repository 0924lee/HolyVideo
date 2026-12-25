package com.holyvideo.app.plugin

import com.holyvideo.app.business.HostBusinessNative
import com.holyvideo.app.business.HostBusinessResult
import com.holyvideo.app.business.expectBooleanValue
import com.holyvideo.app.business.strictMap
import com.holyvideo.app.business.toPluginBundle
import com.holyvideo.app.business.toPluginDocument
import com.holyvideo.app.cms.ApiClass
import com.holyvideo.app.cms.CmsUrls
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import com.holyvideo.app.business.HostBusinessCaller

data class PluginChip(val id: String, val label: String, val sorts: List<PluginSort> = emptyList())

data class PluginSort(val key: String, val name: String, val default: Boolean)

data class PluginChannel(
    val id: String,
    val label: String,
    val sorts: List<PluginSort>,
    val kind: String = "",
    val route: String = "",
) {
    val posts: Boolean get() = kind.equals(PluginRoutes.POST, ignoreCase = true)
}

data class PluginAccountField(
    val name: String,
    val type: String,
    val label: String,
    val placeholder: String = "",
    val required: Boolean = true,
    val minLength: Int = 0,
    val maxLength: Int = 0,
)

data class PluginAccountLogin(
    val enabled: Boolean,
    val fields: List<PluginAccountField>,
    val submitLabel: String = "登录",
)

data class PluginCapabilities(
    val home: Boolean,
    val search: Boolean,
    val categories: Boolean,
    val tags: Boolean,
    val episodes: Boolean,
    val related: Boolean,
    val hls: Boolean,
    val mp4: Boolean,
    val lines: Boolean,
    val topics: Boolean = false,
    val authors: Boolean = false,
    val rankings: Boolean = false,
    val posts: Boolean = false,
    val topicsDeclared: Boolean = false,
    val comments: Boolean = false,
    val account: Boolean = false,
) {
    fun tags(): List<String> = buildList {
        if (home) add("首页")
        if (search) add("搜索")
        if (categories) add("分类")
        if (tags) add("标签")
        if (topics) add("专题")
        if (authors) add("作者")
        if (rankings) add("热门")
        if (posts) add("图文")
        if (related) add("相关")
        if (lines) add("线路")
        if (episodes) add("选集")
        if (comments) add("评论")
        if (account) add("账号")
    }

    fun summary(): String {
        val parts = tags()
        return if (parts.isEmpty()) "外部源插件" else parts.joinToString("·")
    }
}

data class PluginDocument(
    val rawJson: String,
    val id: String,
    val name: String,
    val version: String,
    val apiVersion: String,
    val code: String,
    val updateUrls: List<String>,
    val origins: List<String>,
    val mediaOrigins: List<String>,
    val publishOrigins: List<String>,
    val capabilities: PluginCapabilities,
    val shortcuts: List<PluginChip>,
    val channels: List<PluginChannel>,
    val cover: CoverCipherSpec?,
    val poster: String = "",
    val description: String = "",
    val author: String = "",
    val signaturePresent: Boolean,
    val accountLogin: PluginAccountLogin? = null,
    /** Top-level `catalog.sorts`: server sort options for tags, author works and topics. */
    val catalogSorts: List<PluginSort> = emptyList(),
) {
    val catalogId: String get() = PluginIds.catalogId(id)

    /** A declared channel, or a shortcut, which pages through the same category call. */
    fun channel(channelId: String): PluginChannel? {
        channels.firstOrNull { it.id == channelId }?.let { return it }
        val shortcut = shortcuts.firstOrNull { it.id == channelId } ?: return null
        return PluginChannel(shortcut.id, shortcut.label, shortcut.sorts)
    }
}

object PluginIds {
    fun catalogId(manifestId: String): String {
        val safe = manifestId.trim()
            .lowercase()
            .replace(Regex("[^a-z0-9._-]"), "-")
            .trim('-')
            .take(100)
            .ifBlank { "source" }
        return "plugin.$safe"
    }
}

data class PluginPreviewItem(
    val id: String,
    val name: String,
    val version: String,
    val summary: String,
    val origins: String,
    val installed: Boolean,
)

object PluginPreview {
    fun items(documents: List<PluginDocument>, installedIds: Set<String>): List<PluginPreviewItem> {
        return documents.map { document ->
            PluginPreviewItem(
                id = document.id,
                name = document.name,
                version = document.version,
                summary = document.capabilities.summary(),
                origins = (document.origins + document.mediaOrigins).distinct().joinToString(" "),
                installed = document.id in installedIds || document.catalogId in installedIds,
            )
        }
    }
}

/**
 * Reads a plugin package into a preview. It does not run the script.
 */
object PluginPackageParser {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun looksLikePackage(text: String, caller: HostBusinessCaller = HostBusinessNative): Boolean {
        when (val result = caller.call("pluginPackage.looksLikePackage", buildJsonObject { put("text", text) })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("pluginPackage.looksLikePackage") {
                    expectBooleanValue(it, "pluginPackage.looksLikePackage")
                }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return looksLikePackageLegacy(text)
    }

    internal fun looksLikePackageLegacy(text: String): Boolean {
        val root = parseObject(text) ?: return false
        return hasPackageKeys(root)
    }

    fun parse(text: String, caller: HostBusinessCaller = HostBusinessNative): PluginDocument {
        when (val result = caller.call("pluginPackage.parse", buildJsonObject { put("text", text) })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("pluginPackage.parse") { toPluginDocument(it) }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> if (result.kind == "pluginInput") {
                throw PluginInputException(result.message, result.message)
            }
            HostBusinessResult.Unavailable -> Unit
        }
        return parseLegacy(text)
    }

    internal fun parseLegacy(text: String): PluginDocument {
        val body = text.removePrefix("\uFEFF").trim()
        val root = parseObject(body) ?: throw PluginInputException("插件包不是 JSON。")
        if (!hasPackageKeys(root)) throw PluginInputException("这不是插件包。")
        if (!schemaOne(root["schemaVersion"])) throw PluginInputException("只接受插件包版本 1。")
        val manifest = root["manifest"] as? JsonObject ?: throw PluginInputException("插件清单缺失。")
        if (!schemaOne(manifest["schemaVersion"] ?: JsonPrimitive(1))) {
            throw PluginInputException("只接受插件包版本 1。")
        }
        val code = primitive(root["code"])
        if (code.isBlank()) throw PluginInputException("插件没有脚本。")
        val updateUrls = stringList(root["updateUrls"] as? JsonArray)
        updateUrls.forEach { url ->
            if (url.isNotBlank()) requireHttps(url, "更新地址")
        }
        val runtime = manifest["runtime"] as? JsonObject ?: throw PluginInputException("插件没有运行时。")
        val kind = primitive(runtime["kind"])
        if (!kind.equals("quickjs", ignoreCase = true)) throw PluginInputException("不认识这个运行时。")
        val entry = primitive(runtime["entry"])
        if (!usesPackagedCode(entry)) throw PluginInputException("插件入口必须是内联脚本。")
        val api = primitive(manifest["apiVersion"]).ifBlank { "0" }
        if (api != "1") throw PluginInputException("只接受接口版本 1。")
        val id = primitive(manifest["id"])
        if (id.isBlank() || id.length > 120 || id.any { it.isISOControl() }) {
            throw PluginInputException("插件编号无效。")
        }
        val name = primitive(manifest["name"]).ifBlank { id }
        val version = primitive(manifest["version"]).ifBlank { "0" }
        val description = primitive(manifest["description"])
        val author = primitive(manifest["author"]).ifBlank {
            primitive(manifest["publisher"]).ifBlank { primitive(manifest["owner"]) }
        }
        val network = manifest["network"] as? JsonObject
        val origins = stringList(network?.get("origins") as? JsonArray).map { normalizeOrigin(it, "来源") }
        val media = stringList(network?.get("mediaOrigins") as? JsonArray).map { normalizeOrigin(it, "来源") }
        val publish = stringList(network?.get("publishOrigins") as? JsonArray).map { normalizeOrigin(it, "来源") }
        val capabilities = capabilities(manifest["capabilities"] as? JsonObject)
        val catalog = manifest["catalog"] as? JsonObject
        val shortcuts = chips(catalog?.get("shortcuts") as? JsonArray)
        val channels = channels(catalog?.get("channels") as? JsonArray)
        val catalogSorts = sorts(catalog?.get("sorts"))
        val cover = cover(manifest)
        val poster = poster(manifest)
        val signature = root.containsKey("signature") ||
            root.containsKey("signatures") ||
            manifest.containsKey("signature") ||
            manifest.containsKey("signatures")
        val accountLogin = accountLogin(manifest["account"] as? JsonObject, capabilities.account)
        return PluginDocument(
            rawJson = body,
            id = id,
            name = name,
            version = version,
            apiVersion = api,
            code = code,
            updateUrls = updateUrls,
            origins = origins,
            mediaOrigins = media,
            publishOrigins = publish,
            capabilities = capabilities,
            shortcuts = shortcuts,
            channels = channels,
            cover = cover,
            poster = poster,
            description = description,
            author = author,
            signaturePresent = signature,
            accountLogin = accountLogin,
            catalogSorts = catalogSorts,
        )
    }

    /**
     * `code` is already the script. An empty entry, `inline`, or a local file name
     * all use that string. A remote address is not fetched.
     */
    private fun usesPackagedCode(entry: String): Boolean {
        if (entry.isEmpty() || entry.equals("inline", ignoreCase = true)) return true
        if ("://" in entry || '\\' in entry || ".." in entry) return false
        if (entry.startsWith("/")) return false
        if (entry.length >= 2 && entry[0].isLetter() && entry[1] == ':') return false
        return true
    }

    fun looksLikeBundle(text: String, caller: HostBusinessCaller = HostBusinessNative): Boolean {
        when (val result = caller.call("pluginPackage.looksLikeBundle", buildJsonObject { put("text", text) })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("pluginPackage.looksLikeBundle") {
                    expectBooleanValue(it, "pluginPackage.looksLikeBundle")
                }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return looksLikeBundleLegacy(text)
    }

    internal fun looksLikeBundleLegacy(text: String): Boolean {
        val root = parseObject(text) ?: return false
        return root.containsKey("bundleVersion") && root["sources"] is JsonArray
    }

    /**
     * Expands a plaza-style bundle. Sources that fail to parse are skipped;
     * at least one valid plugin is required.
     */
    fun parseBundle(text: String, caller: HostBusinessCaller = HostBusinessNative): Pair<List<PluginDocument>, List<String>> {
        when (val result = caller.call("pluginPackage.parseBundle", buildJsonObject { put("text", text) })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("pluginPackage.parseBundle") { toPluginBundle(it) }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> if (result.kind == "pluginInput") {
                throw PluginInputException(result.message, result.message)
            }
            HostBusinessResult.Unavailable -> Unit
        }
        return parseBundleLegacy(text)
    }

    internal fun parseBundleLegacy(text: String): Pair<List<PluginDocument>, List<String>> {
        val body = text.removePrefix("﻿").trim()
        val root = parseObject(body) ?: throw PluginInputException("合集不是 JSON。")
        if (!looksLikeBundleLegacy(body)) throw PluginInputException("这不是插件合集。")
        if (!schemaOne(root["bundleVersion"])) throw PluginInputException("只接受合集版本 1。")
        val sources = root["sources"] as? JsonArray ?: throw PluginInputException("合集里没有源。")
        if (sources.isEmpty()) throw PluginInputException("合集里没有源。")
        val documents = mutableListOf<PluginDocument>()
        val skipped = mutableListOf<String>()
        sources.forEachIndexed { index, element ->
            val obj = element as? JsonObject
            if (obj == null) {
                skipped += "第 ${index + 1} 个源不是对象"
                return@forEachIndexed
            }
            val label = bundleSourceLabel(obj, index)
            try {
                documents += parseLegacy(obj.toString())
            } catch (error: PluginInputException) {
                skipped += "$label：${error.message ?: "无法解析"}"
            }
        }
        if (documents.isEmpty()) {
            val detail = if (skipped.isEmpty()) "" else " ${skipped.joinToString("；")}"
            throw PluginInputException("合集里没有可用的源。$detail".trim())
        }
        return documents to skipped
    }

    private fun bundleSourceLabel(obj: JsonObject, index: Int): String {
        val manifest = obj["manifest"] as? JsonObject
        val name = primitive(manifest?.get("name")).ifBlank { primitive(manifest?.get("id")) }
        return name.ifBlank { "第 ${index + 1} 个源" }
    }

    private fun hasPackageKeys(root: JsonObject): Boolean {
        return root.containsKey("schemaVersion") &&
            root.containsKey("manifest") &&
            root.containsKey("code")
    }

    private fun schemaOne(value: JsonElement?): Boolean {
        val primitive = value as? JsonPrimitive ?: return false
        return primitive.intOrNull == 1 || primitive.contentOrNull == "1"
    }

    private fun capabilities(obj: JsonObject?): PluginCapabilities {
        val catalog = obj?.get("catalog") as? JsonObject
        val detail = obj?.get("detail") as? JsonObject
        val playback = obj?.get("playback") as? JsonObject
        return PluginCapabilities(
            home = flag(obj, "home"),
            search = flag(obj, "search"),
            categories = flag(catalog, "categories"),
            tags = flag(catalog, "tags"),
            episodes = flag(detail, "episodes"),
            related = flag(detail, "related"),
            hls = flag(playback, "hls"),
            mp4 = flag(playback, "mp4"),
            lines = flag(obj, "lines"),
            topics = flag(catalog, "topics") || flag(obj, "topics"),
            authors = flag(catalog, "authors") || flag(obj, "authors"),
            rankings = flag(catalog, "rankings") || flag(obj, "rankings"),
            posts = flag(catalog, "posts") || flag(obj, "posts"),
            topicsDeclared = catalog?.containsKey("topics") == true || obj?.containsKey("topics") == true,
            comments = flag(detail, "comments"),
            account = flag(obj, "account"),
        )
    }

    private fun chips(array: JsonArray?): List<PluginChip> {
        if (array == null) return emptyList()
        return array.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val id = primitive(obj["id"]).ifBlank { primitive(obj["key"]) }
            val label = primitive(obj["label"]).ifBlank { primitive(obj["name"]) }.ifBlank { id }
            if (id.isBlank()) null else PluginChip(id, label, sorts(obj["sorts"]))
        }
    }

    private fun channels(array: JsonArray?): List<PluginChannel> {
        if (array == null) return emptyList()
        return array.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val id = primitive(obj["id"]).ifBlank { primitive(obj["key"]) }
            val preview = obj["preview"] as? JsonObject
            val label = primitive(obj["label"])
                .ifBlank { primitive(obj["name"]) }
                .ifBlank { primitive(preview?.get("moreLabel")) }
                .ifBlank { primitive(obj["moreLabel"]) }
                .ifBlank { id }
            if (id.isBlank()) return@mapNotNull null
            val kind = primitive(obj["kind"])
                .ifBlank { primitive(preview?.get("moreKind")) }
                .ifBlank { primitive(obj["moreKind"]) }
            val route = primitive(preview?.get("cate"))
                .ifBlank { primitive(obj["moreCate"]) }
                .ifBlank { primitive(preview?.get("moreCate")) }
            PluginChannel(id, label, sorts(obj["sorts"]), kind, route)
        }
    }

    private fun sorts(value: JsonElement?): List<PluginSort> {
        val array = value as? JsonArray ?: return emptyList()
        val parsed = array.mapIndexedNotNull { index, element ->
            when (element) {
                is JsonPrimitive -> {
                    val key = element.contentOrNull?.trim().orEmpty()
                    if (key.isBlank()) null else PluginSort(key, key, index == 0)
                }
                is JsonObject -> {
                    val key = primitive(element["key"]).ifBlank { primitive(element["id"]) }
                    if (key.isBlank()) return@mapIndexedNotNull null
                    val name = primitive(element["name"]).ifBlank { primitive(element["label"]) }.ifBlank { key }
                    PluginSort(key, name, flag(element, "default"))
                }
                else -> null
            }
        }
        if (parsed.none { it.default } && parsed.isNotEmpty()) {
            return parsed.mapIndexed { index, sort -> if (index == 0) sort.copy(default = true) else sort }
        }
        return parsed
    }

    private fun accountLogin(obj: JsonObject?, accountCapability: Boolean): PluginAccountLogin? {
        if (!accountCapability) return null
        val login = obj?.get("login") as? JsonObject
        val enabled = when {
            login == null -> true
            login.containsKey("enabled") -> flag(login, "enabled")
            else -> true
        }
        if (!enabled) return null
        val allowed = setOf("text", "email", "phone", "password")
        val parsed = (login?.get("fields") as? JsonArray)?.mapNotNull { element ->
            val field = element as? JsonObject ?: return@mapNotNull null
            val name = primitive(field["name"])
            if (name.isBlank()) return@mapNotNull null
            val type = primitive(field["type"]).ifBlank { "text" }.lowercase()
            if (type !in allowed) return@mapNotNull null
            val label = primitive(field["label"]).ifBlank { name }
            val placeholder = primitive(field["placeholder"])
            val required = if (field.containsKey("required")) flag(field, "required") else true
            val minLength = (field["minLength"] as? JsonPrimitive)?.intOrNull ?: 0
            val maxLength = (field["maxLength"] as? JsonPrimitive)?.intOrNull ?: 0
            PluginAccountField(name, type, label, placeholder, required, minLength, maxLength)
        }.orEmpty()
        val fields = if (parsed.isNotEmpty()) parsed else listOf(
            PluginAccountField("username", "text", "账号", required = true),
            PluginAccountField("password", "password", "密码", required = true),
        )
        val submit = primitive(login?.get("submitLabel")).ifBlank { "登录" }
        return PluginAccountLogin(enabled = true, fields = fields, submitLabel = submit)
    }

    private fun cover(manifest: JsonObject): CoverCipherSpec? {
        val media = manifest["media"] as? JsonObject
        val obj = (manifest["cover"] as? JsonObject)
            ?: (manifest["images"] as? JsonObject)
            ?: (media?.get("imageDecrypt") as? JsonObject)
            ?: return null
        val algorithm = primitive(obj["algorithm"]).ifBlank { primitive(obj["decrypt"]) }
        if (algorithm.isBlank() && primitive(obj["key"]).isBlank()) return null
        if (!algorithm.equals("aes-128-cbc", ignoreCase = true)) {
            throw PluginInputException("不认识这种封面加密。")
        }
        val key = primitive(obj["key"])
        val iv = primitive(obj["iv"])
        if (key.isBlank() || iv.isBlank()) throw PluginInputException("封面密钥不完整。")
        return CoverCipherSpec(algorithm.lowercase(), key, iv)
    }

    private fun poster(manifest: JsonObject): String {
        val cover = manifest["cover"] as? JsonObject
        val images = manifest["images"] as? JsonObject
        val media = manifest["media"] as? JsonObject
        val raw = primitive(cover?.get("url"))
            .ifBlank { primitive(cover?.get("poster")) }
            .ifBlank { primitive(cover?.get("image")) }
            .ifBlank { primitive(images?.get("url")) }
            .ifBlank { primitive(images?.get("poster")) }
            .ifBlank { primitive(media?.get("poster")) }
            .ifBlank { primitive(media?.get("image")) }
            .ifBlank { primitive(manifest["poster"]) }
            .ifBlank { primitive(manifest["image"]) }
        return raw.takeIf { PluginCover.allowed(it) }.orEmpty()
    }

    private fun requireHttps(raw: String, label: String) {
        when (val classified = CmsUrls.classifyApi(raw)) {
            is ApiClass.Https -> Unit
            is ApiClass.Http -> throw PluginInputException("$label 只接受 HTTPS。")
            is ApiClass.Rejected -> throw PluginInputException("$label${classified.reason}。")
        }
    }

    /**
     * Leading host wildcards like https colon-slash-slash star-dot host
     * become https colon-slash-slash host so PluginHost suffix matching applies
     * to the bare domain and its subdomains. Stars elsewhere are rejected.
     */
    private fun normalizeOrigin(raw: String, label: String): String {
        val text = raw.trim()
        if (text.isEmpty()) throw PluginInputException("$label 是空的。")
        val wildcardPrefix = Regex("""^(https)://(\*\.)([^/?#]+)$""", RegexOption.IGNORE_CASE)
        val match = wildcardPrefix.matchEntire(text)
        val candidate = if (match != null) {
            val host = match.groupValues[3].trim().lowercase()
            if (host.isEmpty() || '*' in host || host.startsWith('.')) {
                throw PluginInputException("$label 主机名无效。")
            }
            "https://$host"
        } else {
            if ('*' in text) throw PluginInputException("$label 只接受主机名开头的 *. 通配。")
            text
        }
        return when (val classified = CmsUrls.classifyApi(candidate)) {
            is ApiClass.Https -> classified.canonical
            is ApiClass.Http -> throw PluginInputException("$label 只接受 HTTPS。")
            is ApiClass.Rejected -> throw PluginInputException("$label${classified.reason}。")
        }
    }

    private fun stringList(array: JsonArray?): List<String> {
        if (array == null) return emptyList()
        return array.mapNotNull { element ->
            val text = primitive(element).trim()
            text.ifBlank { null }
        }
    }

    private fun flag(obj: JsonObject?, key: String): Boolean {
        val value = obj?.get(key) as? JsonPrimitive ?: return false
        return value.booleanOrNull == true || value.contentOrNull == "true" || value.intOrNull == 1
    }

    private fun primitive(value: JsonElement?): String {
        return (value as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
    }

    private fun parseObject(text: String): JsonObject? {
        val body = text.removePrefix("\uFEFF").trim()
        if (!body.startsWith("{")) return null
        return try {
            json.parseToJsonElement(body) as? JsonObject
        } catch (_: Exception) {
            null
        }
    }
}

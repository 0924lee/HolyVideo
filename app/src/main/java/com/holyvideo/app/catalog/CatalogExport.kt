package com.holyvideo.app.catalog

import com.holyvideo.app.business.HostBusinessNative
import com.holyvideo.app.business.HostBusinessResult
import com.holyvideo.app.business.catalogEntityJson
import com.holyvideo.app.business.clipEntityJson
import com.holyvideo.app.business.expectJsonArray
import com.holyvideo.app.business.expectStringValue
import com.holyvideo.app.business.invalidShape
import com.holyvideo.app.business.postJson
import com.holyvideo.app.business.strictMap
import com.holyvideo.app.business.toPostRecord
import com.holyvideo.app.catalog.CatalogSource.decodeAccountsLegacy
import com.holyvideo.app.data.CatalogEntity
import com.holyvideo.app.data.ClipEntity
import java.util.Base64
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import com.holyvideo.app.business.HostBusinessCaller

data class ListedCatalog(
    val catalog: CatalogEntity,
    val clips: List<ClipEntity>,
)

object CatalogExport {
    fun zip(listed: List<ListedCatalog>, caller: HostBusinessCaller = HostBusinessNative): ByteArray {
        val payload = buildJsonObject {
            put("listed", buildJsonArray {
                listed.forEach { item ->
                    add(buildJsonObject {
                        put("catalog", catalogEntityJson(item.catalog))
                        put("clips", buildJsonArray { item.clips.forEach { add(clipEntityJson(it)) } })
                    })
                }
            })
        }
        if (caller === HostBusinessNative) {
            HostBusinessNative.exportCatalogZip(payload)?.let { return it }
            return zipLegacy(listed)
        }
        when (val result = caller.call("catalogExport.zip", payload)) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("catalogExport.zip") { data ->
                    val encoded = expectStringValue(data, "catalogExport.zip")
                    if (encoded.isBlank()) invalidShape("catalogExport.zip 为空")
                    Base64.getDecoder().decode(encoded)
                }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> if (result.kind == "illegalArgument") {
                throw IllegalArgumentException(result.message)
            }
            HostBusinessResult.Unavailable -> Unit
        }
        return zipLegacy(listed)
    }

    internal fun zipLegacy(listed: List<ListedCatalog>): ByteArray {
        if (listed.isEmpty()) throw IllegalArgumentException("还没有可导出的目录。")
        val used = mutableSetOf<String>()
        val buffer = ByteArrayOutputStream()
        ZipOutputStream(buffer).use { zip ->
            for (item in listed) {
                val title = item.catalog.displayTitle()
                val name = entryNameLegacy(title, item.catalog.fileName, used)
                val json = documentLegacy(item.catalog, postsOfLegacy(item.clips))
                zip.putNextEntry(ZipEntry(name))
                zip.write(json.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }
        return buffer.toByteArray()
    }

    fun document(catalog: CatalogEntity, posts: List<PostRecord>, caller: HostBusinessCaller = HostBusinessNative): String {
        when (val result = caller.call("catalogExport.document", buildJsonObject {
            put("catalog", catalogEntityJson(catalog))
            put("posts", buildJsonArray { posts.forEach { add(postJson(it)) } })
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("catalogExport.document") {
                    expectStringValue(it, "catalogExport.document")
                }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return documentLegacy(catalog, posts)
    }

    internal fun documentLegacy(catalog: CatalogEntity, posts: List<PostRecord>): String {
        val handles = if (catalog.sourcePlatform == "x") decodeAccountsLegacy(catalog.sourceAccounts) else emptyList()
        val telegramAccount = if (catalog.sourcePlatform == "telegram") {
            catalog.sourceAccounts.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty()
        } else {
            ""
        }
        val root = buildJsonObject {
            put(
                "meta",
                buildJsonObject {
                    put("name", catalog.displayTitle())
                    put("post_count", posts.size)
                    if (handles.size == 1) put("account", handles.single())
                    if (telegramAccount.isNotBlank()) put("account", telegramAccount)
                    if (handles.isNotEmpty()) {
                        put("accounts", JsonArray(handles.map { JsonPrimitive(it) }))
                    }
                    if (catalog.sourcePlatform.isNotBlank()) put("source", catalog.sourcePlatform)
                    if (catalog.sourcePlatform == "telegram") {
                        put("note", "换一台设备需要用能看这个频道的 Telegram 账号重新登录。")
                    }
                },
            )
            put("posts", postsJson(posts))
        }
        return root.toString() + "\n"
    }

    fun postsOf(clips: List<ClipEntity>, caller: HostBusinessCaller = HostBusinessNative): List<PostRecord> {
        when (val result = caller.call("catalogExport.postsOf", buildJsonObject {
            put("clips", buildJsonArray { clips.forEach { add(clipEntityJson(it)) } })
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("catalogExport.postsOf") { data ->
                    expectJsonArray(data, "catalogExport.postsOf").mapIndexed { index, item ->
                        toPostRecord(item)
                    }
                }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return postsOfLegacy(clips)
    }

    internal fun postsOfLegacy(clips: List<ClipEntity>): List<PostRecord> {
        val groups = linkedMapOf<String, MutableList<ClipEntity>>()
        clips.sortedWith(compareByDescending<ClipEntity> { it.createdAtEpochMs }.thenBy { it.sortIndex })
            .forEach { clip -> groups.getOrPut(clip.postId) { mutableListOf() }.add(clip) }
        return groups.map { (postId, rows) ->
            val head = rows.first()
            PostRecord(
                account = head.account,
                postId = postId,
                postUrl = head.postUrl,
                caption = head.caption,
                createdAtShanghai = head.createdAtShanghai,
                durationLabel = head.durationLabel,
                possiblySensitive = head.possiblySensitive,
                videos = rows.sortedBy { it.sortIndex }.map(::videoOf),
            )
        }
    }

    fun entryName(title: String, fileName: String, used: MutableSet<String>, caller: HostBusinessCaller = HostBusinessNative): String {
        when (val result = caller.call("catalogExport.entryName", buildJsonObject {
            put("title", title)
            put("fileName", fileName)
            put("used", buildJsonArray { used.forEach { add(JsonPrimitive(it)) } })
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("catalogExport.entryName") { data ->
                    val name = expectStringValue(data, "catalogExport.entryName")
                    if (name.isBlank() || name in used) invalidShape("catalogExport.entryName=$name")
                    name
                }
                if (mapped.isSuccess) {
                    val name = mapped.getOrThrow()
                    used += name
                    return name
                }
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return entryNameLegacy(title, fileName, used)
    }

    internal fun entryNameLegacy(title: String, fileName: String, used: MutableSet<String>): String {
        val fromTitle = title.replace(Regex("""[^\w.\-\u4e00-\u9fff]+"""), "_").trim('_').take(40)
        val fromFile = fileName.substringBeforeLast('.').ifBlank { "catalog" }
            .replace(Regex("""[^\w.\-\u4e00-\u9fff]+"""), "_").trim('_').take(40)
        val base = fromTitle.ifBlank { fromFile }.ifBlank { "catalog" }
        var name = "$base.json"
        var suffix = 2
        while (!used.add(name)) {
            name = "$base-$suffix.json"
            suffix++
        }
        return name
    }

    private fun videoOf(clip: ClipEntity): VideoAsset {
        val stored = SourceVariants.decodeLegacy(clip.variantsJson)
        val variants = if (stored.isNotEmpty()) {
            stored
        } else if (clip.mp4Url.startsWith("http://") || clip.mp4Url.startsWith("https://")) {
            listOf(
                SourceVariant(
                    url = clip.mp4Url,
                    width = clip.width,
                    height = clip.height,
                    bitRate = clip.bitRate,
                ),
            )
        } else {
            emptyList()
        }
        return VideoAsset(
            mediaKey = clip.mediaKey,
            mediaType = clip.mediaType.ifBlank { "video" },
            durationMs = clip.durationMs,
            durationLabel = clip.durationLabel,
            width = clip.width,
            height = clip.height,
            previewImageUrl = clip.previewImageUrl,
            mp4Url = clip.mp4Url,
            bitRate = clip.bitRate,
            account = clip.account,
            postUrl = clip.postUrl,
            caption = clip.caption,
            createdAtShanghai = clip.createdAtShanghai,
            possiblySensitive = clip.possiblySensitive,
            variants = variants,
        )
    }

    private fun postsJson(posts: List<PostRecord>): JsonArray = buildJsonArray {
        posts.forEach { post ->
            add(
                buildJsonObject {
                    put("account", post.account)
                    put("id", post.postId)
                    put("url", post.postUrl)
                    put("caption", post.caption)
                    put("created_at_shanghai", post.createdAtShanghai)
                    if (post.possiblySensitive) put("possibly_sensitive", true)
                    put(
                        "videos",
                        buildJsonArray {
                            post.videos.forEach { video -> add(videoJson(video)) }
                        },
                    )
                },
            )
        }
    }

    private fun videoJson(video: VideoAsset): JsonObject = buildJsonObject {
        if (video.mediaKey.isNotBlank()) put("media_key", video.mediaKey)
        put("media_type", video.mediaType.ifBlank { "video" })
        put("duration_ms", video.durationMs)
        if (video.durationLabel.isNotBlank()) put("duration", video.durationLabel)
        put("width", video.width)
        put("height", video.height)
        if (video.previewImageUrl.startsWith("http://") || video.previewImageUrl.startsWith("https://")) {
            put("preview_image_url", video.previewImageUrl)
        }
        if (video.mediaType == "pikpak") {
            val ref = com.holyvideo.app.pikpak.PikPakRef.parse(video.mediaKey)
            if (ref != null) {
                put(
                    "pikpak",
                    buildJsonObject {
                        put("gcid", ref.gcid)
                        put("file_id", ref.fileId)
                        put("folder_id", ref.folderId)
                        if (!ref.mediaId.isNullOrBlank()) put("media_id", ref.mediaId)
                    },
                )
            }
        } else if (video.mediaType == "telegram") {
            val ref = com.holyvideo.app.telegram.TelegramRef.parseMediaKey(video.mediaKey)
            if (ref != null) {
                put(
                    "telegram",
                    buildJsonObject {
                        put("chat_id", ref.first)
                        put("message_id", ref.second)
                    },
                )
            }
        } else if (video.mp4Url.startsWith("http://") || video.mp4Url.startsWith("https://")) {
            put("best_mp4_url", video.mp4Url)
        }
        put("best_mp4_bit_rate", video.bitRate)
        put(
            "variants",
            buildJsonArray {
                video.variants.forEach { variant ->
                    val http = variant.url.startsWith("http://") || variant.url.startsWith("https://")
                    val pikpak = video.mediaType == "pikpak" && variant.url.startsWith("holyvideo-pp://")
                    if (!http && !pikpak) return@forEach
                    add(
                        buildJsonObject {
                            if (http) put("url", variant.url)
                            if (pikpak) {
                                val media = com.holyvideo.app.pikpak.PikPakPlayback.parse(variant.url)?.third.orEmpty()
                                put("media_id", media)
                                put("original", media.isBlank())
                            }
                            put("width", variant.width)
                            put("height", variant.height)
                            put("bitRate", variant.bitRate)
                            if (variant.contentType.isNotBlank()) put("contentType", variant.contentType)
                            if (variant.label.isNotBlank()) put("label", variant.label)
                        },
                    )
                }
            },
        )
    }
}

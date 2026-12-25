package com.holyvideo.app.pikpak

import com.holyvideo.app.business.HostBusinessNative
import com.holyvideo.app.business.HostBusinessResult
import com.holyvideo.app.business.expectIntValue
import com.holyvideo.app.business.expectJsonArray
import com.holyvideo.app.business.expectStringValue
import com.holyvideo.app.business.invalidShape
import com.holyvideo.app.business.pikPakDraftJson
import com.holyvideo.app.business.pikPakNodeJson
import com.holyvideo.app.business.pikPakQualityJson
import com.holyvideo.app.business.strictMap
import com.holyvideo.app.business.toPikPakQuality
import com.holyvideo.app.business.toSourceVariant
import com.holyvideo.app.catalog.QualityTier
import com.holyvideo.app.catalog.SourceVariant
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.math.abs
import com.holyvideo.app.business.HostBusinessCaller

data class PikPakCollectResult(
    val json: String,
    val title: String,
    val complete: Boolean,
    val kept: Int,
    val message: String,
    val folderId: String,
    val accountId: String,
    val stop: PikPakWalkStop? = null,
)

object PikPakCatalog {
    fun document(
        title: String,
        accountId: String,
        folderId: String,
        folderPath: String,
        videos: List<PikPakNode>, caller: HostBusinessCaller = HostBusinessNative
    ): String {
        when (val result = caller.call("pikpak.document", buildJsonObject {
            put("title", title)
            put("accountId", accountId)
            put("folderId", folderId)
            put("folderPath", folderPath)
            put("videos", buildJsonArray { videos.forEach { add(pikPakNodeJson(it)) } })
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("pikpak.document") { expectStringValue(it, "pikpak.document") }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return documentLegacy(title, accountId, folderId, folderPath, videos)
    }

    internal fun documentLegacy(
        title: String,
        accountId: String,
        folderId: String,
        folderPath: String,
        videos: List<PikPakNode>,
    ): String {
        val posts = videos.filter { it.hash.isNotBlank() && it.id.isNotBlank() }
        val root = buildJsonObject {
            put(
                "meta",
                buildJsonObject {
                    put("name", title.ifBlank { folderPath.ifBlank { "网盘" } })
                    put("source", "pikpak")
                    put("account", accountId)
                    put("folder_id", folderId)
                    put("folder_path", folderPath)
                    put("post_count", posts.size)
                    put(
                        "note",
                        "目录保存的是网盘文件编号，不是登录密码，也不是会过期的播放地址。换设备后要用同一个账号重新登录才能播。",
                    )
                },
            )
            put(
                "posts",
                buildJsonArray {
                    posts.forEach { video -> add(postJson(video, accountId, folderId)) }
                },
            )
        }
        return root.toString() + "\n"
    }

    private fun postJson(video: PikPakNode, accountId: String, folderId: String) = buildJsonObject {
        val chosen = video.variants.firstOrNull { it.original }?.mediaId
        val ref = PikPakRef(video.hash, video.id, chosen, folderId)
        put("account", accountId)
        put("id", video.id)
        put("caption", video.name)
        put(
            "videos",
            JsonArray(
                listOf(
                    buildJsonObject {
                        put("media_type", "pikpak")
                        put("media_key", ref.mediaKey())
                        put("duration_ms", video.durationSec.coerceAtLeast(0L) * 1000L)
                        put("width", video.width.coerceAtLeast(0))
                        put("height", video.height.coerceAtLeast(0))
                        if (video.thumbnail.startsWith("http://") || video.thumbnail.startsWith("https://")) {
                            put("preview_image_url", video.thumbnail)
                        }
                        put(
                            "pikpak",
                            buildJsonObject {
                                put("gcid", video.hash)
                                put("file_id", video.id)
                                put("folder_id", folderId)
                                if (!chosen.isNullOrBlank()) put("media_id", chosen)
                            },
                        )
                        put(
                            "variants",
                            buildJsonArray {
                                drafts(video).forEach { variant ->
                                    add(
                                        buildJsonObject {
                                            put("label", variant.label)
                                            put("media_id", variant.mediaId.orEmpty())
                                            put("width", variant.width)
                                            put("height", variant.height)
                                            put("bit_rate", variant.bitRate)
                                            put("original", variant.original)
                                        },
                                    )
                                }
                            },
                        )
                    },
                ),
            ),
        )
    }

    private fun drafts(video: PikPakNode): List<PikPakVariantDraft> {
        if (video.variants.isNotEmpty()) return video.variants
        return listOf(
            PikPakVariantDraft(
                mediaId = null,
                label = "原文件",
                width = video.width,
                height = video.height,
                original = true,
            ),
        )
    }
}

data class PikPakQuality(
    val mediaId: String?,
    val label: String,
    val width: Int,
    val height: Int,
    val bitRate: Int,
    val original: Boolean,
) {
    val shortSide: Int
        get() = when {
            width > 0 && height > 0 -> minOf(width, height)
            width > 0 -> width
            else -> height
        }.takeIf { it > 0 } ?: pikpakSideFromLabel(label)

    val pixelCount: Long
        get() = if (width > 0 && height > 0) width.toLong() * height.toLong() else 0L

    fun variant(gcid: String, fileId: String): SourceVariant = SourceVariant(
        url = PikPakPlayback.streamUrl(gcid, fileId, mediaId),
        width = width,
        height = height,
        bitRate = bitRate,
        contentType = if (original) "video/mp4" else "video/mp2t",
        label = label,
    )
}

object PikPakQualities {
    private val rank = compareByDescending<PikPakQuality> { it.pixelCount }
        .thenByDescending { it.shortSide }
        .thenByDescending { it.bitRate }
        .thenByDescending { it.original }

    fun select(
        options: List<PikPakQuality>,
        tier: QualityTier,
        caller: HostBusinessCaller = HostBusinessNative,
    ): PikPakQuality? {
        when (val result = pickIndexWithStatus("pikpakQualities.select", options, tier, caller = caller)) {
            is PickResult.Found -> return result.quality
            PickResult.NullResult -> return null
            PickResult.Fallback -> Unit
        }
        return selectLegacy(options, tier)
    }

    private sealed interface PickResult {
        data class Found(val quality: PikPakQuality?) : PickResult
        data object NullResult : PickResult
        data object Fallback : PickResult
    }

    private fun pickIndexWithStatus(op: String, options: List<PikPakQuality>, tier: QualityTier, startedUrl: String? = null, caller: HostBusinessCaller = HostBusinessNative): PickResult {
        val payload = buildJsonObject {
            put("options", buildJsonArray { options.forEach { add(pikPakQualityJson(it)) } })
            put("tierKind", tier.kind)
            put("tierValue", tier.value)
            if (op == "pikpakQualities.shown") {
                put("startedUrl", startedUrl?.let(::JsonPrimitive) ?: JsonNull)
            }
        }
        return when (val result = caller.call(op, payload)) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap(op) { data ->
                    if (data is JsonNull) {
                        null
                    } else {
                        val index = expectIntValue(data, op)
                        if (index !in options.indices) invalidShape("$op 索引=$index")
                        options[index]
                    }
                }
                if (mapped.isSuccess) PickResult.Found(mapped.getOrThrow()) else PickResult.Fallback
            }
            is HostBusinessResult.Failure -> PickResult.Fallback
            HostBusinessResult.Unavailable -> PickResult.Fallback
        }
    }

    internal fun selectLegacy(options: List<PikPakQuality>, tier: QualityTier): PikPakQuality? {
        if (options.isEmpty()) return null
        val ranked = options.sortedWith(rank)
        if (tier.kind == QualityTier.MAX || tier.value <= 0) return ranked.first()
        if (tier.kind == QualityTier.SIDE) {
            val sized = ranked.filter { it.shortSide > 0 }
            val pool = if (sized.isEmpty()) ranked else sized
            return pool.minWith(
                compareBy<PikPakQuality> { abs(it.shortSide - tier.value) }
                    .thenByDescending { it.pixelCount }
                    .thenByDescending { it.bitRate },
            )
        }
        if (tier.kind == QualityTier.RATE) {
            val rated = ranked.filter { it.bitRate > 0 }
            val pool = if (rated.isEmpty()) ranked else rated
            return pool.minWith(
                compareBy<PikPakQuality> { abs(it.bitRate - tier.value) }
                    .thenByDescending { it.pixelCount },
            )
        }
        return ranked.first()
    }

    /**
     * The label names the variant the player was handed. A refreshed list can
     * rank another one first; that one is used only after the user picks it or
     * on the next open.
     */
    fun shown(
        options: List<PikPakQuality>,
        tier: QualityTier,
        startedUrl: String?,
        caller: HostBusinessCaller = HostBusinessNative,
    ): PikPakQuality? {
        when (val result = pickIndexWithStatus("pikpakQualities.shown", options, tier, startedUrl, caller)) {
            is PickResult.Found -> return result.quality
            PickResult.NullResult -> return null
            PickResult.Fallback -> Unit
        }
        return shownLegacy(options, tier, startedUrl)
    }

    internal fun shownLegacy(options: List<PikPakQuality>, tier: QualityTier, startedUrl: String?): PikPakQuality? {
        val started = startedUrl?.let { PikPakPlayback.parse(it) }
        if (started != null) {
            options.firstOrNull { it.mediaId == started.third }?.let { return it }
        }
        return selectLegacy(options, tier)
    }

    fun asVariants(gcid: String, fileId: String, options: List<PikPakQuality>, caller: HostBusinessCaller = HostBusinessNative): List<SourceVariant> {
        when (val result = caller.call("pikpakQualities.asVariants", buildJsonObject {
            put("gcid", gcid)
            put("fileId", fileId)
            put("options", buildJsonArray { options.forEach { add(pikPakQualityJson(it)) } })
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("pikpakQualities.asVariants") { data ->
                    expectJsonArray(data, "pikpakQualities.asVariants").map { toSourceVariant(it) }
                }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return asVariantsLegacy(gcid, fileId, options)
    }

    internal fun asVariantsLegacy(gcid: String, fileId: String, options: List<PikPakQuality>): List<SourceVariant> {
        return options.map { it.variant(gcid, fileId) }
    }

    fun compact(option: PikPakQuality, caller: HostBusinessCaller = HostBusinessNative): String {
        when (val result = caller.call("pikpakQualities.compact", buildJsonObject {
            put("option", pikPakQualityJson(option))
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("pikpakQualities.compact") {
                    expectStringValue(it, "pikpakQualities.compact")
                }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return compactLegacy(option)
    }

    internal fun compactLegacy(option: PikPakQuality): String {
        if (option.shortSide > 0 && !option.original) return "${option.shortSide}p"
        if (option.original && option.shortSide > 0) return "原文件 ${option.shortSide}p"
        if (option.label.isNotBlank()) return option.label
        return if (option.original) "原文件" else "清晰度"
    }

    /**
     * The line under the quality button. 「原文件 1080P」 shows as the
     * resolution alone. A bare 「原文件」 and transcode names stay as they are.
     */
    fun playingLabel(option: PikPakQuality, caller: HostBusinessCaller = HostBusinessNative): String {
        when (val result = caller.call("pikpakQualities.playingLabel", buildJsonObject {
            put("option", pikPakQualityJson(option))
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("pikpakQualities.playingLabel") {
                    expectStringValue(it, "pikpakQualities.playingLabel")
                }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return playingLabelLegacy(option)
    }

    internal fun playingLabelLegacy(option: PikPakQuality): String =
        stripOriginalResolutionLegacy(compactLegacy(option))

    fun stripOriginalResolution(label: String, caller: HostBusinessCaller = HostBusinessNative): String {
        when (val result = caller.call("pikpakQualities.stripOriginalResolution", buildJsonObject {
            put("label", label)
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("pikpakQualities.stripOriginalResolution") {
                    expectStringValue(it, "pikpakQualities.stripOriginalResolution")
                }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return stripOriginalResolutionLegacy(label)
    }

    internal fun stripOriginalResolutionLegacy(label: String): String {
        val match = Regex("""^原文件\s+(\d{3,4}[pP])$""").matchEntire(label.trim()) ?: return label
        return match.groupValues[1]
    }

    /**
     * Only rows the API actually returned. A missing 720p is not added.
     * [includeUnlinked] is for tests that already decided a row is real.
     */
    fun fromDrafts(drafts: List<PikPakVariantDraft>, caller: HostBusinessCaller = HostBusinessNative): List<PikPakQuality> {
        when (val result = caller.call("pikpakQualities.fromDrafts", buildJsonObject {
            put("drafts", buildJsonArray { drafts.forEach { add(pikPakDraftJson(it)) } })
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("pikpakQualities.fromDrafts") { data ->
                    expectJsonArray(data, "pikpakQualities.fromDrafts").map { toPikPakQuality(it) }
                }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return fromDraftsLegacy(drafts)
    }

    internal fun fromDraftsLegacy(drafts: List<PikPakVariantDraft>): List<PikPakQuality> {
        val merged = linkedMapOf<String, PikPakQuality>()
        for (draft in drafts) {
            val key = draft.mediaId?.ifBlank { null } ?: "origin"
            if (!draft.original && draft.mediaId.isNullOrBlank()) continue
            val option = PikPakQuality(
                mediaId = if (draft.original) null else draft.mediaId,
                label = draft.label.ifBlank { if (draft.original) "原文件" else "" },
                width = draft.width.coerceAtLeast(0),
                height = draft.height.coerceAtLeast(0),
                bitRate = draft.bitRate.coerceAtLeast(0),
                original = draft.original,
            )
            val previous = merged[key]
            merged[key] = if (previous == null) option else richer(previous, option)
        }
        return merged.values.sortedWith(rank)
    }

    private fun richer(first: PikPakQuality, second: PikPakQuality): PikPakQuality = PikPakQuality(
        mediaId = first.mediaId ?: second.mediaId,
        label = first.label.ifBlank { second.label },
        width = maxOf(first.width, second.width),
        height = maxOf(first.height, second.height),
        bitRate = maxOf(first.bitRate, second.bitRate),
        original = first.original || second.original,
    )

}

private fun pikpakSideFromLabel(label: String): Int {
    val match = Regex("""(\d{3,4})\s*[pP]""").find(label) ?: return 0
    return match.groupValues[1].toIntOrNull() ?: 0
}

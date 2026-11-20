package com.holyvideo.app.catalog

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlin.math.abs

/**
 * One real media URL from a catalog. Dimensions and bitrate are copied from
 * the JSON or from the path of that same URL. Nothing here invents a second URL.
 */
data class SourceVariant(
    val url: String,
    val width: Int = 0,
    val height: Int = 0,
    val bitRate: Int = 0,
    val contentType: String = "",
    val label: String = "",
    val itag: Int = 0,
    val fps: Int = 0,
    val codec: String = "",
    val videoOnly: Boolean = false,
    val audioItag: Int = 0,
) {
    val shortSide: Int
        get() = when {
            width > 0 && height > 0 -> minOf(width, height)
            width > 0 -> width
            else -> height
        }

    val pixelCount: Long
        get() = if (width > 0 && height > 0) width.toLong() * height.toLong() else 0L

    val playlist: Boolean
        get() {
            val type = contentType.lowercase()
            return type.contains("mpegurl") ||
                type.contains("dash") ||
                url.contains(".m3u8", ignoreCase = true) ||
                url.contains(".mpd", ignoreCase = true)
        }

    val audioOnly: Boolean
        get() = contentType.lowercase().startsWith("audio")
}

data class QualityTier(val kind: String, val value: Int = 0) {
    fun encode(): String = when (kind) {
        SIDE -> "$SIDE:$value"
        RATE -> "$RATE:$value"
        else -> MAX
    }

    companion object {
        const val MAX = "max"
        const val SIDE = "side"
        const val RATE = "rate"
        val HIGHEST = QualityTier(MAX, 0)

        fun decode(raw: String?): QualityTier {
            val text = raw?.trim().orEmpty()
            if (text.isBlank() || text == MAX) return HIGHEST
            val kind = text.substringBefore(':')
            val value = text.substringAfter(':', "").toIntOrNull() ?: return HIGHEST
            if (value <= 0) return HIGHEST
            if (kind != SIDE && kind != RATE) return HIGHEST
            return QualityTier(kind, value)
        }

        fun forVariant(variant: SourceVariant): QualityTier = when {
            variant.shortSide > 0 -> QualityTier(SIDE, variant.shortSide)
            variant.bitRate > 0 -> QualityTier(RATE, variant.bitRate)
            else -> HIGHEST
        }
    }
}

data class QualitySwitch(
    val url: String,
    val seekMs: Long,
    val stayPaused: Boolean,
)

object SourceVariants {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }
    private val sizeInUrl = Regex("""/(\d{2,5})x(\d{2,5})/""")
    private val rank = compareByDescending<SourceVariant> { it.pixelCount }
        .thenByDescending { it.shortSide }
        .thenByDescending { it.bitRate }
        .thenBy { it.url }

    fun cleanLabel(raw: String): String {
        val text = raw.trim()
        if (text.isBlank() || text.length > 24) return ""
        if (text.contains("://") || text.contains('/')) return ""
        if (text.equals("video", true) || text.equals("mp4", true) || text.equals("hls", true)) return ""
        return text
    }

    fun normalize(
        raw: List<SourceVariant>,
        bestUrl: String,
        width: Int,
        height: Int,
        bitRate: Int,
    ): List<SourceVariant> {
        val merged = linkedMapOf<String, SourceVariant>()
        fun add(variant: SourceVariant) {
            val enriched = enrich(variant)
            val direct = enriched.url.startsWith("http://") || enriched.url.startsWith("https://")
            if (!direct && enriched.itag <= 0) return
            val key = if (direct) enriched.url else "itag:${enriched.itag}:${enriched.audioItag}"
            val previous = merged[key]
            merged[key] = if (previous == null) enriched else richer(previous, enriched)
        }
        raw.forEach(::add)
        val bestIsDirect = bestUrl.startsWith("http://") || bestUrl.startsWith("https://")
        if (bestIsDirect && bestUrl !in merged) {
            add(SourceVariant(bestUrl, width, height, bitRate, "video/mp4", ""))
        }
        val best = bestUrl.takeIf { it in merged }
        if (best != null) {
            val current = merged.getValue(best)
            merged[best] = current.copy(
                width = current.width.takeIf { it > 0 } ?: width.coerceAtLeast(0),
                height = current.height.takeIf { it > 0 } ?: height.coerceAtLeast(0),
                bitRate = current.bitRate.takeIf { it > 0 } ?: bitRate.coerceAtLeast(0),
                contentType = current.contentType.ifBlank { "video/mp4" },
            )
        }
        val values = merged.values
        val progressive = values.filter { !it.playlist && !it.audioOnly && (it.url.startsWith("http") || it.itag > 0) }
        val chosen = if (progressive.isNotEmpty()) progressive else values.filter { !it.audioOnly }
        return chosen.sortedWith(rank)
    }

    fun select(variants: List<SourceVariant>, tier: QualityTier): SourceVariant? {
        val pool = variants.filter { it.url.startsWith("http://") || it.url.startsWith("https://") || it.itag > 0 }
        val ranked = if (pool.isNotEmpty() && pool.all { it.itag > 0 && it.url.isBlank() }) {
            pool.sortedWith(
                compareByDescending<SourceVariant> { it.shortSide }
                    .thenBy { codecOrder(it.codec) }
                    .thenByDescending { it.fps }
                    .thenByDescending { it.bitRate },
            )
        } else {
            pool.sortedWith(rank)
        }
        if (ranked.isEmpty()) return null
        if (tier.kind == QualityTier.MAX || tier.value <= 0) return ranked.first()
        if (tier.kind == QualityTier.SIDE) {
            val sized = ranked.filter { it.shortSide > 0 }
            val pool = if (sized.isEmpty()) ranked else sized
            return pool.minWith(
                compareBy<SourceVariant> { abs(it.shortSide - tier.value) }
                    .thenByDescending { it.pixelCount }
                    .thenByDescending { it.bitRate },
            )
        }
        if (tier.kind == QualityTier.RATE) {
            val rated = ranked.filter { it.bitRate > 0 }
            val pool = if (rated.isEmpty()) ranked else rated
            return pool.minWith(
                compareBy<SourceVariant> { abs(it.bitRate - tier.value) }
                    .thenByDescending { it.pixelCount },
            )
        }
        return ranked.first()
    }

    fun encode(variants: List<SourceVariant>): String {
        if (variants.isEmpty()) return ""
        val array = JsonArray(variants.map { variant ->
            JsonObject(
                mapOf(
                    "url" to JsonPrimitive(variant.url),
                    "width" to JsonPrimitive(variant.width),
                    "height" to JsonPrimitive(variant.height),
                    "bitRate" to JsonPrimitive(variant.bitRate),
                    "contentType" to JsonPrimitive(variant.contentType),
                    "label" to JsonPrimitive(variant.label),
                    "itag" to JsonPrimitive(variant.itag),
                    "fps" to JsonPrimitive(variant.fps),
                    "codec" to JsonPrimitive(variant.codec),
                    "videoOnly" to JsonPrimitive(variant.videoOnly),
                    "audioItag" to JsonPrimitive(variant.audioItag),
                ),
            )
        })
        return array.toString()
    }

    fun decode(raw: String?): List<SourceVariant> {
        val text = raw?.trim().orEmpty()
        if (text.isBlank() || text == "[]") return emptyList()
        return try {
            json.parseToJsonElement(text).jsonArray.mapNotNull { element ->
                val obj = element as? JsonObject ?: return@mapNotNull null
                val url = obj.primitive("url")
                val itag = obj.int("itag")
                if (url.isBlank() && itag <= 0) return@mapNotNull null
                SourceVariant(
                    url = url,
                    width = obj.int("width"),
                    height = obj.int("height"),
                    bitRate = obj.int("bitRate"),
                    contentType = obj.primitive("contentType"),
                    label = cleanLabel(obj.primitive("label")),
                    itag = itag,
                    fps = obj.int("fps"),
                    codec = obj.primitive("codec"),
                    videoOnly = obj.bool("videoOnly"),
                    audioItag = obj.int("audioItag"),
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun menuTitle(variant: SourceVariant): String {
        val parts = mutableListOf<String>()
        if (variant.width > 0 && variant.height > 0) {
            parts += "${variant.width}×${variant.height}"
        } else if (variant.shortSide > 0) {
            parts += "${variant.shortSide}p"
        }
        val rate = formatBitrate(variant.bitRate)
        if (rate.isNotBlank()) parts += rate
        if (variant.fps > 0) parts += "${variant.fps}fps"
        if (variant.codec.isNotBlank()) parts += variant.codec.substringBefore('.')
        if (variant.videoOnly) parts += "画面和音轨分开"
        if (variant.label.isNotBlank()) parts += variant.label
        if (variant.playlist && parts.none { it.contains("HLS") || it.contains("DASH") }) {
            parts += if (variant.contentType.contains("dash", true) || variant.url.contains(".mpd", true)) {
                "DASH 播放列表"
            } else {
                "HLS 播放列表"
            }
        }
        if (parts.isEmpty()) parts += "源地址"
        return parts.joinToString(" · ")
    }

    fun compact(variant: SourceVariant): String = when {
        variant.shortSide > 0 -> "${variant.shortSide}p"
        formatBitrate(variant.bitRate).isNotBlank() -> formatBitrate(variant.bitRate)
        variant.label.isNotBlank() -> variant.label
        variant.playlist -> "HLS"
        else -> "源"
    }

    fun formatBitrate(bps: Int): String {
        if (bps <= 0) return ""
        if (bps >= 1_000_000) {
            val tenths = (bps + 50_000) / 100_000
            val whole = tenths / 10
            val frac = tenths % 10
            return if (frac == 0) "$whole Mbps" else "$whole.$frac Mbps"
        }
        return "${bps / 1000} kbps"
    }

    /**
     * Shown in the quality sheet. Single-source catalogs must not sound like
     * they can switch to a lower rung that was never stored.
     */
    fun limitation(variants: List<SourceVariant>, tier: QualityTier): String {
        if (variants.isNotEmpty() && variants.all { it.itag > 0 && it.url.isBlank() }) {
            return "这些档是这次读到的公开流，没有编造更高分辨率。切换会重新准备，并停在当前进度和暂停状态。地址会过期，播放时再取。"
        }
        if (variants.isEmpty()) {
            return "这条没有可播放的地址，所以没有清晰度可以选。"
        }
        if (variants.size == 1) {
            val only = variants.first()
            val described = menuTitle(only)
            return buildString {
                append("目录里只有一条源：$described。")
                append("旧 JSON 如果只写了 best_mp4_url，就只会有这一档，并默认播放它。")
                append("更低清晰度没有出现在 variants 或 video_info.variants 里，这里不会编造地址。")
                append("应用也没有 X 的接口凭据，不能再向源头拉取其它档。")
            }
        }
        val resolved = select(variants, tier)
        return buildString {
            append("这些都是目录里的真实地址。默认播放像素最高、其次码率最高的一档。")
            append("切换时保留当前进度，也保留正在播放或暂停。每一档按自己的地址缓存。")
            if (tier.kind != QualityTier.MAX && resolved != null) {
                val exact = (tier.kind == QualityTier.SIDE && resolved.shortSide == tier.value) ||
                    (tier.kind == QualityTier.RATE && resolved.bitRate == tier.value)
                if (!exact) {
                    append("记住的档位在这条里没有对应源，所以改播现有最接近的一档。")
                }
            }
        }
    }

    private fun codecOrder(codec: String): Int {
        val text = codec.lowercase()
        return when {
            text.startsWith("avc1") || text.contains("h264") -> 0
            text.startsWith("vp9") || text.startsWith("vp09") -> 1
            text.startsWith("av01") || text.contains("av1") -> 2
            else -> 3
        }
    }

    private fun enrich(variant: SourceVariant): SourceVariant {
        if (variant.width > 0 && variant.height > 0) return variant
        val match = sizeInUrl.find(variant.url) ?: return variant
        val width = variant.width.takeIf { it > 0 } ?: match.groupValues[1].toIntOrNull() ?: 0
        val height = variant.height.takeIf { it > 0 } ?: match.groupValues[2].toIntOrNull() ?: 0
        return variant.copy(width = width, height = height)
    }

    private fun richer(first: SourceVariant, second: SourceVariant): SourceVariant = first.copy(
        width = maxOf(first.width, second.width),
        height = maxOf(first.height, second.height),
        bitRate = maxOf(first.bitRate, second.bitRate),
        contentType = first.contentType.ifBlank { second.contentType },
        label = first.label.ifBlank { second.label },
        itag = first.itag.takeIf { it > 0 } ?: second.itag,
        fps = maxOf(first.fps, second.fps),
        codec = first.codec.ifBlank { second.codec },
        videoOnly = first.videoOnly || second.videoOnly,
        audioItag = first.audioItag.takeIf { it > 0 } ?: second.audioItag,
    )

    private fun JsonObject.primitive(key: String): String =
        (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()

    private fun JsonObject.bool(key: String): Boolean =
        (this[key] as? JsonPrimitive)?.contentOrNull.equals("true", true)

    private fun JsonObject.int(key: String): Int =
        (this[key] as? JsonPrimitive)?.intOrNull
            ?: primitive(key).toIntOrNull()
            ?: primitive(key).toDoubleOrNull()?.toInt()
            ?: 0
}

package com.holyvideo.app.catalog

import com.holyvideo.app.business.HostBusinessNative
import com.holyvideo.app.business.HostBusinessResult
import com.holyvideo.app.business.expectJsonArray
import com.holyvideo.app.business.expectStringValue
import com.holyvideo.app.business.strictMap
import com.holyvideo.app.business.toSourceVariant
import com.holyvideo.app.business.toSourceVariantOrNull
import com.holyvideo.app.business.variantJson
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlin.math.abs
import com.holyvideo.app.business.HostBusinessCaller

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

    fun cleanLabel(raw: String, caller: HostBusinessCaller = HostBusinessNative): String {
        if (caller === HostBusinessNative) return cleanLabelLegacy(raw)
        when (val result = caller.call("sourceVariants.cleanLabel", buildJsonObject { put("raw", raw) })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("sourceVariants.cleanLabel") {
                    expectStringValue(it, "sourceVariants.cleanLabel")
                }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return cleanLabelLegacy(raw)
    }

    internal fun cleanLabelLegacy(raw: String): String {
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
        bitRate: Int, caller: HostBusinessCaller = HostBusinessNative
    ): List<SourceVariant> {
        if (caller === HostBusinessNative) return normalizeLegacy(raw, bestUrl, width, height, bitRate)
        when (val result = caller.call("sourceVariants.normalize", buildJsonObject {
            put("raw", buildJsonArray { raw.forEach { add(variantJson(it)) } })
            put("bestUrl", bestUrl)
            put("width", width)
            put("height", height)
            put("bitRate", bitRate)
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("sourceVariants.normalize") { data ->
                    expectJsonArray(data, "sourceVariants.normalize").map(::toSourceVariant)
                }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return normalizeLegacy(raw, bestUrl, width, height, bitRate)
    }

    internal fun normalizeLegacy(
        raw: List<SourceVariant>,
        bestUrl: String,
        width: Int,
        height: Int,
        bitRate: Int,
    ): List<SourceVariant> {
        val merged = linkedMapOf<String, SourceVariant>()
        fun add(variant: SourceVariant) {
            val enriched = enrich(variant)
            if (!retained(enriched.url)) return
            val previous = merged[enriched.url]
            merged[enriched.url] = if (previous == null) enriched else richer(previous, enriched)
        }
        raw.forEach(::add)
        if ((bestUrl.startsWith("http://") || bestUrl.startsWith("https://")) && bestUrl !in merged) {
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
        val progressive = values.filter { !it.playlist && !it.audioOnly }
        val chosen = if (progressive.isNotEmpty()) progressive else values.filter { !it.audioOnly }
        return chosen.sortedWith(rank)
    }

    fun select(
        variants: List<SourceVariant>,
        tier: QualityTier,
        caller: HostBusinessCaller = HostBusinessNative,
    ): SourceVariant? {
        if (caller === HostBusinessNative) return selectLegacy(variants, tier)
        when (val result = callChoice("sourceVariants.select", variants, tier, caller)) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("sourceVariants.select") { toSourceVariantOrNull(it) }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return selectLegacy(variants, tier)
    }

    internal fun selectLegacy(variants: List<SourceVariant>, tier: QualityTier): SourceVariant? {
        return chooseLegacy(variants.filter { it.url.startsWith("http://") || it.url.startsWith("https://") }, tier)
    }

    private fun callChoice(op: String, variants: List<SourceVariant>, tier: QualityTier, caller: HostBusinessCaller = HostBusinessNative): HostBusinessResult {
        return caller.call(op, buildJsonObject {
            put("variants", buildJsonArray { variants.forEach { add(variantJson(it)) } })
            put("tier", buildJsonObject {
                put("kind", tier.kind)
                put("value", tier.value)
            })
        })
    }

    /**
     * Same ranking as [select], and also accepts a session Telegram file url.
     * Those urls are not catalog addresses and are never written by [normalize].
     */
    fun choose(
        variants: List<SourceVariant>,
        tier: QualityTier,
        caller: HostBusinessCaller = HostBusinessNative,
    ): SourceVariant? {
        if (caller === HostBusinessNative) return chooseLegacy(variants, tier)
        when (val result = callChoice("sourceVariants.choose", variants, tier, caller)) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("sourceVariants.choose") { toSourceVariantOrNull(it) }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return chooseLegacy(variants, tier)
    }

    internal fun chooseLegacy(variants: List<SourceVariant>, tier: QualityTier): SourceVariant? {
        val ranked = variants
            .filter { playableReference(it.url) }
            .sortedWith(rank)
        if (ranked.isEmpty()) return null
        if (tier.kind == QualityTier.MAX || tier.value <= 0) return ranked.first()
        if (tier.kind == QualityTier.SIDE) {
            val sized = ranked.filter { it.shortSide > 0 }
            val pool = if (sized.isEmpty()) ranked else sized
            return pool.minWith(
                compareBy<SourceVariant> { abs(it.shortSide.toLong() - tier.value.toLong()) }
                    .thenByDescending { it.pixelCount }
                    .thenByDescending { it.bitRate },
            )
        }
        if (tier.kind == QualityTier.RATE) {
            val rated = ranked.filter { it.bitRate > 0 }
            val pool = if (rated.isEmpty()) ranked else rated
            return pool.minWith(
                compareBy<SourceVariant> { abs(it.bitRate.toLong() - tier.value.toLong()) }
                    .thenByDescending { it.pixelCount },
            )
        }
        return ranked.first()
    }

    private fun playableReference(url: String): Boolean {
        if (url.startsWith("http://") || url.startsWith("https://")) return true
        if (url.startsWith("holyvideo-pp://")) return true
        if (!url.startsWith("holyvideo-tg://")) return false
        return url.removePrefix("holyvideo-tg://").substringBefore('/').toIntOrNull()?.let { it > 0 } == true
    }

    private fun retained(url: String): Boolean {
        if (url.startsWith("http://") || url.startsWith("https://")) return true
        return url.startsWith("holyvideo-pp://")
    }

    fun encode(variants: List<SourceVariant>, caller: HostBusinessCaller = HostBusinessNative): String {
        if (caller === HostBusinessNative) return encodeLegacy(variants)
        when (val result = caller.call("sourceVariants.encode", buildJsonObject {
            put("variants", buildJsonArray { variants.forEach { add(variantJson(it)) } })
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("sourceVariants.encode") {
                    expectStringValue(it, "sourceVariants.encode")
                }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return encodeLegacy(variants)
    }

    internal fun encodeLegacy(variants: List<SourceVariant>): String {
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
                ),
            )
        })
        return array.toString()
    }

    fun decode(raw: String?, caller: HostBusinessCaller = HostBusinessNative): List<SourceVariant> {
        if (caller === HostBusinessNative) return decodeLegacy(raw)
        when (val result = caller.call("sourceVariants.decode", buildJsonObject {
            if (raw == null) put("raw", JsonNull) else put("raw", raw)
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("sourceVariants.decode") { data ->
                    expectJsonArray(data, "sourceVariants.decode").map(::toSourceVariant)
                }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return decodeLegacy(raw)
    }

    internal fun decodeLegacy(raw: String?): List<SourceVariant> {
        val text = raw?.trim().orEmpty()
        if (text.isBlank() || text == "[]") return emptyList()
        return try {
            json.parseToJsonElement(text).jsonArray.mapNotNull { element ->
                val obj = element as? JsonObject ?: return@mapNotNull null
                val url = obj.primitive("url")
                if (url.isBlank()) return@mapNotNull null
                SourceVariant(
                    url = url,
                    width = obj.int("width"),
                    height = obj.int("height"),
                    bitRate = obj.int("bitRate"),
                    contentType = obj.primitive("contentType"),
                    label = cleanLabelLegacy(obj.primitive("label")),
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
    fun limitation(variants: List<SourceVariant>, tier: QualityTier, telegram: Boolean = false): String {
        if (telegram || (variants.isNotEmpty() && variants.all { playableReference(it.url) && !it.url.startsWith("http") })) {
            return telegramLimitation(variants, tier)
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

    private fun telegramLimitation(variants: List<SourceVariant>, tier: QualityTier): String {
        if (variants.isEmpty()) {
            return "Telegram 没有返回这条的清晰度。这里不会编造档位。"
        }
        if (variants.size == 1) {
            val only = menuTitle(variants.first())
            return "Telegram 这条只有一个视频文件：$only。没有其它清晰度，这里不会编造档位。"
        }
        val resolved = choose(variants, tier)
        return buildString {
            append("这些是这条 Telegram 消息里实际存在的原文件和其它清晰度。默认播放像素最高的一档。")
            append("切换时保留当前进度。没有的档不会编造。")
            if (tier.kind == QualityTier.SIDE && resolved != null && resolved.shortSide != tier.value) {
                append("记住的档位在这条里没有对应文件，所以改播现有最接近的一档。")
            }
        }
    }

    /**
     * Short line under the quality choices. The long [limitation] text stays for callers
     * that still want the full explanation.
     */
    fun sheetNote(variants: List<SourceVariant>, tier: QualityTier, telegram: Boolean = false, pikpak: Boolean = false): String {
        if (pikpak) return pikpakSheetNote(variants, tier)
        if (telegram || (variants.isNotEmpty() && variants.all { playableReference(it.url) && !it.url.startsWith("http") })) {
            return telegramSheetNote(variants, tier)
        }
        if (variants.isEmpty()) return "这条没有可播放的地址，所以没有清晰度可以选。"
        if (variants.size == 1) return "目录里只有这一档，不会编造更低的地址。"
        val base = "这些是目录里的真实地址。默认最高，切换保留进度和播放状态。"
        val resolved = select(variants, tier)
        val missed = tier.kind != QualityTier.MAX && resolved != null && !exactTier(tier, resolved)
        return if (missed) "$base 记住的档这条没有，改播现有最接近的。" else base
    }

    private fun pikpakSheetNote(variants: List<SourceVariant>, tier: QualityTier): String {
        if (variants.isEmpty()) return "网盘没有返回这条的清晰度。这里不会编造档位。"
        if (variants.size == 1) return "这条只有网盘返回的一个清晰度，不会编造其它档。"
        val base = "这些是网盘返回的清晰度。默认最高，切换保留进度。"
        val resolved = choose(variants, tier)
        val missed = tier.kind == QualityTier.SIDE && resolved != null && resolved.shortSide != tier.value
        return if (missed) "$base 记住的档这条没有，改播现有最接近的。" else base
    }

    private fun telegramSheetNote(variants: List<SourceVariant>, tier: QualityTier): String {
        if (variants.isEmpty()) return "Telegram 没有返回这条的清晰度。这里不会编造档位。"
        if (variants.size == 1) return "这条只有一个视频文件，不会编造其它档。"
        val base = "这些是这条消息里的文件。默认最高，切换保留进度。"
        val resolved = choose(variants, tier)
        val missed = tier.kind == QualityTier.SIDE && resolved != null && resolved.shortSide != tier.value
        return if (missed) "$base 记住的档这条没有，改播现有最接近的。" else base
    }

    private fun exactTier(tier: QualityTier, resolved: SourceVariant): Boolean {
        return (tier.kind == QualityTier.SIDE && resolved.shortSide == tier.value) ||
            (tier.kind == QualityTier.RATE && resolved.bitRate == tier.value)
    }

    private fun enrich(variant: SourceVariant): SourceVariant {
        if (variant.width > 0 && variant.height > 0) return variant
        val match = sizeInUrl.find(variant.url) ?: return variant
        val width = variant.width.takeIf { it > 0 } ?: match.groupValues[1].toIntOrNull() ?: 0
        val height = variant.height.takeIf { it > 0 } ?: match.groupValues[2].toIntOrNull() ?: 0
        return variant.copy(width = width, height = height)
    }

    private fun richer(first: SourceVariant, second: SourceVariant): SourceVariant = SourceVariant(
        url = first.url,
        width = maxOf(first.width, second.width),
        height = maxOf(first.height, second.height),
        bitRate = maxOf(first.bitRate, second.bitRate),
        contentType = first.contentType.ifBlank { second.contentType },
        label = first.label.ifBlank { second.label },
    )

    private fun JsonObject.primitive(key: String): String =
        (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()

    private fun JsonObject.int(key: String): Int =
        (this[key] as? JsonPrimitive)?.intOrNull
            ?: primitive(key).toIntOrNull()
            ?: primitive(key).toDoubleOrNull()?.toInt()
            ?: 0
}

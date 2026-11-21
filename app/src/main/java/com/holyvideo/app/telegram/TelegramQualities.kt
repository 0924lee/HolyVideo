package com.holyvideo.app.telegram

import com.holyvideo.app.catalog.QualityTier
import com.holyvideo.app.catalog.SourceVariant
import kotlin.math.abs

/**
 * Real files on one Telegram message. File ids live only in this process.
 * Nothing here invents a rung the message did not return.
 */
data class TelegramQualityInput(
    val fileId: Int,
    val width: Int = 0,
    val height: Int = 0,
    val original: Boolean = false,
    val expected: Long = 0L,
)

data class TelegramQualityOption(
    val fileId: Int,
    val width: Int,
    val height: Int,
    val original: Boolean,
    val expected: Long,
) {
    val shortSide: Int
        get() = when {
            width > 0 && height > 0 -> minOf(width, height)
            width > 0 -> width
            else -> height
        }

    val pixelCount: Long
        get() = if (width > 0 && height > 0) width.toLong() * height.toLong() else 0L

    fun variant(): SourceVariant = SourceVariant(
        url = TelegramPlayback.streamUrl(fileId),
        width = width,
        height = height,
        contentType = "video/mp4",
        label = if (original) "原文件" else "",
    )
}

object TelegramQualities {
    private val rank = compareByDescending<TelegramQualityOption> { it.pixelCount }
        .thenByDescending { it.original }
        .thenByDescending { it.shortSide }
        .thenBy { it.fileId }

    fun build(parts: List<TelegramQualityInput>): List<TelegramQualityOption> {
        val merged = linkedMapOf<Int, TelegramQualityOption>()
        for (part in parts) {
            if (part.fileId <= 0) continue
            val option = TelegramQualityOption(
                fileId = part.fileId,
                width = part.width.coerceAtLeast(0),
                height = part.height.coerceAtLeast(0),
                original = part.original,
                expected = part.expected.coerceAtLeast(0L),
            )
            val previous = merged[option.fileId]
            merged[option.fileId] = if (previous == null) option else richer(previous, option)
        }
        return merged.values.sortedWith(rank)
    }

    fun select(options: List<TelegramQualityOption>, tier: QualityTier): TelegramQualityOption? {
        if (options.isEmpty()) return null
        val ranked = options.sortedWith(rank)
        if (tier.kind == QualityTier.MAX || tier.value <= 0) return ranked.first()
        if (tier.kind == QualityTier.SIDE) {
            val sized = ranked.filter { it.shortSide > 0 }
            val pool = if (sized.isEmpty()) ranked else sized
            return pool.minWith(
                compareBy<TelegramQualityOption> { abs(it.shortSide - tier.value) }
                    .thenByDescending { it.pixelCount }
                    .thenByDescending { it.original },
            )
        }
        return ranked.first()
    }

    fun asVariants(options: List<TelegramQualityOption>): List<SourceVariant> = options.map { it.variant() }

    fun compact(option: TelegramQualityOption): String {
        if (option.shortSide > 0) return "${option.shortSide}p"
        return if (option.original) "原文件" else "清晰度"
    }

    private fun richer(first: TelegramQualityOption, second: TelegramQualityOption): TelegramQualityOption {
        return TelegramQualityOption(
            fileId = first.fileId,
            width = maxOf(first.width, second.width),
            height = maxOf(first.height, second.height),
            original = first.original || second.original,
            expected = maxOf(first.expected, second.expected),
        )
    }
}

package com.holyvideo.app.catalog

/**
 * User-facing playback preferences that GSY's Exo2/Media3 kernel can actually apply.
 * Defaults match the behavior before this screen existed.
 */
data class PlayerSettings(
    val speed: Float = 1f,
    val loop: Boolean = true,
    val longPressSpeed: Boolean = false,
    val autoplay: Boolean = true,
    val resumePosition: Boolean = false,
    val prefetch: Boolean = true,
    val releaseOnAudioFocusLoss: Boolean = true,
    val scale: ScaleMode = ScaleMode.AUTO,
    val landscapeHideMs: Long = PlayerChrome.AUTO_HIDE_MS,
    val followSensor: Boolean = false,
    val keepScreenOn: Boolean = false,
    val rememberQuality: Boolean = true,
    val cacheLimitMb: Int = DEFAULT_CACHE_MB,
    val confirmMobileData: Boolean = false,
) {
    fun normalized(): PlayerSettings = copy(
        speed = coerceSpeed(speed),
        landscapeHideMs = coerceHideMs(landscapeHideMs),
        cacheLimitMb = coerceCacheMb(cacheLimitMb),
    )

    companion object {
        const val DEFAULT_CACHE_MB = 256
        const val LONG_PRESS_SPEED = 2f
        const val RESUME_MIN_MS = 3_000L
        const val RESUME_END_MARGIN_MS = 2_000L
        const val RESUME_LIMIT = 80

        val SPEEDS = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
        val HIDE_OPTIONS_MS = listOf(3_000L, 4_000L, 6_000L, 8_000L, 0L)
        val CACHE_OPTIONS_MB = listOf(128, 256, 512)

        fun coerceSpeed(value: Float): Float = SPEEDS.minBy { kotlin.math.abs(it - value) }

        fun coerceHideMs(value: Long): Long = HIDE_OPTIONS_MS.minBy { kotlin.math.abs(it - value) }

        fun coerceCacheMb(value: Int): Int = CACHE_OPTIONS_MB.minBy { kotlin.math.abs(it - value) }

        fun memoryKey(catalogId: String, itemKey: String): String = "$catalogId\u001f$itemKey"

        /**
         * @return 0 when resume is off, the saved point is still at the start, or it is already at the end.
         */
        fun resumeSeek(savedMs: Long, durationMs: Long, enabled: Boolean): Long {
            if (!enabled || savedMs < RESUME_MIN_MS) return 0L
            if (durationMs > 0L && savedMs >= durationMs - RESUME_END_MARGIN_MS) return 0L
            return savedMs
        }

        fun rememberPosition(
            existing: Map<String, Long>,
            key: String,
            positionMs: Long,
            limit: Int = RESUME_LIMIT,
        ): Map<String, Long> {
            if (key.isBlank() || '\n' in key || '\t' in key || positionMs < 1_000L) return existing
            val ordered = LinkedHashMap<String, Long>()
            ordered[key] = positionMs
            for ((savedKey, savedMs) in existing) {
                if (savedKey == key) continue
                if (ordered.size >= limit) break
                ordered[savedKey] = savedMs
            }
            return ordered
        }

        fun encodeResumeMap(entries: Map<String, Long>): String {
            return entries.entries.mapNotNull { (key, position) ->
                if (key.isBlank() || '\n' in key || '\t' in key || position < 0L) null
                else "$key\t$position"
            }.joinToString("\n")
        }

        fun decodeResumeMap(raw: String?): Map<String, Long> {
            if (raw.isNullOrBlank()) return emptyMap()
            val ordered = LinkedHashMap<String, Long>()
            raw.lineSequence().forEach { line ->
                val tab = line.indexOf('\t')
                if (tab <= 0) return@forEach
                val key = line.substring(0, tab)
                val position = line.substring(tab + 1).toLongOrNull() ?: return@forEach
                if (position >= 0L) ordered[key] = position
            }
            return ordered
        }

        fun speedLabel(speed: Float): String {
            val canonical = coerceSpeed(speed)
            val text = if (canonical % 1f == 0f) canonical.toInt().toString() else canonical.toString()
            return "${text}×"
        }
    }
}

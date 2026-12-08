package com.holyvideo.app.catalog

/**
 * User-facing playback preferences that GSY's Exo2/Media3 kernel can actually apply.
 * Defaults match the behavior before this screen existed.
 */
data class PlayerSettings(
    val speed: Float = 1f,
    val loop: Boolean = true,
    /** When loop is off, advance to the next clip/episode after ending. */
    val autoNext: Boolean = true,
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
    /** Muted one-slot prepare of the next X http(s) item. Off restores byte prefetch plus release-then-prepare. */
    val xWarm: Boolean = true,
    /** Detailed playback log. Off does not append event lines. */
    val debugLog: Boolean = false,
    /** Resource-card photos. Off keeps the source icon and does not fetch a cover. */
    val coverPreviews: Boolean = true,
) {
    fun normalized(): PlayerSettings = copy(
        speed = coerceSpeed(speed),
        landscapeHideMs = coerceHideMs(landscapeHideMs),
        cacheLimitMb = coerceCacheMb(cacheLimitMb),
    )

    companion object {
        const val DEFAULT_CACHE_MB = 256
        const val CACHE_STEP_MB = 128
        const val CACHE_MIN_MB = 128
        const val CACHE_MAX_MB = 10 * 1024
        const val CACHE_STEP_COUNT = (CACHE_MAX_MB - CACHE_MIN_MB) / CACHE_STEP_MB + 1
        const val LONG_PRESS_SPEED = 2f
        const val RESUME_MIN_MS = 3_000L
        const val RESUME_END_MARGIN_MS = 2_000L
        const val RESUME_LIMIT = 80

        val SPEEDS = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
        val HIDE_OPTIONS_MS = listOf(3_000L, 4_000L, 6_000L, 8_000L, 0L)

        fun coerceSpeed(value: Float): Float = SPEEDS.minBy { kotlin.math.abs(it - value) }

        fun coerceHideMs(value: Long): Long = HIDE_OPTIONS_MS.minBy { kotlin.math.abs(it - value) }

        /**
         * Snaps to a 128MB step from 128MB through 10GB. The old 128/256/512 choices
         * are already on that grid, so a stored value from the button row stays put.
         * Values at or below the minimum become 128. Values at or above 10GB become 10GB.
         * A tie between two steps rounds up. The comparison happens before any addition,
         * so [Int.MAX_VALUE] cannot overflow the step math.
         */
        fun coerceCacheMb(value: Int): Int {
            if (value <= CACHE_MIN_MB) return CACHE_MIN_MB
            if (value >= CACHE_MAX_MB) return CACHE_MAX_MB
            val steps = (value + CACHE_STEP_MB / 2) / CACHE_STEP_MB
            return steps * CACHE_STEP_MB
        }

        fun readCacheMb(stored: Int?): Int = coerceCacheMb(stored ?: DEFAULT_CACHE_MB)

        /**
         * Keep [loaded] except for fields that [edited] changed relative to the
         * snapshot the screen was showing. A late disk read must not wipe a
         * toggle the user already moved, and a toggle made on a stale default
         * snapshot must not wipe the rest of the saved settings.
         */
        fun mergeEdit(base: PlayerSettings, edited: PlayerSettings, loaded: PlayerSettings): PlayerSettings {
            fun <T> pick(from: T, changed: T, stored: T): T = if (changed != from) changed else stored
            return loaded.copy(
                speed = pick(base.speed, edited.speed, loaded.speed),
                loop = pick(base.loop, edited.loop, loaded.loop),
                autoNext = pick(base.autoNext, edited.autoNext, loaded.autoNext),
                longPressSpeed = pick(base.longPressSpeed, edited.longPressSpeed, loaded.longPressSpeed),
                autoplay = pick(base.autoplay, edited.autoplay, loaded.autoplay),
                resumePosition = pick(base.resumePosition, edited.resumePosition, loaded.resumePosition),
                prefetch = pick(base.prefetch, edited.prefetch, loaded.prefetch),
                releaseOnAudioFocusLoss = pick(
                    base.releaseOnAudioFocusLoss,
                    edited.releaseOnAudioFocusLoss,
                    loaded.releaseOnAudioFocusLoss,
                ),
                scale = pick(base.scale, edited.scale, loaded.scale),
                landscapeHideMs = pick(base.landscapeHideMs, edited.landscapeHideMs, loaded.landscapeHideMs),
                followSensor = pick(base.followSensor, edited.followSensor, loaded.followSensor),
                keepScreenOn = pick(base.keepScreenOn, edited.keepScreenOn, loaded.keepScreenOn),
                rememberQuality = pick(base.rememberQuality, edited.rememberQuality, loaded.rememberQuality),
                cacheLimitMb = pick(base.cacheLimitMb, edited.cacheLimitMb, loaded.cacheLimitMb),
                confirmMobileData = pick(base.confirmMobileData, edited.confirmMobileData, loaded.confirmMobileData),
                xWarm = pick(base.xWarm, edited.xWarm, loaded.xWarm),
                debugLog = pick(base.debugLog, edited.debugLog, loaded.debugLog),
                coverPreviews = pick(base.coverPreviews, edited.coverPreviews, loaded.coverPreviews),
            ).normalized()
        }

        fun cacheStepIndex(mb: Int): Int = (coerceCacheMb(mb) - CACHE_MIN_MB) / CACHE_STEP_MB

        fun cacheMbForStep(index: Int): Int {
            val clamped = index.coerceIn(0, CACHE_STEP_COUNT - 1)
            return CACHE_MIN_MB + clamped * CACHE_STEP_MB
        }

        fun cacheLabel(mb: Int): String {
            val safe = coerceCacheMb(mb)
            return if (safe % 1024 == 0) "${safe / 1024} GB" else "$safe MB"
        }

        /** Bytes passed to Media3. Multiplication stays in [Long] so 10GB does not wrap. */
        fun cacheBytes(mb: Int): Long = coerceCacheMb(mb).toLong() * 1024L * 1024L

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

        /** 0 is a real choice, the last stop, not a missing number of seconds. */
        fun hideLabel(ms: Long): String {
            val canonical = coerceHideMs(ms)
            return if (canonical <= 0L) "不隐藏" else "${canonical / 1000} 秒"
        }
    }
}

package com.holyvideo.app.catalog

object PlaybackPlan {
    fun switchQuality(
        variants: List<SourceVariant>,
        tier: QualityTier,
        positionMs: Long,
        wasPaused: Boolean,
    ): QualitySwitch? {
        val chosen = SourceVariants.select(variants, tier) ?: return null
        if (!chosen.url.startsWith("http://") && !chosen.url.startsWith("https://")) return null
        return QualitySwitch(
            url = chosen.url,
            seekMs = positionMs.coerceAtLeast(0L),
            stayPaused = wasPaused,
        )
    }
}

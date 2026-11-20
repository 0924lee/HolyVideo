package com.holyvideo.app.data

import com.holyvideo.app.catalog.QualityTier
import com.holyvideo.app.catalog.SourceVariant
import com.holyvideo.app.catalog.SourceVariants

fun ClipEntity.playbackVariants(): List<SourceVariant> = SourceVariants.normalize(
    SourceVariants.decode(variantsJson),
    mp4Url,
    width,
    height,
    bitRate,
)

fun ClipEntity.canPlay(): Boolean =
    mp4Url.startsWith("http://") || mp4Url.startsWith("https://") || mediaType == "youtube"

fun ClipEntity.playbackUrl(tier: QualityTier): String {
    val selected = SourceVariants.select(playbackVariants(), tier)?.url.orEmpty()
    return if (selected.startsWith("http://") || selected.startsWith("https://")) selected else mp4Url
}

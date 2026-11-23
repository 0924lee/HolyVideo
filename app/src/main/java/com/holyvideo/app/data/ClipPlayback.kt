package com.holyvideo.app.data

import com.holyvideo.app.catalog.QualityTier
import com.holyvideo.app.catalog.SourceVariant
import com.holyvideo.app.catalog.SourceVariants
import com.holyvideo.app.catalog.directlyPlayable

fun ClipEntity.playbackVariants(): List<SourceVariant> = SourceVariants.normalize(
    SourceVariants.decode(variantsJson),
    mp4Url,
    width,
    height,
    bitRate,
)

fun ClipEntity.canPlay(): Boolean = directlyPlayable(mediaType, mp4Url)

fun ClipEntity.playbackUrl(tier: QualityTier): String {
    val selected = playbackSelection(tier)?.url.orEmpty()
    return if (selected.startsWith("http://") || selected.startsWith("https://")) selected else mp4Url
}

fun ClipEntity.playbackSelection(tier: QualityTier): SourceVariant? {
    return SourceVariants.select(playbackVariants(), tier)
}

package com.holyvideo.app.cms

/**
 * Decides how much of an encrypted progressive MP4 must be fetched before ExoPlayer
 * can start. Fast-start (moov-before-mdat) only needs the moov region for an index;
 * fragmented or unreadable layouts fall back to a whole-file decrypt under a hard cap.
 * Behaviour matches the HGhubX 3.7.0 range+index path; this file is written independently.
 */
internal object CmsCencOpenPlan {
    const val WHOLE_FILE_LIMIT = 32L * 1024L * 1024L
    const val MAX_MOOV = 16L * 1024L * 1024L
    /** Bytes of clear media to warm ahead of a swipe (head window). */
    const val WARM_HEAD_BYTES = 2L * 1024L * 1024L

    /**
     * How many bytes [CmsCencDataSource.open] / warm HTTP open must report to ExoPlayer.
     * Always the full remaining span — never the in-memory [CmsCencSessions.OPEN_CHUNK].
     */
    fun openSpanLength(position: Long, dataSpecLength: Long, totalLength: Long): Long {
        val maxLen = (totalLength - position).coerceAtLeast(0L)
        return if (dataSpecLength > 0L) minOf(dataSpecLength, maxLen) else maxLen
    }

    /**
     * Clear progressive warm open: report full remaining when [totalLength] is known;
     * otherwise [unset] so ExoPlayer keeps reading after the cached prefix.
     * Never report the warm window size as the whole resource.
     */
    fun warmOpenSpan(
        position: Long,
        dataSpecLength: Long,
        totalLength: Long?,
        unset: Long = -1L,
    ): Long {
        if (dataSpecLength > 0L) return dataSpecLength
        if (totalLength != null && totalLength > position) return totalLength - position
        return unset
    }

    sealed class Material {
        /** Fetch `[0, endExclusive)` then build a sample index (no whole-file decrypt). */
        data class PrefixIndex(val endExclusive: Long) : Material()
        /** Fetch `[start, endExclusive)` as a moov-only slice, then index. */
        data class MoovSliceIndex(val start: Long, val endExclusive: Long) : Material()
        /** Download and decrypt the entire object (fragmented / last-resort). */
        data class WholeFile(val length: Long) : Material()
    }

    fun material(
        layout: CmsMp4Cenc.Layout,
        probeBytes: Int,
        totalLength: Long,
        wholeLimit: Long = WHOLE_FILE_LIMIT,
    ): Material {
        require(totalLength > 0L) { "无法确定加密片子长度。" }
        return when (layout) {
            is CmsMp4Cenc.Layout.MoovComplete -> {
                // Probe already holds the whole object: decrypting in memory is free.
                if (probeBytes.toLong() >= totalLength && totalLength <= wholeLimit) {
                    Material.WholeFile(totalLength)
                } else {
                    Material.PrefixIndex(layout.end.coerceAtLeast(1L))
                }
            }
            is CmsMp4Cenc.Layout.NeedMoovRange -> {
                val end = (layout.endExclusive ?: (layout.start + MAX_MOOV)).coerceAtMost(totalLength)
                if (end <= layout.start) error("MP4 moov 范围无效。")
                if (end - layout.start > MAX_MOOV) error("MP4 moov 超过安全上限。")
                if (layout.start == 0L) {
                    Material.PrefixIndex(end)
                } else {
                    Material.MoovSliceIndex(layout.start, end)
                }
            }
            is CmsMp4Cenc.Layout.Fragmented -> {
                if (totalLength > wholeLimit) error("加密片子超过本地解密上限。")
                Material.WholeFile(totalLength)
            }
            is CmsMp4Cenc.Layout.NotMp4 -> error("不是可解密的 MP4。")
        }
    }

    /** Neighbor episode indices to resolve and warm, next-first then previous. */
    fun warmIndices(current: Int, episodeCount: Int, radius: Int = 2): List<Int> {
        if (episodeCount <= 0 || current !in 0 until episodeCount) return emptyList()
        val out = ArrayList<Int>(radius * 2)
        for (delta in 1..radius) {
            val ahead = current + delta
            if (ahead < episodeCount) out.add(ahead)
        }
        for (delta in 1..radius) {
            val behind = current - delta
            if (behind >= 0) out.add(behind)
        }
        return out
    }
}

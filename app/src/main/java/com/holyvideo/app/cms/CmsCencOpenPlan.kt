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
    const val WARM_HEAD_BYTES = 8L * 1024L * 1024L
    /** Neighbor episodes to warm ahead of the current one (byte warm only). */
    const val WARM_AHEAD = 6
    /** Neighbor episodes to warm behind the current one. */
    const val WARM_BEHIND = 2
    /**
     * Max concurrent neighbor media-warm downloads. Next episode is opened by the
     * standby player and is excluded from this queue; remaining targets share these slots
     * in priority order (closer ahead first).
     */
    const val WARM_CONCURRENCY = 1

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

    /**
     * Neighbor episode indices in priority order: next-first, then further ahead,
     * then previous (lowest priority). Default: [WARM_AHEAD] ahead and [WARM_BEHIND] behind.
     */
    fun warmIndices(
        current: Int,
        episodeCount: Int,
        ahead: Int = WARM_AHEAD,
        behind: Int = WARM_BEHIND,
    ): List<Int> {
        if (episodeCount <= 0 || current !in 0 until episodeCount) return emptyList()
        val out = ArrayList<Int>(ahead + behind)
        for (delta in 1..ahead) {
            val next = current + delta
            if (next < episodeCount) out.add(next)
        }
        for (delta in 1..behind) {
            val prev = current - delta
            if (prev >= 0) out.add(prev)
        }
        return out
    }

    /**
     * Media-warm targets in the same priority order as [warmIndices].
     * When [skipNext] is true (default), drops current+1 so the standby player
     * can open the next episode without a competing 8 MiB head warm.
     */
    fun warmMediaTargets(
        current: Int,
        episodeCount: Int,
        ahead: Int = WARM_AHEAD,
        behind: Int = WARM_BEHIND,
        skipNext: Boolean = true,
    ): List<Int> {
        val all = warmIndices(current, episodeCount, ahead, behind)
        if (!skipNext) return all
        val next = current + 1
        return all.filter { it != next }
    }

    /** Indices among [active] that fell outside the rolling [window]. */
    fun warmOutOfWindow(active: Collection<Int>, window: Collection<Int>): List<Int> {
        if (active.isEmpty()) return emptyList()
        val keep = window.toHashSet()
        return active.filter { it !in keep }
    }
}

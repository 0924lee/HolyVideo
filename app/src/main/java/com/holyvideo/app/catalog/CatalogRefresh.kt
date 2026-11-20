package com.holyvideo.app.catalog

import com.holyvideo.app.data.ClipEntity

data class RefreshItemResult(
    val kind: RefreshKind,
    val message: String,
)

enum class RefreshKind {
    Updated,
    Retained,
    Failed,
    Skipped,
    Auth,
    Cancelled,
}

data class MergeResult(
    val clips: List<ClipEntity>,
    val added: Int,
    val refreshed: Int,
    val kept: Int,
)

data class BatchProgress(
    val succeeded: Int = 0,
    val retained: Int = 0,
    val failed: Int = 0,
    val skipped: Int = 0,
    val stop: Stop? = null,
) {
    enum class Stop { Auth, Cancel }

    fun summary(): String = "成功 $succeeded，保留 $retained，失败 $failed，跳过 $skipped。"
}

object CatalogRefresh {
    const val BETWEEN_ACCOUNTS_MS = 1_500L
    const val BETWEEN_CATALOGS_MS = 2_000L
    const val RATE_LIMIT_BACKOFF_MS = 8_000L
    const val RATE_LIMIT_RETRIES = 1

    fun bundledContentStays(refreshedAt: Long): Boolean = refreshedAt > 0L

    fun clipsToStore(existing: List<ClipEntity>, incoming: List<ClipEntity>, kind: RefreshKind): List<ClipEntity>? {
        if (kind != RefreshKind.Updated || incoming.isEmpty()) return null
        return merge(existing, incoming).clips
    }

    fun merge(existing: List<ClipEntity>, incoming: List<ClipEntity>): MergeResult {
        val byKey = linkedMapOf<String, ClipEntity>()
        existing.forEach { clip -> byKey[clip.itemKey] = clip }
        var added = 0
        var refreshed = 0
        incoming.forEach { clip ->
            val previous = byKey[clip.itemKey]
            if (previous == null) {
                byKey[clip.itemKey] = clip
                added++
            } else {
                byKey[clip.itemKey] = prefer(previous, clip)
                refreshed++
            }
        }
        val kept = existing.count { clip -> incoming.none { it.itemKey == clip.itemKey } }
        val clips = byKey.values
            .sortedWith(compareByDescending<ClipEntity> { it.createdAtEpochMs }.thenBy { it.sortIndex })
            .mapIndexed { index, clip -> clip.copy(sortIndex = index) }
        return MergeResult(clips, added, refreshed, kept)
    }

    fun note(progress: BatchProgress, kind: RefreshKind): BatchProgress {
        if (progress.stop != null) return progress
        return when (kind) {
            RefreshKind.Updated -> progress.copy(succeeded = progress.succeeded + 1)
            RefreshKind.Retained -> progress.copy(retained = progress.retained + 1)
            RefreshKind.Failed -> progress.copy(failed = progress.failed + 1)
            RefreshKind.Skipped -> progress.copy(skipped = progress.skipped + 1)
            RefreshKind.Auth -> progress.copy(failed = progress.failed + 1, stop = BatchProgress.Stop.Auth)
            RefreshKind.Cancelled -> progress.copy(stop = BatchProgress.Stop.Cancel)
        }
    }

    private fun prefer(previous: ClipEntity, incoming: ClipEntity): ClipEntity {
        val incomingUrl = incoming.mp4Url.startsWith("http://") || incoming.mp4Url.startsWith("https://")
        return incoming.copy(
            catalogId = previous.catalogId,
            mp4Url = if (incomingUrl) incoming.mp4Url else previous.mp4Url,
            variantsJson = if (incomingUrl && incoming.variantsJson.isNotBlank()) incoming.variantsJson else previous.variantsJson,
            previewImageUrl = incoming.previewImageUrl.takeIf { it.startsWith("http") } ?: previous.previewImageUrl,
            bitRate = incoming.bitRate.takeIf { it > 0 } ?: previous.bitRate,
            width = incoming.width.takeIf { it > 0 } ?: previous.width,
            height = incoming.height.takeIf { it > 0 } ?: previous.height,
            account = incoming.account.ifBlank { previous.account },
            postUrl = incoming.postUrl.ifBlank { previous.postUrl },
            caption = incoming.caption.ifBlank { previous.caption },
        )
    }
}

package com.holyvideo.app.catalog

import com.holyvideo.app.business.HostBusinessNative
import com.holyvideo.app.business.HostBusinessResult
import com.holyvideo.app.business.catalogEntityJson
import com.holyvideo.app.business.clipEntityJson
import com.holyvideo.app.business.expectJsonArray
import com.holyvideo.app.business.expectJsonObject
import com.holyvideo.app.business.expectStringValue
import com.holyvideo.app.business.invalidShape
import com.holyvideo.app.business.objInt
import com.holyvideo.app.business.requiredField
import com.holyvideo.app.business.strictMap
import com.holyvideo.app.business.toCatalogEntity
import com.holyvideo.app.business.toClipEntity
import com.holyvideo.app.data.CatalogEntity
import com.holyvideo.app.data.ClipEntity
import com.holyvideo.app.data.canPlay
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import com.holyvideo.app.business.HostBusinessCaller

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

data class RefreshWrite(
    val clips: List<ClipEntity>?,
    val removed: Int,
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

    /**
     * A complete successful fetch replaces the catalog, even when the new list is empty.
     * Anything short of that returns null and the caller must leave the old rows in place.
     */
    fun writeFor(
        existing: List<ClipEntity>,
        incoming: List<ClipEntity>,
        complete: Boolean,
        kind: RefreshKind, caller: HostBusinessCaller = HostBusinessNative
    ): RefreshWrite {
        when (val result = caller.call("catalogRefresh.writeFor", buildJsonObject {
            put("existing", buildJsonArray { existing.forEach { add(clipEntityJson(it)) } })
            put("incoming", buildJsonArray { incoming.forEach { add(clipEntityJson(it)) } })
            put("complete", complete)
            put("kind", kind.name)
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("catalogRefresh.writeFor") { data ->
                    val obj = expectJsonObject(data, "catalogRefresh.writeFor")
                    val what = "catalogRefresh.writeFor"
                    val clipsElement = requiredField(obj, "clips", what)
                    val clips = if (clipsElement is JsonNull) {
                        null
                    } else {
                        expectJsonArray(clipsElement, "$what.clips").map { toClipEntity(it) }
                    }
                    val removed = objInt(obj, "removed", what)
                    if (removed < 0) invalidShape("$what.removed=$removed")
                    RefreshWrite(clips, removed)
                }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return writeForLegacy(existing, incoming, complete, kind)
    }

    internal fun writeForLegacy(
        existing: List<ClipEntity>,
        incoming: List<ClipEntity>,
        complete: Boolean,
        kind: RefreshKind,
    ): RefreshWrite {
        if (kind != RefreshKind.Updated || !complete) return RefreshWrite(null, 0)
        val clips = incoming
            .sortedWith(compareByDescending<ClipEntity> { it.createdAtEpochMs }.thenBy { it.itemKey })
            .mapIndexed { index, clip -> clip.copy(sortIndex = index) }
        val incomingKeys = clips.map { it.itemKey }.toSet()
        val removed = existing.count { it.itemKey !in incomingKeys }
        return RefreshWrite(clips, removed)
    }

    fun rowAfter(catalog: CatalogEntity, clips: List<ClipEntity>, now: Long, caller: HostBusinessCaller = HostBusinessNative): CatalogEntity {
        when (val result = caller.call("catalogRefresh.rowAfter", buildJsonObject {
            put("catalog", catalogEntityJson(catalog))
            put("clips", buildJsonArray { clips.forEach { add(clipEntityJson(it)) } })
            put("now", now)
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("catalogRefresh.rowAfter") { toCatalogEntity(it) }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return rowAfterLegacy(catalog, clips, now)
    }

    internal fun rowAfterLegacy(catalog: CatalogEntity, clips: List<ClipEntity>, now: Long): CatalogEntity {
        return catalog.copy(
            clipCount = clips.size,
            playableCount = clips.count { it.canPlay() },
            refreshedAt = now,
            coverUrl = CatalogCover.fromFirst(clips),
        )
    }

    fun note(progress: BatchProgress, kind: RefreshKind, caller: HostBusinessCaller = HostBusinessNative): BatchProgress {
        when (val result = caller.call("catalogRefresh.note", buildJsonObject {
            put("progress", buildJsonObject {
                put("succeeded", progress.succeeded)
                put("retained", progress.retained)
                put("failed", progress.failed)
                put("skipped", progress.skipped)
                put("stop", progress.stop?.name?.let(::JsonPrimitive) ?: JsonNull)
            })
            put("kind", kind.name)
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("catalogRefresh.note") { data ->
                    val obj = expectJsonObject(data, "catalogRefresh.note")
                    val what = "catalogRefresh.note"
                    val stopElement = requiredField(obj, "stop", what)
                    val stop = when {
                        stopElement is JsonNull -> null
                        else -> when (val name = expectStringValue(stopElement, "$what.stop")) {
                            "Auth" -> BatchProgress.Stop.Auth
                            "Cancel" -> BatchProgress.Stop.Cancel
                            else -> invalidShape("$what.stop=$name")
                        }
                    }
                    BatchProgress(
                        succeeded = objInt(obj, "succeeded", what),
                        retained = objInt(obj, "retained", what),
                        failed = objInt(obj, "failed", what),
                        skipped = objInt(obj, "skipped", what),
                        stop = stop,
                    )
                }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return noteLegacy(progress, kind)
    }

    internal fun noteLegacy(progress: BatchProgress, kind: RefreshKind): BatchProgress {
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
}

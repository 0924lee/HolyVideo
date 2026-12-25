package com.holyvideo.app.catalog

import com.holyvideo.app.business.HostBusinessNative
import com.holyvideo.app.business.HostBusinessResult
import com.holyvideo.app.business.feedClipJson
import com.holyvideo.app.business.postJson
import com.holyvideo.app.business.expectJsonArray
import com.holyvideo.app.business.strictMap
import com.holyvideo.app.business.toClipBuild
import com.holyvideo.app.business.toFeedClip
import com.holyvideo.app.business.toJoinerIndex
import com.holyvideo.app.business.toVideoAsset
import com.holyvideo.app.business.videoAssetJson
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import com.holyvideo.app.business.HostBusinessCaller

object CatalogJoiner {
    fun build(posts: List<PostRecord>, playables: Map<String, List<VideoAsset>> = emptyMap(), caller: HostBusinessCaller = HostBusinessNative): ClipBuild {
        when (val result = caller.call("catalogJoiner.build", buildJsonObject {
            put("posts", buildJsonArray { posts.forEach { add(postJson(it)) } })
            put("playables", buildJsonArray {
                playables.forEach { (postId, assets) ->
                    add(buildJsonObject {
                        put("postId", postId)
                        put("assets", buildJsonArray { assets.forEach { add(videoAssetJson(it)) } })
                    })
                }
            })
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("catalogJoiner.build") { toClipBuild(it) }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return buildLegacy(posts, playables)
    }

    internal fun buildLegacy(posts: List<PostRecord>, playables: Map<String, List<VideoAsset>> = emptyMap()): ClipBuild {
        val expanded = mutableListOf<FeedClip>()
        posts.forEach { post ->
            if (post.postId.isBlank()) return@forEach
            val direct = post.videos.filter { it.mp4Url.isNotBlank() }
            val indexed = playables[post.postId].orEmpty()
            val assets = when {
                direct.isNotEmpty() -> post.videos
                indexed.isNotEmpty() -> indexed
                else -> post.videos
            }
            if (assets.isEmpty()) {
                expanded += clip(post, null, 0)
            } else {
                assets.forEachIndexed { index, asset ->
                    expanded += clip(post, asset, index)
                }
            }
        }
        val deduped = LinkedHashMap<String, FeedClip>()
        var skipped = 0
        for (clip in expanded) {
            val previous = deduped[clip.itemKey]
            when {
                previous == null -> deduped[clip.itemKey] = clip
                !previous.playable && clip.playable -> deduped[clip.itemKey] = clip
                else -> skipped++
            }
        }
        return ClipBuild(
            clips = newestFirstLegacy(deduped.values.toList()),
            duplicatesSkipped = skipped,
        )
    }

    fun indexOf(posts: List<PostRecord>, caller: HostBusinessCaller = HostBusinessNative): Map<String, List<VideoAsset>> {
        when (val result = caller.call("catalogJoiner.indexOf", buildJsonObject {
            put("posts", buildJsonArray { posts.forEach { add(postJson(it)) } })
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("catalogJoiner.indexOf") { toJoinerIndex(it) }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return indexOfLegacy(posts)
    }

    internal fun indexOfLegacy(posts: List<PostRecord>): Map<String, List<VideoAsset>> {
        val map = linkedMapOf<String, MutableList<VideoAsset>>()
        posts.forEach { post ->
            val assets = post.videos.filter { it.mp4Url.isNotBlank() }
            if (post.postId.isBlank() || assets.isEmpty()) return@forEach
            val bucket = map.getOrPut(post.postId) { mutableListOf() }
            assets.forEach { asset ->
                val stamped = asset.copy(
                    account = asset.account.ifBlank { post.account },
                    postUrl = asset.postUrl.ifBlank { post.postUrl },
                    caption = asset.caption.ifBlank { post.caption },
                    createdAtShanghai = asset.createdAtShanghai.ifBlank { post.createdAtShanghai },
                    possiblySensitive = asset.possiblySensitive || post.possiblySensitive,
                )
                val existing = bucket.indexOfFirst { it.mediaKey.isNotBlank() && it.mediaKey == stamped.mediaKey }
                if (existing >= 0) bucket[existing] = stamped else bucket += stamped
            }
        }
        return map
    }

    private fun clip(post: PostRecord, asset: VideoAsset?, index: Int): FeedClip {
        val mediaKey = when {
            asset == null -> ""
            asset.mediaKey.isNotBlank() -> asset.mediaKey
            else -> "v$index"
        }
        val keyPart = if (asset == null) "link" else mediaKey
        val account = post.account.ifBlank { asset?.account.orEmpty() }
        val caption = post.caption.ifBlank { asset?.caption.orEmpty() }
        val created = post.createdAtShanghai.ifBlank { asset?.createdAtShanghai.orEmpty() }
        val postUrl = post.postUrl.ifBlank { asset?.postUrl.orEmpty() }
        val durationLabel = asset?.durationLabel?.takeIf { it.isNotBlank() } ?: post.durationLabel
        val durationMs = when {
            asset != null && asset.durationMs > 0 -> asset.durationMs
            else -> durationLabelToMillis(durationLabel)
        }
        val variants = if (asset == null) {
            emptyList()
        } else {
            SourceVariants.normalizeLegacy(asset.variants, asset.mp4Url, asset.width, asset.height, asset.bitRate)
        }
        return FeedClip(
            itemKey = "${post.postId}#$keyPart",
            postId = post.postId,
            mediaKey = if (asset == null) "" else mediaKey,
            account = account,
            postUrl = postUrl,
            caption = caption,
            createdAtShanghai = created,
            createdAtEpochMs = ShanghaiTime.parseEpochMillis(created),
            possiblySensitive = post.possiblySensitive || asset?.possiblySensitive == true,
            mediaType = asset?.mediaType.orEmpty(),
            durationMs = durationMs,
            durationLabel = durationLabel.ifBlank { formatClock(durationMs).takeIf { durationMs > 0 }.orEmpty() },
            width = asset?.width ?: 0,
            height = asset?.height ?: 0,
            previewImageUrl = asset?.previewImageUrl.orEmpty(),
            mp4Url = asset?.mp4Url.orEmpty(),
            bitRate = asset?.bitRate ?: 0,
            variants = variants,
        )
    }

    fun newestFirst(clips: List<FeedClip>, caller: HostBusinessCaller = HostBusinessNative): List<FeedClip> {
        when (val result = caller.call("catalogJoiner.newestFirst", buildJsonObject {
            put("clips", buildJsonArray { clips.forEach { add(feedClipJson(it)) } })
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("catalogJoiner.newestFirst") { data ->
                    expectJsonArray(data, "catalogJoiner.newestFirst").map(::toFeedClip)
                }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return newestFirstLegacy(clips)
    }

    internal fun newestFirstLegacy(clips: List<FeedClip>): List<FeedClip> {
        return clips.withIndex()
            .sortedWith(
                compareByDescending<IndexedValue<FeedClip>> { it.value.createdAtEpochMs }
                    .thenBy { it.index },
            )
            .mapIndexed { sortIndex, indexed -> indexed.value.copy(sortIndex = sortIndex) }
    }
}

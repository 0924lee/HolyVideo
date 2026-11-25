package com.holyvideo.app.pikpak

data class PikPakVariantDraft(
    val mediaId: String?,
    val label: String,
    val width: Int = 0,
    val height: Int = 0,
    val bitRate: Int = 0,
    val original: Boolean = false,
)

data class PikPakNode(
    val id: String,
    val name: String,
    val folder: Boolean,
    val mime: String = "",
    val extension: String = "",
    val size: Long = 0L,
    val hash: String = "",
    val thumbnail: String = "",
    val durationSec: Long = 0L,
    val width: Int = 0,
    val height: Int = 0,
    val variants: List<PikPakVariantDraft> = emptyList(),
)

enum class PikPakWalkStop {
    Folders,
    Depth,
    Time,
    Cancelled,
    Error,
}

data class PikPakWalkLimits(
    val maxFolders: Int = 2_000,
    val maxDepth: Int = 16,
    val maxMillis: Long = 180_000L,
)

data class PikPakWalkResult(
    val videos: List<PikPakNode>,
    val foldersListed: Int,
    val stop: PikPakWalkStop?,
    val skippedWithoutHash: Int = 0,
)

object PikPakWalk {
    private val extensions = setOf(
        "mp4", "mkv", "webm", "mov", "m4v", "avi", "ts", "m2ts", "flv", "wmv", "mpeg", "mpg", "3gp",
    )

    fun isVideo(node: PikPakNode): Boolean {
        if (node.folder) return false
        if (node.mime.startsWith("video/", ignoreCase = true)) return true
        val ext = node.extension.lowercase().removePrefix(".")
        if (ext in extensions) return true
        val named = node.name.substringAfterLast('.', "").lowercase()
        if (named in extensions && node.name.contains('.')) return true
        return node.variants.any { !it.original && it.mediaId?.isNotBlank() == true }
    }

    suspend fun collect(
        rootId: String,
        list: suspend (parentId: String) -> List<PikPakNode>,
        limits: PikPakWalkLimits = PikPakWalkLimits(),
        now: () -> Long = { System.currentTimeMillis() },
        shouldContinue: () -> Boolean = { true },
    ): PikPakWalkResult {
        val started = now()
        val videos = mutableListOf<PikPakNode>()
        var skipped = 0
        var listed = 0
        val seen = HashSet<String>()
        val queue = ArrayDeque<Pair<String, Int>>()
        queue.add(rootId to 0)
        while (queue.isNotEmpty()) {
            if (!shouldContinue()) {
                return PikPakWalkResult(videos, listed, PikPakWalkStop.Cancelled, skipped)
            }
            if (limits.maxMillis in 0 until (now() - started)) {
                return PikPakWalkResult(videos, listed, PikPakWalkStop.Time, skipped)
            }
            if (listed >= limits.maxFolders) {
                return PikPakWalkResult(videos, listed, PikPakWalkStop.Folders, skipped)
            }
            val (parent, depth) = queue.removeFirst()
            if (!seen.add(parent)) continue
            if (depth > limits.maxDepth) {
                return PikPakWalkResult(videos, listed, PikPakWalkStop.Depth, skipped)
            }
            val children = try {
                list(parent)
            } catch (_: kotlinx.coroutines.CancellationException) {
                return PikPakWalkResult(videos, listed, PikPakWalkStop.Cancelled, skipped)
            } catch (_: Exception) {
                return PikPakWalkResult(videos, listed, PikPakWalkStop.Error, skipped)
            }
            listed += 1
            for (child in children) {
                if (child.folder) {
                    if (depth + 1 > limits.maxDepth) {
                        return PikPakWalkResult(videos, listed, PikPakWalkStop.Depth, skipped)
                    }
                    if (child.id.isNotBlank()) queue.add(child.id to depth + 1)
                } else if (isVideo(child)) {
                    if (child.hash.isBlank() || child.id.isBlank()) {
                        skipped += 1
                    } else {
                        videos += child
                    }
                }
            }
        }
        return PikPakWalkResult(videos, listed, null, skipped)
    }

    fun message(title: String, result: PikPakWalkResult): String {
        val name = title.ifBlank { "这个文件夹" }
        val count = "收入 ${result.videos.size} 个视频，列出 ${result.foldersListed} 个文件夹。"
        val tail = when (result.stop) {
            null -> "这个文件夹和子文件夹已经列完。"
            PikPakWalkStop.Folders -> "文件夹数量到了上限，没有列完。已经看到的视频会写入，剩下的这次没有。"
            PikPakWalkStop.Depth -> "子文件夹层数到了上限，没有列完。已经看到的视频会写入。"
            PikPakWalkStop.Time -> "列出时间到了，没有列完。已经看到的视频会写入。"
            PikPakWalkStop.Cancelled -> "已取消，这次没有写入目录。"
            PikPakWalkStop.Error -> "有一个文件夹没有读到，没有列完。已经看到的视频会写入。"
        }
        val skipped = if (result.skippedWithoutHash > 0) {
            "另有 ${result.skippedWithoutHash} 个视频没有内容编号，没有收入。"
        } else {
            ""
        }
        return listOf("「$name」", count, tail, skipped).filter { it.isNotBlank() }.joinToString("\n")
    }
}

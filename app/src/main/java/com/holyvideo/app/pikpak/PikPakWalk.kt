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
    Pages,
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
        val mime = node.mime.lowercase()
        if (mime.startsWith("video/")) return true
        if (mime.contains("matroska") || mime.contains("mp4") || mime.contains("mpeg")) return true
        if (extensionOf(node) in extensions) return true
        if (node.durationSec > 0L) return true
        if (node.width > 0 && node.height > 0) return true
        return node.variants.any { it.original || it.mediaId?.isNotBlank() == true }
    }

    fun extensionOf(node: PikPakNode): String {
        val direct = node.extension.lowercase().removePrefix(".")
        if (direct.isNotBlank() && direct.length <= 5 && '.' !in direct) return direct
        val named = node.name.substringAfterLast('.', "")
        if (named.isBlank() || named == node.name || named.length > 5) return ""
        return named.lowercase()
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
            } catch (halt: PikPakScanHalt) {
                return PikPakWalkResult(videos, listed, halt.stop, skipped)
            } catch (error: kotlinx.coroutines.CancellationException) {
                // A real coroutine cancel is not an empty folder and must not be written.
                throw error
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
        if (result.stop == PikPakWalkStop.Cancelled) {
            return "「$name」已取消，这次没有写入目录。"
        }
        val seen = "看到 ${result.videos.size} 个视频，列出 ${result.foldersListed} 个文件夹。"
        val skipped = if (result.skippedWithoutHash > 0) {
            "另有 ${result.skippedWithoutHash} 个视频没有内容编号，没有收入。"
        } else {
            ""
        }
        if (result.stop == null) {
            val body = if (result.videos.isEmpty()) {
                "「$name」这个文件夹和子文件夹已经列完。没有视频。"
            } else {
                "「$name」这个文件夹和子文件夹已经列完。收入 ${result.videos.size} 个视频。"
            }
            return listOf(body, skipped).filter { it.isNotBlank() }.joinToString("\n")
        }
        val why = when (result.stop) {
            PikPakWalkStop.Folders -> "文件夹数量到了上限，没有列完。"
            PikPakWalkStop.Depth -> "子文件夹层数到了上限，没有列完。"
            PikPakWalkStop.Time -> "列出时间到了，没有列完。"
            PikPakWalkStop.Pages -> "有一个文件夹的页数到了上限，没有列完。"
            PikPakWalkStop.Error -> "有一个文件夹没有读到，没有列完。"
            PikPakWalkStop.Cancelled -> "已取消。"
        }
        return listOf(
            "「$name」$why",
            seen,
            "这次没有写入目录，原来的目录还在。",
            skipped,
        ).filter { it.isNotBlank() }.joinToString("\n")
    }
}

/** Stops a walk without looking like a successful empty folder. */
class PikPakScanHalt(val stop: PikPakWalkStop) : Exception()

data class PikPakPageBatch(val nodes: List<PikPakNode>, val nextToken: String)

data class PikPakPageGather(
    val nodes: List<PikPakNode>,
    val pages: Int,
    val folders: Int,
    val videos: Int,
    val other: Int,
    val stop: PikPakWalkStop?,
)

object PikPakPages {
    suspend fun gather(
        load: suspend (token: String) -> PikPakPageBatch,
        shouldContinue: () -> Boolean = { true },
        maxPages: Int = 200,
    ): PikPakPageGather {
        val nodes = mutableListOf<PikPakNode>()
        val seen = HashSet<String>()
        var token = ""
        var pages = 0
        while (true) {
            if (!shouldContinue()) {
                return packed(nodes, pages, PikPakWalkStop.Cancelled)
            }
            if (!seen.add(token)) {
                return packed(nodes, pages, PikPakWalkStop.Error)
            }
            val batch = try {
                load(token)
            } catch (halt: PikPakScanHalt) {
                return packed(nodes, pages, halt.stop)
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (_: Exception) {
                return packed(nodes, pages, PikPakWalkStop.Error)
            }
            pages += 1
            nodes += batch.nodes
            val next = batch.nextToken
            if (next.isEmpty()) return packed(nodes, pages, null)
            if (seen.contains(next)) return packed(nodes, pages, PikPakWalkStop.Error)
            if (pages >= maxPages) return packed(nodes, pages, PikPakWalkStop.Pages)
            token = next
        }
    }

    private fun packed(
        nodes: List<PikPakNode>,
        pages: Int,
        stop: PikPakWalkStop?,
    ): PikPakPageGather {
        var folders = 0
        var videos = 0
        var other = 0
        for (node in nodes) {
            when {
                node.folder -> folders += 1
                PikPakWalk.isVideo(node) -> videos += 1
                else -> other += 1
            }
        }
        return PikPakPageGather(nodes, pages, folders, videos, other, stop)
    }
}

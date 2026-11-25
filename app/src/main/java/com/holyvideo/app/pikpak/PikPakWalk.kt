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
        onPage: (PikPakPageBatch) -> Unit = {},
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
            onPage(batch)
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

/** What a running import has read so far. One walk updates it from one coroutine. */
class PikPakProgress {
    var pages = 0
        private set
    var folders = 0
        private set
    var videos = 0
        private set

    fun page(batch: PikPakPageBatch) {
        pages += 1
        videos += batch.nodes.count { PikPakWalk.isVideo(it) }
    }

    fun folderDone() {
        folders += 1
    }

    fun line(): String {
        if (pages == 0) return "正在列出"
        return "正在列出：已读 $pages 页、$folders 个文件夹，看到 $videos 个视频"
    }
}

/**
 * Folder picker listing. Each page is shown as it arrives, in arrival order,
 * and the finished list is sorted by name. A repeated page token stops the
 * listing as an error instead of looping.
 */
object PikPakFolderPages {
    const val PAGE_SIZE = 200
    const val MAX_PAGES = 200

    suspend fun collect(
        load: suspend (token: String) -> Pair<List<PikPakFolder>, String>,
        onPage: (shown: List<PikPakFolder>, more: Boolean) -> Unit = { _, _ -> },
        maxPages: Int = MAX_PAGES,
    ): List<PikPakFolder> {
        val shown = mutableListOf<PikPakFolder>()
        val ids = HashSet<String>()
        val tokens = HashSet<String>()
        var token = ""
        var pages = 0
        while (true) {
            if (!tokens.add(token)) throw IllegalStateException("文件夹列表重复翻页，没有列完。")
            val (folders, next) = load(token)
            pages += 1
            folders.forEach { if (ids.add(it.id)) shown += it }
            val more = next.isNotEmpty() && pages < maxPages
            onPage(shown.toList(), more)
            if (!more) break
            token = next
        }
        return sorted(shown)
    }

    fun sorted(folders: List<PikPakFolder>): List<PikPakFolder> = folders.sortedBy { it.name.lowercase() }
}

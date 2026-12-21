package com.holyvideo.app.leepark

/** 相册列表显示项：未折叠时每个匹配媒体一条，折叠时每个作品仅显示首个匹配媒体并带数量（旧 albumMedia 语义）。 */
internal data class AlbumDisplayEntry(
    val work: ParkWork,
    val mediaIndex: Int,
    val media: AlbumMediaItem,
    val count: Int,
)

internal fun buildAlbumEntries(
    works: List<ParkWork>,
    mediaFilter: String = "all",
    collapseGroups: Boolean = false,
): List<AlbumDisplayEntry> {
    val out = ArrayList<AlbumDisplayEntry>()
    for (work in works) {
        val media = parseAlbumMedia(work)
        val matched = media.mapIndexedNotNull { index, item ->
            val kind = item.kind.lowercase()
            if (kind != "image" && kind != "video") return@mapIndexedNotNull null
            if (mediaFilter == "image" && kind != "image") return@mapIndexedNotNull null
            if (mediaFilter == "video" && kind != "video") return@mapIndexedNotNull null
            index to item
        }
        if (matched.isEmpty()) continue
        val shown = if (collapseGroups) matched.take(1) else matched
        for ((index, item) in shown) {
            out.add(AlbumDisplayEntry(work, index, item, matched.size))
        }
    }
    return out
}

internal fun albumEntryPreview(entry: AlbumDisplayEntry): String =
    entry.media.previewUrl.ifBlank {
        if (entry.media.kind.equals("image", true)) entry.work.cover else ""
    }

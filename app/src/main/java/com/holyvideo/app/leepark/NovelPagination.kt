package com.holyvideo.app.leepark

/**
 * 小说分页纯逻辑：按段落换行与给定行尾偏移把文本切成页。
 * [lineEnds] 接收一段文字，返回该段在目标宽度下每一行的字符结束偏移（递增）。
 * 单元测试可用假测量函数验证分页行为；UI 用 Compose TextMeasurer 提供真实行尾偏移。
 */
object NovelPagination {
    fun paginate(text: String, linesPerPage: Int, lineEnds: (String) -> List<Int>): List<String> {
        val limit = linesPerPage.coerceAtLeast(1)
        val pages = ArrayList<String>()
        val current = StringBuilder()
        var used = 0
        fun flush() {
            pages.add(current.toString())
            current.setLength(0)
            used = 0
        }
        if (text.isEmpty()) return listOf("")
        val paragraphs = text.split('\n')
        for ((index, paragraph) in paragraphs.withIndex()) {
            if (index > 0) {
                // 段落间换行不额外占用一行：下一段自己的测量行数已经包含它。
                if (used >= limit) flush() else if (current.isNotEmpty()) current.append('\n')
            }
            if (paragraph.isEmpty()) {
                // 空段落（连续换行）占一个空白行。
                if (used >= limit) flush()
                used += 1
                continue
            }
            var rest = paragraph
            while (rest.isNotEmpty()) {
                if (used >= limit) flush()
                val ends = lineEnds(rest).filter { it in 1..rest.length }.sorted()
                if (ends.isEmpty()) {
                    current.append(rest)
                    used += 1
                    rest = ""
                    break
                }
                val room = limit - used
                if (ends.size <= room) {
                    current.append(rest)
                    used += ends.size
                    rest = ""
                } else {
                    var cut = ends[room - 1]
                    if (cut >= rest.length) cut = (rest.length - 1).coerceAtLeast(1)
                    current.append(rest, 0, cut)
                    rest = rest.substring(cut)
                    flush()
                }
            }
        }
        if (current.isNotEmpty() || pages.isEmpty()) pages.add(current.toString())
        return pages
    }
}

/** 分页模式的显示块：正文 / 译文 / 插图（直接渲染图片，不再只显示占位文本）。 */
data class NovelBlock(
    val kind: Int,
    val text: String,
    val imageIndex: Int = -1,
    val sourceOffset: Int = 0,
)

object NovelBlockKind {
    const val TEXT = 0
    const val TRANSLATION = 1
    const val IMAGE = 2
}

/** 把正文、Markdown/HTML 图片与内联译文按源顺序拆成显示块（纯逻辑，可单测）。 */
fun buildNovelBlocks(
    text: String,
    images: List<NovelImageToken>,
    translation: List<uniffi.park_ffi.TranslatedPassage>,
    showTranslation: Boolean,
): List<NovelBlock> {
    val out = ArrayList<NovelBlock>()
    fun appendOriginal(from: Int, to: Int) {
        if (from >= to) return
        var cursor = from
        for ((index, image) in images.withIndex()) {
            if (image.end <= from || image.start >= to) continue
            val start = image.start.coerceAtLeast(cursor)
            val end = image.end.coerceAtMost(to)
            if (start > cursor) out.add(NovelBlock(NovelBlockKind.TEXT, text.substring(cursor, start), sourceOffset = cursor))
            if (image.start >= from && image.end <= to) {
                out.add(NovelBlock(NovelBlockKind.IMAGE, image.alt, imageIndex = index, sourceOffset = image.start))
            }
            cursor = end
        }
        if (cursor < to) out.add(NovelBlock(NovelBlockKind.TEXT, text.substring(cursor, to), sourceOffset = cursor))
    }

    val spans = if (!showTranslation || translation.isEmpty()) emptyList() else translation
        .filter { it.start >= 0 && it.end > it.start && it.start < text.length }
        .sortedBy { it.start }
    if (spans.isEmpty()) {
        appendOriginal(0, text.length)
    } else {
        var cursor = 0
        for (passage in spans) {
            val start = passage.start.toInt().coerceIn(0, text.length)
            val end = passage.end.toInt().coerceIn(start, text.length)
            if (start < cursor) continue
            appendOriginal(cursor, start)
            appendOriginal(start, end)
            if (passage.translation.isNotEmpty()) {
                out.add(NovelBlock(NovelBlockKind.TRANSLATION, "〔译〕" + passage.translation, sourceOffset = start))
            }
            cursor = end
        }
        appendOriginal(cursor, text.length)
    }
    return out
}

/**
 * 页块分页：文本按 lineEnds 计算行数并可在任意行尾拆分；插图按 imageLines 行高占位。
 * 每页块数不固定，但累计行数不超过 linesPerPage，保证固定页高内直接显示插图。
 */
fun paginateBlocks(
    blocks: List<NovelBlock>,
    linesPerPage: Int,
    lineEnds: (String) -> List<Int>,
    imageLines: Int,
): List<List<NovelBlock>> {
    val limit = linesPerPage.coerceAtLeast(1)
    val pages = ArrayList<MutableList<NovelBlock>>()
    var current = ArrayList<NovelBlock>()
    var used = 0
    fun flush() {
        if (current.isNotEmpty()) {
            pages.add(current)
            current = ArrayList()
            used = 0
        }
    }
    fun emit(block: NovelBlock) {
        current.add(block)
    }
    for (block in blocks) {
        if (block.kind == NovelBlockKind.IMAGE) {
            val cost = imageLines.coerceAtLeast(1)
            if (used > 0 && used + cost > limit) flush()
            emit(block)
            used += cost
            if (used >= limit) flush()
            continue
        }
        val paragraphs = block.text.split('\n')
        for ((pIndex, paragraph) in paragraphs.withIndex()) {
            if (pIndex > 0) {
                if (used >= limit) flush() else used += 1
            }
            if (paragraph.isEmpty()) continue
            var rest = paragraph
            while (rest.isNotEmpty()) {
                if (used >= limit) flush()
                val ends = lineEnds(rest).filter { it in 1..rest.length }.sorted()
                if (ends.isEmpty()) {
                    emit(NovelBlock(block.kind, rest, sourceOffset = block.sourceOffset))
                    used += 1
                    rest = ""
                    break
                }
                val room = limit - used
                if (ends.size <= room) {
                    emit(NovelBlock(block.kind, rest, sourceOffset = block.sourceOffset))
                    used += ends.size
                    rest = ""
                } else {
                    var cut = ends[room - 1]
                    if (cut >= rest.length) cut = (rest.length - 1).coerceAtLeast(1)
                    emit(NovelBlock(block.kind, rest.substring(0, cut), sourceOffset = block.sourceOffset))
                    rest = rest.substring(cut)
                    flush()
                }
            }
        }
    }
    flush()
    if (pages.isEmpty()) pages.add(arrayListOf())
    return pages
}

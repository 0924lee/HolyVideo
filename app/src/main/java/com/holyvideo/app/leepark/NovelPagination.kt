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

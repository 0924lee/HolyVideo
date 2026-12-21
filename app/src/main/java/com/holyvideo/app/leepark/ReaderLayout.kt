package com.holyvideo.app.leepark

/**
 * 图片阅读器分屏几何，移植自旧 LeePark `leepark/lib/ui/reader/reader_layout.dart` 的
 * `Spread` / `buildSpreads` / `spreadIndexOf`。
 *
 * - dual（双页）时，宽图、首图（coverSingle）与末尾落单的页单页显示；
 * - splitWide（宽图切半）且非 dual 时，把横向宽图按阅读方向拆成两屏半页：
 *   从左到右阅读先左半，从右到左（日漫）先右半；
 * - 其余一页一屏。
 */
enum class SpreadHalf { LEFT, RIGHT }

data class ReaderSpread(val pages: List<Int>, val half: SpreadHalf? = null) {
    val first: Int get() = pages.first()
}

fun buildReaderSpreads(
    count: Int,
    aspects: Map<Int, Double>,
    dual: Boolean = false,
    coverSingle: Boolean = true,
    splitWide: Boolean = false,
    rtl: Boolean = false,
): List<ReaderSpread> {
    fun wide(i: Int): Boolean = (aspects[i] ?: 0.0) > 1.0
    val out = ArrayList<ReaderSpread>()
    var i = 0
    while (i < count) {
        if (dual) {
            if (wide(i) || (coverSingle && i == 0) || i + 1 >= count || wide(i + 1)) {
                out.add(ReaderSpread(listOf(i)))
                i++
            } else {
                out.add(ReaderSpread(listOf(i, i + 1)))
                i += 2
            }
        } else if (splitWide && wide(i)) {
            out.add(ReaderSpread(listOf(i), if (rtl) SpreadHalf.RIGHT else SpreadHalf.LEFT))
            out.add(ReaderSpread(listOf(i), if (rtl) SpreadHalf.LEFT else SpreadHalf.RIGHT))
            i++
        } else {
            out.add(ReaderSpread(listOf(i)))
            i++
        }
    }
    return out
}

/** 显示 [page] 的屏幕索引（宽图切半时取第一半）。 */
fun readerSpreadIndexOf(spreads: List<ReaderSpread>, page: Int): Int {
    for (index in spreads.indices) {
        if (page in spreads[index].pages) return index
    }
    return if (spreads.isEmpty()) 0 else spreads.lastIndex
}

/** 阅读点击分区（leePark reader_layout.dart 的 TapLayout/TapAction 纯函数，简化保留常用分区）。 */
enum class ReaderTapAction { PREV, NEXT, MENU }

fun readerTapAction(
    x: Float,
    y: Float,
    vertical: Boolean,
    rtl: Boolean = false,
): ReaderTapAction {
    val xx = if (rtl) 1f - x else x
    if (!vertical) {
        // 左右翻页模式：左 1/4 上一页，右 1/4 下一页，中间菜单。
        return when {
            xx < 0.25f -> ReaderTapAction.PREV
            xx > 0.75f -> ReaderTapAction.NEXT
            else -> ReaderTapAction.MENU
        }
    }
    // 上下滚动模式：左右边缘分别切到相邻页（保持旧版 L 形区域的核心可用部分）。
    val a = 1f / 3f
    val b = 2f / 3f
    val midX = x in a..b
    val midY = y in a..b
    return when {
        midX && midY -> ReaderTapAction.MENU
        y < a || (x < a && y <= b) -> ReaderTapAction.PREV
        else -> ReaderTapAction.NEXT
    }
}

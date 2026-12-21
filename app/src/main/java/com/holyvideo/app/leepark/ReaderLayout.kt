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

enum class ReaderTapAction { PREV, NEXT, MENU }

/** 旧 LeePark 6 种点击分区：自动（随模式）/左右分区/L 形/Kindle 式/边缘/已关闭。 */
enum class ReaderTapLayout(val label: String) {
    AUTO("自动（随阅读模式）"),
    LEFT_RIGHT("左右分区"),
    L_SHAPED("L 形"),
    KINDLE("Kindle 式"),
    EDGE("边缘"),
    OFF("已关闭"),
}

fun readerTapLayoutOf(index: Int): ReaderTapLayout = ReaderTapLayout.entries.getOrElse(index) { ReaderTapLayout.AUTO }

/**
 * 点击分区纯函数（逐行对齐旧 `reader_layout.dart` 的 `tapActionFor`）：
 * layoutIndex 0=auto 1=leftRight 2=lShaped 3=kindle 4=edge 5=off；
 * rtl 水平镜像，invertH/invertV 可再次反转。
 */
fun readerTapAction(
    x: Float,
    y: Float,
    vertical: Boolean,
    rtl: Boolean = false,
    layoutIndex: Int = 0,
    invertH: Boolean = false,
    invertV: Boolean = false,
): ReaderTapAction {
    var layout = readerTapLayoutOf(layoutIndex)
    if (layout == ReaderTapLayout.AUTO) {
        layout = if (vertical) ReaderTapLayout.L_SHAPED else ReaderTapLayout.LEFT_RIGHT
    }
    var xx = x
    var yy = y
    if (rtl != invertH) xx = 1f - xx
    if (invertV) yy = 1f - yy
    val a = 1f / 3f
    val b = 2f / 3f
    val midX = xx in a..b
    val midY = yy in a..b
    return when (layout) {
        ReaderTapLayout.OFF -> ReaderTapAction.MENU
        ReaderTapLayout.LEFT_RIGHT -> when {
            xx < a -> ReaderTapAction.PREV
            xx > b -> ReaderTapAction.NEXT
            else -> ReaderTapAction.MENU
        }
        ReaderTapLayout.L_SHAPED -> when {
            midX && midY -> ReaderTapAction.MENU
            yy < a || (xx < a && yy <= b) -> ReaderTapAction.PREV
            else -> ReaderTapAction.NEXT
        }
        ReaderTapLayout.KINDLE -> when {
            yy < a -> ReaderTapAction.MENU
            xx < a -> ReaderTapAction.PREV
            else -> ReaderTapAction.NEXT
        }
        ReaderTapLayout.EDGE -> when {
            !midX -> ReaderTapAction.NEXT
            yy > b -> ReaderTapAction.PREV
            else -> ReaderTapAction.MENU
        }
        ReaderTapLayout.AUTO -> ReaderTapAction.MENU
    }
}

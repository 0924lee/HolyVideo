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

/** 单页缩放/平移状态（按页记忆）。 */
data class ReaderZoom(val scale: Float = 1f, val panX: Float = 0f, val panY: Float = 0f)

/**
 * 图片阅读器缩放/平移纯逻辑：缩放范围 1x..4x，放大后平移限制在当前页面可移动范围；
 * 从放大还原为 1x 时清空平移；旋转/尺寸变化后用新视口尺寸重新 clamp。
 */
object ReaderZoomLogic {
    const val MAX_SCALE = 4f
    const val DOUBLE_TAP_SCALE = 2f

    private fun maxPan(scale: Float, widthPx: Float, heightPx: Float): Pair<Float, Float> {
        val s = scale.coerceIn(1f, MAX_SCALE)
        return (widthPx * 0.5f * (s - 1f)).coerceAtLeast(0f) to
            (heightPx * 0.5f * (s - 1f)).coerceAtLeast(0f)
    }

    fun clamp(zoom: ReaderZoom, widthPx: Float, heightPx: Float): ReaderZoom {
        if (!zoom.scale.isFinite() || zoom.scale <= 1.001f) return ReaderZoom()
        val scale = zoom.scale.coerceIn(1f, MAX_SCALE)
        val (mx, my) = maxPan(scale, widthPx.coerceAtLeast(1f), heightPx.coerceAtLeast(1f))
        return ReaderZoom(
            scale = scale,
            panX = (if (zoom.panX.isFinite()) zoom.panX else 0f).coerceIn(-mx, mx),
            panY = (if (zoom.panY.isFinite()) zoom.panY else 0f).coerceIn(-my, my),
        )
    }

    fun transform(
        current: ReaderZoom,
        zoomDelta: Float,
        pan: androidx.compose.ui.geometry.Offset,
        widthPx: Float,
        heightPx: Float,
    ): ReaderZoom {
        val base = clamp(current, widthPx, heightPx)
        val nextScale = (base.scale * (if (zoomDelta.isFinite() && zoomDelta > 0f) zoomDelta else 1f))
            .coerceIn(1f, MAX_SCALE)
        if (nextScale <= 1.001f) return ReaderZoom()
        val proposed = ReaderZoom(
            scale = nextScale,
            panX = base.panX + (if (pan.x.isFinite()) pan.x else 0f) * 0.5f,
            panY = base.panY + (if (pan.y.isFinite()) pan.y else 0f) * 0.5f,
        )
        return clamp(proposed, widthPx, heightPx)
    }

    fun toggle(current: ReaderZoom, widthPx: Float, heightPx: Float): ReaderZoom {
        val base = clamp(current, widthPx, heightPx)
        return if (base.scale > 1.001f) ReaderZoom() else clamp(ReaderZoom(DOUBLE_TAP_SCALE), widthPx, heightPx)
    }

    /**
     * 以双指/手势焦点为锚缩放并平移（对应旧版 ReaderZoom 以 toScene 焦点缩放）。
     * focusX/focusY 为焦点相对页面中心像素坐标；pan 为本次拖动位移。
     */
    fun transformAt(
        current: ReaderZoom,
        zoomDelta: Float,
        pan: androidx.compose.ui.geometry.Offset,
        focusX: Float,
        focusY: Float,
        widthPx: Float,
        heightPx: Float,
    ): ReaderZoom {
        val base = clamp(current, widthPx, heightPx)
        val delta = if (zoomDelta.isFinite() && zoomDelta > 0f) zoomDelta else 1f
        val nextScale = (base.scale * delta).coerceIn(1f, MAX_SCALE)
        if (nextScale <= 1.001f) return ReaderZoom()
        val fx = if (focusX.isFinite()) focusX else 0f
        val fy = if (focusY.isFinite()) focusY else 0f
        val px = if (pan.x.isFinite()) pan.x else 0f
        val py = if (pan.y.isFinite()) pan.y else 0f
        val proposed = ReaderZoom(
            scale = nextScale,
            panX = base.panX + fx * (base.scale - nextScale) + px,
            panY = base.panY + fy * (base.scale - nextScale) + py,
        )
        return clamp(proposed, widthPx, heightPx)
    }

    /** 双击以点击位置为锚放大（1x ↔ 2x），再次双击还原。 */
    fun toggleAt(
        current: ReaderZoom,
        focusX: Float,
        focusY: Float,
        widthPx: Float,
        heightPx: Float,
    ): ReaderZoom {
        val base = clamp(current, widthPx, heightPx)
        if (base.scale > 1.001f) return ReaderZoom()
        val nextScale = DOUBLE_TAP_SCALE.coerceIn(1f, MAX_SCALE)
        val fx = if (focusX.isFinite()) focusX else 0f
        val fy = if (focusY.isFinite()) focusY else 0f
        return clamp(
            ReaderZoom(
                scale = nextScale,
                panX = -fx * (nextScale - 1f),
                panY = -fy * (nextScale - 1f),
            ),
            widthPx,
            heightPx,
        )
    }
}

package com.holyvideo.app.ui.compose

/**
 * 手机竖屏弹层高度。
 * 按窗口比例封顶，不再使用写死的 dp 上限。确认行占用 [PROMPT_CHROME_DP]，正文在剩余空间里滚动。
 */
internal object PortraitSheet {
    /** 窗口高度的百分比。用整数避免 0.72f 在边界上少 1dp。 */
    const val HEIGHT_PERCENT = 72

    /** 标题、按钮和对话框内边距，留给确认键。 */
    const val PROMPT_CHROME_DP = 144

    /** 开发者详情沿用的短窗下限与长窗上限。下限不能超过窗口。 */
    const val SHORT_FLOOR_DP = 220
    const val TALL_CAP_DP = 640

    fun maxHeightDp(windowHeightDp: Int, percent: Int = HEIGHT_PERCENT): Int {
        if (windowHeightDp <= 0 || percent <= 0) return 0
        return (windowHeightDp.toLong() * percent / 100).toInt().coerceIn(0, windowHeightDp)
    }

    /**
     * 可用高度里，弹层自己的上限。
     * 比例结果和确认行占用取较大值，但不会超过 [availableDp]。
     */
    fun capDp(
        availableDp: Int,
        chromeDp: Int = PROMPT_CHROME_DP,
        percent: Int = HEIGHT_PERCENT,
    ): Int {
        if (availableDp <= 0) return 0
        val fractionDp = maxHeightDp(availableDp, percent)
        val chrome = chromeDp.coerceIn(0, availableDp)
        return maxOf(fractionDp, chrome)
    }

    fun developerCapDp(windowHeightDp: Int): Int {
        if (windowHeightDp <= 0) return 0
        val fraction = maxHeightDp(windowHeightDp)
        val upper = minOf(TALL_CAP_DP, windowHeightDp)
        val lower = minOf(SHORT_FLOOR_DP, upper)
        return fraction.coerceIn(lower, upper)
    }
}

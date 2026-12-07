package com.holyvideo.app.ui

/**
 * ViewPager 目标下标。列表变空时返回 null，调用方不得再 coerceIn(0, -1)。
 */
internal fun feedPagerIndex(keep: Int, size: Int): Int? {
    if (size <= 0) return null
    return keep.coerceIn(0, size - 1)
}

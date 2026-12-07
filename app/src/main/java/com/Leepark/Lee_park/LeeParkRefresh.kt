package com.Leepark.Lee_park

import kotlin.math.abs

/** 一块显示器模式。只保留选刷新率要用的字段，方便在没有设备的测试里构造。 */
internal data class RefreshMode(
    val id: Int,
    val width: Int,
    val height: Int,
    val refreshRate: Float,
)

/**
 * 在当前分辨率里选模式。requestedHz <= 0 表示要这一档分辨率里最高的。
 * 不跨分辨率挑选，避免切换分辨率把 Flutter 的 Surface 拆掉重建。
 * 距离相同的时候取更高的刷新率，避免 90Hz 这种中间值落到 60。
 */
internal fun pickRefreshMode(
    modes: List<RefreshMode>,
    currentWidth: Int,
    currentHeight: Int,
    requestedHz: Double,
): RefreshMode? {
    if (modes.isEmpty() || currentWidth <= 0 || currentHeight <= 0) return null
    val same = modes.filter { it.width == currentWidth && it.height == currentHeight }
    if (same.isEmpty()) return null
    if (requestedHz <= 0.0) return same.maxByOrNull { it.refreshRate }
    return same.minWithOrNull(
        compareBy<RefreshMode> { abs(it.refreshRate - requestedHz.toFloat()) }
            .thenByDescending { it.refreshRate },
    )
}

internal fun sameRefreshHz(a: Float, b: Float): Boolean = abs(a - b) < 0.5f

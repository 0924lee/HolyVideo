package com.holyvideo.app.player

/**
 * Ordered neighbor positions around the visible page. The page the user is
 * moving towards comes first at every distance, so directional prefetch gets
 * the next item before the previous one without skipping either side.
 */
internal object FeedWarmPlan {
    fun neighborhood(position: Int, count: Int, direction: Int, radius: Int): List<Int> {
        if (count <= 0 || position !in 0 until count || radius <= 0) return emptyList()
        val dir = if (direction >= 0) 1 else -1
        val out = ArrayList<Int>(radius * 2)
        for (distance in 1..radius) {
            val ahead = position + dir * distance
            if (ahead in 0 until count) out += ahead
            val behind = position - dir * distance
            if (behind in 0 until count) out += behind
        }
        return out
    }

    fun radius(x: Int): Int = kotlin.math.abs(x)
}

package com.holyvideo.app.leepark

import java.util.ArrayDeque

/**
 * 弹幕调度器，逐行移植自旧 LeePark `leepark/lib/ui/video/danmaku_scheduler.dart`。
 *
 * 只处理几何与时间，不依赖播放器或站点：已测量的单行弹幕按轨道排队，
 * 统一速度向左飞出画面；最多 4 轨、16 条同屏、24 条排队、排队超过 4 秒丢弃。
 * 用于直播聊天 overlay（旧 LeePark 的弹幕渲染即直播聊天消息）。
 */
class DanmakuEntry(
    val id: String,
    val text: String,
    val width: Float,
    val author: String = "",
)

class DanmakuFlight(
    val entry: DanmakuEntry,
    val lane: Int,
    var x: Float,
)

class DanmakuScheduler {
    private data class Pending(val entry: DanmakuEntry, val receivedNanos: Long)

    private val pending = ArrayDeque<Pending>()
    private val seen = LinkedHashSet<String>()
    private val activeList = ArrayList<DanmakuFlight>()
    private var nowNanos = 0L
    private var width = 0f
    private var height = 0f
    private var rowHeight = 0f
    private var nextLane = 0

    val laneCount: Int
        get() = if (rowHeight <= 0f) 0 else (height / rowHeight).toInt().coerceIn(0, 4)

    val speed: Float
        get() = (width / 6f).coerceIn(60f, 140f)

    val active: List<DanmakuFlight> get() = activeList
    val hasWork: Boolean get() = activeList.isNotEmpty() || pending.isNotEmpty()
    fun contains(id: String): Boolean = seen.contains(id)

    /** 旋转或字号变化后重新排轨；旧消息不倒播，也不挤进新的窄轨。 */
    fun configure(width: Float, height: Float, rowHeight: Float) {
        if (this.width == width && this.height == height && this.rowHeight == rowHeight) return
        clear()
        this.width = if (width.isFinite()) width.coerceAtLeast(0f) else 0f
        this.height = if (height.isFinite()) height.coerceAtLeast(0f) else 0f
        this.rowHeight = if (rowHeight.isFinite()) rowHeight.coerceAtLeast(0f) else 0f
    }

    fun remember(id: String): Boolean {
        if (!seen.add(id)) return false
        if (seen.size > 1024) {
            val first = seen.firstOrNull() ?: return true
            seen.remove(first)
        }
        return true
    }

    fun add(entry: DanmakuEntry) {
        if (!remember(entry.id) || laneCount == 0 || width <= 0f ||
            !entry.width.isFinite() || entry.width <= 0f
        ) return
        if (pending.size == MAX_PENDING) pending.removeFirst()
        pending.addLast(Pending(entry, nowNanos))
        dispatch()
    }

    fun advance(elapsedNanos: Long) {
        if (elapsedNanos <= 0L) return
        nowNanos += elapsedNanos
        val distance = speed * elapsedNanos / 1_000_000_000f
        for (flight in activeList) flight.x -= distance
        activeList.removeAll { flight -> flight.x + flight.entry.width <= 0f }
        pending.removeAll { item -> nowNanos - item.receivedNanos > MAX_WAIT_NANOS }
        dispatch()
    }

    private fun dispatch() {
        if (laneCount <= 0) return
        while (pending.isNotEmpty() && activeList.size < MAX_ACTIVE) {
            var available: Int? = null
            for (offset in 0 until laneCount) {
                val lane = (nextLane + offset) % laneCount
                // 所有弹幕速度一致：前一条的尾端留出 gap 后便不会追尾。
                val free = activeList.all { it.lane != lane || it.x + it.entry.width + GAP <= width }
                if (free) {
                    available = lane
                    break
                }
            }
            val lane = available ?: break
            activeList.add(DanmakuFlight(pending.removeFirst().entry, lane, width))
            nextLane = (lane + 1) % laneCount
        }
    }

    fun clear(forget: Boolean = false) {
        pending.clear()
        activeList.clear()
        nextLane = 0
        if (forget) seen.clear()
    }

    companion object {
        const val MAX_PENDING = 24
        const val MAX_ACTIVE = 16
        const val GAP = 28f
        const val MAX_WAIT_NANOS = 4_000_000_000L
    }
}

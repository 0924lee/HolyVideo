package com.holyvideo.app.telegram

import com.holyvideo.app.business.HostBusinessNative
import com.holyvideo.app.business.HostBusinessResult
import com.holyvideo.app.business.expectIntValue
import com.holyvideo.app.business.expectJsonArray
import com.holyvideo.app.business.expectJsonObject
import com.holyvideo.app.business.expectLongValue
import com.holyvideo.app.business.expectStringList
import com.holyvideo.app.business.expectStringValue
import com.holyvideo.app.business.invalidShape
import com.holyvideo.app.business.objInt
import com.holyvideo.app.business.objLong
import com.holyvideo.app.business.objString
import com.holyvideo.app.business.requiredField
import com.holyvideo.app.business.strictMap
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import com.holyvideo.app.business.HostBusinessCaller

/**
 * Which still thumbnails may use the network, and in what order.
 *
 * Telegram Android draws the stripped mini image as a placeholder, then the
 * message thumbnail, and does not download the video to fill a media cell
 * (SharedPhotoVideoCell2.setImage, commit 21f7d109). Small files have their
 * own queue, default 5 at a time; large video downloads stay at 2
 * (MessagesController.smallQueueMaxActiveOperations / largeQueueMaxActiveOperations,
 * FileLoaderPriorityQueue.checkLoadingOperationInternal). ImageLoader decodes
 * on cacheOutQueue and keys caches by account. TDLib getMessages reads many
 * messages in one chat with one request. Nothing here moves the playing file.
 */
object TelegramThumbPlan {
    /** Same default as Telegram Android's small-file queue, not the large-file queue. */
    const val STILL_SLOTS = 5
    /** Visible grid cells may use more small-file slots while playback is comfortable. */
    const val FAST_STILL_SLOTS = 10
    const val MESSAGE_BATCH = 100
    /** One coalescing window lets all cells bound in one frame share one GetMessages call. */
    const val READ_BATCH_MS = 36L
    /** A few 529-cell pages of still thumbnails, with headroom for fast fling reuse. */
    const val CACHE_BYTES = 64L * 1024L * 1024L
    /** Keeps one large media page in memory so scrolling back does not refetch it. */
    const val META_CACHE = 800
    const val READ_ATTEMPTS = 2
    const val STILL_ATTEMPTS = 2

    /** [failures] is how many times this key has already failed. One retry, then stop. */
    fun shouldRetry(failures: Int, max: Int = READ_ATTEMPTS): Boolean = failures in 1 until max

    /** Thumbnail cancellation must not hit the file the player is reading. */
    fun canCancel(fileId: Int, playingFileId: Int): Boolean = fileId > 0 && fileId != playingFileId

    /**
     * Length and stage are the key, so a later still never reuses the mini
     * bitmap. The modified time is not: the cache touches a still to keep it
     * in the LRU, and that must not turn a memory hit into a fresh decode.
     */
    fun coilKey(path: String, length: Long, still: Boolean): String = "$path:$length:${if (still) "s" else "m"}"

    fun coilKey(file: java.io.File): String {
        val marked = java.io.File(file.parentFile, file.nameWithoutExtension + ".still").isFile
        val still = marked || file.length() > TelegramThumbs.MINI_MAX_BYTES
        return coilKey(file.absolutePath, file.length(), still)
    }

    /** Touch a still for the LRU at most this often, not on every bind. */
    const val TOUCH_MS = 10L * 60L * 1000L

    fun shouldTouch(modified: Long, now: Long): Boolean = now - modified >= TOUCH_MS

    data class MessageBatch(val chatId: Long, val keys: List<String>, val messageIds: LongArray)

    fun ordered(visible: List<String>, nearby: List<String>, caller: HostBusinessCaller = HostBusinessNative): List<String> {
        when (val result = caller.call("telegramThumb.ordered", buildJsonObject {
            put("visible", buildJsonArray { visible.forEach { add(JsonPrimitive(it)) } })
            put("nearby", buildJsonArray { nearby.forEach { add(JsonPrimitive(it)) } })
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("telegramThumb.ordered") { data ->
                    expectStringList(data, "telegramThumb.ordered")
                }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return orderedLegacy(visible, nearby)
    }

    internal fun orderedLegacy(visible: List<String>, nearby: List<String>): List<String> {
        val seen = LinkedHashSet<String>()
        visible.forEach { if (it.isNotBlank()) seen.add(it) }
        nearby.forEach { if (it.isNotBlank()) seen.add(it) }
        return seen.toList()
    }

    /**
     * Visible grid cells can use more still workers when the playing file is
     * comfortable; keep Android's five-file default while playback is hungry.
     */
    fun stillSlots(gridOpen: Boolean, playbackHungry: Boolean, caller: HostBusinessCaller = HostBusinessNative): Int {
        when (val result = caller.call("telegramThumb.stillSlots", buildJsonObject {
            put("gridOpen", gridOpen)
            put("playbackHungry", playbackHungry)
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("telegramThumb.stillSlots") { data ->
                    val value = expectIntValue(data, "telegramThumb.stillSlots")
                    if (value != STILL_SLOTS && value != FAST_STILL_SLOTS) {
                        invalidShape("telegramThumb.stillSlots=$value")
                    }
                    value
                }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return stillSlotsLegacy(gridOpen, playbackHungry)
    }

    internal fun stillSlotsLegacy(gridOpen: Boolean, playbackHungry: Boolean): Int {
        return if (gridOpen && !playbackHungry) FAST_STILL_SLOTS else STILL_SLOTS
    }

    fun batches(
        keys: List<String>,
        parse: (String) -> Pair<Long, Long>?,
        limit: Int = MESSAGE_BATCH, caller: HostBusinessCaller = HostBusinessNative
    ): List<MessageBatch> {
        if (caller === HostBusinessNative) return batchesLegacy(keys, parse, limit)
        when (val result = caller.call("telegramThumb.batches", buildJsonObject {
            put("keys", buildJsonArray { keys.forEach { add(JsonPrimitive(it)) } })
            put("limit", limit)
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("telegramThumb.batches") { data ->
                    expectJsonArray(data, "telegramThumb.batches").mapIndexed { index, element ->
                        val obj = expectJsonObject(element, "telegramThumb.batches[$index]")
                        val what = "telegramThumb.batches[$index]"
                        val chatId = objLong(obj, "chatId", what)
                        val batchKeys = expectStringList(requiredField(obj, "keys", what), "$what.keys")
                        val ids = expectJsonArray(requiredField(obj, "messageIds", what), "$what.messageIds")
                            .mapIndexed { idIndex, idElement ->
                                expectLongValue(idElement, "$what.messageIds[$idIndex]")
                            }
                        if (batchKeys.size != ids.size) invalidShape("$what keys/messageIds 数量不一致")
                        MessageBatch(chatId, batchKeys, ids.toLongArray())
                    }
                }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return batchesLegacy(keys, parse, limit)
    }

    internal fun batchesLegacy(
        keys: List<String>,
        parse: (String) -> Pair<Long, Long>?,
        limit: Int = MESSAGE_BATCH,
    ): List<MessageBatch> {
        val grouped = LinkedHashMap<Long, MutableList<Pair<String, Long>>>()
        val seen = HashSet<String>()
        for (key in keys) {
            if (!seen.add(key)) continue
            val parsed = parse(key) ?: continue
            grouped.getOrPut(parsed.first) { mutableListOf() }.add(key to parsed.second)
        }
        val out = mutableListOf<MessageBatch>()
        val size = limit.coerceAtLeast(1)
        for ((chat, pairs) in grouped) {
            pairs.chunked(size).forEach { chunk ->
                out += MessageBatch(
                    chat,
                    chunk.map { it.first },
                    chunk.map { it.second }.toLongArray(),
                )
            }
        }
        return out
    }

    data class Cached(val name: String, val bytes: Long, val touchedAt: Long)

    /** Oldest unpinned files first. Pinned names stay even when the cap cannot be met. */
    fun victims(entries: List<Cached>, maxBytes: Long, pinned: Set<String>, caller: HostBusinessCaller = HostBusinessNative): List<Cached> {
        when (val result = caller.call("telegramThumb.victims", buildJsonObject {
            put("entries", buildJsonArray {
                entries.forEach { entry ->
                    add(buildJsonObject {
                        put("name", entry.name)
                        put("bytes", entry.bytes)
                        put("touchedAt", entry.touchedAt)
                    })
                }
            })
            put("maxBytes", maxBytes)
            put("pinned", buildJsonArray { pinned.forEach { add(JsonPrimitive(it)) } })
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("telegramThumb.victims") { data ->
                    expectJsonArray(data, "telegramThumb.victims").mapIndexed { index, element ->
                        val obj = expectJsonObject(element, "telegramThumb.victims[$index]")
                        val what = "telegramThumb.victims[$index]"
                        Cached(
                            name = objString(obj, "name", what),
                            bytes = objLong(obj, "bytes", what),
                            touchedAt = objLong(obj, "touchedAt", what),
                        )
                    }
                }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return victimsLegacy(entries, maxBytes, pinned)
    }

    internal fun victimsLegacy(entries: List<Cached>, maxBytes: Long, pinned: Set<String>): List<Cached> {
        var total = entries.sumOf { it.bytes.coerceAtLeast(0L) }
        if (maxBytes < 0L || total <= maxBytes) return emptyList()
        val drop = mutableListOf<Cached>()
        val ordered = entries
            .filter { it.name !in pinned }
            .sortedWith(compareBy({ it.touchedAt }, { it.name }))
        for (entry in ordered) {
            if (total <= maxBytes) break
            drop += entry
            total -= entry.bytes.coerceAtLeast(0L)
        }
        return drop
    }

    data class Started(val key: String, val generation: Int)
    data class Change(val started: List<Started> = emptyList(), val stop: List<String> = emptyList())

    /**
     * At most [slots] still downloads. Visible cells take free slots before
     * nearby rows. A nearby download already running is stopped only when a
     * visible cell is waiting and every slot is full.
     */
    class Gate(slots: Int = STILL_SLOTS) {
        private var limit: Int = slots.coerceAtLeast(1)
        private val running = LinkedHashMap<String, Boolean>()
        private val generation = HashMap<String, Int>()
        private val waitVisible = ArrayDeque<String>()
        private val waitNearby = ArrayDeque<String>()

        fun setSlots(value: Int): Change = synchronized(this) {
            val next = value.coerceAtLeast(1)
            if (next == limit) return Change()
            limit = next
            rebalance()
        }

        fun generationOf(key: String): Int = synchronized(this) { generation[key] ?: 0 }

        fun offer(key: String, visible: Boolean): Change = synchronized(this) {
            if (key.isBlank()) return Change()
            if (key in running || key in waitVisible || key in waitNearby) {
                if (key in running && visible) running[key] = true
                if (visible) promote(setOf(key))
                return rebalance()
            }
            if (visible) waitVisible.addLast(key) else waitNearby.addLast(key)
            rebalance()
        }

        /** Park a stopped key without taking a slot from the cell that just started. */
        fun park(key: String, visible: Boolean): Unit = synchronized(this) {
            if (key.isBlank() || key in running || key in waitVisible || key in waitNearby) return
            if (visible) waitVisible.addLast(key) else waitNearby.addLast(key)
        }

        /**
         * [hold] are keys that just left the visible window but are still
         * allowed to finish inside the same scroll gesture. They count as
         * non-visible running work, so a new visible cell may still preempt
         * them when every slot is occupied.
         */
        fun focus(
            visible: Set<String>,
            nearby: Set<String>,
            hold: Set<String> = emptySet(),
        ): Change = synchronized(this) {
            val keep = visible + nearby + hold
            val sortedKeep = keep
            val stop = mutableListOf<String>()
            (waitVisible + waitNearby).filter { it !in sortedKeep }.forEach { bump(it) }
            waitVisible.removeAll { it !in sortedKeep }
            waitNearby.removeAll { it !in sortedKeep }
            running.keys.filter { it !in sortedKeep }.forEach { key ->
                running.remove(key)
                bump(key)
                stop += key
            }
            running.keys.toList().forEach { key -> running[key] = key in visible }
            val demoted = waitVisible.filter { it !in visible }
            if (demoted.isNotEmpty()) {
                waitVisible.removeAll { it in demoted }
                demoted.forEach { if (it !in waitNearby) waitNearby.addLast(it) }
            }
            promote(visible)
            val change = rebalance()
            Change(change.started, (stop + change.stop).distinct())
        }

        fun finish(key: String, generation: Int): Change = synchronized(this) {
            if (this.generation[key] != generation) return Change()
            val wasRunning = running.remove(key) != null
            val wasWaiting = waitVisible.remove(key) || waitNearby.remove(key)
            if (!wasRunning && !wasWaiting) return Change()
            rebalance()
        }

        fun clear() = synchronized(this) {
            running.clear()
            generation.clear()
            waitVisible.clear()
            waitNearby.clear()
        }

        private fun promote(visible: Set<String>) {
            val moved = waitNearby.filter { it in visible }
            if (moved.isEmpty()) return
            waitNearby.removeAll { it in moved }
            val existing = waitVisible.toList()
            waitVisible.clear()
            moved.forEach { waitVisible.addLast(it) }
            existing.forEach { if (it !in waitVisible) waitVisible.addLast(it) }
        }

        private fun bump(key: String) {
            generation[key] = (generation[key] ?: 0) + 1
        }

        private fun rebalance(): Change {
            val stop = mutableListOf<String>()
            while (waitVisible.isNotEmpty() && running.size >= limit) {
                val victim = running.entries.firstOrNull { !it.value }?.key ?: break
                running.remove(victim)
                bump(victim)
                stop += victim
            }
            val started = mutableListOf<Started>()
            while (running.size < limit) {
                val fromVisible = waitVisible.isNotEmpty()
                val next = when {
                    fromVisible -> waitVisible.removeFirst()
                    waitNearby.isNotEmpty() -> waitNearby.removeFirst()
                    else -> break
                }
                val gen = (generation[next] ?: 0) + 1
                generation[next] = gen
                running[next] = fromVisible
                started += Started(next, gen)
            }
            return Change(started, stop)
        }
    }

    data class Schedule(
        val readParallel: Int,
        val stillSlots: Int,
        val keysPerRead: Int,
        val visibleFirst: Boolean,
    )

    data class ScheduleResult(val readRequests: Int, val firstScreenTick: Int, val windowTick: Int)

    /**
     * Discrete ticks for one chat window. [readDelay] and [stillDelay] are the
     * same simulated units for every schedule. They are not device timings.
     */
    fun simulate(
        visible: Int,
        nearby: Int,
        schedule: Schedule,
        readDelay: Int,
        stillDelay: Int, caller: HostBusinessCaller = HostBusinessNative
    ): ScheduleResult {
        when (val result = caller.call("telegramThumb.simulate", buildJsonObject {
            put("visible", visible)
            put("nearby", nearby)
            put("readParallel", schedule.readParallel)
            put("stillSlots", schedule.stillSlots)
            put("keysPerRead", schedule.keysPerRead)
            put("visibleFirst", schedule.visibleFirst)
            put("readDelay", readDelay)
            put("stillDelay", stillDelay)
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("telegramThumb.simulate") { data ->
                    val obj = expectJsonObject(data, "telegramThumb.simulate")
                    val what = "telegramThumb.simulate"
                    val reads = objInt(obj, "readRequests", what)
                    val first = objInt(obj, "firstScreenTick", what)
                    val window = objInt(obj, "windowTick", what)
                    if (reads < 0 || first < 0 || window < 0) invalidShape("$what 负值")
                    ScheduleResult(reads, first, window)
                }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return simulateLegacy(visible, nearby, schedule, readDelay, stillDelay)
    }

    internal fun simulateLegacy(
        visible: Int,
        nearby: Int,
        schedule: Schedule,
        readDelay: Int,
        stillDelay: Int,
    ): ScheduleResult {
        val count = visible + nearby
        if (count <= 0 || readDelay <= 0 || stillDelay <= 0) {
            return ScheduleResult(0, 0, 0)
        }
        val isVisible = BooleanArray(count) { it < visible }
        val done = IntArray(count) { -1 }
        var next = 0
        var reads = 0
        var tick = 0
        val reading = mutableListOf<Pair<Int, IntRange>>()
        val running = mutableListOf<Pair<Int, Int>>()
        val waitVisible = ArrayDeque<Int>()
        val waitNearby = ArrayDeque<Int>()
        fun startReads() {
            val parallel = schedule.readParallel.coerceAtLeast(1)
            val batch = schedule.keysPerRead.coerceAtLeast(1)
            while (reading.size < parallel && next < count) {
                val end = (next + batch).coerceAtMost(count)
                reading += (tick + readDelay) to (next until end)
                next = end
                reads++
            }
        }
        fun startStills() {
            val slots = schedule.stillSlots.coerceAtLeast(1)
            while (running.size < slots && (waitVisible.isNotEmpty() || waitNearby.isNotEmpty())) {
                val index = when {
                    schedule.visibleFirst && waitVisible.isNotEmpty() -> waitVisible.removeFirst()
                    schedule.visibleFirst -> waitNearby.removeFirst()
                    waitVisible.isNotEmpty() -> waitVisible.removeFirst()
                    else -> waitNearby.removeFirst()
                }
                running += (tick + stillDelay) to index
            }
        }
        startReads()
        var guard = 0
        while (done.any { it < 0 } && guard++ < 100_000) {
            val nextTick = minOf(
                reading.minOfOrNull { it.first } ?: Int.MAX_VALUE,
                running.minOfOrNull { it.first } ?: Int.MAX_VALUE,
            )
            if (nextTick == Int.MAX_VALUE) break
            tick = nextTick
            val finishedReads = reading.filter { it.first == tick }
            reading.removeAll { it.first == tick }
            finishedReads.forEach { (_, indexes) ->
                indexes.forEach { index ->
                    if (schedule.visibleFirst && !isVisible[index]) waitNearby.addLast(index)
                    else waitVisible.addLast(index)
                }
            }
            val finishedStills = running.filter { it.first == tick }
            running.removeAll { it.first == tick }
            finishedStills.forEach { (_, index) -> done[index] = tick }
            startReads()
            startStills()
        }
        val visibleDone = done.take(visible).filter { it >= 0 }
        val allDone = done.filter { it >= 0 }
        return ScheduleResult(
            reads,
            visibleDone.maxOrNull() ?: tick,
            allDone.maxOrNull() ?: tick,
        )
    }
}

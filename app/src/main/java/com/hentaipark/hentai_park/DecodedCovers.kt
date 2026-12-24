package com.hentaipark.hentai_park

import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.runtime.compositionLocalOf
import kotlinx.coroutines.Dispatchers
import org.json.JSONObject
import uniffi.park_ffi.SourceImages
import java.io.FileInputStream
import java.lang.ref.WeakReference
import java.security.MessageDigest

internal val LocalDecodedCovers = compositionLocalOf<DecodedCovers?> { null }
// 网络请求仍使用站点的并发上限。只限制同时做校验和像素解码的任务数。
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
internal val coverDecodeDispatcher = Dispatchers.IO.limitedParallelism(2)
internal data class CoverLoad(val bitmap: Bitmap, val reused: Boolean, val isFullQuality: Boolean = true)

/** 只保留当前前台会话的列表封面。淘汰时视图可能还在使用图片，不主动 recycle。 */
internal class DecodedCovers {
    private class Entry(
        val bitmap: Bitmap,
        val fingerprint: ByteArray,
        val loader: WeakReference<SourceImages>,
        val row: WeakReference<JSONObject>,
        val isFullQuality: Boolean,
    )

    private val limit = minOf(Runtime.getRuntime().maxMemory() / 8, 32L * 1024 * 1024).toInt()
    private val memory = object : LruCache<CoverKey, Entry>(limit) {
        override fun sizeOf(key: CoverKey, value: Entry) = value.bitmap.allocationByteCount.coerceAtLeast(256 * 1024)
    }
    private val downsampledBitmaps = java.util.Collections.newSetFromMap(java.util.WeakHashMap<Bitmap, Boolean>())
    private var generation = 0L

    init {
        register(this)
    }

    private fun Entry.satisfies(minWidthPx: Int, minHeightPx: Int): Boolean {
        if (bitmap.isRecycled) return false
        if (isFullQuality) return true
        if (minWidthPx <= 0 || minHeightPx <= 0) return false
        return bitmap.width >= minWidthPx && bitmap.height >= minHeightPx
    }

    @Synchronized
    fun isFullQuality(bitmap: Bitmap): Boolean = !downsampledBitmaps.contains(bitmap)

    @Synchronized
    fun trimToFraction(fraction: Float) {
        val target = (limit * fraction.coerceIn(0f, 1f)).toInt()
        if (target <= 0) {
            clear()
        } else {
            memory.trimToSize(target)
        }
    }

    @Synchronized
    fun clear() {
        generation++
        memory.evictAll()
        downsampledBitmaps.clear()
    }

    companion object {
        private val active = java.util.Collections.newSetFromMap(java.util.WeakHashMap<DecodedCovers, Boolean>())

        @Synchronized
        private fun register(instance: DecodedCovers) {
            active.add(instance)
        }

        private fun snapshot(): List<DecodedCovers> = synchronized(this) { active.toList() }

        fun trimAll(fraction: Float) {
            snapshot().forEach { it.trimToFraction(fraction) }
        }

        fun clearAll() {
            snapshot().forEach { it.clear() }
        }
    }

    // 仅同一个原生加载器、同一条结果可立即复用，刷新或切换账号后重新经过原生图片授权。
    fun current(origin: CoverOrigin, loader: SourceImages, minWidthPx: Int = 0, minHeightPx: Int = 0): Bitmap? {
        val row = origin.row ?: return null
        return memory.get(origin.key)?.takeIf {
            it.loader.get() === loader && it.row.get() === row && it.satisfies(minWidthPx, minHeightPx)
        }?.bitmap
    }

    fun load(
        key: CoverKey,
        row: JSONObject?,
        loader: SourceImages,
        path: String,
        minWidthPx: Int = 0,
        minHeightPx: Int = 0,
        decode: () -> Bitmap,
    ): CoverLoad = loadImage(key, row, loader, path, minWidthPx, minHeightPx) {
        val bmp = decode()
        val full = minWidthPx <= 0 || minHeightPx <= 0
        DecodedImage(bmp, if (full) 1 else 2, cappedByBudget = false, bmp.width, bmp.height)
    }

    // 返回主页时加载器可能已重建。原生授权返回的是临时文件，在持有租约时核对内容。
    fun loadImage(
        key: CoverKey,
        row: JSONObject?,
        loader: SourceImages,
        path: String,
        minWidthPx: Int = 0,
        minHeightPx: Int = 0,
        decode: () -> DecodedImage,
    ): CoverLoad {
        val version = synchronized(this) { generation }
        val hash = MessageDigest.getInstance("SHA-256")
        FileInputStream(path).use { input ->
            val buffer = ByteArray(32 * 1024)
            while (true) {
                val length = input.read(buffer)
                if (length < 0) break
                hash.update(buffer, 0, length)
            }
        }
        val fingerprint = hash.digest()
        val cached = memory.get(key)
        val hitEntry = cached?.takeIf {
            it.fingerprint.contentEquals(fingerprint) && it.satisfies(minWidthPx, minHeightPx)
        }
        val decoded = if (hitEntry == null) decode() else null
        val image = hitEntry?.bitmap ?: requireNotNull(decoded).bitmap
        val entryFullQuality = hitEntry?.isFullQuality ?: requireNotNull(decoded).isFullQuality
        synchronized(this) {
            if (entryFullQuality) downsampledBitmaps.remove(image) else downsampledBitmaps.add(image)
            if (generation == version && image.allocationByteCount <= limit / 2) {
                val existing = memory.get(key)
                val keepExistingPixels = existing != null &&
                    !existing.bitmap.isRecycled &&
                    existing.fingerprint.contentEquals(fingerprint) &&
                    existing.bitmap.width >= image.width &&
                    existing.bitmap.height >= image.height &&
                    (existing.isFullQuality || !entryFullQuality)
                if (keepExistingPixels) {
                    // 保留更高分辨率像素的同时，将复用绑定更新到当前已通过授权的 loader 与 row。
                    memory.put(key, Entry(existing.bitmap, fingerprint, WeakReference(loader), WeakReference(row), existing.isFullQuality))
                } else {
                    memory.put(key, Entry(image, fingerprint, WeakReference(loader), WeakReference(row), entryFullQuality))
                }
            }
        }
        return CoverLoad(image, hitEntry != null, entryFullQuality)
    }
}

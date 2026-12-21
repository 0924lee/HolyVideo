package com.holyvideo.app.leepark

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import uniffi.park_ffi.ChapterKey
import uniffi.park_ffi.DownloadBook
import uniffi.park_ffi.OfflineChapter
import java.io.File
import java.security.MessageDigest

/** 作品离线下载：经 Rust `DownloadBook` / `enqueue_download` / `run_download` 执行。 */
object ParkWorkDownload {
    fun downloadDirectory(context: Context): File =
        File(context.getExternalFilesDir(null) ?: context.filesDir, "downloads").apply { mkdirs() }

    /**
     * 将作品入队并立即尝试执行下载（在 IO 线程调用）。
     * comic / novel 支持整部章节；video 需要先由 Rust 选中播放线路（原生首版只入队首集，
     * 多集视频请逐集或使用旧版下载管理）。其他类型返回错误说明。
     */
    suspend fun downloadWork(runtime: LeeParkRuntime, work: ParkWork, detailJson: String?, directory: File): String {
        return withContext(Dispatchers.IO) {
            val manifest = runCatching { JSONObject(runtime.sourceManifestJson(work.source)) }.getOrDefault(JSONObject())
            val sourceType = manifest.optString("type")
            val media = when (sourceType) {
                "video" -> "video"
                "novel" -> "novel"
                "comic", "gallery", "illustration", "article" -> "comic"
                "voice" -> "bundle"
                else -> "comic"
            }
            if (media == "bundle") throw IllegalStateException("音声/附件类作品请在作品页使用旧版下载或音声页保存附件")
            val detail = detailJson?.let { runCatching { JSONObject(it) }.getOrNull() }
                ?: runCatching { JSONObject(work.rawJson) }.getOrDefault(JSONObject())
            val offline = ArrayList<OfflineChapter>()
            val chapterArray = detail.optJSONArray("chapters")
            if (chapterArray != null && chapterArray.length() > 0) {
                for (i in 0 until chapterArray.length()) {
                    val row = chapterArray.optJSONObject(i) ?: continue
                    val id = row.optString("id").ifBlank { row.optString("chapterId") }
                    if (id.isBlank()) continue
                    offline.add(OfflineChapter(id, row.optString("title").ifBlank { id }))
                }
            }
            val singleId = if (offline.isEmpty()) {
                detail.optString("singleChapterId").takeIf { it.isNotBlank() } ?: "_"
            } else null
            if (offline.isEmpty()) offline.add(OfflineChapter(singleId!!, work.title))
            if (media == "video" && offline.size > 1) {
                // Rust enqueue 的线路选择按首个章节校验；多集视频逐集下载请使用旧版。
                val first = offline.first()
                offline.clear()
                offline.add(first)
            }
            val domain = detail.optString("contentDomain").ifBlank { work.category }.ifBlank { media }
            val cover = work.cover.takeIf { it.isNotBlank() }
            val book = DownloadBook(work.source, work.id, work.title, media, domain, cover, singleId)
            var lines: uniffi.park_ffi.VideoLines? = null
            var index: UInt? = null
            if (media == "video") {
                val first = offline.first()
                val loaded = runtime.videoLines(work.source, work.id, first.id)
                val options = loaded.options()
                if (options.isEmpty()) {
                    runCatching { loaded.close() }
                    throw IllegalStateException("没有可用的下载线路")
                }
                val selected = options.indexOfFirst { it.preferred }.coerceAtLeast(0)
                val key = ChapterKey(work.source, work.id, first.id)
                runtime.store.chooseVideoDownloadLine(key, loaded, selected.toUInt())
                lines = loaded
                index = selected.toUInt()
            }
            try {
                runtime.store.enqueueDownload(book, offline, directory.path, lines, index)
            } finally {
                runCatching { lines?.close() }
            }
            val ok = runtime.withRequest { req ->
                runtime.source.runDownload(runtime.store, work.source, work.id, 3u, 1u, 3u, req)
            }
            if (ok) "下载完成：${work.title}" + if (sourceType == "video" && (detail.optJSONArray("chapters")?.length() ?: 0) > 1) "（视频首集）" else ""
            else "任务已入队，等待队列/重试：${work.title}"
        }
    }

    suspend fun deleteWork(runtime: LeeParkRuntime, db: ParkDb, source: String, work: String): Boolean {
        return withContext(Dispatchers.IO) {
            val chapters = runCatching {
                runtime.store.downloadChapters(source, work).map { it.id }
            }.getOrDefault(emptyList())
            if (chapters.isNotEmpty()) {
                runCatching { runtime.store.deleteDownload(source, work, chapters) }
            }
            db.deleteWorkTask(source, work)
        }
    }
}

/** 生成与旧版 SubscriptionStore 一致的订阅 identity：sha256(jsonEncode([source, dimension, target]))。 */
fun subscriptionIdentity(source: String, dimension: String, target: String): String {
    val json = JSONArray().put(source).put(dimension).put(target).toString()
    return MessageDigest.getInstance("SHA-256").digest(json.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }
}

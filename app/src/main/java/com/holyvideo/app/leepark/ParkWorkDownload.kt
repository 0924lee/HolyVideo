package com.holyvideo.app.leepark

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import uniffi.park_ffi.ChapterKey
import uniffi.park_ffi.ComicFormat
import uniffi.park_ffi.DownloadBook
import uniffi.park_ffi.DownloadTarget
import uniffi.park_ffi.OfflineChapter
import java.io.File
import java.security.MessageDigest

/** 作品离线下载：经 Rust `DownloadBook` / `enqueue_download` / `run_download` 执行。 */
object ParkWorkDownload {
    fun downloadDirectory(context: Context): File =
        File(context.getExternalFilesDir(null) ?: context.filesDir, "downloads").apply { mkdirs() }

    /**
     * 将作品入队并立即尝试执行下载（在 IO 线程调用）。
     * comic / novel 支持整部章节；video 传入全部章节并用首章播放线路建立线路选择，
     * 由 Rust `run_download` 逐章重新解析视频线路下载（与上游 WorkDownload.kt 一致）。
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
            val chapterCount = offline.size
            if (ok) "下载完成：${work.title}" + if (media == "video" && chapterCount > 1) "（$chapterCount 集）" else ""
            else "任务已入队，等待队列/重试：${work.title}"
        }
    }


    /** 队列暂停/继续：Rust changeDownloadQueue；resume=true 时返回是否有待恢复目标。 */
    suspend fun changeQueue(runtime: LeeParkRuntime, source: String, work: String, resume: Boolean): Boolean {
        return withContext(Dispatchers.IO) {
            val changed = runtime.store.changeDownloadQueue(listOf(DownloadTarget(source, work)), resume)
            changed.isNotEmpty()
        }
    }

    /** 执行已入队/已恢复的任务（阻塞到该作品队列章节完成或被暂停/失败）。 */
    suspend fun runQueued(runtime: LeeParkRuntime, source: String, work: String): Boolean {
        return withContext(Dispatchers.IO) {
            runtime.withRequest { req ->
                runtime.source.runDownload(runtime.store, source, work, 3u, 1u, 3u, req)
            }
        }
    }

    /** 导出一个已完成视频章节为导出目录下的文件（Rust exportVideoEpisode 返回路径）。 */
    suspend fun exportVideo(runtime: LeeParkRuntime, source: String, work: String, chapterId: String, destinationDir: File): String {
        return withContext(Dispatchers.IO) {
            directory(destinationDir)
            runtime.withRequest { req ->
                runtime.store.exportVideoEpisode(ChapterKey(source, work, chapterId), destinationDir.path, req)
            }
        }
    }

    /** 导出已完成漫画为 CBZ/PDF（Rust exportComic，maxPages 与旧版 pdfPagesPerFile 默认 300 一致）。 */
    suspend fun exportComic(
        runtime: LeeParkRuntime, source: String, work: String, format: ComicFormat,
        destinationDir: File, cacheDir: File, locale: String, maxPages: Int = 300,
    ): List<String> {
        return withContext(Dispatchers.IO) {
            directory(destinationDir)
            cacheDir.mkdirs()
            runtime.withRequest { req ->
                runtime.store.exportComic(source, work, format, maxPages.coerceIn(0, 5000), destinationDir.path, cacheDir.path, locale, req)
            }
        }
    }

    fun isWifiConnected(context: Context): Boolean {
        return runCatching {
            val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
            val network = manager.activeNetwork ?: return false
            val caps = manager.getNetworkCapabilities(network) ?: return false
            caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI)
        }.getOrDefault(false)
    }

    private fun directory(dir: File) {
        if (!dir.exists() && !dir.mkdirs()) throw IllegalStateException("无法创建导出目录：${dir.path}")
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

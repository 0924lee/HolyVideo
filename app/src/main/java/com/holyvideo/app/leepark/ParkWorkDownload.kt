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
    suspend fun downloadWork(
        runtime: LeeParkRuntime,
        work: ParkWork,
        detailJson: String?,
        directory: File,
        selectedChapters: Set<String>? = null,
        preferredLine: Int? = null,
    ): String {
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
            if (media == "bundle") throw IllegalStateException("音声/附件类作品请在音声播放页目录中执行整轨离线或导出")
            val detail = detailJson?.let { runCatching { JSONObject(it) }.getOrNull() }
                ?: runCatching { JSONObject(work.rawJson) }.getOrDefault(JSONObject())
            val allChapters = ArrayList<OfflineChapter>()
            val chapterArray = detail.optJSONArray("chapters")
            if (chapterArray != null && chapterArray.length() > 0) {
                for (i in 0 until chapterArray.length()) {
                    val row = chapterArray.optJSONObject(i) ?: continue
                    val id = row.optString("id").ifBlank { row.optString("chapterId") }
                    if (id.isBlank()) continue
                    allChapters.add(OfflineChapter(id, row.optString("title").ifBlank { id }))
                }
            }
            val filtering = allChapters.isNotEmpty() && selectedChapters != null
            val offline = if (filtering) {
                val picked = allChapters.filter { it.id in selectedChapters!! }
                if (picked.isEmpty()) throw IllegalStateException("请至少选择一个章节")
                ArrayList(picked)
            } else allChapters
            val singleId = if (allChapters.isEmpty()) {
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
                val selected = preferredLine?.takeIf { it in options.indices }
                    ?: options.indexOfFirst { it.preferred }.coerceAtLeast(0)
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

    /**
     * 音声/附件作品按选中章节入队离线 bundle（每章独立节点，带字幕轨；未选择时整部）。
     * 与旧详情页章节多选下载一致：逐章 enqueueAttachmentBundle 合并进同一任务后执行。
     */
    suspend fun downloadVoiceChapters(
        runtime: LeeParkRuntime,
        work: ParkWork,
        detailJson: String?,
        directory: File,
        selected: Set<String>? = null,
    ): String {
        return withContext(Dispatchers.IO) {
            val detail = detailJson?.let { runCatching { JSONObject(it) }.getOrNull() }
                ?: runCatching { JSONObject(work.rawJson) }.getOrDefault(JSONObject())
            val rows = ArrayList<Pair<String, String>>()
            detail.optJSONArray("chapters")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optString("id").ifBlank { o.optString("chapterId") }
                    if (id.isBlank()) continue
                    rows.add(id to o.optString("title").ifBlank { id })
                }
            }
            if (rows.isEmpty()) rows.add("_" to work.title)
            val chosen = if (selected != null) rows.filter { it.first in selected } else rows
            if (chosen.isEmpty()) throw IllegalStateException("请至少选择一个章节")
            val book = DownloadBook(
                work.source, work.id, work.title, "voice",
                detail.optString("contentDomain").ifBlank { "voice" },
                work.cover.takeIf { it.isNotBlank() }, null,
            )
            val subtitleMap = detail.optJSONObject("voiceSubtitles") ?: JSONObject()
            val kindMap = detail.optJSONObject("voiceTrackKinds") ?: JSONObject()
            val defaultKind = if (detail.optString("voiceMediaForm") == "videoOnly") "video" else "audio"
            for ((id, title) in chosen) {
                val node = JSONObject()
                    .put("id", id)
                    .put("name", title)
                    .put("type", kindMap.optString(id).ifBlank { defaultKind })
                val subs = subtitleMap.optJSONArray(id)
                if (subs != null && subs.length() > 0) node.put("subtitleIds", subs)
                runtime.store.enqueueAttachmentBundle(book, node.toString(), null, directory.path)
            }
            val ok = runtime.withRequest { req ->
                runtime.source.runDownload(runtime.store, work.source, work.id, 3u, 1u, 3u, req)
            }
            if (ok) "下载完成：${work.title}（${chosen.size} 轨）" else "任务已入队，等待队列/重试：${work.title}"
        }
    }

    /** 导出小说章节为 TXT（优先离线 novelChapter 读取，按章节顺序拼接）。 */
    suspend fun exportNovel(
        runtime: LeeParkRuntime,
        source: String,
        workId: String,
        title: String,
        chapterIds: List<String>,
        destinationDir: File,
    ): File {
        return withContext(Dispatchers.IO) {
            directory(destinationDir)
            val safe = title.replace(Regex("[^A-Za-z0-9._\\-\\u4e00-\\u9fa5]"), "_").take(60).ifBlank { "leepark-novel" }
            val file = File(destinationDir, "$safe.txt")
            val text = StringBuilder()
            val ids = chapterIds.distinct().ifEmpty { listOf("_") }
            for ((index, chapterId) in ids.withIndex()) {
                val key = ChapterKey(source, workId, chapterId)
                val doc = runCatching {
                    runtime.withRequest { req ->
                        runtime.source.novelChapter(runtime.store, key, "", "", req)
                    }
                }.getOrNull() ?: runCatching { runtime.store.offlineNovel(key, "", "") }.getOrNull()
                if (doc == null) {
                    if (text.isNotEmpty()) text.append("\n\n")
                    text.append("第 ${index + 1} 章 $chapterId\n\n（正文不可用：请重新打开章节缓存后导出）")
                    continue
                }
                if (index > 0) text.append("\n\n")
                text.append("第 ${index + 1} 章 ${doc.title}\n\n")
                text.append(doc.text)
            }
            file.writeText(text.toString())
            file
        }
    }

    /** 导出音声/附件离线 bundle 为 zip（收集各章节 bundleFile 资源）。 */
    suspend fun exportBundle(
        runtime: LeeParkRuntime,
        source: String,
        workId: String,
        title: String,
        chapterIds: List<String>,
        destinationDir: File,
    ): File {
        return withContext(Dispatchers.IO) {
            directory(destinationDir)
            val safe = title.replace(Regex("[^A-Za-z0-9._\\-\\u4e00-\\u9fa5]"), "_").take(60).ifBlank { "leepark-voice" }
            val file = File(destinationDir, "$safe.zip")
            val keys = chapterIds.distinct().ifEmpty { listOf("_") }
            java.util.zip.ZipOutputStream(file.outputStream().buffered()).use { zip ->
                var count = 0
                for (chapterId in keys) {
                    val key = ChapterKey(source, workId, chapterId)
                    val contents = runCatching { runtime.store.offlineBundle(key) }.getOrNull() ?: continue
                    for (entry in contents.entries) {
                        val asset = runCatching { runtime.store.bundleFile(key, entry.id) }.getOrNull() ?: continue
                        val sourceFile = runCatching { File(asset.path) }.getOrNull() ?: continue
                        if (!sourceFile.isFile) continue
                        val base = entry.name.ifBlank { entry.id }.replace(Regex("[\\\\/:*?\"<>|]"), "_")
                        val ext = sourceFile.extension.takeIf { it.isNotBlank() }?.let { ".$it" }.orEmpty()
                        val name = if (base.endsWith(ext) || ext.isEmpty()) base else base + ext
                        zip.putNextEntry(java.util.zip.ZipEntry("${chapterId.take(12)}_${entry.id.take(12)}_$name"))
                        sourceFile.inputStream().use { it.copyTo(zip) }
                        zip.closeEntry()
                        count++
                    }
                }
                if (count == 0) {
                    zip.putNextEntry(java.util.zip.ZipEntry("${safe}_empty.txt"))
                    zip.write("该作品尚未离线下载可导出的附件。请先在音声播放页的目录中离线整轨。".toByteArray())
                    zip.closeEntry()
                }
            }
            file
        }
    }

    /** 把文件复制到 cacheDir/app_updates 并生成 LeeParkFileProvider（authority `${applicationId}.updates`）URI 供分享。 */
    fun shareableUri(context: Context, file: File): android.net.Uri {
        val dir = File(context.cacheDir, "app_updates").apply { mkdirs() }
        val target = File(dir, file.name)
        if (file.canonicalPath != target.canonicalPath) file.copyTo(target, overwrite = true)
        return androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.updates", target)
    }

    fun shareFile(context: Context, file: File, title: String = "分享导出文件"): Boolean =
        shareFiles(context, listOf(file), title)

    /** 一次分享多个导出产物（多集视频/多卷漫画）：优先 ACTION_SEND_MULTIPLE，单个时退回 ACTION_SEND。 */
    fun shareFiles(context: Context, files: List<File>, title: String = "分享导出文件"): Boolean = runCatching {
        val existing = files.filter { it.isFile }
        require(existing.isNotEmpty()) { "没有可分享的导出文件" }
        val uris = ArrayList<android.net.Uri>()
        for (file in existing) uris.add(shareableUri(context, file))
        val intent = if (uris.size == 1) {
            android.content.Intent(android.content.Intent.ACTION_SEND)
                .setType("application/octet-stream")
                .putExtra(android.content.Intent.EXTRA_STREAM, uris[0])
        } else {
            android.content.Intent(android.content.Intent.ACTION_SEND_MULTIPLE)
                .setType("application/octet-stream")
                .putParcelableArrayListExtra(android.content.Intent.EXTRA_STREAM, uris)
        }
        intent.addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(android.content.Intent.createChooser(intent, title))
        true
    }.getOrDefault(false)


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

    /** 导出全部已完成视频章节；单章失败不影响其余章节，返回 (成功路径, 失败数)。 */
    suspend fun exportVideos(
        runtime: LeeParkRuntime,
        source: String,
        work: String,
        chapterIds: List<String>,
        destinationDir: File,
    ): Pair<List<String>, Int> {
        return withContext(Dispatchers.IO) {
            directory(destinationDir)
            val ok = ArrayList<String>()
            var failed = 0
            for (chapterId in chapterIds.distinct()) {
                runCatching {
                    val path = runtime.withRequest { req ->
                        runtime.store.exportVideoEpisode(ChapterKey(source, work, chapterId), destinationDir.path, req)
                    }
                    if (File(path).isFile) ok.add(path) else failed++
                }.onFailure { failed++ }
            }
            ok to failed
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

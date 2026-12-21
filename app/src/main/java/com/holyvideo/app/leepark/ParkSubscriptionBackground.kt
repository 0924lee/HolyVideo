package com.holyvideo.app.leepark

import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import uniffi.park_ffi.Request
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 原生后台维护逻辑（不启动 FlutterEngine）：
 * - 订阅检查：Rust checkSubscriptions(force=false) + claim/finish 通知投递（与旧版 UpdateStore 相同的去重/重试语义）；
 * - 自动备份检查：Rust automaticBackupIfDue（按 park/settings.json 的 autoBackupHours/Keep 与上次时间）。
 *
 * 由 :leepark 进程的 JobService（SubscriptionJob，jobId 17003/17004）调用；
 * 所有偏好读取同时兼容原生 SharedPreferences 与旧版 park/settings.json。
 */
object ParkSubscriptionBackground {
    const val SUBSCRIPTION_JOB_ID = 17003
    const val BACKUP_JOB_ID = 17004
    private const val PREFS = "leepark_native_prefs"

    data class Settings(
        val subscriptionHours: Int,
        val notifications: Boolean,
        val preview: Boolean,
        val autoBackupHours: Int,
    )

    private fun legacyJson(context: Context): JSONObject =
        runCatching { JSONObject(File(context.filesDir, "park/settings.json").readText()) }.getOrDefault(JSONObject())

    fun readSettings(context: Context): Settings {
        val sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val legacy = legacyJson(context)
        val hours = sp.getInt("subscriptionUpdateHours", legacy.optInt("subscriptionUpdateHours", 6))
            .takeIf { it in listOf(0, 1, 3, 6, 12, 24) } ?: 6
        val notifications = sp.getBoolean("subscriptionNotifications", legacy.optBoolean("subscriptionNotifications", false))
        val preview = sp.getBoolean("subscriptionNotificationPreview", legacy.optBoolean("subscriptionNotificationPreview", false))
        val backupHours = sp.getInt("autoBackupHours", legacy.optInt("autoBackupHours", 24))
            .takeIf { it in listOf(0, 12, 24, 72, 168) } ?: 24
        return Settings(hours, notifications, preview, backupHours)
    }

    fun backupDirectory(context: Context): File =
        File(context.getExternalFilesDir(null) ?: context.filesDir, "backups").apply { mkdirs() }

    /** 订阅检查 + 通知投递；在 IO 线程调用。 */
    suspend fun runSubscriptionCheck(
        context: Context,
        cancelled: AtomicBoolean,
        exposeRequest: (Request?) -> Unit,
        log: (String) -> Unit = {},
    ): String = withContext(Dispatchers.IO) {
        val settings = readSettings(context)
        if (settings.subscriptionHours <= 0) return@withContext "disabled"
        val runtime = LeeParkRuntime.open(context)
        val request = Request()
        exposeRequest(request)
        try {
            if (cancelled.get()) return@withContext "cancelled"
            val raw = runtime.withRequest { req -> runtime.source.checkSubscriptions(runtime.store, false, req) }
            log("check=$raw")
            if (!cancelled.get() && settings.notifications) {
                deliverPending(context, runtime, settings, cancelled)
            }
            raw
        } finally {
            exposeRequest(null)
            runCatching { request.close() }
            runCatching { runtime.close() }
        }
    }

    private suspend fun deliverPending(
        context: Context,
        runtime: LeeParkRuntime,
        settings: Settings,
        cancelled: AtomicBoolean,
    ) {
        while (!cancelled.get()) {
            val claimRaw = runCatching { runtime.store.claimSubscriptionNotification() }.getOrNull() ?: break
            val claim = runCatching { JSONObject(claimRaw) }.getOrNull() ?: break
            val key = claim.optString("key")
            val title = claim.optString("title").ifBlank { "订阅更新" }
            val id = claim.optInt("id", 17003)
            val claimToken = claim.optLong("claim", 0L)
            if (key.isBlank()) break
            val delivered = runCatching {
                com.Leepark.Lee_park.SubscriptionNotifications.send(
                    context,
                    mapOf(
                        "id" to id,
                        "title" to "订阅内容有更新",
                        "text" to if (settings.preview) title else "打开应用查看更新",
                        "channelName" to "订阅更新",
                    ),
                )
            }.getOrDefault(false)
            runCatching {
                runtime.store.finishSubscriptionNotification(key, claimToken, delivered)
            }
            if (!delivered) break
        }
    }

    /** 自动备份检查；在 IO 线程调用。 */
    suspend fun runBackupIfDue(
        context: Context,
        cancelled: AtomicBoolean,
        log: (String) -> Unit = {},
    ): String? = withContext(Dispatchers.IO) {
        val settings = readSettings(context)
        if (settings.autoBackupHours <= 0) return@withContext null
        val runtime = LeeParkRuntime.open(context)
        try {
            if (cancelled.get()) return@withContext null
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT).format(Date())
            val result = runtime.withRequest { req ->
                runtime.store.automaticBackupIfDue(backupDirectory(context).path, stamp, req)
            }
            if (result != null) log("backup=$result")
            result
        } finally {
            runCatching { runtime.close() }
        }
    }

    fun scheduleSubscription(context: Context, hours: Int) {
        schedulePeriodic(context, SUBSCRIPTION_JOB_ID, hours, requireNetwork = true)
    }

    fun scheduleBackup(context: Context, hours: Int) {
        schedulePeriodic(context, BACKUP_JOB_ID, hours, requireNetwork = false)
    }

    private fun schedulePeriodic(context: Context, id: Int, hours: Int, requireNetwork: Boolean) {
        runCatching {
            val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler
            if (hours <= 0) {
                scheduler.cancel(id)
                return
            }
            val period = hours.coerceAtLeast(1) * 3600000L
            val current = scheduler.getPendingJob(id)
            if (current?.intervalMillis == period) return
            val builder = JobInfo.Builder(id, ComponentName(context, com.Leepark.Lee_park.SubscriptionJob::class.java))
                .setPersisted(true)
                .setPeriodic(period)
            if (requireNetwork) builder.setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            scheduler.schedule(builder.build())
        }
    }
}

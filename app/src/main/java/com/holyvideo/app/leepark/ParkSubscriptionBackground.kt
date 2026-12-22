package com.holyvideo.app.leepark

import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import uniffi.park_ffi.Request
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 旧 Flutter 回退入口使用的后台任务桥（`SubscriptionJob`）。
 * 逻辑统一走 Hentai-Park 8d9452a 的 `ProgressStore` / `SourceService` 与 `park/settings.json`，
 * 不再维护旧 LeePark 的偏好副本。
 */
object ParkSubscriptionBackground {
    const val SUBSCRIPTION_JOB_ID = 17003
    const val BACKUP_JOB_ID = 17004

    data class Settings(
        val subscriptionHours: Int,
        val notifications: Boolean,
        val preview: Boolean,
        val autoBackupHours: Int,
    )

    private fun settingsJson(context: Context): JSONObject =
        com.hentaipark.hentai_park.updateSettings(context)

    fun readSettings(context: Context): Settings {
        val json = settingsJson(context)
        val hours = json.optInt("subscriptionUpdateHours", 6).takeIf { it in listOf(0, 1, 3, 6, 12, 24) } ?: 6
        val notifications = json.optBoolean("subscriptionNotifications", false)
        val preview = json.optBoolean("subscriptionNotificationPreview", false)
        val backupHours = json.optInt("backupHours", json.optInt("autoBackupHours", 24))
            .takeIf { it in listOf(0, 12, 24, 72, 168) } ?: 24
        return Settings(hours, notifications, preview, backupHours)
    }

    fun backupDirectory(context: Context): File =
        com.hentaipark.hentai_park.backupDirectory(context)

    suspend fun runSubscriptionCheck(
        context: Context,
        cancelled: AtomicBoolean,
        exposeRequest: (Request?) -> Unit,
        log: (String) -> Unit = {},
    ): String = withContext(Dispatchers.IO) {
        val settings = readSettings(context)
        if (settings.subscriptionHours <= 0) return@withContext "disabled"
        if (cancelled.get()) return@withContext "cancelled"
        val store = com.hentaipark.hentai_park.openLibrary(context)
        try {
            val raw = com.hentaipark.hentai_park.sourceCall(context) { service, request ->
                service.checkSubscriptions(store, false, request)
            }
            log("check=$raw")
            if (!cancelled.get() && settings.notifications) {
                com.hentaipark.hentai_park.deliverSubscriptionUpdates(context, store)
            }
            raw
        } finally {
            exposeRequest(null)
            runCatching { store.close() }
        }
    }

    suspend fun runBackupIfDue(
        context: Context,
        cancelled: AtomicBoolean,
        log: (String) -> Unit = {},
    ): String? = withContext(Dispatchers.IO) {
        val settings = readSettings(context)
        if (settings.autoBackupHours <= 0) return@withContext null
        if (cancelled.get()) return@withContext null
        val store = com.hentaipark.hentai_park.openLibrary(context)
        try {
            val stamp = com.hentaipark.hentai_park.backupTimestamp()
            val result = Request().use { request ->
                store.automaticBackupIfDue(backupDirectory(context).path, stamp, request)
            }
            if (result != null) log("backup=$result")
            result
        } finally {
            runCatching { store.close() }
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

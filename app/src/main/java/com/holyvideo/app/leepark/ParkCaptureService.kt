package com.holyvideo.app.leepark

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.park_ffi.Request
import java.io.File

/**
 * 原生直播录制前台服务（`:leepark` 进程），对照上游 `LiveCaptureService.kt` 与旧版
 * `LiveRecordings`：开始/停止均由用户控制，前台服务 + WakeLock 在页面离开后继续写同一卷；
 * 实际录制由 Rust `SourceService.createRecording(...).capture(service, request)` 完成。
 */
class ParkCaptureService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val requests = mutableMapOf<Pair<String, String>, Request>()
    private var wake: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        val source = intent.getStringExtra("source").orEmpty()
        val work = intent.getStringExtra("work").orEmpty()
        val key = source to work
        if (intent.action == STOP) {
            requests[key]?.cancel()
            if (requests.isEmpty()) stopSelf(startId)
            return START_NOT_STICKY
        }
        if (intent.action != START || source.isBlank() || work.isBlank()) {
            if (requests.isEmpty()) stopSelf(startId)
            return START_NOT_STICKY
        }
        if (key in requests) return START_NOT_STICKY

        val title = intent.getStringExtra("title").orEmpty()
        val text = intent.getStringExtra("notice").orEmpty().ifBlank { title.ifBlank { "LeePark" } }
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            manager?.createNotificationChannel(
                NotificationChannel(CHANNEL, text, NotificationManager.IMPORTANCE_LOW),
            )
        }
        val open = PendingIntent.getActivity(
            this, NOTIFICATION,
            Intent(this, LeeParkNativeActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val builder = Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_menu_save)
            .setContentTitle("LeePark")
            .setContentText("正在录制直播：$text")
            .setContentIntent(open)
            .setOngoing(true)
            .setVisibility(Notification.VISIBILITY_SECRET)
        val notification: Notification = builder.build()
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIFICATION, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            } else {
                startForeground(NOTIFICATION, notification)
            }
            if (wake == null) {
                wake = getSystemService(PowerManager::class.java)
                    ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "LeePark:record")
                    ?.apply { setReferenceCounted(false); acquire() }
            }
        } catch (_: RuntimeException) {
            failures.value = failures.value + key
            if (requests.isEmpty()) stopSelf(startId)
            return START_NOT_STICKY
        }

        val request = Request()
        requests[key] = request
        busy.value = requests.keys.toSet()
        failures.value = failures.value - key
        scope.launch {
            var runtime: LeeParkRuntime? = null
            try {
                withContext(Dispatchers.IO) {
                    val opened = LeeParkRuntime.open(applicationContext)
                    runtime = opened
                    val directory = File(getExternalFilesDir(null) ?: filesDir, "downloads").apply { mkdirs() }
                    val recording = opened.source.createRecording(
                        opened.store, source, work, title, directory.path, request,
                    )
                    try {
                        recording.capture(opened.source, request)
                    } finally {
                        runCatching { recording.close() }
                    }
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Throwable) {
                failures.value = failures.value + key
            } finally {
                runCatching { runtime?.close() }
                requests.remove(key)
                runCatching { request.close() }
                busy.value = requests.keys.toSet()
                if (requests.isEmpty()) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        requests.values.forEach { runCatching { it.cancel() } }
        scope.cancel()
        wake?.let { if (it.isHeld) it.release() }
        wake = null
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "lee_live_recordings"
        private const val NOTIFICATION = 3199
        private const val START = "com.holyvideo.app.leepark.RECORD"
        private const val STOP = "com.holyvideo.app.leepark.STOP_RECORD"
        val busy = MutableStateFlow<Set<Pair<String, String>>>(emptySet())
        val failures = MutableStateFlow<Set<Pair<String, String>>>(emptySet())

        fun start(context: Context, source: String, work: String, title: String) {
            try {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, ParkCaptureService::class.java)
                        .setAction(START)
                        .putExtra("source", source)
                        .putExtra("work", work)
                        .putExtra("title", title)
                        .putExtra("notice", title),
                )
            } catch (_: RuntimeException) {
                failures.value = failures.value + (source to work)
            }
        }

        fun stop(context: Context, source: String, work: String) {
            runCatching {
                context.startService(
                    Intent(context, ParkCaptureService::class.java)
                        .setAction(STOP)
                        .putExtra("source", source)
                        .putExtra("work", work),
                )
            }
        }
    }
}

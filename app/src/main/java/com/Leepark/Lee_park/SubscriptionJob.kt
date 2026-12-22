package com.Leepark.Lee_park

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.os.Handler
import android.os.Looper
import com.holyvideo.app.leepark.ParkSubscriptionBackground
import io.flutter.plugin.common.MethodChannel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * :leepark 系统周期任务（JobScheduler）：
 * - jobId 17003：订阅检查与通知投递（Rust checkSubscriptions + claim/finish，不启动 FlutterEngine）；
 * - jobId 17004：自动备份检查（Rust automaticBackupIfDue，不启动 FlutterEngine）。
 *
 * 兼容入口：旧版 Flutter 前台仍可设置 [foreground] 并调用 [claim]；前台打开时只发唤醒信号，
 * 前台接管时会取消原生任务并交还执行权。
 */
class SubscriptionJob : JobService() {
    private val handler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var work: Job? = null
    private var params: JobParameters? = null
    private var stopped = false
    private var finished = false
    private val cancelled = AtomicBoolean(false)
    private val requestRef = AtomicReference<uniffi.park_ffi.Request?>(null)

    override fun onStartJob(parameters: JobParameters): Boolean {
        if (foreground != null && parameters.jobId == ParkSubscriptionBackground.SUBSCRIPTION_JOB_ID) {
            foreground?.invokeMethod("subscriptionWake", null)
            return false
        }
        if (work != null) return false
        active = this
        params = parameters
        stopped = false
        finished = false
        cancelled.set(false)
        val backup = parameters.jobId == ParkSubscriptionBackground.BACKUP_JOB_ID
        val job = scope.launch {
            try {
                if (backup) {
                    ParkSubscriptionBackground.runBackupIfDue(applicationContext, cancelled) { }
                } else {
                    ParkSubscriptionBackground.runSubscriptionCheck(
                        applicationContext, cancelled,
                        exposeRequest = { requestRef.set(it) },
                    ) { }
                }
                finish(false)
            } catch (_: Throwable) {
                // 失败仍交还系统按周期/退避重试，不记录含凭据或路径的异常。
                finish(!stopped)
            }
        }
        work = job
        handler.postDelayed(timeout, 240000)
        return true
    }

    private val timeout = Runnable {
        cancelled.set(true)
        runCatching { requestRef.get()?.cancel() }
        stopWork()
        finish(true)
    }

    private fun stopWork() {
        cancelled.set(true)
        runCatching { requestRef.get()?.cancel() }
        runCatching { work?.cancel() }
        work = null
    }

    private fun finish(reschedule: Boolean) {
        if (!handler.looper.isCurrentThread) {
            handler.post { finish(reschedule) }
            return
        }
        if (finished) return
        finished = true
        handler.removeCallbacks(timeout)
        stopWork()
        if (active === this) active = null
        val pending = synchronized(claims) {
            val copy = claims.toList()
            claims.clear()
            copy
        }
        pending.forEach { runCatching { it.success(null) } }
        val current = params
        params = null
        if (!stopped && current != null) runCatching { jobFinished(current, reschedule) }
    }

    override fun onStopJob(parameters: JobParameters): Boolean {
        stopped = true
        cancelled.set(true)
        runCatching { requestRef.get()?.cancel() }
        runCatching { work?.cancel() }
        finish(false)
        return true
    }

    override fun onDestroy() {
        stopped = true
        cancelled.set(true)
        runCatching { requestRef.get()?.cancel() }
        finish(false)
        super.onDestroy()
    }

    companion object {
        private const val ID = ParkSubscriptionBackground.SUBSCRIPTION_JOB_ID
        private const val BACKUP_ID = ParkSubscriptionBackground.BACKUP_JOB_ID
        private var active: SubscriptionJob? = null
        private val claims = mutableListOf<MethodChannel.Result>()
        /** 旧版 Flutter 前台通道；保留仅为兼容前台唤醒，不用于启动引擎。 */
        var foreground: MethodChannel? = null

        fun claim(result: MethodChannel.Result) {
            val job = active
            if (job == null) result.success(null)
            else {
                synchronized(claims) { claims.add(result) }
                job.cancelled.set(true)
                runCatching { job.requestRef.get()?.cancel() }
                job.stopWork()
                job.handler.post { job.finish(false) }
            }
        }

        fun schedule(context: Context, hours: Int) {
            ParkSubscriptionBackground.scheduleSubscription(context, hours)
        }

        fun scheduleBackup(context: Context, hours: Int) {
            ParkSubscriptionBackground.scheduleBackup(context, hours)
        }
    }
}

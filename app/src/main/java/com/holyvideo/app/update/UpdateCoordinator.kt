package com.holyvideo.app.update

import android.app.Activity
import android.content.Context
import java.io.File
import java.net.HttpURLConnection
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class UpdateCheck {
    Idle,
    Checking,
    Current,
    Failed,
    Available,
}

internal data class UpdateUiState(
    val check: UpdateCheck = UpdateCheck.Idle,
    val summary: String = "",
    val showSheet: Boolean = false,
    val offer: UpdateManifest? = null,
    val download: UpdateDownload = UpdateDownload.Idle,
    val bytesRead: Long = 0L,
    val note: String = "",
)

internal object ProcessUpdateGate {
    private val started = AtomicBoolean(false)

    fun tryBegin(): Boolean = started.compareAndSet(false, true)
}

internal class UpdateCoordinator(
    context: Context,
    private val client: UpdateClient = UpdateClient(),
    private val gate: () -> Boolean = ProcessUpdateGate::tryBegin,
    private val readManifest: (String) -> String? = { url -> client.readText(url) },
) {
    private val app = context.applicationContext
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Main.immediate + CoroutineExceptionHandler { _, _ ->
            // Check and download failures stay in this scope. They must not reach
            // the process uncaught handler.
        },
    )
    private val mutable = MutableStateFlow(UpdateUiState())
    val state: StateFlow<UpdateUiState> = mutable
    private val live = AtomicReference<HttpURLConnection?>(null)
    private var checkJob: Job? = null
    private var downloadJob: Job? = null
    private var reportToUser = false

    fun checkFromSettings() {
        val current = mutable.value
        if (current.check == UpdateCheck.Available && current.offer != null) {
            mutable.value = current.copy(showSheet = true, note = "")
            return
        }
        reportToUser = true
        if (current.check == UpdateCheck.Checking) {
            mutable.update { it.copy(summary = "正在检查") }
            return
        }
        beginCheck()
    }

    fun checkAutomatically() {
        if (!gate()) return
        if (mutable.value.check == UpdateCheck.Checking) return
        reportToUser = false
        beginCheck()
    }

    fun dismiss() {
        downloadJob?.cancel()
        downloadJob = null
        live.getAndSet(null)?.disconnect()
        mutable.update {
            val cancelWork = it.download == UpdateDownload.Working
            it.copy(
                showSheet = false,
                download = if (cancelWork) UpdateDownload.Idle else it.download,
                bytesRead = if (cancelWork) 0L else it.bytesRead,
                note = "",
            )
        }
    }

    fun onAction(activity: Activity) {
        val current = mutable.value
        val offer = current.offer ?: return
        when (current.download) {
            UpdateDownload.Working -> Unit
            UpdateDownload.Ready,
            UpdateDownload.NeedsSettings,
            -> launchInstaller(activity, offer)
            UpdateDownload.Idle,
            UpdateDownload.Failed,
            -> startDownload(offer)
        }
    }

    private fun beginCheck() {
        checkJob?.cancel()
        if (reportToUser) {
            mutable.update { it.copy(check = UpdateCheck.Checking, summary = "正在检查", showSheet = false) }
        }
        checkJob = scope.launch {
            try {
                val installed = withContext(Dispatchers.IO) { UpdateInstaller.installedVersionCode(app) }
                val outcome = withContext(Dispatchers.IO) { fetchOffer(installed) }
                val manual = reportToUser
                when (outcome) {
                    is OfferResult.Newer -> mutable.value = UpdateUiState(
                        check = UpdateCheck.Available,
                        summary = "有新版本",
                        showSheet = true,
                        offer = outcome.manifest,
                    )
                    OfferResult.Current -> if (manual) {
                        mutable.update { it.copy(check = UpdateCheck.Current, summary = "已是最新", showSheet = false, offer = null) }
                    }
                    OfferResult.Failed -> if (manual) {
                        mutable.update { it.copy(check = UpdateCheck.Failed, summary = "检查失败", showSheet = false, offer = null) }
                    }
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                if (reportToUser) {
                    mutable.update {
                        it.copy(check = UpdateCheck.Failed, summary = "检查失败", showSheet = false, offer = null)
                    }
                }
            }
        }
    }

    private fun startDownload(offer: UpdateManifest) {
        downloadJob?.cancel()
        live.getAndSet(null)?.disconnect()
        mutable.update { it.copy(download = UpdateDownload.Working, bytesRead = 0L, note = "", showSheet = true) }
        downloadJob = scope.launch {
            val file = cacheFile(offer)
            file.delete()
            val sha = withContext(Dispatchers.IO) {
                val fresh = refetch(offer) ?: return@withContext null
                client.download(
                    url = fresh.apk.downloadUrl,
                    destination = file,
                    expectedBytes = fresh.apk.sizeBytes,
                    live = live,
                    shouldContinue = { isActive },
                ) { read ->
                    mutable.update { state ->
                        if (state.download != UpdateDownload.Working) state else state.copy(bytesRead = read)
                    }
                }
            }
            if (!isActive || mutable.value.download != UpdateDownload.Working) {
                file.delete()
                return@launch
            }
            if (sha == null || !bytesMatch(file.length(), offer.apk.sizeBytes, sha, offer.apk.sha256)) {
                file.delete()
                markDownloadFailed()
                return@launch
            }
            val identity = withContext(Dispatchers.IO) { UpdateInstaller.fromApk(app, file) }
            val installedIdentity = withContext(Dispatchers.IO) { UpdateInstaller.installed(app) }
            if (!isActive || mutable.value.download != UpdateDownload.Working) {
                file.delete()
                return@launch
            }
            if (!acceptApkIdentity(identity, installedIdentity)) {
                file.delete()
                markDownloadFailed()
                return@launch
            }
            mutable.update {
                if (it.download != UpdateDownload.Working) it
                else it.copy(download = UpdateDownload.Ready, note = "", bytesRead = offer.apk.sizeBytes, showSheet = true)
            }
        }
    }

    private fun markDownloadFailed() {
        mutable.update { state ->
            if (state.download != UpdateDownload.Working) state
            else state.copy(download = UpdateDownload.Failed, note = "", bytesRead = 0L, showSheet = true)
        }
    }

    private fun launchInstaller(activity: Activity, offer: UpdateManifest) {
        if (activity.isFinishing) return
        when (UpdateInstaller.launch(activity, cacheFile(offer))) {
            InstallLaunch.Installer -> mutable.update { it.copy(download = UpdateDownload.Ready, note = "") }
            InstallLaunch.Settings -> mutable.update { it.copy(download = UpdateDownload.NeedsSettings, note = "") }
            InstallLaunch.Failed -> mutable.update { it.copy(download = UpdateDownload.Failed, note = "下载失败") }
        }
    }

    private fun fetchOffer(installedCode: Long): OfferResult {
        val discoveryText = readManifest(UpdateSources.DISCOVERY_URL) ?: return OfferResult.Failed
        val discovery = (parseUpdateManifest(discoveryText) as? ManifestParse.Ok)?.manifest ?: return OfferResult.Failed
        if (!isNewerVersion(discovery.versionCode, installedCode)) return OfferResult.Current
        val tag = parseReleaseAsset(discovery.apk.downloadUrl)?.tag ?: return OfferResult.Failed
        val archiveUrl = archiveManifestUrl(discovery.apk.downloadUrl) ?: return OfferResult.Failed
        val archiveText = readManifest(archiveUrl) ?: return OfferResult.Failed
        val archive = (parseUpdateManifest(archiveText) as? ManifestParse.Ok)?.manifest ?: return OfferResult.Failed
        if (!archiveAgrees(discovery, archive, tag)) return OfferResult.Failed
        return OfferResult.Newer(discovery)
    }

    private fun refetch(offer: UpdateManifest): UpdateManifest? {
        val tag = parseReleaseAsset(offer.apk.downloadUrl)?.tag ?: return null
        val archiveUrl = archiveManifestUrl(offer.apk.downloadUrl) ?: return null
        val text = client.readText(archiveUrl) ?: return null
        val archive = (parseUpdateManifest(text) as? ManifestParse.Ok)?.manifest ?: return null
        return archive.takeIf { archiveAgrees(offer, it, tag) }
    }

    private fun cacheFile(offer: UpdateManifest): File =
        File(File(app.cacheDir, "updates"), "${offer.apk.sha256}.apk")

    private sealed interface OfferResult {
        data class Newer(val manifest: UpdateManifest) : OfferResult
        data object Current : OfferResult
        data object Failed : OfferResult
    }
}

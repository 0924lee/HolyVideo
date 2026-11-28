package com.holyvideo.app.update

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File
import java.security.MessageDigest

internal enum class InstallLaunch {
    Installer,
    Settings,
    Failed,
}

internal object UpdateInstaller {
    fun installed(context: Context): ApkIdentity? = identity(packageInfo(context, context.packageName, flags()))

    fun fromApk(context: Context, apk: File): ApkIdentity? {
        val info = context.packageManager.getPackageArchiveInfo(apk.absolutePath, flags()) ?: return null
        return identity(info)
    }

    fun installedVersionCode(context: Context): Long {
        val info = packageInfo(context, context.packageName, 0) ?: return 0L
        return if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong()
    }

    fun launch(activity: Activity, apk: File): InstallLaunch {
        if (!apk.isFile) return InstallLaunch.Failed
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !activity.packageManager.canRequestPackageInstalls()) {
            val settings = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${activity.packageName}"),
            )
            return if (start(activity, settings)) InstallLaunch.Settings else InstallLaunch.Failed
        }
        val uri = runCatching {
            FileProvider.getUriForFile(activity, "${activity.packageName}.update.fileprovider", apk)
        }.getOrNull() ?: return InstallLaunch.Failed
        val view = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return if (start(activity, view)) InstallLaunch.Installer else InstallLaunch.Failed
    }

    private fun start(activity: Activity, intent: Intent): Boolean =
        runCatching { activity.startActivity(intent) }.isSuccess

    private fun packageInfo(context: Context, packageName: String, flags: Int): PackageInfo? =
        runCatching { context.packageManager.getPackageInfo(packageName, flags) }.getOrNull()

    private fun flags(): Int =
        if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else @Suppress("DEPRECATION") PackageManager.GET_SIGNATURES

    private fun identity(info: PackageInfo?): ApkIdentity? {
        if (info == null) return null
        val certs = certs(info)
        if (certs.isEmpty()) return null
        return ApkIdentity(info.packageName, certs)
    }

    private fun certs(info: PackageInfo): Set<String> {
        if (Build.VERSION.SDK_INT >= 28) {
            val signing = info.signingInfo ?: return emptySet()
            val signers = if (signing.hasMultipleSigners()) {
                signing.apkContentsSigners
            } else {
                signing.signingCertificateHistory
            }
            return signers?.map { sha256(it.toByteArray()) }?.toSet().orEmpty()
        }
        @Suppress("DEPRECATION")
        return info.signatures?.map { sha256(it.toByteArray()) }?.toSet().orEmpty()
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}

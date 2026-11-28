package com.holyvideo.app.update

import java.net.URI
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * Public release channel for HolyVideo.
 * Discovery is the mutable `update` tag. The APK itself must live on another tag.
 */
internal object UpdateSources {
    const val HOST = "github.com"
    const val OWNER = "0924lee"
    const val REPO = "HolyVideo-release"
    const val DISCOVERY_TAG = "update"
    const val DISCOVERY_NAME = "update.json"
    const val DISCOVERY_URL =
        "https://github.com/0924lee/HolyVideo-release/releases/download/update/update.json"
    const val PACKAGE_NAME = "com.holyvideo.app"
    const val KNOWN_DEBUG_CERT_SHA256 =
        "574ffa2ede985d7505703e238a0aafbee35c652a953107190b65dd93be7f23c8"
    const val SCHEMA_VERSION = 1
    const val MAX_APK_BYTES = 512L * 1024L * 1024L
    const val MAX_MANIFEST_CHARS = 64_000
    const val MAX_CHANGELOG_CHARS = 8_000
    const val MAX_REDIRECTS = 5

    val REDIRECT_HOSTS = setOf(
        HOST,
        "release-assets.githubusercontent.com",
        "objects.githubusercontent.com",
        "github-releases.githubusercontent.com",
    )
}

internal data class ReleaseAsset(
    val tag: String,
    val name: String,
    val url: String,
)

internal data class UpdateApk(
    val name: String,
    val downloadUrl: String,
    val sizeBytes: Long,
    val sha256: String,
)

internal data class UpdateManifest(
    val schemaVersion: Int,
    val versionName: String,
    val versionCode: Long,
    val publishedAt: String,
    val changelog: String,
    val apk: UpdateApk,
)

internal enum class ManifestReject {
    Document,
    Schema,
    Field,
    Url,
    Sha,
    Size,
}

internal sealed class ManifestParse {
    data class Ok(val manifest: UpdateManifest) : ManifestParse()
    data class Rejected(val reason: ManifestReject) : ManifestParse()
}

internal fun isNewerVersion(manifestCode: Long, installedCode: Long): Boolean =
    manifestCode > installedCode

internal fun normalizeSha256(value: String): String =
    value.lowercase().filter { it in '0'..'9' || it in 'a'..'f' }

internal fun sha256LooksValid(value: String): Boolean {
    val hex = normalizeSha256(value)
    return hex.length == 64 && hex.length == value.count { !it.isWhitespace() && it != ':' }
}

internal fun parseReleaseAsset(url: String): ReleaseAsset? {
    if (url.length > 512 || url.any { it.isWhitespace() || it == '@' }) return null
    val uri = runCatching { URI(url) }.getOrNull() ?: return null
    if (uri.scheme != "https") return null
    if (uri.userInfo != null || uri.rawUserInfo != null) return null
    if (!uri.host.equals(UpdateSources.HOST, ignoreCase = true)) return null
    if (uri.port != -1 && uri.port != 443) return null
    if (!uri.rawQuery.isNullOrEmpty() || uri.rawFragment != null) return null
    val parts = uri.rawPath?.split('/') ?: return null
    if (parts.size != 7 || parts[0].isNotEmpty()) return null
    if (parts[1] != UpdateSources.OWNER || parts[2] != UpdateSources.REPO) return null
    if (parts[3] != "releases" || parts[4] != "download") return null
    val tag = parts[5]
    val name = parts[6]
    if (!releaseToken(tag) || !releaseToken(name)) return null
    val canonical = "https://${UpdateSources.HOST}/${UpdateSources.OWNER}/${UpdateSources.REPO}/releases/download/$tag/$name"
    if (url != canonical) return null
    return ReleaseAsset(tag, name, canonical)
}

internal fun archiveManifestUrl(apkUrl: String): String? {
    val asset = parseReleaseAsset(apkUrl) ?: return null
    if (asset.tag == UpdateSources.DISCOVERY_TAG) return null
    if (!asset.name.endsWith(".apk")) return null
    return "https://${UpdateSources.HOST}/${UpdateSources.OWNER}/${UpdateSources.REPO}/releases/download/${asset.tag}/${UpdateSources.DISCOVERY_NAME}"
}

internal fun redirectUrlAllowed(url: String): Boolean {
    if (url.length > 2048 || url.any { it.isWhitespace() }) return false
    val uri = runCatching { URI(url) }.getOrNull() ?: return false
    if (uri.scheme != "https") return false
    if (uri.userInfo != null || uri.rawUserInfo != null) return false
    val host = uri.host?.lowercase() ?: return false
    if (uri.port != -1 && uri.port != 443) return false
    return host in UpdateSources.REDIRECT_HOSTS
}

internal fun resolveRedirect(current: String, location: String): String? {
    val base = runCatching { URI(current) }.getOrNull() ?: return null
    val next = runCatching { base.resolve(location).toString() }.getOrNull() ?: return null
    return next.takeIf { redirectUrlAllowed(it) }
}

internal fun parseUpdateManifest(text: String): ManifestParse {
    if (text.length > UpdateSources.MAX_MANIFEST_CHARS || text.isBlank()) {
        return ManifestParse.Rejected(ManifestReject.Document)
    }
    val root = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull()
        ?: return ManifestParse.Rejected(ManifestReject.Document)
    val schema = root.intField("schemaVersion") ?: return ManifestParse.Rejected(ManifestReject.Schema)
    if (schema != UpdateSources.SCHEMA_VERSION) return ManifestParse.Rejected(ManifestReject.Schema)
    val versionName = root.stringField("versionName") ?: return ManifestParse.Rejected(ManifestReject.Field)
    if (versionName.isBlank() || versionName.length > 64 || versionName.any { it.isISOControl() }) {
        return ManifestParse.Rejected(ManifestReject.Field)
    }
    val versionCode = root.longField("versionCode") ?: return ManifestParse.Rejected(ManifestReject.Field)
    if (versionCode <= 0L) return ManifestParse.Rejected(ManifestReject.Field)
    val publishedAt = root.stringField("publishedAt") ?: return ManifestParse.Rejected(ManifestReject.Field)
    if (publishedAt.isBlank() || publishedAt.length > 64) return ManifestParse.Rejected(ManifestReject.Field)
    val changelog = root.stringField("changelog") ?: return ManifestParse.Rejected(ManifestReject.Field)
    if (changelog.length > UpdateSources.MAX_CHANGELOG_CHARS) return ManifestParse.Rejected(ManifestReject.Field)
    val apkObject = runCatching { root["apk"]?.jsonObject }.getOrNull()
        ?: return ManifestParse.Rejected(ManifestReject.Field)
    val name = apkObject.stringField("name") ?: return ManifestParse.Rejected(ManifestReject.Field)
    val downloadUrl = apkObject.stringField("downloadUrl") ?: return ManifestParse.Rejected(ManifestReject.Url)
    val sizeBytes = apkObject.longField("sizeBytes") ?: return ManifestParse.Rejected(ManifestReject.Size)
    val sha = apkObject.stringField("sha256") ?: return ManifestParse.Rejected(ManifestReject.Sha)
    if (!apkNameAllowed(name)) return ManifestParse.Rejected(ManifestReject.Field)
    if (sizeBytes <= 0L || sizeBytes > UpdateSources.MAX_APK_BYTES) {
        return ManifestParse.Rejected(ManifestReject.Size)
    }
    if (!sha256LooksValid(sha)) return ManifestParse.Rejected(ManifestReject.Sha)
    val asset = parseReleaseAsset(downloadUrl) ?: return ManifestParse.Rejected(ManifestReject.Url)
    if (asset.tag == UpdateSources.DISCOVERY_TAG || asset.name != name || !name.endsWith(".apk")) {
        return ManifestParse.Rejected(ManifestReject.Url)
    }
    return ManifestParse.Ok(
        UpdateManifest(
            schemaVersion = schema,
            versionName = versionName,
            versionCode = versionCode,
            publishedAt = publishedAt,
            changelog = changelog,
            apk = UpdateApk(
                name = name,
                downloadUrl = asset.url,
                sizeBytes = sizeBytes,
                sha256 = normalizeSha256(sha),
            ),
        ),
    )
}

internal fun archiveAgrees(discovery: UpdateManifest, archive: UpdateManifest, tag: String): Boolean {
    val asset = parseReleaseAsset(archive.apk.downloadUrl) ?: return false
    if (asset.tag != tag || asset.tag == UpdateSources.DISCOVERY_TAG) return false
    if (asset.name != archive.apk.name) return false
    return discovery.versionCode == archive.versionCode &&
        discovery.versionName == archive.versionName &&
        discovery.publishedAt == archive.publishedAt &&
        discovery.changelog == archive.changelog &&
        discovery.apk.name == archive.apk.name &&
        discovery.apk.downloadUrl == archive.apk.downloadUrl &&
        discovery.apk.sizeBytes == archive.apk.sizeBytes &&
        discovery.apk.sha256 == archive.apk.sha256
}

internal fun displayPublishedAt(raw: String): String {
    val trimmed = raw.trim()
    val instant = runCatching { Instant.parse(trimmed) }.getOrNull()
        ?: runCatching { OffsetDateTime.parse(trimmed).toInstant() }.getOrNull()
        ?: return trimmed.take(32)
    val zoned = instant.atZone(ZoneOffset.UTC)
    return "%04d-%02d-%02d %02d:%02d".format(
        zoned.year,
        zoned.monthValue,
        zoned.dayOfMonth,
        zoned.hour,
        zoned.minute,
    )
}

internal data class ApkIdentity(
    val packageName: String,
    val certSha256: Set<String>,
)

internal fun acceptApkIdentity(apk: ApkIdentity?, installed: ApkIdentity?): Boolean {
    if (apk == null || installed == null) return false
    if (apk.packageName != UpdateSources.PACKAGE_NAME) return false
    if (installed.packageName != UpdateSources.PACKAGE_NAME) return false
    val apkCerts = apk.certSha256.map { normalizeSha256(it) }.filter { it.length == 64 }.toSet()
    val installedCerts = installed.certSha256.map { normalizeSha256(it) }.filter { it.length == 64 }.toSet()
    if (apkCerts.isEmpty() || installedCerts.isEmpty()) return false
    if (apkCerts != installedCerts) return false
    return UpdateSources.KNOWN_DEBUG_CERT_SHA256 in apkCerts
}

internal fun bytesMatch(actualBytes: Long, expectedBytes: Long, actualSha256: String, expectedSha256: String): Boolean {
    if (actualBytes != expectedBytes || expectedBytes <= 0L) return false
    return normalizeSha256(actualSha256) == normalizeSha256(expectedSha256) && sha256LooksValid(expectedSha256)
}

private val json = Json { ignoreUnknownKeys = true }

private fun releaseToken(value: String): Boolean {
    if (value.isEmpty() || value.length > 128) return false
    if (value == "." || value == "..") return false
    return value.all { it.isLetterOrDigit() || it == '.' || it == '_' || it == '+' || it == '-' }
}

private fun apkNameAllowed(name: String): Boolean {
    if (!releaseToken(name) || !name.endsWith(".apk")) return false
    return !name.contains('/') && !name.contains('\\')
}

private fun JsonObject.stringField(name: String): String? {
    val node = this[name] ?: return null
    val primitive = runCatching { node.jsonPrimitive }.getOrNull() ?: return null
    if (!primitive.isString) return null
    return primitive.content
}

private fun JsonObject.longField(name: String): Long? {
    val node = this[name] ?: return null
    val primitive = runCatching { node.jsonPrimitive }.getOrNull() ?: return null
    if (primitive.isString) return null
    return primitive.longOrNull
}

private fun JsonObject.intField(name: String): Int? = longField(name)?.takeIf { it in Int.MIN_VALUE..Int.MAX_VALUE }?.toInt()

internal enum class UpdateDownload {
    Idle,
    Working,
    Ready,
    NeedsSettings,
    Failed,
}

/** Right-hand label on the update sheet. Percent comes from bytes already written. */
internal fun updateActionLabel(download: UpdateDownload, read: Long, size: Long): String = when (download) {
    UpdateDownload.Working -> {
        val percent = if (size > 0L) {
            ((100L * read.coerceIn(0L, size)) / size).toInt().coerceIn(0, 100)
        } else {
            0
        }
        "正在下载 $percent%"
    }
    UpdateDownload.Ready,
    UpdateDownload.NeedsSettings,
    -> "安装"
    UpdateDownload.Failed -> "重试"
    UpdateDownload.Idle -> "下载"
}

/** The download button stays visible, but a second tap must not start another transfer. */
internal fun updateActionAcceptsClick(download: UpdateDownload): Boolean =
    download != UpdateDownload.Working

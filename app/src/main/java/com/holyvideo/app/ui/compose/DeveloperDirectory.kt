package com.holyvideo.app.ui.compose

import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * The people shown as HolyVideo developers. The shipped record is the
 * repository owner and the only human commit author. Tooling accounts are
 * not listed as people.
 */
internal data class Developer(
    val login: String,
    val name: String,
    val profileUrl: String,
    val avatarUrl: String?,
    val role: String,
)

internal data class DeveloperLoad(
    val developers: List<Developer>,
    val failed: Boolean,
)

internal object Developers {
    const val LOGIN = "0924lee"
    const val ROLE = "仓库作者"
    val bundled = Developer(
        login = LOGIN,
        name = LOGIN,
        profileUrl = "https://github.com/0924lee",
        avatarUrl = "https://avatars.githubusercontent.com/u/348079598?v=4",
        role = ROLE,
    )

    fun shipped(): List<Developer> = listOf(bundled)

    fun accept(parsed: Developer?): Developer? {
        if (parsed == null || parsed.login != LOGIN) return null
        if (!isPublicProfile(parsed.profileUrl, LOGIN)) return null
        val avatar = parsed.avatarUrl?.takeIf { isPublicAvatar(it) }
        val name = parsed.name.trim().ifBlank { LOGIN }.take(80)
        return parsed.copy(name = name, avatarUrl = avatar, role = ROLE)
    }
}

internal fun isPublicProfile(url: String, login: String): Boolean {
    if (login.isBlank() || login.any { it !in 'A'..'Z' && it !in 'a'..'z' && it !in '0'..'9' && it != '-' }) {
        return false
    }
    return url == "https://github.com/$login"
}

internal fun isPublicAvatar(url: String): Boolean {
    val base = url.substringBefore('?').substringBefore('#')
    if (!base.startsWith("https://avatars.githubusercontent.com/") || url.contains("@") || url.contains("#")) {
        return false
    }
    val query = url.substringAfter('?', "")
    return query.isEmpty() || query.matches(Regex("v=\\d+"))
}

/**
 * Reads a public GitHub user document and keeps only the fields the sheet
 * shows. An address, mail, or token in the document is not copied out.
 */
internal fun parsePublicDeveloper(json: String): Developer? {
    val login = jsonString(json, "login") ?: return null
    val profile = jsonString(json, "html_url") ?: return null
    if (!isPublicProfile(profile, login)) return null
    val name = jsonString(json, "name").orEmpty()
    val avatar = jsonString(json, "avatar_url").orEmpty().substringBefore('?').substringBefore('#')
    return Developer(
        login = login,
        name = name.ifBlank { login },
        profileUrl = profile,
        avatarUrl = avatar.takeIf { isPublicAvatar(it) },
        role = Developers.ROLE,
    )
}

private fun jsonString(json: String, key: String): String? {
    val match = Regex(""""${Regex.escape(key)}"\s*:\s*"((?:\\.|[^"\\])*)"""").find(json) ?: return null
    return match.groupValues[1]
        .replace("\\/", "/")
        .replace("\\\"", "\"")
        .replace("\\\\", "\\")
}

internal object DeveloperDirectory {
    private const val FILE_NAME = "developer-0924lee.json"

    fun load(directory: File): DeveloperLoad {
        val cached = read(directory)
        val body = try {
            fetchPublic()
        } catch (_: Exception) {
            return DeveloperLoad(listOf(cached ?: Developers.bundled), failed = true)
        }
        val accepted = body?.let { parsePublicDeveloper(it) }?.let { Developers.accept(it) }
        if (accepted == null) {
            return DeveloperLoad(listOf(cached ?: Developers.bundled), failed = true)
        }
        write(directory, accepted)
        return DeveloperLoad(listOf(accepted), failed = false)
    }

    fun read(directory: File): Developer? {
        val file = File(directory, FILE_NAME)
        if (!file.isFile) return null
        return parsePublicDeveloper(runCatching { file.readText() }.getOrNull() ?: return null)
            ?.let { Developers.accept(it) }
    }

    fun write(directory: File, developer: Developer) {
        val accepted = Developers.accept(developer) ?: return
        directory.mkdirs()
        val avatar = accepted.avatarUrl ?: ""
        val payload = buildString {
            append("{\"login\":\"")
            append(accepted.login)
            append("\",\"name\":\"")
            append(accepted.name)
            append("\",\"html_url\":\"")
            append(accepted.profileUrl)
            append("\",\"avatar_url\":\"")
            append(avatar)
            append("\"}")
        }
        File(directory, FILE_NAME).writeText(payload)
    }

    fun fetchPublic(): String? {
        val connection = (URL("https://api.github.com/users/${Developers.LOGIN}").openConnection() as HttpURLConnection).apply {
            connectTimeout = 2_500
            readTimeout = 2_500
            instanceFollowRedirects = false
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "HolyVideo")
        }
        return try {
            if (connection.responseCode != 200) return null
            connection.inputStream.bufferedReader().use { it.readText().take(20_000) }
        } finally {
            connection.disconnect()
        }
    }
}

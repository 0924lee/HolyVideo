package com.holyvideo.app.pikpak

import io.github.nihildigit.pikpak.InteractiveLoginRequiredException
import io.github.nihildigit.pikpak.PikPakException
import java.io.IOException

object PikPakErrors {
    fun userMessage(error: Throwable): String {
        if (error is kotlinx.coroutines.CancellationException) throw error
        if (error is InteractiveLoginRequiredException) return "登录已失效，请重新输入密码。"
        if (error is PikPakException && error.isCaptchaRequired) {
            return "需要验证后才能继续。请先在 PikPak 里完成验证，再回到这里点登录。这里没有官方登录页。"
        }
        if (error is PikPakException && error.isRefreshTokenInvalid) return "登录已失效，请重新输入密码。"
        if (error is IOException) return "网络没有连上。"
        val text = error.message.orEmpty()
        if (looksSecret(text)) return "没有完成。请重试。"
        val cleaned = PikPakSecrets.redact(text).take(80)
        return cleaned.ifBlank { "没有完成。" }
    }

    private fun looksSecret(text: String): Boolean {
        val lower = text.lowercase()
        return lower.contains("access_token") ||
            lower.contains("refresh_token") ||
            lower.contains("client_secret") ||
            lower.contains("password")
    }
}

internal fun scanDetail(error: Throwable): String {
    val text = PikPakSecrets.redact(error.message.orEmpty())
    val lower = text.lowercase()
    if (lower.contains("http") || lower.contains("token") || lower.contains("@") || lower.contains("bearer")) {
        return error.javaClass.simpleName
    }
    return text.take(80).ifBlank { error.javaClass.simpleName }
}

object PikPakSecrets {
    private val assignment = Regex(
        "(?i)(access[_-]?token|refresh[_-]?token|client[_-]?secret|captcha[_-]?token|password|api[_-]?hash|auth[_-]?token)" +
            "(\"\\s*:\\s*\"|\\s*[:=]\\s*)([^\\s,\"}]+)",
    )
    private val bearer = Regex("(?i)bearer\\s+\\S+")

    fun redact(value: String): String {
        val bearerGone = bearer.replace(value, "redacted")
        return assignment.replace(bearerGone) { match ->
            match.groupValues[1] + match.groupValues[2] + "redacted"
        }
    }
}

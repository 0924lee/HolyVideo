package com.holyvideo.app.xcollect

/**
 * Cookies the user typed. Values are never written into catalogs, logs, or error text.
 */
data class XSession(
    val authToken: String,
    val ct0: String,
) {
    fun validate() {
        if (authToken.isBlank() || ct0.isBlank()) {
            throw XCollectException("需要 auth_token 和 ct0。应用不会读取浏览器。")
        }
        if (authToken.any(Char::isHeaderUnsafe) || ct0.any(Char::isHeaderUnsafe)) {
            throw XCollectException("cookie 里不能包含换行或分号。")
        }
    }

    fun cookieHeader(): String = "auth_token=$authToken; ct0=$ct0"

    fun redact(text: String): String {
        var cleaned = text
        if (authToken.length >= 6) cleaned = cleaned.replace(authToken, "***")
        if (ct0.length >= 6) cleaned = cleaned.replace(ct0, "***")
        return cleaned
    }
}

private val Char.isHeaderUnsafe: Boolean
    get() = this == '\n' || this == '\r' || this == ';'

class XCollectException(
    message: String,
    val invalidatesLogin: Boolean = false,
    val cancelled: Boolean = false,
    val rateLimited: Boolean = false,
    val httpStatus: Int = 0,
) : Exception(message)

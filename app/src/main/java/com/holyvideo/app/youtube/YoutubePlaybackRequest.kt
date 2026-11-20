package com.holyvideo.app.youtube

import java.security.MessageDigest

/**
 * Turns the extractor's anonymous player call into the web client the user just confirmed.
 * The installed extractor ignores its poToken provider, so the session has to be applied here.
 * Age, region, paid, and DRM answers still come back from YouTube unchanged.
 */
object YoutubePlaybackRequest {
    const val WEB_PLAYER_URL = "https://www.youtube.com/youtubei/v1/player?prettyPrint=false"
    const val WEB_ORIGIN = "https://www.youtube.com"
    const val WEB_USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.3"

    data class Call(
        val url: String,
        val body: String,
        val cookie: String,
        val authorization: String?,
        val userAgent: String,
        val visitorData: String?,
        val clientName: String,
        val clientVersion: String,
    )

    enum class ReloadRecovery { Keep, UseOriginalOnce }

    /**
     * A web player answer of UNPLAYABLE "The page needs to be reloaded" means that
     * request was not usable. Fall back to the extractor's own player call once.
     */
    fun reloadRecovery(responseText: String?, alreadyUsedOriginal: Boolean): ReloadRecovery {
        if (alreadyUsedOriginal || !YoutubeChallenge.isPageReload(responseText)) return ReloadRecovery.Keep
        return ReloadRecovery.UseOriginalOnce
    }

    fun rewrite(
        url: String,
        method: String,
        body: String?,
        cookie: String,
        visitorData: String?,
        playerPoToken: String?,
        webClientVersion: String,
        nowEpochSeconds: Long,
        signatureTimestamp: String? = null,
    ): Call? {
        if (!method.equals("POST", true)) return null
        if (!url.contains("/youtubei/v1/player")) return null
        if (body.isNullOrBlank()) return null
        // A login cookie alone must not replace the extractor client. The web client
        // answers UNPLAYABLE "The page needs to be reloaded" unless this session has
        // a visitor and a player poToken from the same confirmation.
        if (playerPoToken.isNullOrBlank() || visitorData.isNullOrBlank()) return null
        val videoId = stringField(body, "videoId") ?: return null
        val visitor = visitorData?.takeIf { it.isNotBlank() } ?: stringField(body, "visitorData").orEmpty()
        val hl = stringField(body, "hl") ?: "en"
        val gl = stringField(body, "gl") ?: "US"
        val version = webClientVersion.ifBlank { "2.20260805.01.00" }
        val cpn = stringField(body, "cpn")
        val sts = signatureTimestamp?.takeIf { it.isNotEmpty() && it.all { char -> char.isDigit() } }
        val encoded = buildString {
            append("""{"context":{"client":{"hl":${jsonString(hl)},"gl":${jsonString(gl)},"clientName":"WEB","clientVersion":${jsonString(version)},"clientScreen":"WATCH","platform":"DESKTOP","clientFormFactor":"UNKNOWN_FORM_FACTOR","osName":"Windows","osVersion":"10.0","browserName":"Chrome","browserVersion":"131.0.0.0","userAgent":${jsonString("$WEB_USER_AGENT,gzip(gfe)")},"originalUrl":${jsonString("https://www.youtube.com/watch?v=$videoId")},"utcOffsetMinutes":0""")
            if (visitor.isNotBlank()) append(""","visitorData":${jsonString(visitor)}""")
            append("""},"request":{"useSsl":true},"user":{"lockedSafetyMode":false}},"videoId":${jsonString(videoId)}""")
            if (!cpn.isNullOrBlank()) append(""","cpn":${jsonString(cpn)}""")
            if (sts != null) {
                append(""","playbackContext":{"contentPlaybackContext":{"signatureTimestamp":$sts}}""")
            }
            append(""","contentCheckOk":true,"racyCheckOk":true""")
            if (!playerPoToken.isNullOrBlank()) {
                append(""","serviceIntegrityDimensions":{"poToken":${jsonString(playerPoToken)}}""")
            }
            append("}")
        }
        val sessionCookie = YoutubeChallenge.youtubeCookieHeader(cookie)
        return Call(
            url = WEB_PLAYER_URL,
            body = encoded,
            cookie = sessionCookie,
            authorization = sapisidHash(sessionCookie, WEB_ORIGIN, nowEpochSeconds),
            userAgent = WEB_USER_AGENT,
            visitorData = visitor.takeIf { it.isNotBlank() },
            clientName = "1",
            clientVersion = version,
        )
    }

    fun sapisidHash(cookieHeader: String, origin: String, nowEpochSeconds: Long): String? {
        if (nowEpochSeconds <= 0L) return null
        val sapisid = cookieValue(cookieHeader, "SAPISID")
            ?: cookieValue(cookieHeader, "__Secure-3PAPISID")
            ?: return null
        if (sapisid.isBlank()) return null
        val digest = sha1Hex("$nowEpochSeconds $sapisid $origin")
        return "SAPISIDHASH ${nowEpochSeconds}_$digest"
    }

    fun withStreamingToken(url: String, streamingToken: String?): String {
        if (streamingToken.isNullOrBlank() || !url.contains("googlevideo.com", ignoreCase = true)) return url
        if (url.contains("pot=")) return url
        val joiner = if (url.contains("?")) "&" else "?"
        return url + joiner + "pot=" + java.net.URLEncoder.encode(streamingToken, Charsets.UTF_8.name())
    }

    fun videoId(body: String?): String? {
        if (body.isNullOrBlank()) return null
        return stringField(body, "videoId")
    }

    private fun stringField(body: String, name: String): String? {
        return Regex(""""${Regex.escape(name)}"\s*:\s*"([^"\\]*)"""").find(body)?.groupValues?.getOrNull(1)
    }

    private fun jsonString(value: String): String = buildString {
        append('"')
        value.forEach { char ->
            when (char) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                else -> append(char)
            }
        }
        append('"')
    }

    private fun cookieValue(header: String, name: String): String? {
        return header.split(';').firstNotNullOfOrNull { part ->
            val trimmed = part.trim()
            val key = trimmed.substringBefore('=').trim()
            if (!key.equals(name, ignoreCase = true) || !trimmed.contains('=')) null
            else trimmed.substringAfter('=').trim().takeIf { it.isNotEmpty() }
        }
    }

    private fun sha1Hex(value: String): String {
        val digest = MessageDigest.getInstance("SHA-1").digest(value.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }
    }
}

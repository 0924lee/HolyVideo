package com.holyvideo.app.youtube

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebView
import org.json.JSONArray
import org.json.JSONObject
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.services.youtube.InnertubeClientRequestInfo
import org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper
import java.net.HttpURLConnection
import java.net.URL
import java.util.Base64
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Runs YouTube's own web BotGuard page, the same shape as NewPipe's PoTokenWebView.
 * The resulting token stays in memory. Nothing here is written to the X cookie store or to logs.
 *
 * Adapted from Team NewPipe (GPL-3.0-or-later).
 */
class YoutubeTokenPage(
    context: Context,
    private val onReady: (YoutubeMint?) -> Unit,
) {
    private val appContext = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val webView = WebView(context)
    private val delivered = AtomicBoolean(false)
    private val closed = AtomicBoolean(false)
    private val worker = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "holyvideo-youtube-token").apply { isDaemon = true }
    }
    private var visitorData: String? = null
    private var streamingPot: String? = null
    private var playerVideoId: String = ""

    fun start(videoId: String) {
        playerVideoId = videoId
        YoutubeEngine.ensure()
        val settings = webView.settings
        settings.javaScriptEnabled = true
        settings.blockNetworkLoads = true
        settings.userAgentString = TOKEN_USER_AGENT
        webView.addJavascriptInterface(Bridge(), JS_INTERFACE)
        main.postDelayed({ finish(null) }, 25_000L)
        worker.execute {
            visitorData = runCatching { fetchVisitorData() }.getOrNull()
            val html = runCatching {
                appContext.assets.open("po_token.html").bufferedReader().use { it.readText() }
            }.getOrNull()
            if (html.isNullOrBlank() || visitorData.isNullOrBlank()) {
                finish(null)
                return@execute
            }
            main.post {
                if (closed.get()) return@post
                webView.loadDataWithBaseURL(
                    "https://www.youtube.com",
                    html.replaceFirst("<script>", "\n$JS_INTERFACE.downloadAndRunBotguard()</script><script>"),
                    "text/html",
                    "utf-8",
                    null,
                )
            }
        }
    }

    fun close() {
        if (!closed.compareAndSet(false, true)) return
        delivered.set(true)
        worker.shutdownNow()
        main.post {
            webView.loadUrl("about:blank")
            webView.removeJavascriptInterface(JS_INTERFACE)
            webView.destroy()
        }
    }

    private fun fetchVisitorData(): String {
        val info = InnertubeClientRequestInfo.ofWebClient()
        info.clientInfo.clientVersion = YoutubeParsingHelper.getClientVersion()
        return YoutubeParsingHelper.getVisitorDataFromInnertube(
            info,
            NewPipe.getPreferredLocalization(),
            NewPipe.getPreferredContentCountry(),
            YoutubeParsingHelper.getYouTubeHeaders(),
            YoutubeParsingHelper.YOUTUBEI_V1_URL,
            null,
            false,
        )
    }

    private fun finish(mint: YoutubeMint?) {
        if (!delivered.compareAndSet(false, true)) return
        main.post { if (!closed.get()) onReady(mint) }
    }

    private inner class Bridge {
        @JavascriptInterface
        fun downloadAndRunBotguard() {
            worker.execute {
                val body = runCatching { postJson(CREATE_URL, "[ \"$REQUEST_KEY\" ]") }.getOrNull()
                val parsed = body?.let { runCatching { parseChallengeData(it) }.getOrNull() }
                if (parsed == null) {
                    finish(null)
                    return@execute
                }
                main.post {
                    if (closed.get()) return@post
                    webView.evaluateJavascript(
                        """try {
                          data = $parsed
                          runBotGuard(data).then(function (result) {
                            this.webPoSignalOutput = result.webPoSignalOutput
                            $JS_INTERFACE.onRunBotguardResult(result.botguardResponse)
                          }, function (error) {
                            $JS_INTERFACE.onFailed()
                          })
                        } catch (error) { $JS_INTERFACE.onFailed() }""",
                        null,
                    )
                }
            }
        }

        @JavascriptInterface
        fun onRunBotguardResult(botguardResponse: String) {
            worker.execute {
                val quoted = botguardResponse.replace("\\", "\\\\").replace("\"", "\\\"")
                val body = runCatching {
                    postJson(GENERATE_URL, "[ \"$REQUEST_KEY\", \"$quoted\" ]")
                }.getOrNull()
                val parsed = body?.let { runCatching { parseIntegrityTokenData(it) }.getOrNull() }
                if (parsed == null) {
                    finish(null)
                    return@execute
                }
                main.post {
                    if (closed.get()) return@post
                    webView.evaluateJavascript("this.integrityToken = ${parsed.first}", null)
                    requestToken(visitorData.orEmpty())
                }
            }
        }

        @JavascriptInterface
        fun onObtainPoTokenResult(identifier: String, poTokenU8: String) {
            val token = runCatching { u8ToBase64(poTokenU8) }.getOrNull()
            if (token.isNullOrBlank()) {
                finish(null)
                return
            }
            val visitor = visitorData
            if (visitor != null && identifier == visitor && streamingPot == null) {
                streamingPot = token
                if (playerVideoId.isBlank()) {
                    finish(YoutubeMint(visitor, token, "", ""))
                } else {
                    main.post { requestToken(playerVideoId) }
                }
                return
            }
            val streaming = streamingPot
            if (visitor != null && streaming != null && identifier == playerVideoId) {
                finish(YoutubeMint(visitor, streaming, playerVideoId, token))
            } else {
                finish(null)
            }
        }

        @JavascriptInterface
        fun onFailed() {
            finish(null)
        }
    }

    private fun requestToken(identifier: String) {
        if (closed.get() || identifier.isBlank()) {
            finish(null)
            return
        }
        val u8 = stringToU8(identifier)
        val quoted = identifier.replace("\\", "\\\\").replace("\"", "\\\"")
        webView.evaluateJavascript(
            """try {
              poTokenU8 = obtainPoToken(webPoSignalOutput, integrityToken, $u8)
              poTokenU8String = ""
              for (i = 0; i < poTokenU8.length; i++) {
                if (i != 0) poTokenU8String += ","
                poTokenU8String += poTokenU8[i]
              }
              $JS_INTERFACE.onObtainPoTokenResult("$quoted", poTokenU8String)
            } catch (error) { $JS_INTERFACE.onFailed() }""",
            null,
        )
    }

    private fun postJson(url: String, body: String): String {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = true
            connectTimeout = 15_000
            readTimeout = 20_000
            requestMethod = "POST"
            doOutput = true
            setRequestProperty("User-Agent", TOKEN_USER_AGENT)
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Content-Type", "application/json+protobuf")
            setRequestProperty("x-goog-api-key", GOOGLE_API_KEY)
            setRequestProperty("x-user-agent", "grpc-web-javascript/0.1")
            YoutubeChallenge.requestCookie(url, YoutubeSession.cookie())?.let { cookie ->
                setRequestProperty("Cookie", cookie)
            }
        }
        connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        val code = connection.responseCode
        val stream = if (code in 200..299) connection.inputStream else connection.errorStream
        val text = stream?.use { it.readBytes() }?.toString(Charsets.UTF_8).orEmpty()
        if (code != 200) error("token request failed")
        return text
    }

    companion object {
        private const val JS_INTERFACE = "HolyVideoPoToken"
        private const val GOOGLE_API_KEY = "AIzaSyDyT5W0Jh49F30Pqqtyfdf7pDLFKLJoAnw"
        private const val REQUEST_KEY = "O43z0dpjhgX20SCx4KAo"
        private const val CREATE_URL = "https://www.youtube.com/api/jnn/v1/Create"
        private const val GENERATE_URL = "https://www.youtube.com/api/jnn/v1/GenerateIT"
        private const val TOKEN_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    }
}

internal fun parseChallengeData(rawChallengeData: String): String {
    val scrambled = JSONArray(rawChallengeData)
    val challengeData = if (scrambled.length() > 1 && scrambled.opt(1) is String) {
        JSONArray(descramble(scrambled.getString(1)))
    } else {
        scrambled.getJSONArray(0)
    }
    val scriptArray = challengeData.optJSONArray(1)
    var script: String? = null
    if (scriptArray != null) {
        for (index in 0 until scriptArray.length()) {
            val value = scriptArray.opt(index)
            if (value is String) {
                script = value
                break
            }
        }
    }
    return JSONObject()
        .put("messageId", challengeData.optString(0))
        .put(
            "interpreterJavascript",
            JSONObject().put("privateDoNotAccessOrElseSafeScriptWrappedValue", script),
        )
        .put("interpreterHash", challengeData.optString(3))
        .put("program", challengeData.optString(4))
        .put("globalName", challengeData.optString(5))
        .put("clientExperimentsStateBlob", challengeData.optString(7))
        .toString()
}

internal fun parseIntegrityTokenData(raw: String): Pair<String, Long> {
    val data = JSONArray(raw)
    return base64ToU8(data.getString(0)) to data.getLong(1)
}

internal fun stringToU8(identifier: String): String = newUint8Array(identifier.toByteArray(Charsets.UTF_8))

internal fun u8ToBase64(poToken: String): String {
    val bytes = poToken.split(',').map { it.trim().toInt().toByte() }.toByteArray()
    return Base64.getEncoder().encodeToString(bytes).replace('+', '-').replace('/', '_')
}

private fun descramble(scrambledChallenge: String): String {
    val decoded = youtubeBase64(scrambledChallenge)
    return ByteArray(decoded.size) { index -> (decoded[index] + 97).toByte() }.toString(Charsets.UTF_8)
}

private fun base64ToU8(base64: String): String = newUint8Array(youtubeBase64(base64))

private fun newUint8Array(contents: ByteArray): String =
    "new Uint8Array([" + contents.joinToString(",") { (it.toInt() and 0xff).toString() } + "])"

private fun youtubeBase64(value: String): ByteArray {
    val normalized = value.replace('-', '+').replace('_', '/').replace('.', '=')
    val padding = (4 - normalized.length % 4) % 4
    return Base64.getDecoder().decode(normalized + "=".repeat(padding))
}

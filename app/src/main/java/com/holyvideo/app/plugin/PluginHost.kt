package com.holyvideo.app.plugin

import com.holyvideo.app.cms.CmsError
import com.holyvideo.app.cms.CmsMessages
import com.holyvideo.app.cms.CmsTlsSignal
import com.holyvideo.app.cms.CmsUrls
import org.jsoup.Jsoup
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.interfaces.ECPrivateKey
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPublicKeySpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

data class PluginHttpRequest(
    val url: String,
    val method: String,
    val headers: Map<String, String>,
    val body: ByteArray,
    val timeoutMs: Int,
)

data class PluginHttpResponse(
    val ok: Boolean,
    val status: Int,
    val url: String,
    val headers: Map<String, String>,
    val body: ByteArray,
)

fun interface PluginWire {
    fun exchange(request: PluginHttpRequest): PluginHttpResponse

    /**
     * Cover reads pass [cancelled] so a card that has left the screen can stop
     * the body. The default still finishes the one-shot exchange, then drops it.
     */
    fun exchange(request: PluginHttpRequest, cancelled: () -> Boolean): PluginHttpResponse {
        if (cancelled()) throw CancellationException("封面请求已取消")
        val response = exchange(request)
        if (cancelled()) throw CancellationException("封面请求已取消")
        return response
    }
}

interface PluginStorage {
    fun get(key: String): String?
    fun set(key: String, value: String?)
}

class MemoryPluginStorage : PluginStorage {
    private val rows = linkedMapOf<String, String>()
    private val dirty = linkedMapOf<String, String?>()

    fun replace(saved: Map<String, String>) {
        synchronized(this) {
            rows.clear()
            rows.putAll(saved)
            dirty.clear()
        }
    }

    fun drain(): Map<String, String?> {
        synchronized(this) {
            val copy = dirty.toMap()
            dirty.clear()
            return copy
        }
    }

    override fun get(key: String): String? = synchronized(this) { rows[key] }

    override fun set(key: String, value: String?) {
        synchronized(this) {
            if (value.isNullOrEmpty()) {
                rows.remove(key)
                dirty[key] = null
                return
            }
            if (value.toByteArray(Charsets.UTF_8).size > PluginHost.VALUE_LIMIT) {
                throw PluginInputException("这条记录太长。")
            }
            if (key !in rows && rows.size >= PluginHost.KEY_LIMIT) {
                throw PluginInputException("这个插件的记录已经满了。")
            }
            rows[key] = value
            dirty[key] = value
        }
    }
}

class PluginFacts(
    val id: String,
    val version: String,
    val origins: List<String>,
    val mediaOrigins: List<String>,
    val publishOrigins: List<String>,
) {
    @Volatile var baseUrl: String = origins.firstOrNull().orEmpty()
    val extraOrigins = mutableListOf<String>()

    fun fetchOrigins(): List<String> = origins + publishOrigins + extraOrigins

    /** Business origins that may send/store cookies (not publishOrigins). */
    fun cookieOrigins(): List<String> = origins + extraOrigins
}

/**
 * Host calls made by a plugin. Secrets are not written to logs.
 */
class PluginHost(
    val facts: PluginFacts,
    val storage: PluginStorage,
    val wire: PluginWire,
    val challenges: PluginChallengeGate = PluginChallengeGate.Off,
    val cookies: PluginCookieJar = PluginCookieJar(),
    val cancelled: () -> Boolean = { false },
    val sourceKey: String = facts.id,
    val browser: PluginBrowserEngine = PluginBrowserEngine.Off,
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    @Volatile private var challenge: PluginChallenge? = null
    /** Per-source session token from plugin login/register; exposed as host.auth.token. */
    @Volatile var authToken: String = ""

    /** The check seen during the last script call, cleared on read. */
    fun takeChallenge(): PluginChallenge? {
        val seen = challenge
        challenge = null
        return seen
    }
    private val ecdhKeys = object : LinkedHashMap<String, PrivateKey>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, PrivateKey>?) = size > 8
    }

    fun dispatch(op: String, payload: String): String {
        return try {
            if (cancelled()) throw PluginInputException("请求已取消")
            perform(op, payload)
        } catch (error: PluginInputException) {
            failed(error.message ?: "失败", error.userFacing ?: error.message ?: "失败")
        } catch (cancelled: CancellationException) {
            failed("请求已取消", "请求已取消")
        } catch (error: Exception) {
            val message = hostCallMessage(error)
            failed(message, message)
        }
    }

    /** Prefer the concrete network/CMS reason over a generic host failure label. */
    private fun hostCallMessage(error: Exception): String {
        generateSequence(error as Throwable) { it.cause }.forEach { item ->
            when (item) {
                is PluginInputException -> return item.userFacing ?: item.message ?: "失败"
                is CmsError -> {
                    val text = item.message?.trim().orEmpty()
                    if (text.isNotEmpty()) return text
                }
                is CmsTlsSignal -> return CmsMessages.headline(item)
            }
        }
        val raw = error.message?.trim().orEmpty()
        return raw.ifBlank { "宿主调用失败。" }
    }

    private fun perform(op: String, payload: String): String {
        val body = parse(payload)
        return when (op) {
            "fetch" -> fetch(body)
            "storage.get" -> {
                val value = storage.get(text(body, "key"))
                buildJsonObject { put("value", value) }.toString()
            }
            "storage.set" -> {
                val key = text(body, "key")
                if (key.isBlank() || key.length > 128) throw PluginInputException("记录名称无效。")
                storage.set(key, text(body, "val"))
                buildJsonObject { put("ok", true) }.toString()
            }
            "htmlQuery" -> html(text(body, "html"), text(body, "selector"))
            "info" -> info()
            "auth" -> buildJsonObject { put("token", authToken) }.toString()
            "browserFetch" -> browserFetch(body)
            "crypto.sha256" -> binary(sha256(bytesOf(body)))
            "crypto.sha256Hex" -> buildJsonObject { put("hex", hexEncode(sha256(bytesOf(body)))) }.toString()
            "crypto.hmacSha256" -> binary(hmac(bytesOf(body, "key"), bytesOf(body, "data")))
            "crypto.randomBytes" -> binary(random(intOf(body, "n")))
            "crypto.base64Encode" -> binary(bytesOf(body))
            "crypto.base64Decode" -> buildJsonObject { put("text", String(bytesOf(body), Charsets.UTF_8)) }.toString()
            "crypto.p256" -> p256()
            "crypto.p256Shared" -> binary(shared(text(body, "privateKey"), text(body, "publicKey")))
            "crypto.derive" -> binary(derive(bytesOf(body, "secret"), bytesOf(body, "info")))
            "crypto.aesGcmEncrypt" -> binary(aes(bytesOf(body, "key"), bytesOf(body, "iv"), bytesOf(body, "aad"), bytesOf(body, "data"), encrypt = true))
            "crypto.aesGcmDecrypt" -> binary(aes(bytesOf(body, "key"), bytesOf(body, "iv"), bytesOf(body, "aad"), bytesOf(body, "data"), encrypt = false))
            "crypto.ecdhP256Create" -> ecdhCreate()
            "crypto.ecdhP256Derive" -> ecdhDerive(body)
            "crypto.aes256GcmEncrypt" -> aes256(body, encrypt = true)
            "crypto.aes256GcmDecrypt" -> aes256(body, encrypt = false)
            "crypto.aesCbcDecrypt" -> aesCbcDecrypt(body)
            "crypto.hash" -> hashDigest(body)
            "crypto.utf8ToBytes" -> byteArrayJson(text(body, "text").toByteArray(Charsets.UTF_8))
            "crypto.bytesToUtf8" -> buildJsonObject {
                put("text", String(bytesList(body, "bytes"), Charsets.UTF_8))
            }.toString()
            "crypto.hexDecodeBytes" -> byteArrayJson(hexDecode(text(body, "hex").ifBlank { text(body, "text") }))
            "crypto.hexEncodeBytes" -> buildJsonObject {
                put("hex", hexEncode(run { val listed = bytesList(body, "bytes"); if (listed.isNotEmpty()) listed else bytesOf(body) }))
            }.toString()
            "crypto.base64DecodeBytes" -> byteArrayJson(b64d(text(body, "b64").ifBlank { text(body, "text") }))
            "crypto.base64EncodeBytes" -> buildJsonObject {
                put("b64", b64(run { val listed = bytesList(body, "bytes"); if (listed.isNotEmpty()) listed else bytesOf(body) }))
            }.toString()
            else -> failed("没有这个宿主方法。")
        }
    }

    /**
     * Plugin entry aligned with hghubx host.browserFetch shape.
     * Independent implementation: GET-only. When render / waitForSelector / waitMs
     * ask for a real document, [browser] loads the page in an isolated WebView so
     * soft checks that run page JS (for example kankanya /robot.php) can finish.
     * Without a browser engine, falls back to the plain HTTPS wire.
     */
    private fun browserFetch(body: JsonObject): String {
        val method = text(body, "method").ifBlank { "GET" }.uppercase()
        if (method != "GET") throw PluginInputException("browserFetch 只支持 GET。")
        val waitForSelector = text(body, "waitForSelector")
        val waitMs = intOf(body, "waitMs").coerceAtLeast(0)
        val renderFlag = when (val node = body["render"]) {
            is JsonPrimitive -> node.contentOrNull?.equals("true", true) == true || node.contentOrNull == "1"
            else -> false
        }
        val interactiveFlag = when (val node = body["interactive"]) {
            is JsonPrimitive -> {
                val raw = node.contentOrNull
                raw == null || raw.equals("true", true) || raw == "1"
            }
            else -> true
        }
        val wantsRender = renderFlag || waitForSelector.isNotBlank() || waitMs > 0
        if (wantsRender && browser !== PluginBrowserEngine.Off) {
            val url = text(body, "url")
            val headers = linkedMapOf<String, String>()
            (body["headers"] as? JsonObject)?.forEach { (name, value) ->
                val clean = name.trim()
                if (clean.isBlank()) return@forEach
                if (clean.lowercase() in BLOCKED_HEADERS) throw PluginInputException("不能设置 $clean 请求头。")
                headers[clean] = (value as? JsonPrimitive)?.contentOrNull.orEmpty()
            }
            val timeout = intOf(body, "timeoutMs").takeIf { it > 0 } ?: 15_000
            val response = browser.load(
                PluginBrowserRequest(
                    url = url,
                    headers = headers,
                    timeoutMs = timeout,
                    waitForSelector = waitForSelector.ifBlank { null },
                    waitMs = waitMs,
                    interactive = interactiveFlag,
                    cancelled = cancelled,
                    cookies = cookies,
                    originAllowed = { candidate -> hostAllowed(candidate, facts.fetchOrigins()) },
                ),
            )
            return fetchResult(response, url, "text", cookieAllowed(url))
        }
        val patched = buildJsonObject {
            body.forEach { (key, value) ->
                if (key == "method" || key == "responseType" || key == "redirect" || key == "body") return@forEach
                put(key, value)
            }
            put("method", "GET")
            put("responseType", "text")
            put("redirect", "follow")
        }
        return fetch(patched)
    }

    private fun fetch(body: JsonObject): String {
        if (cancelled()) throw PluginInputException("请求已取消")
        val url = text(body, "url")
        if (!url.startsWith("https://")) throw PluginInputException("只接受 HTTPS。")
        if (CmsUrls.blockedHost(CmsUrls.host(url))) throw PluginInputException("不能访问内网或本机地址。")
        if (!hostAllowed(url, facts.fetchOrigins())) throw PluginInputException("这个地址不在插件允许的来源里。")
        val method = text(body, "method").ifBlank { "GET" }.uppercase()
        if (method !in setOf("GET", "POST", "PUT", "PATCH", "DELETE", "HEAD")) {
            throw PluginInputException("不支持这个请求方法。")
        }
        val redirectMode = text(body, "redirect").ifBlank { "follow" }.lowercase()
        if (redirectMode != "follow" && redirectMode != "manual") {
            throw PluginInputException("redirect 只接受 follow 或 manual。")
        }
        val responseType = text(body, "responseType").ifBlank { "text" }.lowercase()
        if (responseType != "text" && responseType != "base64") {
            throw PluginInputException("responseType 只接受 text 或 base64。")
        }
        val headers = linkedMapOf<String, String>()
        val headerObject = body["headers"] as? JsonObject
        headerObject?.forEach { (name, value) ->
            val clean = name.trim()
            if (clean.lowercase() in BLOCKED_HEADERS) throw PluginInputException("不能设置 $clean 请求头。")
            val text = (value as? JsonPrimitive)?.contentOrNull.orEmpty()
            if (clean.isNotBlank()) headers[clean] = text
        }
        val explicitCookies = explicitCookies(body)
        val payloadBytes = requestBodyBytes(body)
        if (payloadBytes.size > BODY_LIMIT) throw PluginInputException("请求正文太大。")
        val timeout = intOf(body, "timeoutMs").takeIf { it > 0 } ?: DEFAULT_TIMEOUT
        var current = url
        var verb = method
        var payload = payloadBytes
        var response = PluginHttpResponse(false, 0, current, emptyMap(), ByteArray(0))
        val gated = challenges !== PluginChallengeGate.Off
        val initialOrigin = PluginCookieJar.originOf(url)
        var hopHeaders = LinkedHashMap(headers)
        repeat(MAX_REDIRECTS) {
            if (cancelled()) throw PluginInputException("请求已取消")
            if (!current.startsWith("https://")) throw PluginInputException("只接受 HTTPS。")
            if (CmsUrls.blockedHost(CmsUrls.host(current))) throw PluginInputException("不能访问内网或本机地址。")
            if (!hostAllowed(current, facts.fetchOrigins())) throw PluginInputException("这个地址不在插件允许的来源里。")
            if (gated && challenge != null) throw PluginInputException(CHALLENGE_MESSAGE)
            val cookieAllowed = cookieAllowed(current)
            val sameAsInitial = initialOrigin != null && PluginCookieJar.sameOrigin(url, current)
            val jarCookies = if (cookieAllowed && sameAsInitial) {
                cookies.mergeForRequest(PluginCookieJar.hostOf(current).orEmpty(), if (current == url) explicitCookies else emptyMap())
            } else {
                emptyMap()
            }
            val sendHeaders = LinkedHashMap(hopHeaders)
            // Strip credentials when the hop leaves the initial origin.
            if (!sameAsInitial) {
                sendHeaders.keys.filter { it.equals("Authorization", true) || it.equals("Cookie", true) }.toList().forEach { sendHeaders.remove(it) }
            }
            if (jarCookies.isNotEmpty()) {
                sendHeaders["Cookie"] = cookies.headerOf(jarCookies)
            }
            val hop = PluginHttpRequest(current, verb, sendHeaders, payload, timeout)
            response = PluginFetchOffThread.exchange(if (gated) challenges.wireFor(current) ?: wire else wire, hop, sourceKey, cancelled)
            if (response.body.size > RESPONSE_LIMIT) throw PluginInputException("响应太大。")
            if (gated && PluginChallengeSniffer.challenged(response.status, response.headers, response.body)) {
                challenge = PluginChallenge.of(current, verb)
                throw PluginInputException(CHALLENGE_MESSAGE)
            }
            val landed = response.url.ifBlank { current }
            if (gated && landed != current) {
                if (!landed.startsWith("https://")) throw PluginInputException("只接受 HTTPS。")
                if (CmsUrls.blockedHost(CmsUrls.host(landed))) throw PluginInputException("不能访问内网或本机地址。")
                if (!hostAllowed(landed, facts.fetchOrigins())) throw PluginInputException("这个地址不在插件允许的来源里。")
            }
            val setCookies = setCookieLines(response.headers)
            if (cookieAllowed && sameAsInitial) {
                cookies.remember(current, setCookies, allowed = true)
            }
            if (response.status in 300..399) {
                if (redirectMode == "manual") {
                    return fetchResult(response, current, responseType, cookieAllowed && sameAsInitial)
                }
                val location = response.headers.entries.firstOrNull { it.key.equals("location", true) }?.value.orEmpty()
                if (location.isBlank()) throw PluginInputException("重定向没有目标地址。")
                val next = com.holyvideo.app.cms.SubscriptionFetcher.resolve(current, location)
                // Cross-origin follow: strip Authorization for the next hop.
                if (!PluginCookieJar.sameOrigin(current, next)) {
                    hopHeaders = LinkedHashMap(hopHeaders).also { map ->
                        map.keys.filter { it.equals("Authorization", true) || it.equals("Cookie", true) }.toList().forEach { map.remove(it) }
                    }
                }
                current = next
                verb = "GET"
                payload = ByteArray(0)
                return@repeat
            }
            return fetchResult(response, current, responseType, cookieAllowed && sameAsInitial)
        }
        throw PluginInputException("重定向次数太多。")
    }

    private fun fetchResult(
        response: PluginHttpResponse,
        current: String,
        responseType: String,
        cookieAllowed: Boolean,
    ): String {
        val finalUrl = response.url.ifBlank { current }
        val (cookieMap, cookieHeader) = cookies.snapshot(finalUrl, cookieAllowed)
        val publicHeaders = buildJsonObject {
            response.headers.forEach { (key, value) ->
                if (key.equals("set-cookie", true)) return@forEach
                put(key.lowercase(), value)
            }
        }
        val cookiesJson = buildJsonObject {
            cookieMap.forEach { (name, value) -> put(name, value) }
        }
        return buildJsonObject {
            put("ok", response.ok)
            put("status", response.status)
            put("url", finalUrl)
            put("headers", publicHeaders)
            put("cookies", cookiesJson)
            put("cookieHeader", cookieHeader)
            if (responseType == "base64") {
                put("text", "")
                put("bodyBase64", b64(response.body))
            } else {
                put("text", response.body.toString(Charsets.UTF_8))
            }
        }.toString()
    }


    /** Prefer non-empty bodyB64 (raw bytes) over UTF-8 body text. */
    private fun requestBodyBytes(body: JsonObject): ByteArray {
        val b64 = text(body, "bodyB64").trim()
        if (b64.isNotEmpty()) {
            return try {
                val compact = b64.replace(Regex("\\s"), "")
                val padded = compact + "=".repeat((4 - compact.length % 4) % 4)
                Base64.getDecoder().decode(padded)
            } catch (_: IllegalArgumentException) {
                throw PluginInputException("bodyB64 不是合法的 Base64。")
            }
        }
        val rawBody = text(body, "body")
        return if (rawBody.isEmpty()) ByteArray(0) else rawBody.toByteArray(Charsets.UTF_8)
    }

    private fun explicitCookies(body: JsonObject): Map<String, String?> {
        val node = body["cookies"] ?: return emptyMap()
        return when (node) {
            is JsonObject -> {
                val out = linkedMapOf<String, String?>()
                node.forEach { (name, value) ->
                    val clean = name.trim()
                    if (clean.isEmpty()) return@forEach
                    out[clean] = (value as? JsonPrimitive)?.contentOrNull
                }
                out
            }
            is JsonPrimitive -> PluginCookieJar.parseExplicit(node.contentOrNull.orEmpty())
            else -> emptyMap()
        }
    }

    private fun setCookieLines(headers: Map<String, String>): List<String> {
        val out = mutableListOf<String>()
        headers.forEach { (key, value) ->
            if (!key.equals("set-cookie", true)) return@forEach
            // Wire may join multiple Set-Cookie with newlines or commas; prefer newlines / "\\n".
            value.split('\n', '\u0000').map { it.trim() }.filter { it.isNotEmpty() }.forEach { out += it }
        }
        return out
    }

    private fun cookieAllowed(url: String): Boolean {
        // publishOrigins never store or send cookies.
        return hostAllowed(url, facts.cookieOrigins())
    }

    private fun html(html: String, selector: String): String {
        if (html.length > HTML_LIMIT) throw PluginInputException("页面太大。")
        if (selector.isBlank()) throw PluginInputException("选择器是空的。")
        val nodes = try {
            Jsoup.parse(html).select(selector)
        } catch (_: Exception) {
            throw PluginInputException("选择器无法使用。")
        }
        // Stream the JSON into one buffer instead of building a tree of JsonElements:
        // 5000 matched nodes with text/html/attrs would otherwise duplicate every
        // string multiple times while the response is assembled.
        val count = minOf(nodes.size, RESULT_LIMIT)
        val out = StringBuilder(minOf(html.length * 2 + 64, 4 * 1024 * 1024))
        out.append("{\"items\":[")
        for (index in 0 until count) {
            val element = nodes[index]
            if (index > 0) out.append(',')
            out.append("{\"text\":")
            appendJsonString(out, element.text())
            out.append(",\"html\":")
            appendJsonString(out, element.html())
            out.append(",\"attrs\":{")
            var firstAttr = true
            element.attributes().forEach { attr ->
                if (!firstAttr) out.append(',')
                firstAttr = false
                appendJsonString(out, attr.key)
                out.append(':')
                appendJsonString(out, attr.value)
            }
            out.append("}}")
        }
        out.append("]}")
        return out.toString()
    }

    private fun appendJsonString(out: StringBuilder, value: String) {
        out.append('"')
        for (ch in value) {
            when (ch) {
                '"' -> out.append("\\\"")
                '\\' -> out.append("\\\\")
                '\b' -> out.append("\\b")
                '\u000C' -> out.append("\\f")
                '\n' -> out.append("\\n")
                '\r' -> out.append("\\r")
                '\t' -> out.append("\\t")
                else -> if (ch < ' ') {
                    out.append("\\u")
                    val code = ch.code
                    out.append("0123456789abcdef"[(code shr 12) and 0xf])
                    out.append("0123456789abcdef"[(code shr 8) and 0xf])
                    out.append("0123456789abcdef"[(code shr 4) and 0xf])
                    out.append("0123456789abcdef"[code and 0xf])
                } else {
                    out.append(ch)
                }
            }
        }
        out.append('"')
    }

    private fun info(): String {
        return buildJsonObject {
            put("baseUrl", facts.baseUrl.ifBlank { facts.origins.firstOrNull().orEmpty() })
            put("id", facts.id)
            put("version", facts.version)
            put("origins", buildJsonArray { facts.origins.forEach { add(JsonPrimitive(it)) } })
            put("mediaOrigins", buildJsonArray { facts.mediaOrigins.forEach { add(JsonPrimitive(it)) } })
            put("publishOrigins", buildJsonArray { facts.publishOrigins.forEach { add(JsonPrimitive(it)) } })
            put(
                "limits",
                buildJsonObject {
                    put("memory", 16 * 1024 * 1024)
                    put("stack", 512 * 1024)
                    put("timeoutMs", 45_000)
                    put("fetchBytes", RESPONSE_LIMIT)
                },
            )
        }.toString()
    }

    fun hostAllowed(url: String, origins: List<String>): Boolean {
        val host = CmsUrls.host(url)
        if (host.isBlank()) return false
        return origins.any { origin ->
            val allowed = CmsUrls.host(origin)
            host == allowed || host.endsWith(".$allowed")
        }
    }

    private fun sha256(data: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(data)

    private fun hmac(key: ByteArray, data: ByteArray): ByteArray {
        if (key.isEmpty()) throw PluginInputException("缺少密钥。")
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(data)
    }

    private fun random(count: Int): ByteArray {
        val size = count.coerceIn(1, 4096)
        val out = ByteArray(size)
        SecureRandom().nextBytes(out)
        return out
    }

    private fun p256(): String {
        val generator = KeyPairGenerator.getInstance("EC")
        generator.initialize(ECGenParameterSpec("secp256r1"))
        val pair = generator.generateKeyPair()
        return buildJsonObject {
            put("publicKey", b64(pair.public.encoded))
            put("privateKey", b64(pair.private.encoded))
        }.toString()
    }

    private fun shared(privateKey: String, publicKey: String): ByteArray {
        val factory = KeyFactory.getInstance("EC")
        val privateDecoded = factory.generatePrivate(PKCS8EncodedKeySpec(b64d(privateKey)))
        val publicDecoded = factory.generatePublic(X509EncodedKeySpec(b64d(publicKey)))
        val agreement = KeyAgreement.getInstance("ECDH")
        agreement.init(privateDecoded)
        agreement.doPhase(publicDecoded, true)
        return agreement.generateSecret()
    }

    private fun derive(secret: ByteArray, info: ByteArray): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(secret)
        digest.update(info)
        return digest.digest()
    }

    private fun ecdhCreate(): String {
        val generator = KeyPairGenerator.getInstance("EC")
        generator.initialize(ECGenParameterSpec("secp256r1"))
        val pair = generator.generateKeyPair()
        val handle = b64url(random(16))
        ecdhKeys[handle] = pair.private
        return buildJsonObject {
            put("publicKeyB64Url", b64url(uncompressed(pair.public as ECPublicKey)))
            put("handle", handle)
        }.toString()
    }

    private fun ecdhDerive(body: JsonObject): String {
        val privateKey = ecdhKeys[text(body, "handle")] ?: throw PluginInputException("握手密钥已经失效。")
        val remote = rawPublic(privateKey, b64d(text(body, "serverPub")))
        val agreement = KeyAgreement.getInstance("ECDH")
        agreement.init(privateKey)
        agreement.doPhase(remote, true)
        val secret = sharedSecret(agreement.generateSecret())
        val salt = b64d(text(body, "salt"))
        val infos = body["infos"] as? JsonArray ?: throw PluginInputException("缺少派生信息。")
        return buildJsonArray {
            infos.forEach { element ->
                val info = ((element as? JsonPrimitive)?.contentOrNull ?: "").toByteArray(Charsets.UTF_8)
                add(JsonPrimitive(b64(PluginCrypto.hkdfSha256(secret, salt, info))))
            }
        }.toString()
    }

    private fun rawPublic(privateKey: PrivateKey, bytes: ByteArray): java.security.PublicKey {
        val factory = KeyFactory.getInstance("EC")
        if (bytes.size == 65 && bytes[0] == 0x04.toByte()) {
            val point = ECPoint(BigInteger(1, bytes.copyOfRange(1, 33)), BigInteger(1, bytes.copyOfRange(33, 65)))
            return factory.generatePublic(ECPublicKeySpec(point, (privateKey as ECPrivateKey).params))
        }
        return try {
            factory.generatePublic(X509EncodedKeySpec(bytes))
        } catch (_: Exception) {
            throw PluginInputException("对端公钥无法识别。")
        }
    }

    private fun uncompressed(key: ECPublicKey): ByteArray {
        val out = ByteArray(65)
        out[0] = 0x04
        fixed(key.w.affineX).copyInto(out, 1)
        fixed(key.w.affineY).copyInto(out, 33)
        return out
    }

    private fun fixed(value: BigInteger): ByteArray {
        val raw = value.toByteArray()
        val magnitude = if (raw.size > 32) raw.copyOfRange(raw.size - 32, raw.size) else raw
        val out = ByteArray(32)
        magnitude.copyInto(out, 32 - magnitude.size)
        return out
    }

    private fun sharedSecret(raw: ByteArray): ByteArray {
        if (raw.size == 32) return raw
        if (raw.size > 32) return raw.copyOfRange(raw.size - 32, raw.size)
        val out = ByteArray(32)
        raw.copyInto(out, 32 - raw.size)
        return out
    }

    private fun aes256(body: JsonObject, encrypt: Boolean): String {
        val key = bytesOf(body, "key")
        val iv = bytesOf(body, "nonce").let { nonce -> if (nonce.isEmpty()) bytesOf(body, "iv") else nonce }
        val aad = text(body, "aadUtf8").ifBlank { text(body, "aad") }.toByteArray(Charsets.UTF_8)
        val data = if (encrypt) {
            text(body, "plaintextUtf8").ifBlank { text(body, "plaintext") }.toByteArray(Charsets.UTF_8)
        } else {
            b64d(text(body, "ciphertextB64Url").ifBlank { text(body, "ciphertext") })
        }
        val out = aes(key, iv, aad, data, encrypt)
        return if (encrypt) {
            buildJsonObject { put("ciphertextB64Url", b64url(out)) }.toString()
        } else {
            buildJsonObject { put("plaintextUtf8", String(out, Charsets.UTF_8)) }.toString()
        }
    }

    private fun aes(key: ByteArray, iv: ByteArray, aad: ByteArray, data: ByteArray, encrypt: Boolean): ByteArray {
        if (key.size != 32) throw PluginInputException("AES 密钥需要 32 字节。")
        if (iv.size != 12) throw PluginInputException("AES 初始向量需要 12 字节。")
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            if (encrypt) Cipher.ENCRYPT_MODE else Cipher.DECRYPT_MODE,
            SecretKeySpec(key, "AES"),
            GCMParameterSpec(128, iv),
        )
        if (aad.isNotEmpty()) cipher.updateAAD(aad)
        return cipher.doFinal(data)
    }

    private fun bytesOf(body: JsonObject, field: String = ""): ByteArray {
        val textKey = if (field.isBlank()) "text" else "${field}Text"
        val b64Key = if (field.isBlank()) "b64" else "${field}B64"
        val direct = if (field.isBlank()) text(body, "data") else ""
        val text = text(body, textKey).ifBlank { direct }
        if (text.isNotEmpty() && text(body, b64Key).isEmpty()) return text.toByteArray(Charsets.UTF_8)
        val encoded = text(body, b64Key).ifBlank { if (field.isBlank()) text(body, "b64") else "" }
        if (encoded.isBlank()) return ByteArray(0)
        return b64d(encoded)
    }

    private fun binary(bytes: ByteArray): String = buildJsonObject {
        put("b64", b64(bytes))
        put("hex", hexEncode(bytes))
        put("b64url", b64url(bytes))
    }.toString()

    private fun aesCbcDecrypt(body: JsonObject): String {
        val padding = text(body, "padding").ifBlank { "pkcs7" }.lowercase()
        val noPadding = padding == "none" || padding == "nopadding" || padding == "no-padding"
        val key = when {
            text(body, "keyHex").isNotEmpty() -> hexDecode(text(body, "keyHex"))
            text(body, "keyUtf8").isNotEmpty() -> text(body, "keyUtf8").toByteArray(Charsets.UTF_8)
            text(body, "keyB64").isNotEmpty() -> b64d(text(body, "keyB64"))
            else -> bytesOf(body, "key")
        }
        val iv = when {
            text(body, "ivHex").isNotEmpty() -> hexDecode(text(body, "ivHex"))
            text(body, "ivUtf8").isNotEmpty() -> text(body, "ivUtf8").toByteArray(Charsets.UTF_8)
            text(body, "ivB64").isNotEmpty() -> b64d(text(body, "ivB64"))
            else -> bytesOf(body, "iv")
        }
        val cipherBytes = when {
            text(body, "ciphertextHex").isNotEmpty() -> hexDecode(text(body, "ciphertextHex"))
            text(body, "ciphertextB64").isNotEmpty() -> b64d(text(body, "ciphertextB64"))
            text(body, "ciphertextB64Url").isNotEmpty() -> b64d(text(body, "ciphertextB64Url"))
            else -> bytesOf(body, "ciphertext")
        }
        if (key.isEmpty()) throw PluginInputException("缺少 AES 密钥。")
        if (iv.size != 16) throw PluginInputException("AES CBC 初始向量需要 16 字节。")
        if (cipherBytes.isEmpty()) throw PluginInputException("缺少密文。")
        val bits = intOf(body, "bits")
        if (bits == 128 && key.size != 16) throw PluginInputException("AES-128 密钥需要 16 字节。")
        if (bits == 256 && key.size != 32) throw PluginInputException("AES-256 密钥需要 32 字节。")
        if (bits == 0 && key.size !in setOf(16, 24, 32)) throw PluginInputException("AES 密钥长度无效。")
        val transform = if (noPadding) "AES/CBC/NoPadding" else "AES/CBC/PKCS5Padding"
        val plain = try {
            val cipher = Cipher.getInstance(transform)
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
            cipher.doFinal(cipherBytes)
        } catch (_: Exception) {
            throw PluginInputException("AES CBC 解密失败。")
        }
        return buildJsonObject {
            put("plaintextHex", hexEncode(plain))
            put("plaintextUtf8", runCatching { String(plain, Charsets.UTF_8) }.getOrDefault(""))
            put("plaintextB64", b64(plain))
        }.toString()
    }

    private fun hashDigest(body: JsonObject): String {
        val alg = text(body, "alg").ifBlank { text(body, "algorithm") }.lowercase()
        val data = when {
            text(body, "dataHex").isNotEmpty() -> hexDecode(text(body, "dataHex"))
            text(body, "dataB64").isNotEmpty() -> b64d(text(body, "dataB64"))
            text(body, "text").isNotEmpty() -> text(body, "text").toByteArray(Charsets.UTF_8)
            else -> bytesOf(body, "data").let { if (it.isEmpty()) bytesList(body, "bytes") else it }
        }
        val digest = when (alg) {
            "md5" -> MessageDigest.getInstance("MD5")
            "sha1" -> MessageDigest.getInstance("SHA-1")
            "sha256" -> MessageDigest.getInstance("SHA-256")
            "sha512" -> MessageDigest.getInstance("SHA-512")
            else -> throw PluginInputException("不支持的摘要算法。")
        }
        return buildJsonObject { put("hex", hexEncode(digest.digest(data))) }.toString()
    }

    private fun byteArrayJson(bytes: ByteArray): String = buildJsonArray {
        bytes.forEach { add(JsonPrimitive(it.toInt() and 0xff)) }
    }.toString()

    private fun bytesList(body: JsonObject, key: String): ByteArray {
        val node = body[key] as? JsonArray ?: return ByteArray(0)
        if (node.size > 4 * 1024 * 1024) throw PluginInputException("字节数组太大。")
        val out = ByteArray(node.size)
        node.forEachIndexed { index, element ->
            val value = (element as? JsonPrimitive)?.contentOrNull?.toIntOrNull()
                ?: throw PluginInputException("字节数组无效。")
            out[index] = value.toByte()
        }
        return out
    }

    private fun hexEncode(bytes: ByteArray): String {
        val out = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            out.append(Character.forDigit((b.toInt() ushr 4) and 0xf, 16))
            out.append(Character.forDigit(b.toInt() and 0xf, 16))
        }
        return out.toString()
    }

    private fun hexDecode(text: String): ByteArray {
        val clean = text.trim().removePrefix("0x").removePrefix("0X")
        if (clean.isEmpty()) return ByteArray(0)
        if (clean.length % 2 != 0 || clean.any { it !in "0123456789abcdefABCDEF" }) {
            throw PluginInputException("十六进制无效。")
        }
        val out = ByteArray(clean.length / 2)
        var index = 0
        while (index < clean.length) {
            out[index / 2] = clean.substring(index, index + 2).toInt(16).toByte()
            index += 2
        }
        return out
    }

    private fun failed(message: String, userFacing: String = message): String = buildJsonObject {
        put("ok", false)
        put("message", message)
        put("userFacing", userFacing)
        put("code", "APP_ERROR")
    }.toString()

    private fun parse(payload: String): JsonObject {
        if (payload.isBlank()) return JsonObject(emptyMap())
        return try {
            json.parseToJsonElement(payload) as? JsonObject ?: JsonObject(emptyMap())
        } catch (_: Exception) {
            JsonObject(emptyMap())
        }
    }

    private fun text(body: JsonObject, key: String): String {
        return (body[key] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
    }

    private fun intOf(body: JsonObject, key: String): Int {
        return (body[key] as? JsonPrimitive)?.contentOrNull?.toIntOrNull() ?: 0
    }

    private fun b64(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)

    private fun b64url(bytes: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

    private fun b64d(text: String): ByteArray {
        val compact = text.trim().replace(Regex("\\s"), "")
        if (compact.isEmpty()) return ByteArray(0)
        val padded = compact + "=".repeat((4 - compact.length % 4) % 4)
        return try {
            Base64.getDecoder().decode(padded)
        } catch (_: IllegalArgumentException) {
            try {
                Base64.getUrlDecoder().decode(padded)
            } catch (_: IllegalArgumentException) {
                throw PluginInputException("编码内容无法识别。")
            }
        }
    }

    companion object {
        const val KEY_LIMIT = 64
        const val VALUE_LIMIT = 32 * 1024
        const val RESPONSE_LIMIT = 2 * 1024 * 1024
        const val BODY_LIMIT = 256 * 1024
        const val HTML_LIMIT = 2 * 1024 * 1024
        const val RESULT_LIMIT = 5000
        const val DEFAULT_TIMEOUT = 10_000
        const val MAX_REDIRECTS = 5
        const val CHALLENGE_MESSAGE = "站点要求先完成人机验证。"
        val BLOCKED_HEADERS = setOf(
            "cookie",
            "cookie2",
            "host",
            "content-length",
            "transfer-encoding",
            "connection",
            "proxy-authorization",
            "proxy-authenticate",
        )
    }
}

internal object PluginCrypto {
    fun hkdfSha256(ikm: ByteArray, salt: ByteArray, info: ByteArray, length: Int = 32): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(if (salt.isEmpty()) ByteArray(32) else salt, "HmacSHA256"))
        val prk = mac.doFinal(ikm)
        val out = ByteArray(length)
        var previous = ByteArray(0)
        var offset = 0
        var counter = 1
        while (offset < length) {
            mac.init(SecretKeySpec(prk, "HmacSHA256"))
            mac.update(previous)
            mac.update(info)
            mac.update(counter.toByte())
            previous = mac.doFinal()
            val take = minOf(previous.size, length - offset)
            previous.copyInto(out, offset, 0, take)
            offset += take
            counter += 1
        }
        return out
    }
}

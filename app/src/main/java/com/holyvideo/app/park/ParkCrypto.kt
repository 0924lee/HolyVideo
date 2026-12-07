package com.holyvideo.app.park

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * The crypto operations park_runtime.js asks the host for.
 * Argument shapes follow the LeePark bridge: hex for AES-GCM, utf-8 for the rest.
 */
object ParkCrypto {
    private val random = SecureRandom()

    fun call(op: String, args: Map<String, JsonElement>): JsonElement {
        return when (op) {
            "md5Hex" -> md5(args["text"])
            "sha256Hex" -> JsonPrimitive(hex(digest("SHA-256", text(args["text"]))))
            "hmacSha256Hex" -> JsonPrimitive(hmac(text(args["key"]), text(args["text"])))
            "aesEcbDecrypt" -> JsonPrimitive(aesEcbDecrypt(text(args["base64"]), text(args["key"])))
            "aesGcmEncrypt" -> bytes(aesGcm(true, args))
            "aesGcmDecrypt" -> bytes(aesGcm(false, args))
            "uuid" -> JsonPrimitive(uuid())
            "digestBytes" -> bytes(digestBytes(text(args["algorithm"]), byteList(args["bytes"])))
            "randomBytes" -> bytes(randomBytes(intArg(args["length"])))
            else -> throw ParkException("不支持的加密操作", "UNSUPPORTED")
        }
    }

    fun aesCbcPkcs7(data: ByteArray, key: String, iv: String): ByteArray {
        val keyBytes = key.toByteArray(Charsets.UTF_8)
        val ivBytes = iv.toByteArray(Charsets.UTF_8)
        if (keyBytes.size !in setOf(16, 24, 32) || ivBytes.size != 16) {
            throw ParkException("图片密钥无效", "CONFIG")
        }
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"), IvParameterSpec(ivBytes))
        return cipher.doFinal(data)
    }

    private fun md5(value: JsonElement?): JsonElement {
        val list = value as? JsonArray
        if (list != null) {
            return buildJsonArray {
                list.forEach { add(JsonPrimitive(hex(digest("MD5", text(it))))) }
            }
        }
        return JsonPrimitive(hex(digest("MD5", text(value))))
    }

    private fun digest(algorithm: String, text: String): ByteArray {
        return MessageDigest.getInstance(algorithm).digest(text.toByteArray(Charsets.UTF_8))
    }

    private fun digestBytes(algorithm: String, data: ByteArray): ByteArray {
        val name = when (algorithm) {
            "sha1" -> "SHA-1"
            "sha256" -> "SHA-256"
            else -> throw ParkException("摘要算法无效", "CONFIG")
        }
        return MessageDigest.getInstance(name).digest(data)
    }

    private fun hmac(key: String, text: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        return hex(mac.doFinal(text.toByteArray(Charsets.UTF_8)))
    }

    private fun aesEcbDecrypt(base64: String, key: String): String {
        val keyBytes = key.toByteArray(Charsets.UTF_8)
        if (keyBytes.size !in setOf(16, 24, 32)) throw ParkException("密钥长度无效", "CONFIG")
        val data = Base64.getDecoder().decode(base64.trim())
        val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"))
        return String(cipher.doFinal(data), Charsets.UTF_8)
    }

    private fun aesGcm(encrypt: Boolean, args: Map<String, JsonElement>): ByteArray {
        val key = hexBytes(text(args["key"]), setOf(16, 24, 32))
        val iv = hexBytes(text(args["iv"]), setOf(12))
        val field = if (encrypt) "plaintext" else "ciphertext"
        val data = hexBytes(text(args[field]), null, allowEmpty = encrypt)
        if (!encrypt && data.size < 16) throw ParkException("AES-GCM 密文无效", "CONFIG")
        val aad = if (args["aad"] == null) ByteArray(0) else hexBytes(text(args["aad"]), null, allowEmpty = true)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            if (encrypt) Cipher.ENCRYPT_MODE else Cipher.DECRYPT_MODE,
            SecretKeySpec(key, "AES"),
            GCMParameterSpec(128, iv),
        )
        if (aad.isNotEmpty()) cipher.updateAAD(aad)
        return cipher.doFinal(data)
    }

    private fun randomBytes(length: Int): ByteArray {
        if (length !in 1..65536) throw ParkException("随机字节长度无效", "CONFIG")
        return ByteArray(length).also { random.nextBytes(it) }
    }

    private fun uuid(): String {
        val bytes = ByteArray(16).also { random.nextBytes(it) }
        bytes[6] = ((bytes[6].toInt() and 0x0f) or 0x40).toByte()
        bytes[8] = ((bytes[8].toInt() and 0x3f) or 0x80).toByte()
        val hex = hex(bytes)
        return "${hex.substring(0, 8)}-${hex.substring(8, 12)}-${hex.substring(12, 16)}-${hex.substring(16, 20)}-${hex.substring(20)}"
    }

    private fun hexBytes(hex: String, lengths: Set<Int>?, allowEmpty: Boolean = false): ByteArray {
        val clean = hex.trim()
        if (clean.length % 2 != 0 || (!allowEmpty && clean.isEmpty()) || clean.any { it !in '0'..'9' && it !in 'a'..'f' && it !in 'A'..'F' }) {
            throw ParkException("AES-GCM 参数无效", "CONFIG")
        }
        val out = ByteArray(clean.length / 2)
        var index = 0
        while (index < out.size) {
            out[index] = clean.substring(index * 2, index * 2 + 2).toInt(16).toByte()
            index += 1
        }
        if (lengths != null && out.size !in lengths) throw ParkException("AES-GCM 参数无效", "CONFIG")
        return out
    }

    private fun byteList(element: JsonElement?): ByteArray {
        val array = element as? JsonArray ?: throw ParkException("摘要数据无效", "CONFIG")
        if (array.size > 2_097_152) throw ParkException("摘要数据无效", "CONFIG")
        return ByteArray(array.size) { index ->
            val value = (array[index] as? JsonPrimitive)?.content?.toIntOrNull()
            if (value == null || value !in 0..255) throw ParkException("摘要数据无效", "CONFIG")
            value.toByte()
        }
    }

    private fun intArg(element: JsonElement?): Int {
        return (element as? JsonPrimitive)?.content?.toIntOrNull() ?: throw ParkException("参数无效", "CONFIG")
    }

    private fun text(element: JsonElement?): String {
        val primitive = element as? JsonPrimitive ?: return ""
        return primitive.content
    }

    private fun bytes(data: ByteArray): JsonArray = buildJsonArray {
        data.forEach { add(JsonPrimitive(it.toInt() and 0xff)) }
    }

    private fun hex(data: ByteArray): String = data.joinToString("") { "%02x".format(it) }
}

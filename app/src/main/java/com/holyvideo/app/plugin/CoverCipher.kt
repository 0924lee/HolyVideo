package com.holyvideo.app.plugin

import com.holyvideo.app.business.HostBusinessNative
import com.holyvideo.app.business.HostBusinessNativeException
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

data class CoverCipherSpec(
    val algorithm: String,
    val key: String,
    val iv: String,
)

object CoverCipher {
    fun decrypt(bytes: ByteArray, spec: CoverCipherSpec): ByteArray {
        try {
            HostBusinessNative.decryptCover(bytes, spec.algorithm, spec.key, spec.iv)?.let { return it }
        } catch (error: HostBusinessNativeException) {
            throw PluginInputException(error.message ?: "封面没有解开。")
        }
        return decryptLegacy(bytes, spec)
    }

    internal fun decryptLegacy(bytes: ByteArray, spec: CoverCipherSpec): ByteArray {
        if (!spec.algorithm.equals("aes-128-cbc", ignoreCase = true)) {
            throw PluginInputException("不认识这种封面加密。")
        }
        val key = material(spec.key)
        val iv = material(spec.iv)
        if (key.size != 16 || iv.size != 16) throw PluginInputException("封面密钥长度不对。")
        return try {
            val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
            cipher.doFinal(bytes)
        } catch (_: Exception) {
            throw PluginInputException("封面没有解开。")
        }
    }

    fun material(raw: String): ByteArray {
        val text = raw.trim()
        if (text.length == 32 && text.all { it in "0123456789abcdefABCDEF" }) {
            return hex(text)
        }
        val decoded = runCatching { Base64.getDecoder().decode(text) }.getOrNull()
            ?: runCatching { Base64.getUrlDecoder().decode(text) }.getOrNull()
        if (decoded != null && decoded.size == 16) return decoded
        val utf8 = text.toByteArray(Charsets.UTF_8)
        if (utf8.size == 16) return utf8
        throw PluginInputException("封面密钥无法识别。")
    }

    private fun hex(text: String): ByteArray {
        val out = ByteArray(text.length / 2)
        var index = 0
        while (index < text.length) {
            out[index / 2] = text.substring(index, index + 2).toInt(16).toByte()
            index += 2
        }
        return out
    }
}

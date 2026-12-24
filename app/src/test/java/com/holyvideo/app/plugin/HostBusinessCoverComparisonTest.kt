package com.holyvideo.app.plugin

import com.holyvideo.app.business.HostBusinessNative
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HostBusinessCoverComparisonTest {
    @Test
    fun coverDecryptMatchesLegacyForAllKeyFormsAndErrors() {
        assertTrue("native unavailable: ${HostBusinessNative.lastError}", HostBusinessNative.isAvailable())
        val keyBytes = ByteArray(16) { (it * 7 + 3).toByte() }
        val ivBytes = ByteArray(16) { (it * 5 + 1).toByte() }
        val keyHex = keyBytes.joinToString("") { "%02x".format(it) }
        val ivHex = ivBytes.joinToString("") { "%02X".format(it) }
        val keyB64 = Base64.getEncoder().encodeToString(keyBytes)
        val ivB64Url = Base64.getUrlEncoder().withoutPadding().encodeToString(ivBytes)
        val keyRaw = "0123456789abcdef"
        val ivRaw = "fedcba9876543210"
        val plaintexts = listOf(ByteArray(0), "cover".toByteArray(), "中文封面".toByteArray(), ByteArray(1000) { (it % 251).toByte() })
        val keyForms = listOf(keyHex, " $keyHex ", keyB64, ivB64Url, keyRaw)
        val ivForms = listOf(ivHex, ivB64Url, ivRaw, Base64.getEncoder().encodeToString(ivBytes))
        for (plain in plaintexts) {
            val encrypted = encrypt(plain, keyBytes, ivBytes)
            for ((ki, key) in keyForms.withIndex()) {
                for ((ii, iv) in ivForms.withIndex()) {
                    val rawKey = when (ki) {
                        0, 1 -> keyBytes
                        2 -> keyBytes
                        3 -> ivBytes
                        else -> keyRaw.toByteArray()
                    }
                    val rawIv = when (ii) {
                        0 -> ivBytes
                        1 -> ivBytes
                        2 -> ivRaw.toByteArray()
                        else -> ivBytes
                    }
                    val cipherText = if (rawKey.contentEquals(keyBytes) && rawIv.contentEquals(ivBytes)) encrypted else encrypt(plain, rawKey, rawIv)
                    val spec = CoverCipherSpec("AES-128-CBC", key, iv)
                    assertArrayEquals(
                        "decrypt key=$ki iv=$ii len=${plain.size}",
                        CoverCipher.decryptLegacy(cipherText, spec),
                        CoverCipher.decrypt(cipherText, spec),
                    )
                }
            }
        }
        val encrypted = encrypt("cover".toByteArray(), keyBytes, ivBytes)
        val badSpecs = listOf(
            encrypted to CoverCipherSpec("rot13", keyHex, ivHex),
            encrypted to CoverCipherSpec("aes-128-cbc", "short", ivHex),
            encrypted to CoverCipherSpec("aes-128-cbc", keyHex, "short"),
            encrypted to CoverCipherSpec("aes-128-cbc", "!!!!", ivHex),
            encrypted to CoverCipherSpec("aes-128-cbc", "", ivHex),
            encrypted to CoverCipherSpec("aes-128-cbc", keyHex, "a".repeat(17)),
            ByteArray(0) to CoverCipherSpec("aes-128-cbc", keyHex, ivHex),
            ByteArray(15) to CoverCipherSpec("aes-128-cbc", keyHex, ivHex),
            ByteArray(16) to CoverCipherSpec("aes-128-cbc", keyHex, ivHex),
            encrypted.copyOf().also { it[it.lastIndex] = (it[it.lastIndex].toInt() xor 0x55).toByte() } to CoverCipherSpec("aes-128-cbc", keyHex, ivHex),
        )
        for ((index, pair) in badSpecs.withIndex()) {
            val (bytes, spec) = pair
            assertEquals(
                "bad #$index",
                outcome { CoverCipher.decryptLegacy(bytes, spec) },
                outcome { CoverCipher.decrypt(bytes, spec) },
            )
        }
    }

    private fun encrypt(plain: ByteArray, key: ByteArray, iv: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        return cipher.doFinal(plain)
    }

    private fun outcome(block: () -> Any?): String {
        return try {
            val value = block()
            "OK:" + (value as? ByteArray)?.joinToString(",") { it.toString() }
        } catch (error: Throwable) {
            "ERR:" + error.javaClass.name + ":" + error.message
        }
    }
}

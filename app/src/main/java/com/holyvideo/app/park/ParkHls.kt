package com.holyvideo.app.park

import java.security.GeneralSecurityException

/**
 * The player receives only local paths. Upstream segment addresses stay in the session.
 */
object ParkHls {
    data class Keying(val url: String, val iv: ByteArray)
    data class Media(
        val segments: List<String>,
        val lines: List<String>,
        val targetDuration: Int,
        val ended: Boolean,
        val keys: List<Keying?>,
        val mapUrl: String? = null,
    )
    data class Master(val variants: List<String>)

    fun master(text: String): Boolean = text.lineSequence().any { it.startsWith("#EXT-X-STREAM-INF") }

    fun variants(text: String, base: String): Master {
        val found = mutableListOf<String>()
        val lines = text.lines()
        var expect = false
        for (line in lines) {
            val trimmed = line.trim()
            if (trimmed.startsWith("#EXT-X-STREAM-INF")) {
                expect = true
                continue
            }
            if (expect && trimmed.isNotEmpty() && !trimmed.startsWith("#")) {
                found += resolve(base, trimmed)
                expect = false
            }
        }
        return Master(found)
    }

    fun media(text: String, base: String): Media {
        val segments = mutableListOf<String>()
        val keys = mutableListOf<Keying?>()
        val lines = text.lines()
        var duration = 6
        var ended = false
        var sequence = 0L
        var keyUrl: String? = null
        var keyIv: ByteArray? = null
        var mapUrl: String? = null
        for (line in lines) {
            val trimmed = line.trim()
            if (trimmed.startsWith("#EXT-X-TARGETDURATION:")) {
                duration = trimmed.substringAfter(':').toIntOrNull() ?: duration
            }
            if (trimmed.startsWith("#EXT-X-MEDIA-SEQUENCE:")) {
                sequence = trimmed.substringAfter(':').trim().toLongOrNull() ?: sequence
            }
            if (trimmed == "#EXT-X-ENDLIST") ended = true
            if (trimmed.startsWith("#EXT-X-MAP:")) {
                val uri = Regex("""URI="([^"]+)"""").find(trimmed)?.groupValues?.get(1).orEmpty()
                if (uri.isBlank()) throw ParkException("媒体数据无效", "PARSE")
                mapUrl = resolve(base, uri)
                continue
            }
            if (trimmed.startsWith("#EXT-X-KEY:")) {
                val parsed = key(trimmed.substringAfter(':'), base)
                keyUrl = parsed?.first
                keyIv = parsed?.second
                continue
            }
            if (trimmed.isEmpty() || trimmed.startsWith("#")) continue
            val currentKey = keyUrl
            val iv = if (currentKey == null) null else keyIv ?: sequenceIv(sequence)
            keys += if (currentKey == null || iv == null) null else Keying(currentKey, iv)
            segments += resolve(base, trimmed)
            sequence++
        }
        return Media(segments, lines, duration, ended, keys, mapUrl)
    }

    /**
     * Every segment stays on the timeline and is fetched when the player asks.
     * A finished list is marked VOD so it can be seeked. A list without
     * ENDLIST stays a live snapshot and does not grow a fake ending.
     * An init map is rewritten to the local session.
     */
    fun local(media: Media, segmentPath: (Int) -> String): String {
        val out = StringBuilder()
        var index = 0
        var typed = false
        for (line in media.lines) {
            val trimmed = line.trim()
            if (trimmed.startsWith("#EXT-X-KEY:")) continue
            if (trimmed.startsWith("#EXT-X-MAP:")) {
                if (media.mapUrl != null) out.append("#EXT-X-MAP:URI=\"map.bin\"\n")
                continue
            }
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                out.append(line).append('\n')
                if (media.ended && !typed && trimmed == "#EXTM3U" &&
                    media.lines.none { it.trim().startsWith("#EXT-X-PLAYLIST-TYPE:") }
                ) {
                    out.append("#EXT-X-PLAYLIST-TYPE:VOD\n")
                    typed = true
                }
            } else {
                out.append(segmentPath(index)).append('\n')
                index++
            }
        }
        return out.toString()
    }

    fun clear(encrypted: ByteArray, key: ByteArray, iv: ByteArray): ByteArray {
        if (key.size != 16 || iv.size != 16 || encrypted.isEmpty() || encrypted.size % 16 != 0) {
            throw ParkException("HLS 加密分段无效", "NETWORK")
        }
        return try {
            val cipher = javax.crypto.Cipher.getInstance("AES/CBC/PKCS5Padding")
            cipher.init(
                javax.crypto.Cipher.DECRYPT_MODE,
                javax.crypto.spec.SecretKeySpec(key, "AES"),
                javax.crypto.spec.IvParameterSpec(iv),
            )
            cipher.doFinal(encrypted)
        } catch (_: GeneralSecurityException) {
            throw ParkException("HLS 加密分段解密失败", "NETWORK")
        }
    }

    private fun key(text: String, base: String): Pair<String, ByteArray?>? {
        val fields = attributes(text)
        if (fields["METHOD"] == "NONE") return null
        if (fields["METHOD"] != "AES-128" || (fields["KEYFORMAT"] ?: "identity") != "identity") {
            throw ParkException("暂不支持此 HLS 加密方式", "UNSUPPORTED")
        }
        val address = fields["URI"].orEmpty()
        if (address.isBlank()) throw ParkException("HLS 加密清单无效", "NETWORK")
        val iv = fields["IV"]?.let { raw ->
            val hex = raw.removePrefix("0x").removePrefix("0X")
            if (hex.isEmpty() || hex.length > 32 || hex.any { it !in '0'..'9' && it !in 'a'..'f' && it !in 'A'..'F' }) {
                throw ParkException("HLS 加密初始化向量无效", "NETWORK")
            }
            hex.padStart(32, '0').chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        }
        return resolve(base, address) to iv
    }

    private fun attributes(text: String): Map<String, String> {
        val result = linkedMapOf<String, String>()
        Regex("""([A-Z0-9-]+)=("[^"]*"|[^,]*)""").findAll(text).forEach { match ->
            result[match.groupValues[1]] = match.groupValues[2].trim().removeSurrounding("\"")
        }
        return result
    }

    private fun sequenceIv(sequence: Long): ByteArray {
        val iv = ByteArray(16)
        var value = sequence
        for (index in 15 downTo 0) {
            iv[index] = (value and 0xff).toByte()
            value = value ushr 8
        }
        return iv
    }

    fun resolve(base: String, ref: String): String {
        if (ref.startsWith("http://") || ref.startsWith("https://")) return ref
        return runCatching { java.net.URI(base).resolve(ref).toString() }.getOrDefault(ref)
    }
}

package com.holyvideo.app.cms

/**
 * Turns a subscription body into JSON text.
 * A leading `{` is already JSON. Otherwise the body may be Bitcoin Base58
 * or standard / URL-safe Base64. This is not Base58Check, gzip, or AES.
 */
object CmsPayload {
    private const val ALPHABET = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz"

    fun reveal(text: String): String {
        val body = text.removePrefix("\uFEFF").trim()
        if (body.startsWith("{")) return body
        decodeBase58(body)?.let { decoded ->
            val json = decoded.toString(Charsets.UTF_8).trim()
            if (json.startsWith("{")) return json
        }
        decodeBase64(body)?.let { decoded ->
            val json = decoded.toString(Charsets.UTF_8).trim()
            if (json.startsWith("{")) return json
        }
        return body
    }

    fun decodeBase58(input: String): ByteArray? {
        if (input.isEmpty()) return null
        val digits = ByteArray(input.length)
        for (index in input.indices) {
            val digit = ALPHABET.indexOf(input[index])
            if (digit < 0) return null
            digits[index] = digit.toByte()
        }
        var zeros = 0
        while (zeros < digits.size && digits[zeros].toInt() == 0) zeros++
        val decoded = ByteArray(input.length)
        var outputStart = decoded.size
        var inputStart = zeros
        while (inputStart < digits.size) {
            decoded[--outputStart] = divmod(digits, inputStart, 58, 256)
            if (digits[inputStart].toInt() == 0) inputStart++
        }
        while (outputStart < decoded.size && decoded[outputStart].toInt() == 0) outputStart++
        val start = outputStart - zeros
        return decoded.copyOfRange(start, decoded.size)
    }

    fun encodeBase58(data: ByteArray): String {
        if (data.isEmpty()) return ""
        var zeros = 0
        while (zeros < data.size && data[zeros].toInt() == 0) zeros++
        val encoded = ByteArray(data.size * 2)
        var outputStart = encoded.size
        val digits = data.copyOf()
        var inputStart = zeros
        while (inputStart < digits.size) {
            encoded[--outputStart] = divmod(digits, inputStart, 256, 58)
            if (digits[inputStart].toInt() == 0) inputStart++
        }
        while (outputStart < encoded.size && encoded[outputStart].toInt() == 0) outputStart++
        val out = StringBuilder()
        repeat(zeros) { out.append('1') }
        for (index in outputStart until encoded.size) {
            out.append(ALPHABET[encoded[index].toInt() and 0xff])
        }
        return out.toString()
    }

    fun decodeBase64(input: String): ByteArray? {
        val compact = input.filter { !it.isWhitespace() }
        if (compact.length < 2) return null
        val url = compact.contains('-') || compact.contains('_')
        val standard = compact.contains('+') || compact.contains('/')
        if (url && standard) return null
        val padded = when (compact.length % 4) {
            0 -> compact
            2 -> "$compact=="
            3 -> "$compact="
            else -> return null
        }
        return try {
            val decoder = if (url) java.util.Base64.getUrlDecoder() else java.util.Base64.getDecoder()
            decoder.decode(padded)
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun divmod(number: ByteArray, firstDigit: Int, base: Int, divisor: Int): Byte {
        var remainder = 0
        for (index in firstDigit until number.size) {
            val digit = number[index].toInt() and 0xff
            val temp = remainder * base + digit
            number[index] = (temp / divisor).toByte()
            remainder = temp % divisor
        }
        return remainder.toByte()
    }
}

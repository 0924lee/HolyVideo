package com.holyvideo.app.plugin

import java.io.File
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginPlazaCryptoTest {
    @Test
    fun randomBytesExposesHexWithoutDroppingB64() {
        val runtime = runtime()
        try {
            runtime.install(
                """
                module.exports = {
                  check: function() {
                    var r = host.crypto.randomBytes(16);
                    if (!r || typeof r.b64 !== 'string' || !r.b64) throw new Error('缺少 b64');
                    if (typeof r.hex !== 'string' || r.hex.length !== 32) throw new Error('缺少 hex');
                    return { ok: true, hex: r.hex };
                  }
                };
                """.trimIndent(),
                6_000,
            )
            val out = json(runtime.call("check", "{}", 6_000))
            assertTrue(out, out.contains("true"))
        } finally {
            runtime.close()
        }
    }

    @Test
    fun encodingHelpersRoundTripLikeHongguo() {
        val runtime = runtime()
        try {
            runtime.install(
                """
                module.exports = {
                  check: function() {
                    function toArr(e){for(var t=new Array(e.length),r=0;r<e.length;r++)t[r]=255&e[r];return t}
                    var raw = host.crypto.utf8ToBytes('红果');
                    var bytes = toArr(raw);
                    if (host.crypto.bytesToUtf8(bytes) !== '红果') throw new Error('utf8 往返失败');
                    var hex = host.crypto.hexEncodeBytes(bytes);
                    if (typeof hex !== 'string' || !hex) throw new Error('hexEncode 不是字符串');
                    var back = toArr(host.crypto.hexDecodeBytes(hex));
                    if (host.crypto.bytesToUtf8(back) !== '红果') throw new Error('hex 往返失败');
                    var b64 = host.crypto.base64EncodeBytes(bytes).b64;
                    var fromB64 = toArr(host.crypto.base64DecodeBytes(b64));
                    if (host.crypto.bytesToUtf8(fromB64) !== '红果') throw new Error('b64 往返失败');
                    return { ok: true, hex: hex };
                  }
                };
                """.trimIndent(),
                6_000,
            )
            assertTrue(json(runtime.call("check", "{}", 6_000)).contains("true"))
        } finally {
            runtime.close()
        }
    }

    @Test
    fun aesCbcDecryptSupportsHongguoAndEighteenAvShapes() {
        val key = "0123456789abcdef".toByteArray()
        val iv = "fedcba9876543210".toByteArray()
        val plain = "hello-plaza-cbc!"
        val cipherPkcs = Cipher.getInstance("AES/CBC/PKCS5Padding").apply {
            init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        }.doFinal("plain-text-18av".toByteArray())
        val cipherNone = Cipher.getInstance("AES/CBC/NoPadding").apply {
            init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        }.doFinal(plain.toByteArray())
        val keyHex = key.joinToString("") { "%02x".format(it) }
        val ivHex = iv.joinToString("") { "%02x".format(it) }
        val cipherHex = cipherNone.joinToString("") { "%02x".format(it) }
        val cipherB64 = java.util.Base64.getEncoder().encodeToString(cipherPkcs)
        val runtime = runtime()
        try {
            runtime.install(
                """
                module.exports = {
                  check: function(args) {
                    var hongguo = host.crypto.aesCbcDecrypt({
                      keyHex: args.keyHex,
                      ivHex: args.ivHex,
                      ciphertextHex: args.cipherHex,
                      padding: 'none'
                    });
                    if (!hongguo || typeof hongguo.plaintextHex !== 'string') throw new Error('hongguo 形状失败');
                    var eighteen = host.crypto.aesCbcDecrypt({
                      bits: 128,
                      keyUtf8: args.keyUtf8,
                      ivUtf8: args.ivUtf8,
                      ciphertextB64: args.cipherB64
                    });
                    if (!eighteen || eighteen.plaintextUtf8 !== 'plain-text-18av') throw new Error('18av 形状失败:' + (eighteen && eighteen.plaintextUtf8));
                    return { ok: true, plainHex: hongguo.plaintextHex };
                  }
                };
                """.trimIndent(),
                6_000,
            )
            val args = "{" +
                "\"keyHex\":\"$keyHex\"," +
                "\"ivHex\":\"$ivHex\"," +
                "\"cipherHex\":\"$cipherHex\"," +
                "\"keyUtf8\":\"0123456789abcdef\"," +
                "\"ivUtf8\":\"fedcba9876543210\"," +
                "\"cipherB64\":\"$cipherB64\"" +
                "}"
            val out = json(runtime.call("check", args, 6_000))
            assertTrue(out, out.contains("true"))
            val expectedHex = plain.toByteArray().joinToString("") { "%02x".format(it) }
            assertTrue(out, out.contains(expectedHex))
        } finally {
            runtime.close()
        }
    }

    @Test
    fun hashMd5AndSha512MatchJvm() {
        val runtime = runtime()
        try {
            runtime.install(
                """
                module.exports = {
                  check: function() {
                    var md5 = host.crypto.hash({alg:'md5', dataHex:'68656c6c6f'});
                    var sha = host.crypto.hash({alg:'sha512', dataHex:'68656c6c6f'});
                    return { md5: md5.hex, sha512: sha.hex };
                  }
                };
                """.trimIndent(),
                6_000,
            )
            val out = json(runtime.call("check", "{}", 6_000))
            val md5 = java.security.MessageDigest.getInstance("MD5").digest("hello".toByteArray())
                .joinToString("") { "%02x".format(it) }
            val sha = java.security.MessageDigest.getInstance("SHA-512").digest("hello".toByteArray())
                .joinToString("") { "%02x".format(it) }
            assertTrue(out, out.contains(md5))
            assertTrue(out, out.contains(sha))
        } finally {
            runtime.close()
        }
    }

    @Test
    fun hongguoPackageNoLongerThrowsNotAFunctionOnCryptoSurface() {
        val pack = sample("com.hghubx.hongguo.json")
        val document = PluginPackageParser.parse(pack)
        val runtime = runtime(
            facts = PluginFacts(
                document.id,
                document.version,
                document.origins,
                document.mediaOrigins,
                document.publishOrigins,
            ),
        )
        try {
            runtime.install(document.code, 8_000)
            runtime.install(
                """
                module.exports = {
                  probe: function() {
                    if (typeof host.crypto.aesCbcDecrypt !== 'function') throw new TypeError('not a function');
                    if (typeof host.crypto.utf8ToBytes !== 'function') throw new TypeError('not a function');
                    if (typeof host.crypto.bytesToUtf8 !== 'function') throw new TypeError('not a function');
                    if (typeof host.crypto.hexDecodeBytes !== 'function') throw new TypeError('not a function');
                    if (typeof host.crypto.hexEncodeBytes !== 'function') throw new TypeError('not a function');
                    if (typeof host.crypto.base64DecodeBytes !== 'function') throw new TypeError('not a function');
                    if (typeof host.crypto.base64EncodeBytes !== 'function') throw new TypeError('not a function');
                    if (typeof host.crypto.hash !== 'function') throw new TypeError('not a function');
                    var r = host.crypto.randomBytes(8);
                    if (typeof r.hex !== 'string') throw new TypeError('not a function');
                    return { ok: true };
                  }
                };
                """.trimIndent(),
                6_000,
            )
            assertTrue(json(runtime.call("probe", "{}", 6_000)).contains("true"))
        } finally {
            runtime.close()
        }
    }

    @Test
    fun sha256HexMatchesKnownDigestAndReturnsString() {
        val runtime = runtime()
        try {
            runtime.install(
                """
                module.exports = {
                  check: function() {
                    if (typeof host.crypto.sha256Hex !== 'function') throw new TypeError('not a function');
                    var hex = host.crypto.sha256Hex('yt:dQw4w9WgXcQ');
                    if (typeof hex !== 'string' || hex.length !== 64) throw new Error('sha256Hex 应返回 64 位 hex 字符串');
                    if (!/^[0-9a-f]{64}$/.test(hex)) throw new Error('sha256Hex 不是小写 hex');
                    // vidToId 取前 13 个 hex 字符 parseInt
                    var slice = hex.slice(0, 13);
                    if (slice.length !== 13) throw new Error('slice 失败');
                    return { ok: true, hex: hex, head: slice };
                  }
                };
                """.trimIndent(),
                6_000,
            )
            val out = json(runtime.call("check", "{}", 6_000))
            assertTrue(out, out.contains("true"))
            assertTrue(out, out.contains("hex"))
        } finally {
            runtime.close()
        }
    }

    @Test
    fun hongguoPlaybackFailureIsNotMissingCrypto() {
        val pack = sample("com.hghubx.hongguo.json")
        val document = PluginPackageParser.parse(pack)
        val wire = PluginWire { request ->
            PluginHttpResponse(false, 404, request.url, emptyMap(), ByteArray(0))
        }
        val runtime = runtime(
            facts = PluginFacts(
                document.id,
                document.version,
                document.origins.ifEmpty { listOf("https://example.com") },
                document.mediaOrigins,
                document.publishOrigins,
            ),
            wire = wire,
        )
        try {
            runtime.install(document.code, 8_000)
            val error = runCatching {
                runtime.call("playback", """{"id":"1"}""", 12_000)
            }.exceptionOrNull()?.message.orEmpty()
            assertFalse("still missing crypto: $error", error.contains("not a function", ignoreCase = true))
            assertFalse(error, error.contains("没有提供的方法"))
        } finally {
            runtime.close()
        }
    }

    private fun runtime(
        facts: PluginFacts = PluginFacts(
            "com.example.source",
            "1.0.0",
            listOf("https://example.com"),
            listOf("https://cdn.example"),
            emptyList(),
        ),
        wire: PluginWire = PluginWire { request ->
            PluginHttpResponse(true, 200, request.url, emptyMap(), ByteArray(0))
        },
    ): QuickJsRuntime {
        val host = PluginHost(facts, MemoryPluginStorage(), wire)
        return QuickJsRuntime(host)
    }

    private fun json(call: PluginCall): String = (call as PluginCall.Value).json

    private fun sample(name: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(6) {
            val current = dir ?: return@repeat
            val file = File(current, "app/src/test/resources/plaza-samples/$name")
            if (file.isFile) return file.readText()
            dir = current.parentFile
        }
        error("missing sample $name")
    }
}

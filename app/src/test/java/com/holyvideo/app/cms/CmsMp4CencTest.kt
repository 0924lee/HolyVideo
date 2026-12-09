package com.holyvideo.app.cms

import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CmsMp4CencTest {
    @Test
    fun decryptsFixtureInPlaceAndRewritesEncv() {
        val fixture = File("src/test/resources/cenc-fixture-avc1.bin").readBytes()
        assertTrue(indexOf(fixture, "encv") >= 0)
        assertTrue(indexOf(fixture, "sinf") >= 0)
        val key = CmsClearKey.hexDecode("00112233445566778899aabbccddeeff")!!
        val kid = CmsClearKey.hexDecode("ffeeddccbbaa99887766554433221100")!!
        val copy = fixture.copyOf()
        val changed = CmsMp4Cenc.decryptInPlace(copy, CmsMp4Cenc.KeySet(key, kid))
        assertTrue(changed)
        assertTrue(indexOf(copy, "encv") < 0)
        assertTrue(indexOf(copy, "avc1") >= 0)
        assertTrue(indexOf(copy, "free") >= 0)
        val mdat = indexOf(copy, "mdat")
        assertTrue(mdat >= 0)
        val payload = copy.copyOfRange(mdat + 4, mdat + 4 + 32)
        val plain = CmsClearKey.hexDecode("48454c4c4f2d43454e432d544553542d5041594c4f4144212121212121210000")!!
        assertArrayEquals(plain, payload)
    }

    @Test
    fun inspectFindsMoovComplete() {
        val fixture = File("src/test/resources/cenc-fixture-avc1.bin").readBytes()
        val layout = CmsMp4Cenc.inspect(fixture, fixture.size.toLong())
        assertTrue(layout is CmsMp4Cenc.Layout.MoovComplete)
    }

    @Test
    fun windowDecryptMatchesFullDecrypt() {
        val fixture = File("src/test/resources/cenc-fixture-avc1.bin").readBytes()
        val key = CmsClearKey.hexDecode("00112233445566778899aabbccddeeff")!!
        val kid = CmsClearKey.hexDecode("ffeeddccbbaa99887766554433221100")!!
        val index = CmsMp4Cenc.indexOf(fixture, CmsMp4Cenc.KeySet(key, kid))
        assertFalse(index.isPassthrough())
        val window = fixture.copyOfRange(400, 743)
        index.decryptWindow(400, window)
        val full = fixture.copyOf()
        CmsMp4Cenc.decryptInPlace(full, CmsMp4Cenc.KeySet(key, kid))
        assertArrayEquals(full.copyOfRange(400, 743), window)
    }

    private fun indexOf(data: ByteArray, fourCc: String): Int {
        val tag = fourCc.toByteArray(Charsets.US_ASCII)
        for (i in 0..data.size - 4) {
            if (data[i] == tag[0] && data[i + 1] == tag[1] && data[i + 2] == tag[2] && data[i + 3] == tag[3]) return i
        }
        return -1
    }
}

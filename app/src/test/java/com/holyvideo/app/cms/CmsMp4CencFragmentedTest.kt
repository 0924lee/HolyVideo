package com.holyvideo.app.cms

import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CmsMp4CencFragmentedTest {
    @Test
    fun decryptsFragmentedMoofInPlace() {
        val key = CmsClearKey.hexDecode("00112233445566778899aabbccddeeff")!!
        val kid = CmsClearKey.hexDecode("ffeeddccbbaa99887766554433221100")!!
        val plain = "HELLO-FRAG-CENC!".toByteArray(Charsets.US_ASCII) // 16 bytes
        assertEquals(16, plain.size)
        val iv8 = CmsClearKey.hexDecode("0102030405060708")!!
        val cipher = Cipher.getInstance("AES/ECB/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"))
        val counter = ByteArray(16)
        System.arraycopy(iv8, 0, counter, 0, 8)
        val ks = cipher.doFinal(counter)
        val encrypted = ByteArray(16)
        for (i in 0 until 16) encrypted[i] = (plain[i].toInt() xor ks[i].toInt()).toByte()

        val file = buildFragmented(kid, iv8, encrypted)
        assertTrue("missing encv", indexOf(file, "encv") >= 0)
        assertTrue("missing moof", indexOf(file, "moof") >= 0)
        val mdatAt = lastIndexOf(file, "mdat")
        assertTrue("missing mdat", mdatAt >= 0)
        val size = ByteBuffer.wrap(file, mdatAt - 4, 4).order(ByteOrder.BIG_ENDIAN).int
        assertEquals("mdat size", 8 + encrypted.size, size)

        val copy = file.copyOf()
        val changed = CmsMp4Cenc.decryptInPlace(copy, CmsMp4Cenc.KeySet(key, kid))
        assertTrue("expected decrypt change", changed)
        assertTrue("encv should be rewritten", indexOf(copy, "encv") < 0)
        assertTrue("avc1 should appear", indexOf(copy, "avc1") >= 0)
        val got = copy.copyOfRange(mdatAt + 4, mdatAt + 4 + plain.size)
        assertArrayEquals(plain, got)
    }

    private fun buildFragmented(kid: ByteArray, iv8: ByteArray, encSample: ByteArray): ByteArray {
        val ftyp = box("ftyp", bytes("isom") + int32(0) + bytes("isom") + bytes("iso2") + bytes("mp41"))
        val frma = box("frma", bytes("avc1"))
        val schm = box("schm", byteArrayOf(0, 0, 0, 0) + bytes("cenc") + int32(0x10000))
        val tencPayload = ByteArray(24)
        tencPayload[6] = 1
        tencPayload[7] = 8
        System.arraycopy(kid, 0, tencPayload, 8, 16)
        val tenc = box("tenc", tencPayload)
        val schi = box("schi", tenc)
        val sinf = box("sinf", frma + schm + schi)
        val visualPrefix = ByteArray(78)
        val encv = box("encv", visualPrefix + sinf)
        val stsd = box("stsd", byteArrayOf(0, 0, 0, 0) + int32(1) + encv)
        val stsz = box("stsz", byteArrayOf(0, 0, 0, 0) + int32(0) + int32(0))
        val stbl = box("stbl", stsd + stsz)
        val minf = box("minf", stbl)
        val mdhd = box("mdhd", ByteArray(24))
        val hdlr = box("hdlr", ByteArray(4) + bytes("vide") + ByteArray(12) + byteArrayOf(0))
        val mdia = box("mdia", mdhd + hdlr + minf)
        val tkhdBody = ByteArray(84)
        System.arraycopy(int32(1), 0, tkhdBody, 12, 4)
        val tkhd = box("tkhd", tkhdBody)
        val trak = box("trak", tkhd + mdia)
        val trex = box("trex", ByteArray(4) + int32(1) + int32(1) + int32(0) + int32(encSample.size) + int32(0))
        val mvex = box("mvex", trex)
        val mvhd = box("mvhd", ByteArray(100))
        val moov = box("moov", mvhd + mvex + trak)

        val senc = box("senc", byteArrayOf(0, 0, 0, 0) + int32(1) + iv8)
        val tfhd = box("tfhd", byteArrayOf(0, 0x02, 0x00, 0x00) + int32(1))
        val trun = box("trun", byteArrayOf(0, 0x00, 0x02, 0x01) + int32(1) + int32(0) + int32(encSample.size))
        val traf = box("traf", tfhd + trun + senc)
        val mfhd = box("mfhd", ByteArray(4) + int32(1))
        var moof = box("moof", mfhd + traf)
        val mdat = box("mdat", encSample)
        moof = patchTrunDataOffset(moof, moof.size + 8)
        return ftyp + moov + moof + mdat
    }

    private fun patchTrunDataOffset(moof: ByteArray, dataOffset: Int): ByteArray {
        val out = moof.copyOf()
        val tag = bytes("trun")
        for (i in 0 until out.size - 4) {
            if (out[i] == tag[0] && out[i + 1] == tag[1] && out[i + 2] == tag[2] && out[i + 3] == tag[3]) {
                System.arraycopy(int32(dataOffset), 0, out, i + 12, 4)
                return out
            }
        }
        error("trun not found")
    }

    private fun box(type: String, payload: ByteArray): ByteArray = int32(8 + payload.size) + bytes(type) + payload
    private fun int32(v: Int): ByteArray = ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(v).array()
    private fun bytes(s: String): ByteArray = s.toByteArray(Charsets.US_ASCII)
    private fun indexOf(data: ByteArray, fourCc: String): Int {
        val tag = fourCc.toByteArray(Charsets.US_ASCII)
        for (i in 0..data.size - 4) {
            if (data[i] == tag[0] && data[i + 1] == tag[1] && data[i + 2] == tag[2] && data[i + 3] == tag[3]) return i
        }
        return -1
    }
    private fun lastIndexOf(data: ByteArray, fourCc: String): Int {
        val tag = fourCc.toByteArray(Charsets.US_ASCII)
        for (i in data.size - 4 downTo 0) {
            if (data[i] == tag[0] && data[i + 1] == tag[1] && data[i + 2] == tag[2] && data[i + 3] == tag[3]) return i
        }
        return -1
    }
}

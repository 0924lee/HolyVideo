package com.holyvideo.app.cms

import java.util.Arrays
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/**
 * Progressive MP4 Common Encryption (ISO/IEC 23001-7) decryptor for plaza streams.
 *
 * Independently implemented for HolyVideo: in-place sample decrypt plus header rewrite
 * so ExoPlayer sees clear `avc1`/`hvc1`/`mp4a` tracks instead of `encv`/`enca`.
 * Supports `cenc`/`cens`/`cbc1`/`cbcs`, fast-start and EOF `moov`, and single-key
 * (optional kid filter). Whole-file fragmented MP4 (moof/traf/trun) is decrypted
 * in place; HLS split init+media segments are still out of scope.
 */
object CmsMp4Cenc {
    private const val MAX_MOOV = 16 * 1024 * 1024
    private const val MAX_SAMPLES = 1_000_000
    private const val MAX_SUBSAMPLES = 4_000_000
    private val PIFF_SENC = byteArrayOf(
        0xa2.toByte(), 0x39.toByte(), 0x4f.toByte(), 0x52.toByte(), 0x5a.toByte(), 0x9b.toByte(), 0x4f.toByte(), 0x14.toByte(),
        0xa2.toByte(), 0x44.toByte(), 0x6c.toByte(), 0x42.toByte(), 0x7c.toByte(), 0x64.toByte(), 0x8d.toByte(), 0xf4.toByte(),
    )

    enum class Scheme { Cenc, Cens, Cbc1, Cbcs;
        val isCbc: Boolean get() = this == Cbc1 || this == Cbcs
        companion object {
            fun fromFourCc(b: ByteArray): Scheme? = when (String(b, Charsets.US_ASCII)) {
                "cenc" -> Cenc
                "cens" -> Cens
                "cbc1" -> Cbc1
                "cbcs" -> Cbcs
                else -> null
            }
        }
    }

    data class KeySet(
        val key: ByteArray,
        val kid: ByteArray? = null,
        val schemeFilter: Scheme? = null,
    ) {
        init {
            require(key.size == 16) { "CENC key must be 16 bytes" }
            require(kid == null || kid.size == 16) { "CENC kid must be 16 bytes" }
        }

        fun resolve(trackKid: ByteArray): ByteArray? {
            if (kid != null && !kid.contentEquals(trackKid)) return null
            return key
        }
    }

    sealed class Layout {
        data class MoovComplete(val start: Long, val end: Long) : Layout()
        data class NeedMoovRange(val start: Long, val endExclusive: Long?) : Layout()
        data object Fragmented : Layout()
        data object NotMp4 : Layout()
    }

    data class Box(val start: Int, val payload: Int, val end: Int, val kind: ByteArray)

    sealed class Patch {
        data class FourCc(val offset: Long, val fourCc: ByteArray) : Patch()
        data class Zero(val start: Long, val end: Long) : Patch()
    }

    data class Subsample(val clearBytes: Int, val encBytes: Int)
    data class TrackMeta(
        val key: ByteArray,
        val scheme: Scheme,
        val cryptBlocks: Int,
        val skipBlocks: Int,
    )
    data class FragTrack(
        val trackId: Int,
        val defaultSampleSize: Int,
        val ivSize: Int,
        val constantIv: ByteArray,
        val meta: TrackMeta,
    )
    sealed class ParsedMoov {
        data class Indexed(val index: Index) : ParsedMoov()
        data class Fragmented(val patches: List<Patch>, val tracks: List<FragTrack>) : ParsedMoov()
    }
    data class Sample(
        val offset: Long,
        val length: Int,
        val iv: ByteArray,
        val subStart: Int,
        val subCount: Int,
        val trackIdx: Int,
    )

    class Index(
        private val passthrough: Boolean,
        private val hasCbc: Boolean,
        private val tracks: List<TrackMeta>,
        private val patches: List<Patch>,
        unsortedSamples: List<Sample>,
        private val subsamples: List<Subsample>,
    ) {
        // Tracks are appended one trak at a time, so audio samples usually sit after
        // every video sample even when their file offsets are interleaved.
        // decryptWindow / expandCbcWindow stop at the first sample past the window,
        // which is only correct when this list is ordered by file offset (HGhubX sorts).
        private val samples: List<Sample> =
            if (unsortedSamples.size < 2) unsortedSamples else unsortedSamples.sortedBy { it.offset }

        fun isPassthrough(): Boolean = passthrough
        fun hasCbc(): Boolean = hasCbc

        fun expandCbcWindow(start: Long, endInclusive: Long): LongArray {
            if (!hasCbc || samples.isEmpty()) return longArrayOf(start, endInclusive)
            val reqEnd = endInclusive + 1
            var alignedStart = start
            var alignedEnd = reqEnd
            for (sample in samples) {
                val sampleEnd = sample.offset + sample.length
                if (sampleEnd <= start) continue
                if (sample.offset >= reqEnd) break
                val meta = tracks.getOrNull(sample.trackIdx) ?: continue
                if (meta.scheme.isCbc) {
                    alignedStart = minOf(alignedStart, sample.offset)
                    alignedEnd = maxOf(alignedEnd, sampleEnd)
                }
            }
            return longArrayOf(alignedStart, alignedEnd - 1)
        }

        fun decryptWindow(winStart: Long, window: ByteArray) {
            if (passthrough || window.isEmpty()) return
            val winEnd = winStart + window.size
            applyPatches(winStart, window)
            val first = samples.indexOfFirst { it.offset + it.length > winStart }.let { if (it < 0) samples.size else it }
            for (i in first until samples.size) {
                val sample = samples[i]
                if (sample.offset >= winEnd) break
                val meta = tracks.getOrNull(sample.trackIdx) ?: continue
                val sampleEnd = sample.offset + sample.length
                when (meta.scheme) {
                    Scheme.Cenc -> decryptCenc(meta, sample, sampleEnd, winStart, winEnd, window)
                    Scheme.Cens -> decryptCens(meta, sample, sampleEnd, winStart, winEnd, window)
                    Scheme.Cbc1, Scheme.Cbcs -> {
                        if (sample.offset < winStart || sampleEnd > winEnd) continue
                        decryptCbc(meta, sample, sampleEnd, winStart, window)
                    }
                }
            }
        }

        private fun applyPatches(winStart: Long, window: ByteArray) {
            val winEnd = winStart + window.size
            for (patch in patches) {
                when (patch) {
                    is Patch.FourCc -> {
                        val end = patch.offset + 4
                        val a = maxOf(patch.offset, winStart)
                        val b = minOf(end, winEnd)
                        if (a < b) {
                            val src = (a - patch.offset).toInt()
                            val dst = (a - winStart).toInt()
                            val n = (b - a).toInt()
                            System.arraycopy(patch.fourCc, src, window, dst, n)
                        }
                    }
                    is Patch.Zero -> {
                        val a = maxOf(patch.start, winStart)
                        val b = minOf(patch.end, winEnd)
                        if (a < b) {
                            Arrays.fill(window, (a - winStart).toInt(), (b - winStart).toInt(), 0)
                        }
                    }
                }
            }
        }

        private fun decryptCenc(
            meta: TrackMeta,
            sample: Sample,
            sampleEnd: Long,
            winStart: Long,
            winEnd: Long,
            window: ByteArray,
        ) {
            if (sample.subCount == 0) {
                val a = maxOf(sample.offset, winStart)
                val b = minOf(sampleEnd, winEnd)
                if (a < b) {
                    aesCtrXor(meta.key, sample.iv, a - sample.offset, window, (a - winStart).toInt(), (b - a).toInt())
                }
                return
            }
            var cursor = sample.offset
            var encPos = 0L
            val s0 = sample.subStart
            val s1 = minOf(s0 + sample.subCount, subsamples.size)
            for (si in s0 until s1) {
                val sub = subsamples[si]
                cursor += sub.clearBytes
                val encEnd = minOf(cursor + sub.encBytes, sampleEnd)
                if (sub.encBytes > 0 && cursor < encEnd) {
                    val a = maxOf(cursor, winStart)
                    val b = minOf(encEnd, winEnd)
                    if (a < b) {
                        aesCtrXor(meta.key, sample.iv, encPos + (a - cursor), window, (a - winStart).toInt(), (b - a).toInt())
                    }
                    encPos += encEnd - cursor
                }
                cursor = encEnd
                if (cursor >= sampleEnd) break
            }
        }

        private fun decryptCens(
            meta: TrackMeta,
            sample: Sample,
            sampleEnd: Long,
            winStart: Long,
            winEnd: Long,
            window: ByteArray,
        ) {
            if (sample.subCount == 0) {
                aesCensXor(meta.key, sample.iv, 0, meta.cryptBlocks, meta.skipBlocks, sample.offset, sample.length.toLong(), winStart, window)
                return
            }
            var cursor = sample.offset
            var ctr = 0L
            val s0 = sample.subStart
            val s1 = minOf(s0 + sample.subCount, subsamples.size)
            for (si in s0 until s1) {
                val sub = subsamples[si]
                cursor += sub.clearBytes
                val encEnd = minOf(cursor + sub.encBytes, sampleEnd)
                if (sub.encBytes > 0 && cursor < encEnd) {
                    ctr += aesCensXor(meta.key, sample.iv, ctr, meta.cryptBlocks, meta.skipBlocks, cursor, encEnd - cursor, winStart, window)
                }
                cursor = encEnd
                if (cursor >= sampleEnd) break
            }
        }

        private fun decryptCbc(
            meta: TrackMeta,
            sample: Sample,
            sampleEnd: Long,
            winStart: Long,
            window: ByteArray,
        ) {
            val isCbcs = meta.scheme == Scheme.Cbcs
            val cb = if (isCbcs) meta.cryptBlocks else 0
            val sb = if (isCbcs) meta.skipBlocks else 0
            if (sample.subCount == 0) {
                val dst = (sample.offset - winStart).toInt()
                val len = (sampleEnd - sample.offset).toInt()
                aesCbcInPlace(meta.key, sample.iv.copyOf(), cb, sb, window, dst, len)
                return
            }
            var cursor = sample.offset
            var iv = sample.iv.copyOf()
            val s0 = sample.subStart
            val s1 = minOf(s0 + sample.subCount, subsamples.size)
            for (si in s0 until s1) {
                val sub = subsamples[si]
                cursor += sub.clearBytes
                val encEnd = minOf(cursor + sub.encBytes, sampleEnd)
                if (sub.encBytes > 0 && cursor < encEnd) {
                    if (isCbcs) iv = sample.iv.copyOf()
                    val dst = (cursor - winStart).toInt()
                    val len = (encEnd - cursor).toInt()
                    aesCbcInPlace(meta.key, iv, cb, sb, window, dst, len)
                }
                cursor = encEnd
                if (cursor >= sampleEnd) break
            }
        }
    }

    fun inspect(prefix: ByteArray, totalLength: Long?): Layout {
        if (prefix.size < 8) return Layout.NotMp4
        val boxes = iterBoxes(prefix, 0, prefix.size)
        if (boxes.isEmpty()) return Layout.NotMp4
        if (!boxes.any { kindEq(it.kind, "ftyp") || kindEq(it.kind, "moov") || kindEq(it.kind, "mdat") || kindEq(it.kind, "moof") }) {
            return Layout.NotMp4
        }
        var moov: Box? = null
        var sawMoof = false
        var sawMdat = false
        for (b in boxes) {
            when {
                kindEq(b.kind, "moov") -> moov = b
                kindEq(b.kind, "moof") -> sawMoof = true
                kindEq(b.kind, "mdat") -> sawMdat = true
            }
        }
        if (moov != null) {
            if (moov.end <= prefix.size) return Layout.MoovComplete(moov.start.toLong(), moov.end.toLong())
            return Layout.NeedMoovRange(moov.start.toLong(), null)
        }
        if (sawMoof) return Layout.Fragmented
        // EOF moov: prefer the byte right after mdat (box-aligned), matching HGhubX.
        // Falling back to "last 16 MiB" can start inside mdat, so the slice is not a box
        // boundary and the moov parser misses the index — playback then fails.
        if (totalLength != null && totalLength > prefix.size) {
            val afterMdat = mdatEndIfKnown(prefix)
            val start = if (
                afterMdat != null &&
                afterMdat > 0L &&
                afterMdat < totalLength &&
                totalLength - afterMdat <= MAX_MOOV
            ) {
                afterMdat
            } else {
                maxOf(0L, totalLength - MAX_MOOV)
            }
            return Layout.NeedMoovRange(start, totalLength)
        }
        // Try to find a box that claims to be moov but truncated
        if (sawMdat) return Layout.NeedMoovRange(0, null)
        return Layout.NotMp4
    }

    fun buildIndex(file: ByteArray, moovStart: Long, keySet: KeySet): Index {
        if (moovStart < 0L || file.size < 8) error("moov out of range")
        // `file` may be a moov-only slice whose first byte is `moovStart` in the MP4.
        // That absolute offset can be larger than the slice, so do not reject it here.
        val atStart = readBox(file, 0, file.size)
        if (atStart != null && kindEq(atStart.kind, "moov")) {
            return when (val parsed = parseMoov(file, atStart, moovStart, keySet)) {
                is ParsedMoov.Indexed -> parsed.index
                is ParsedMoov.Fragmented -> error("分片 MP4 请整文件解密")
            }
        }
        val scanned = findMoovBox(file)
        if (scanned != null) {
            return when (val parsed = parseMoov(file, scanned, moovStart, keySet)) {
                is ParsedMoov.Indexed -> parsed.index
                is ParsedMoov.Fragmented -> error("分片 MP4 请整文件解密")
            }
        }
        if (moovStart >= file.size) error("moov out of range")
        val moovBytes: ByteArray
        val moovFileOffset: Long
        if (moovStart == 0L && kindAt(file, 0) != "moov") {
            // whole file: find moov
            val boxes = iterBoxes(file, 0, file.size)
            val moov = boxes.firstOrNull { kindEq(it.kind, "moov") } ?: error("moov missing")
            moovBytes = file
            moovFileOffset = 0
            return when (val parsed = parseMoov(moovBytes, moov, moovFileOffset, keySet)) {
                is ParsedMoov.Indexed -> parsed.index
                is ParsedMoov.Fragmented -> error("分片 MP4 请整文件解密")
            }
        }
        val hdr = readBox(file, moovStart.toInt(), file.size) ?: error("bad moov header")
        if (!kindEq(hdr.kind, "moov")) {
            // file may be a moov-only slice starting at 0 relative
            val rel = readBox(file, 0, file.size) ?: error("bad moov slice")
            if (!kindEq(rel.kind, "moov")) error("expected moov")
            return when (val parsed = parseMoov(file, rel, moovStart, keySet)) {
                is ParsedMoov.Indexed -> parsed.index
                is ParsedMoov.Fragmented -> error("分片 MP4 请整文件解密")
            }
        }
        moovBytes = file
        moovFileOffset = 0
        return when (val parsed = parseMoov(moovBytes, hdr, moovFileOffset, keySet)) {
            is ParsedMoov.Indexed -> parsed.index
            is ParsedMoov.Fragmented -> error("分片 MP4 请整文件解密")
        }
    }

    /** Build an index from a complete progressive MP4 byte array. */
    fun indexOf(file: ByteArray, keySet: KeySet): Index {
        val boxes = iterBoxes(file, 0, file.size)
        val moov = boxes.firstOrNull { kindEq(it.kind, "moov") } ?: error("MP4 moov missing")
        return when (val parsed = parseMoov(file, moov, 0L, keySet)) {
            is ParsedMoov.Indexed -> parsed.index
            is ParsedMoov.Fragmented -> error("分片 MP4 请整文件解密")
        }
    }

    /** Decrypt an entire progressive or single-file fragmented MP4 buffer in place. */
    fun decryptInPlace(file: ByteArray, keySet: KeySet): Boolean {
        val boxes = iterBoxes(file, 0, file.size)
        val moov = boxes.firstOrNull { kindEq(it.kind, "moov") } ?: error("MP4 moov missing")
        return when (val parsed = parseMoov(file, moov, 0L, keySet)) {
            is ParsedMoov.Indexed -> {
                if (parsed.index.isPassthrough()) return false
                parsed.index.decryptWindow(0L, file)
                true
            }
            is ParsedMoov.Fragmented -> {
                val hasMoof = boxes.any { kindEq(it.kind, "moof") }
                if (!hasMoof) {
                    if (parsed.patches.isEmpty()) return false
                    Index(false, false, emptyList(), parsed.patches, emptyList(), emptyList()).decryptWindow(0L, file)
                    return true
                }
                decryptFragmentedInPlace(file, parsed.patches, parsed.tracks)
            }
        }
    }

    private fun parseMoov(bytes: ByteArray, moov: Box, moovFileOffset: Long, keySet: KeySet): ParsedMoov {
        val patches = ArrayList<Patch>()
        val tracks = ArrayList<TrackMeta>()
        val samples = ArrayList<Sample>()
        val subsamples = ArrayList<Subsample>()
        val fragTracks = ArrayList<FragTrack>()
        val trexDefaults = ArrayList<IntArray>() // [trackId, defaultSampleSize]
        var hasMvex = false
        var anyEncrypted = false
        var hasCbc = false

        for (child in iterBoxes(bytes, moov.payload, moov.end)) {
            if (kindEq(child.kind, "mvex")) {
                hasMvex = true
                for (mc in iterBoxes(bytes, child.payload, child.end)) {
                    if (kindEq(mc.kind, "trex") && mc.end - mc.payload >= 20) {
                        trexDefaults += intArrayOf(u32(bytes, mc.payload + 4), u32(bytes, mc.payload + 16))
                    }
                }
            }
            if (kindEq(child.kind, "pssh")) pushFree(patches, moovFileOffset + child.start, child)
        }

        for (trak in iterBoxes(bytes, moov.payload, moov.end)) {
            if (!kindEq(trak.kind, "trak")) continue
            var trackId = 0
            var mdia: Box? = null
            var trakSenc: Box? = null
            var trakPiff: Box? = null
            for (tc in iterBoxes(bytes, trak.payload, trak.end)) {
                when {
                    kindEq(tc.kind, "tkhd") -> trackId = parseTkhdTrackId(bytes, tc)
                    kindEq(tc.kind, "mdia") -> mdia = tc
                    kindEq(tc.kind, "senc") -> trakSenc = tc
                    kindEq(tc.kind, "uuid") && tc.end - tc.payload >= 16 &&
                        bytes.copyOfRange(tc.payload, tc.payload + 16).contentEquals(PIFF_SENC) -> trakPiff = tc
                }
            }
            val mdiaBox = mdia ?: continue
            val minf = iterBoxes(bytes, mdiaBox.payload, mdiaBox.end).firstOrNull { kindEq(it.kind, "minf") } ?: continue
            val stbl = iterBoxes(bytes, minf.payload, minf.end).firstOrNull { kindEq(it.kind, "stbl") } ?: continue

            var stsd: Box? = null
            var stsz: Box? = null
            var stz2: Box? = null
            var stsc: Box? = null
            var stco: Box? = null
            var senc = trakSenc
            var piff = trakPiff
            var saiz: Box? = null
            var saio: Box? = null
            for (sc in iterBoxes(bytes, stbl.payload, stbl.end)) {
                when {
                    kindEq(sc.kind, "stsd") -> stsd = sc
                    kindEq(sc.kind, "stsz") -> stsz = sc
                    kindEq(sc.kind, "stz2") -> stz2 = sc
                    kindEq(sc.kind, "stsc") -> stsc = sc
                    kindEq(sc.kind, "stco") || kindEq(sc.kind, "co64") -> stco = sc
                    kindEq(sc.kind, "senc") -> senc = sc
                    kindEq(sc.kind, "uuid") && sc.end - sc.payload >= 16 &&
                        bytes.copyOfRange(sc.payload, sc.payload + 16).contentEquals(PIFF_SENC) -> piff = sc
                    kindEq(sc.kind, "saiz") -> saiz = sc
                    kindEq(sc.kind, "saio") -> saio = sc
                }
            }
            val stsdBox = stsd ?: continue
            if (stsdBox.end - stsdBox.payload < 8) continue
            val entryCount = u32(bytes, stsdBox.payload + 4)
            var matchedKey: ByteArray? = null
            var matchedScheme: Scheme? = null
            var cryptBlocks = 0
            var skipBlocks = 0
            var ivSize = 8
            var constantIv = ByteArray(16)
            var eoff = stsdBox.payload + 8
            repeat(entryCount) {
                val entry = readBox(bytes, eoff, stsdBox.end) ?: return@repeat
                eoff = entry.end
                if (!kindEq(entry.kind, "encv") && !kindEq(entry.kind, "enca")) return@repeat
                val childStart = sampleEntryChildOffset(bytes, entry) ?: return@repeat
                val sinf = iterBoxes(bytes, childStart, entry.end).firstOrNull { kindEq(it.kind, "sinf") } ?: return@repeat
                val info = parseSinf(bytes, sinf) ?: return@repeat
                if (!info.protected) return@repeat
                val scheme = Scheme.fromFourCc(info.schemeType) ?: error("unsupported MP4 encryption scheme")
                if (keySet.schemeFilter != null && keySet.schemeFilter != scheme) return@repeat
                val trackKey = keySet.resolve(info.kid) ?: return@repeat
                anyEncrypted = true
                if (scheme.isCbc) hasCbc = true
                patches += Patch.FourCc(moovFileOffset + entry.start + 4, info.origFormat.copyOf())
                pushFree(patches, moovFileOffset + sinf.start, sinf)
                matchedKey = trackKey
                matchedScheme = scheme
                cryptBlocks = info.cryptBlocks
                skipBlocks = info.skipBlocks
                ivSize = info.ivSize
                constantIv = info.constantIv
            }
            val key = matchedKey ?: continue
            val scheme = matchedScheme ?: continue
            val sampleSizes = when {
                stsz != null -> parseStsz(bytes, stsz)
                stz2 != null -> parseStz2(bytes, stz2)
                else -> emptyList()
            }
            if (sampleSizes.isEmpty()) {
                if (hasMvex) {
                    val defaultSampleSize = trexDefaults.firstOrNull { it[0] == trackId }?.get(1) ?: 0
                    fragTracks += FragTrack(
                        trackId = trackId,
                        defaultSampleSize = defaultSampleSize,
                        ivSize = ivSize,
                        constantIv = constantIv.copyOf(),
                        meta = TrackMeta(key, scheme, cryptBlocks, skipBlocks),
                    )
                }
                continue
            }
            if (tracks.size >= 255) error("MP4 CENC track count exceeds limit")
            val trackIdx = tracks.size
            tracks += TrackMeta(key, scheme, cryptBlocks, skipBlocks)

            val stscEntries = stsc?.let { parseStsc(bytes, it) }.orEmpty()
            val chunkOffsets = stco?.let { parseChunkOffsets(bytes, it) }.orEmpty()
            val sampleOffsets = computeSampleOffsets(sampleSizes, stscEntries, chunkOffsets)

            val sencBox = senc ?: piff
            if (sencBox != null) {
                pushFree(patches, moovFileOffset + sencBox.start, sencBox)
                val parsed = parseSenc(bytes, sencBox, ivSize, constantIv, sampleSizes.size, subsamples)
                    ?: error("MP4 senc parse failed")
                if (parsed.size != sampleSizes.size) error("MP4 senc sample count mismatch")
                for (i in sampleSizes.indices) {
                    samples += Sample(
                        offset = sampleOffsets[i],
                        length = sampleSizes[i],
                        iv = parsed[i].first,
                        subStart = parsed[i].second,
                        subCount = parsed[i].third,
                        trackIdx = trackIdx,
                    )
                }
            } else if (saiz != null && saio != null) {
                pushFree(patches, moovFileOffset + saiz.start, saiz)
                pushFree(patches, moovFileOffset + saio.start, saio)
                val parsed = parseSaizSaio(bytes, saiz, saio, moovFileOffset, ivSize, constantIv, sampleSizes.size, subsamples)
                    ?: error("MP4 saiz/saio parse failed")
                for (i in sampleSizes.indices) {
                    samples += Sample(
                        offset = sampleOffsets[i],
                        length = sampleSizes[i],
                        iv = parsed[i].first,
                        subStart = parsed[i].second,
                        subCount = parsed[i].third,
                        trackIdx = trackIdx,
                    )
                }
            } else if (ivSize == 0) {
                // constant IV, whole samples
                for (i in sampleSizes.indices) {
                    samples += Sample(sampleOffsets[i], sampleSizes[i], constantIv.copyOf(), 0, 0, trackIdx)
                }
            } else {
                error("MP4 encryption sample IVs missing")
            }
        }

        if (fragTracks.isNotEmpty() && samples.isEmpty()) {
            return ParsedMoov.Fragmented(patches, fragTracks)
        }
        if (!anyEncrypted) {
            return ParsedMoov.Indexed(Index(passthrough = true, hasCbc = false, emptyList(), emptyList(), emptyList(), emptyList()))
        }
        return ParsedMoov.Indexed(Index(false, hasCbc, tracks, patches, samples, subsamples))
    }


    private fun parseTkhdTrackId(bytes: ByteArray, tkhd: Box): Int {
        val p = tkhd.payload
        if (tkhd.end - p < 4) return 0
        val version = bytes[p].toInt() and 0xff
        return if (version == 1) {
            if (tkhd.end - p < 28) 0 else u32(bytes, p + 20)
        } else {
            if (tkhd.end - p < 16) 0 else u32(bytes, p + 12)
        }
    }

    private fun u24(bytes: ByteArray, o: Int): Int =
        ((bytes[o].toInt() and 0xff) shl 16) or ((bytes[o + 1].toInt() and 0xff) shl 8) or (bytes[o + 2].toInt() and 0xff)

    private fun u16be(bytes: ByteArray, o: Int): Int =
        ((bytes[o].toInt() and 0xff) shl 8) or (bytes[o + 1].toInt() and 0xff)

    /** Whole-file fMP4: walk moof/traf/trun + senc, then reuse progressive decryptWindow. */
    private fun decryptFragmentedInPlace(
        bytes: ByteArray,
        moovPatches: List<Patch>,
        fragTracks: List<FragTrack>,
    ): Boolean {
        val allPatches = ArrayList(moovPatches)
        val tracks = fragTracks.map { it.meta }
        var hasCbc = fragTracks.any { it.meta.scheme.isCbc }
        val samples = ArrayList<Sample>()
        val subsamples = ArrayList<Subsample>()
        var sawMoof = false

        for (top in iterBoxes(bytes, 0, bytes.size)) {
            if (!kindEq(top.kind, "moof")) continue
            sawMoof = true
            val moofOffset = top.start.toLong()
            for (traf in iterBoxes(bytes, top.payload, top.end)) {
                if (!kindEq(traf.kind, "traf")) continue
                var tfhd: Box? = null
                val truns = ArrayList<Box>()
                var senc: Box? = null
                var piff: Box? = null
                var saiz: Box? = null
                var saio: Box? = null
                for (tc in iterBoxes(bytes, traf.payload, traf.end)) {
                    when {
                        kindEq(tc.kind, "tfhd") -> tfhd = tc
                        kindEq(tc.kind, "trun") -> truns += tc
                        kindEq(tc.kind, "senc") -> senc = tc
                        kindEq(tc.kind, "uuid") && tc.end - tc.payload >= 16 &&
                            bytes.copyOfRange(tc.payload, tc.payload + 16).contentEquals(PIFF_SENC) -> piff = tc
                        kindEq(tc.kind, "saiz") -> saiz = tc
                        kindEq(tc.kind, "saio") -> saio = tc
                    }
                }
                val hd = tfhd ?: continue
                if (hd.end - hd.payload < 8) continue
                val tfFlags = u24(bytes, hd.payload + 1)
                val trackId = u32(bytes, hd.payload + 4)
                val trackIdx = fragTracks.indexOfFirst { it.trackId == trackId }
                if (trackIdx < 0) continue
                val tinfo = fragTracks[trackIdx]
                var tfoff = hd.payload + 8
                val baseDataOffset = if ((tfFlags and 0x000001) != 0) {
                    if (hd.end - tfoff < 8) continue
                    val v = u64(bytes, tfoff)
                    tfoff += 8
                    v
                } else {
                    moofOffset
                }
                if ((tfFlags and 0x000002) != 0) tfoff += 4
                if ((tfFlags and 0x000008) != 0) tfoff += 4
                val defaultSampleSize = if ((tfFlags and 0x000010) != 0) {
                    if (hd.end - tfoff < 4) tinfo.defaultSampleSize else u32(bytes, tfoff)
                } else {
                    tinfo.defaultSampleSize
                }

                val sencEntries: List<Triple<ByteArray, Int, Int>>? = when {
                    senc != null -> {
                        pushFree(allPatches, senc.start.toLong(), senc)
                        parseSencLoose(bytes, senc, tinfo.ivSize, tinfo.constantIv, subsamples)
                    }
                    piff != null -> {
                        pushFree(allPatches, piff.start.toLong(), piff)
                        parseSencLoose(bytes, piff, tinfo.ivSize, tinfo.constantIv, subsamples)
                    }
                    else -> null
                }
                saiz?.let { pushFree(allPatches, it.start.toLong(), it) }
                saio?.let { pushFree(allPatches, it.start.toLong(), it) }
                val allowConstantIv = sencEntries == null && tinfo.ivSize == 0 && tinfo.meta.scheme == Scheme.Cbcs
                if (sencEntries == null && !allowConstantIv) continue

                var sencIdx = 0
                var runningOffset = baseDataOffset
                for (trun in truns) {
                    if (trun.end - trun.payload < 8) continue
                    val trFlags = u24(bytes, trun.payload + 1)
                    val sampleCount = u32(bytes, trun.payload + 4)
                    var toff = trun.payload + 8
                    if ((trFlags and 0x000001) != 0) {
                        if (trun.end - toff < 4) continue
                        val rel = u32(bytes, toff).toInt() // signed via toInt for 32-bit
                        toff += 4
                        runningOffset = baseDataOffset + rel
                    }
                    if ((trFlags and 0x000004) != 0) toff += 4
                    val hasDur = (trFlags and 0x000100) != 0
                    val hasSz = (trFlags and 0x000200) != 0
                    val hasFlg = (trFlags and 0x000400) != 0
                    val hasCto = (trFlags and 0x000800) != 0
                    repeat(sampleCount) {
                        if (hasDur) toff += 4
                        val sz = if (hasSz) {
                            val v = u32(bytes, toff)
                            toff += 4
                            v
                        } else {
                            defaultSampleSize
                        }
                        if (hasFlg) toff += 4
                        if (hasCto) toff += 4
                        if (sencEntries != null) {
                            if (sencIdx < sencEntries.size) {
                                val e = sencEntries[sencIdx]
                                samples += Sample(
                                    offset = runningOffset,
                                    length = sz,
                                    iv = e.first,
                                    subStart = e.second,
                                    subCount = e.third,
                                    trackIdx = trackIdx,
                                )
                            }
                        } else if (allowConstantIv) {
                            samples += Sample(
                                offset = runningOffset,
                                length = sz,
                                iv = tinfo.constantIv.copyOf(),
                                subStart = 0,
                                subCount = 0,
                                trackIdx = trackIdx,
                            )
                        }
                        sencIdx++
                        runningOffset += sz.toLong()
                    }
                }
            }
        }

        if (!sawMoof && allPatches.isEmpty()) return false
        samples.sortBy { it.offset }
        val index = Index(false, hasCbc, tracks, allPatches, samples, subsamples)
        index.decryptWindow(0L, bytes)
        return true
    }

    /** senc/PIFF without requiring a known progressive sample count. */
    private fun parseSencLoose(
        bytes: ByteArray,
        senc: Box,
        ivSize: Int,
        constantIv: ByteArray,
        subsamplesOut: MutableList<Subsample>,
    ): List<Triple<ByteArray, Int, Int>>? {
        var p = senc.payload
        if (senc.end - p < 8) return null
        if (kindEq(senc.kind, "uuid")) {
            if (senc.end - p < 16) return null
            p += 16
            if (senc.end - p < 8) return null
        }
        val flags = u24(bytes, p + 1)
        val useSubsamples = (flags and 0x000002) != 0
        p += 4
        val count = u32(bytes, p)
        p += 4
        if (count > MAX_SAMPLES) return null
        val out = ArrayList<Triple<ByteArray, Int, Int>>(count)
        val effectiveIv = if (ivSize == 0) 0 else ivSize
        for (i in 0 until count) {
            val iv = ByteArray(16)
            if (effectiveIv == 0) {
                System.arraycopy(constantIv, 0, iv, 0, 16)
            } else {
                if (senc.end - p < effectiveIv) return null
                System.arraycopy(bytes, p, iv, 0, effectiveIv)
                p += effectiveIv
            }
            var subStart = 0
            var subCount = 0
            if (useSubsamples) {
                if (senc.end - p < 2) return null
                subCount = u16be(bytes, p)
                p += 2
                subStart = subsamplesOut.size
                if (subsamplesOut.size + subCount > MAX_SUBSAMPLES) return null
                if (senc.end - p < subCount * 6) return null
                repeat(subCount) {
                    val clear = u16be(bytes, p)
                    val enc = u32(bytes, p + 2)
                    p += 6
                    subsamplesOut += Subsample(clear, enc)
                }
            }
            out += Triple(iv, subStart, subCount)
        }
        return out
    }

    private data class SinfParsed(
        val origFormat: ByteArray,
        val schemeType: ByteArray,
        val protected: Boolean,
        val ivSize: Int,
        val cryptBlocks: Int,
        val skipBlocks: Int,
        val kid: ByteArray,
        val constantIv: ByteArray,
    )

    private fun parseSinf(bytes: ByteArray, sinf: Box): SinfParsed? {
        var orig: ByteArray? = null
        var scheme: ByteArray? = null
        var protected = false
        var ivSize = 0
        var cryptBlocks = 0
        var skipBlocks = 0
        var kid = ByteArray(16)
        var constantIv = ByteArray(16)
        for (child in iterBoxes(bytes, sinf.payload, sinf.end)) {
            when {
                kindEq(child.kind, "frma") && child.end - child.payload >= 4 ->
                    orig = bytes.copyOfRange(child.payload, child.payload + 4)
                kindEq(child.kind, "schm") && child.end - child.payload >= 8 ->
                    scheme = bytes.copyOfRange(child.payload + 4, child.payload + 8)
                kindEq(child.kind, "schi") -> {
                    for (tenc in iterBoxes(bytes, child.payload, child.end)) {
                        if (!kindEq(tenc.kind, "tenc")) continue
                        val p = tenc.payload
                        val plen = tenc.end - p
                        if (plen < 24) return null
                        val version = bytes[p].toInt() and 0xff
                        if (version >= 1) {
                            val packed = bytes[p + 5].toInt() and 0xff
                            cryptBlocks = (packed shr 4) and 0x0f
                            skipBlocks = packed and 0x0f
                        }
                        protected = bytes[p + 6].toInt() != 0
                        ivSize = bytes[p + 7].toInt() and 0xff
                        if (ivSize !in listOf(0, 8, 16)) return null
                        kid = bytes.copyOfRange(p + 8, p + 24)
                        if (protected && ivSize == 0) {
                            if (plen < 25) return null
                            val civLen = bytes[p + 24].toInt() and 0xff
                            if (civLen !in listOf(8, 16) || plen < 25 + civLen) return null
                            constantIv = ByteArray(16)
                            System.arraycopy(bytes, p + 25, constantIv, 0, civLen)
                        }
                    }
                }
            }
        }
        return SinfParsed(orig ?: return null, scheme ?: return null, protected, ivSize, cryptBlocks, skipBlocks, kid, constantIv)
    }

    private fun sampleEntryChildOffset(bytes: ByteArray, entry: Box): Int? {
        val payloadLen = entry.end - entry.payload
        return when {
            kindEq(entry.kind, "encv") -> if (payloadLen >= 78) entry.payload + 78 else null
            kindEq(entry.kind, "enca") -> {
                if (payloadLen < 28) return null
                val version = u16(bytes, entry.payload + 8)
                val extra = when (version) {
                    0 -> 28
                    1 -> 44
                    2 -> 64
                    else -> 28
                }
                if (payloadLen >= extra) entry.payload + extra else null
            }
            else -> null
        }
    }

    private fun parseStsz(bytes: ByteArray, stsz: Box): List<Int> {
        val p = stsz.payload
        if (stsz.end - p < 12) error("malformed stsz")
        val sampleSize = u32(bytes, p + 4)
        val count = u32(bytes, p + 8)
        if (count > MAX_SAMPLES) error("sample count too large")
        if (sampleSize != 0) return List(count) { sampleSize }
        if (stsz.end - p < 12 + count * 4) error("truncated stsz")
        return List(count) { u32(bytes, p + 12 + it * 4) }
    }

    private fun parseStz2(bytes: ByteArray, stz2: Box): List<Int> {
        val p = stz2.payload
        // FullBox + reserved(3) + field_size(1) + sample_count(4)
        if (stz2.end - p < 8) error("malformed stz2")
        val fieldSize = bytes[p + 3].toInt() and 0xff
        val count = u32(bytes, p + 4)
        if (count > MAX_SAMPLES) error("sample count too large")
        val out = ArrayList<Int>(count)
        var off = p + 8
        when (fieldSize) {
            4 -> {
                for (i in 0 until count) {
                    val b = bytes[off + i / 2].toInt() and 0xff
                    out += if (i % 2 == 0) b ushr 4 else b and 0x0f
                }
            }
            8 -> repeat(count) { out += bytes[off + it].toInt() and 0xff }
            16 -> repeat(count) { out += u16(bytes, off + it * 2) }
            else -> error("unsupported stz2 field size")
        }
        return out
    }

    private fun parseStsc(bytes: ByteArray, stsc: Box): List<IntArray> {
        val p = stsc.payload
        if (stsc.end - p < 8) return emptyList()
        val count = u32(bytes, p + 4)
        if (stsc.end - p < 8 + count * 12) error("truncated stsc")
        return List(count) { i ->
            val o = p + 8 + i * 12
            intArrayOf(u32(bytes, o), u32(bytes, o + 4), u32(bytes, o + 8))
        }
    }

    private fun parseChunkOffsets(bytes: ByteArray, stco: Box): List<Long> {
        val p = stco.payload
        if (stco.end - p < 8) return emptyList()
        val count = u32(bytes, p + 4)
        return if (kindEq(stco.kind, "co64")) {
            if (stco.end - p < 8 + count * 8) error("truncated co64")
            List(count) { u64(bytes, p + 8 + it * 8) }
        } else {
            if (stco.end - p < 8 + count * 4) error("truncated stco")
            List(count) { u32(bytes, p + 8 + it * 4).toLong() }
        }
    }

    private fun computeSampleOffsets(sizes: List<Int>, stsc: List<IntArray>, chunks: List<Long>): List<Long> {
        if (sizes.isEmpty()) return emptyList()
        if (chunks.isEmpty()) error("MP4 chunk offsets missing")
        val out = ArrayList<Long>(sizes.size)
        var sample = 0
        var chunkIdx = 0
        while (sample < sizes.size && chunkIdx < chunks.size) {
            val entry = stscEntryForChunk(stsc, chunkIdx + 1)
            val samplesPerChunk = entry?.get(1) ?: 1
            var offset = chunks[chunkIdx]
            repeat(samplesPerChunk) {
                if (sample >= sizes.size) return out
                out += offset
                offset += sizes[sample]
                sample++
            }
            chunkIdx++
        }
        if (out.size != sizes.size) error("MP4 sample offset table incomplete")
        return out
    }

    private fun stscEntryForChunk(stsc: List<IntArray>, chunkOneBased: Int): IntArray? {
        if (stsc.isEmpty()) return null
        var best = stsc[0]
        for (e in stsc) {
            if (e[0] <= chunkOneBased) best = e else break
        }
        return best
    }

    /** Each entry: Triple(iv, subStart, subCount) */
    private fun parseSenc(
        bytes: ByteArray,
        senc: Box,
        ivSize: Int,
        constantIv: ByteArray,
        sampleCount: Int,
        subsamplesOut: MutableList<Subsample>,
    ): List<Triple<ByteArray, Int, Int>>? {
        val p0 = senc.payload
        if (senc.end - p0 < 8) return null
        val version = bytes[p0].toInt() and 0xff
        val flags = (bytes[p0 + 1].toInt() and 0xff shl 16) or
            (bytes[p0 + 2].toInt() and 0xff shl 8) or
            (bytes[p0 + 3].toInt() and 0xff)
        // uuid/PIFF may include 16-byte UUID before FullBox — already skipped by payload_start for uuid boxes?
        // Our readBox for uuid sets payload after size+type; PIFF UUID is first 16 of payload.
        var p = p0
        if (kindEq(senc.kind, "uuid")) {
            if (senc.end - p < 16) return null
            p += 16
            if (senc.end - p < 8) return null
        }
        // For standard senc, payload starts at FullBox. For uuid we need version/flags after UUID.
        val useSubsamples = (flags and 0x000002) != 0
        // Re-read version/flags if uuid path shifted — actually for uuid, version/flags are AFTER uuid
        val ver: Int
        val fl: Int
        if (kindEq(senc.kind, "uuid")) {
            ver = bytes[p].toInt() and 0xff
            fl = (bytes[p + 1].toInt() and 0xff shl 16) or (bytes[p + 2].toInt() and 0xff shl 8) or (bytes[p + 3].toInt() and 0xff)
            p += 4
        } else {
            ver = version
            fl = flags
            p += 4
        }
        if (senc.end - p < 4) return null
        val count = u32(bytes, p)
        p += 4
        if (count != sampleCount) return null
        val out = ArrayList<Triple<ByteArray, Int, Int>>(count)
        val subsampleFlag = if (kindEq(senc.kind, "uuid")) (fl and 0x000002) != 0 else useSubsamples
        val effectiveIv = if (ivSize == 0) 0 else ivSize
        for (i in 0 until count) {
            val iv = ByteArray(16)
            if (effectiveIv == 0) {
                System.arraycopy(constantIv, 0, iv, 0, 16)
            } else {
                if (senc.end - p < effectiveIv) return null
                System.arraycopy(bytes, p, iv, 0, effectiveIv)
                p += effectiveIv
            }
            var subStart = 0
            var subCount = 0
            if (subsampleFlag) {
                if (senc.end - p < 2) return null
                val sc = u16(bytes, p)
                p += 2
                if (subsamplesOut.size + sc > MAX_SUBSAMPLES) error("too many subsamples")
                subStart = subsamplesOut.size
                subCount = sc
                if (senc.end - p < sc * 6) return null
                repeat(sc) {
                    val clear = u16(bytes, p)
                    val enc = u32(bytes, p + 2)
                    p += 6
                    subsamplesOut += Subsample(clear, enc)
                }
            }
            out += Triple(iv, subStart, subCount)
        }
        return out
    }

    private fun parseSaizSaio(
        bytes: ByteArray,
        saiz: Box,
        saio: Box,
        moovFileOffset: Long,
        ivSize: Int,
        constantIv: ByteArray,
        sampleCount: Int,
        subsamplesOut: MutableList<Subsample>,
    ): List<Triple<ByteArray, Int, Int>>? {
        // Minimal saiz/saio: default_sample_info_size + sample_count, then sizes; saio offsets into file
        val zp = saiz.payload
        if (saiz.end - zp < 9) return null
        val defaultSize = bytes[zp + 4].toInt() and 0xff
        val count = u32(bytes, zp + 5)
        if (count != sampleCount) return null
        val sizes = IntArray(count)
        var sp = zp + 9
        if (defaultSize == 0) {
            if (saiz.end - sp < count) return null
            for (i in 0 until count) sizes[i] = bytes[sp + i].toInt() and 0xff
        } else {
            Arrays.fill(sizes, defaultSize)
        }
        val ap = saio.payload
        if (saio.end - ap < 8) return null
        val version = bytes[ap].toInt() and 0xff
        val entryCount = u32(bytes, ap + 4)
        if (entryCount <= 0) return null
        val firstOffset = if (version == 0) {
            if (saio.end - ap < 12) return null
            u32(bytes, ap + 8).toLong()
        } else {
            if (saio.end - ap < 16) return null
            u64(bytes, ap + 8)
        }
        // Interpret aux info relative to file; for progressive, offsets are file absolute.
        var cursor = firstOffset.toInt()
        if (cursor < 0 || cursor >= bytes.size) return null
        val out = ArrayList<Triple<ByteArray, Int, Int>>(count)
        val effectiveIv = if (ivSize == 0) 0 else ivSize
        for (i in 0 until count) {
            val infoSize = sizes[i]
            if (cursor + infoSize > bytes.size) return null
            val iv = ByteArray(16)
            var local = cursor
            if (effectiveIv == 0) {
                System.arraycopy(constantIv, 0, iv, 0, 16)
            } else {
                if (infoSize < effectiveIv) return null
                System.arraycopy(bytes, local, iv, 0, effectiveIv)
                local += effectiveIv
            }
            var subStart = 0
            var subCount = 0
            val remain = cursor + infoSize - local
            if (remain >= 2) {
                val sc = u16(bytes, local)
                local += 2
                if (remain < 2 + sc * 6) return null
                if (subsamplesOut.size + sc > MAX_SUBSAMPLES) error("too many subsamples")
                subStart = subsamplesOut.size
                subCount = sc
                repeat(sc) {
                    val clear = u16(bytes, local)
                    val enc = u32(bytes, local + 2)
                    local += 6
                    subsamplesOut += Subsample(clear, enc)
                }
            }
            out += Triple(iv, subStart, subCount)
            cursor += infoSize
        }
        return out
    }

    private fun pushFree(patches: MutableList<Patch>, boxFileOffset: Long, hdr: Box) {
        patches += Patch.FourCc(boxFileOffset + 4, "free".toByteArray(Charsets.US_ASCII))
        val payloadOffset = boxFileOffset + (hdr.payload - hdr.start)
        val endOffset = boxFileOffset + (hdr.end - hdr.start)
        if (endOffset > payloadOffset) patches += Patch.Zero(payloadOffset, endOffset)
    }

    /** Find a top-level `moov` even if [bytes] begins in the middle of a previous box. */
    private fun findMoovBox(bytes: ByteArray): Box? {
        val aligned = iterBoxes(bytes, 0, bytes.size).firstOrNull { kindEq(it.kind, "moov") }
        if (aligned != null && aligned.end <= bytes.size && aligned.end > aligned.start) return aligned
        var i = 4
        while (i + 4 <= bytes.size) {
            if (bytes[i] == 'm'.code.toByte() && bytes[i + 1] == 'o'.code.toByte() &&
                bytes[i + 2] == 'o'.code.toByte() && bytes[i + 3] == 'v'.code.toByte()
            ) {
                val start = i - 4
                val box = readBox(bytes, start, bytes.size)
                if (box != null && kindEq(box.kind, "moov") && box.end <= bytes.size && box.payload < box.end &&
                    iterBoxes(bytes, box.payload, box.end).any { kindEq(it.kind, "mvhd") || kindEq(it.kind, "trak") }
                ) {
                    return box
                }
            }
            i++
        }
        return null
    }

    /** Claimed end of the first top-level mdat, even when the prefix cuts the payload. */
    private fun mdatEndIfKnown(prefix: ByteArray): Long? {
        var off = 0
        while (off + 8 <= prefix.size) {
            var size = u32(prefix, off).toLong() and 0xffffffffL
            val kind = prefix.copyOfRange(off + 4, off + 8)
            var header = 8
            if (size == 1L) {
                if (off + 16 > prefix.size) return null
                size = u64(prefix, off + 8)
                header = 16
            } else if (size == 0L) {
                return null
            }
            if (size < header) return null
            if (kindEq(kind, "mdat")) return off.toLong() + size
            if (off.toLong() + size > prefix.size) return null
            off += size.toInt()
        }
        return null
    }

    private fun iterBoxes(bytes: ByteArray, start: Int, end: Int): List<Box> {
        val out = ArrayList<Box>()
        var off = start
        while (off + 8 <= end) {
            val box = readBox(bytes, off, end) ?: break
            out += box
            if (box.end <= off) break
            off = box.end
        }
        return out
    }

    private fun readBox(bytes: ByteArray, start: Int, end: Int): Box? {
        if (start + 8 > end || start < 0) return null
        var size = u32(bytes, start).toLong()
        val kind = bytes.copyOfRange(start + 4, start + 8)
        var payload = start + 8
        if (size == 1L) {
            if (start + 16 > end) return null
            size = u64(bytes, start + 8)
            payload = start + 16
        } else if (size == 0L) {
            size = (end - start).toLong()
        }
        if (size < (payload - start) || start + size > end) {
            // Allow truncated last box header for inspect only when size claims beyond end
            if (size >= 8 && start + 8 <= end) {
                val claimedEnd = start + size.toInt().coerceAtLeast(0)
                return Box(start, payload, minOf(claimedEnd, end), kind)
            }
            return null
        }
        return Box(start, payload, start + size.toInt(), kind)
    }

    private fun kindEq(kind: ByteArray, name: String): Boolean =
        kind.size == 4 && kind[0] == name[0].code.toByte() && kind[1] == name[1].code.toByte() &&
            kind[2] == name[2].code.toByte() && kind[3] == name[3].code.toByte()

    private fun kindAt(bytes: ByteArray, start: Int): String {
        if (start + 8 > bytes.size) return ""
        return String(bytes, start + 4, 4, Charsets.US_ASCII)
    }

    private fun u16(b: ByteArray, o: Int): Int =
        ((b[o].toInt() and 0xff) shl 8) or (b[o + 1].toInt() and 0xff)

    private fun u32(b: ByteArray, o: Int): Int =
        ((b[o].toInt() and 0xff) shl 24) or ((b[o + 1].toInt() and 0xff) shl 16) or
            ((b[o + 2].toInt() and 0xff) shl 8) or (b[o + 3].toInt() and 0xff)

    private fun u64(b: ByteArray, o: Int): Long =
        ((u32(b, o).toLong() and 0xffffffffL) shl 32) or (u32(b, o + 4).toLong() and 0xffffffffL)

    internal fun aesCtrXor(key: ByteArray, iv: ByteArray, encByteStart: Long, data: ByteArray, offset: Int, length: Int) {
        if (length <= 0) return
        val cipher = Cipher.getInstance("AES/ECB/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"))
        val base = ((iv[8].toLong() and 0xff) shl 56) or ((iv[9].toLong() and 0xff) shl 48) or
            ((iv[10].toLong() and 0xff) shl 40) or ((iv[11].toLong() and 0xff) shl 32) or
            ((iv[12].toLong() and 0xff) shl 24) or ((iv[13].toLong() and 0xff) shl 16) or
            ((iv[14].toLong() and 0xff) shl 8) or (iv[15].toLong() and 0xff)
        var blockIdx = encByteStart / 16
        var byteInBlock = (encByteStart % 16).toInt()
        var pos = 0
        val block = ByteArray(16)
        while (pos < length) {
            val counter = base + blockIdx
            System.arraycopy(iv, 0, block, 0, 8)
            block[8] = (counter ushr 56).toByte()
            block[9] = (counter ushr 48).toByte()
            block[10] = (counter ushr 40).toByte()
            block[11] = (counter ushr 32).toByte()
            block[12] = (counter ushr 24).toByte()
            block[13] = (counter ushr 16).toByte()
            block[14] = (counter ushr 8).toByte()
            block[15] = counter.toByte()
            val ks = cipher.doFinal(block)
            val take = minOf(16 - byteInBlock, length - pos)
            for (i in 0 until take) {
                data[offset + pos + i] = (data[offset + pos + i].toInt() xor ks[byteInBlock + i].toInt()).toByte()
            }
            pos += take
            blockIdx++
            byteInBlock = 0
        }
    }

    private fun aesCensXor(
        key: ByteArray,
        iv: ByteArray,
        ctrBlockBase: Long,
        cryptBlocks: Int,
        skipBlocks: Int,
        rangeStart: Long,
        rangeLen: Long,
        winStart: Long,
        window: ByteArray,
    ): Long {
        val winEnd = winStart + window.size
        val rangeEnd = rangeStart + rangeLen
        val fullBlocks = rangeLen / 16
        val c = cryptBlocks.toLong()
        val s = skipBlocks.toLong()
        if (c == 0L || s == 0L) {
            val a = maxOf(rangeStart, winStart)
            val b = minOf(rangeEnd, winEnd)
            if (a < b) {
                aesCtrXor(key, iv, ctrBlockBase * 16 + (a - rangeStart), window, (a - winStart).toInt(), (b - a).toInt())
            }
            return (rangeLen + 15) / 16
        }
        val cycle = c + s
        val totalEnc = (fullBlocks / cycle) * c + minOf(fullBlocks % cycle, c)
        val encLimit = rangeStart + fullBlocks * 16
        val ovStart = maxOf(rangeStart, winStart)
        val ovEnd = minOf(encLimit, winEnd)
        if (ovStart >= ovEnd) return totalEnc
        val firstBlk = (ovStart - rangeStart) / 16
        val lastBlk = (ovEnd - 1 - rangeStart) / 16
        val cipher = Cipher.getInstance("AES/ECB/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"))
        val base = ((iv[8].toLong() and 0xff) shl 56) or ((iv[9].toLong() and 0xff) shl 48) or
            ((iv[10].toLong() and 0xff) shl 40) or ((iv[11].toLong() and 0xff) shl 32) or
            ((iv[12].toLong() and 0xff) shl 24) or ((iv[13].toLong() and 0xff) shl 16) or
            ((iv[14].toLong() and 0xff) shl 8) or (iv[15].toLong() and 0xff)
        val block = ByteArray(16)
        for (blk in firstBlk..lastBlk) {
            val posInCycle = blk % cycle
            if (posInCycle >= c) continue
            val ctrIdx = ctrBlockBase + (blk / cycle) * c + posInCycle
            val counter = base + ctrIdx
            System.arraycopy(iv, 0, block, 0, 8)
            for (i in 0 until 8) block[8 + i] = (counter ushr ((7 - i) * 8)).toByte()
            val ks = cipher.doFinal(block)
            val bStart = rangeStart + blk * 16
            val bEnd = bStart + 16
            val s0 = maxOf(bStart, ovStart)
            val s1 = minOf(bEnd, ovEnd)
            val inBlk = (s0 - bStart).toInt()
            val dst = (s0 - winStart).toInt()
            val len = (s1 - s0).toInt()
            for (i in 0 until len) {
                window[dst + i] = (window[dst + i].toInt() xor ks[inBlk + i].toInt()).toByte()
            }
        }
        return totalEnc
    }

    private fun aesCbcInPlace(key: ByteArray, chainIv: ByteArray, cryptBlocks: Int, skipBlocks: Int, data: ByteArray, offset: Int, length: Int) {
        val fullBlocks = length / 16
        if (fullBlocks == 0) return
        val usePattern = cryptBlocks > 0 && skipBlocks > 0
        val cycle = cryptBlocks + skipBlocks
        val cipher = Cipher.getInstance("AES/ECB/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"))
        val block = ByteArray(16)
        for (blk in 0 until fullBlocks) {
            if (usePattern && (blk % cycle) >= cryptBlocks) continue
            val off = offset + blk * 16
            System.arraycopy(data, off, block, 0, 16)
            val nextIv = block.copyOf()
            val plain = cipher.doFinal(block)
            for (i in 0 until 16) {
                data[off + i] = (plain[i].toInt() xor chainIv[i].toInt()).toByte()
            }
            System.arraycopy(nextIv, 0, chainIv, 0, 16)
        }
    }
}

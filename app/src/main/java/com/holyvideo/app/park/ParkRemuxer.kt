package com.holyvideo.app.park

import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.TimestampAdjuster
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.DefaultExtractorInput
import androidx.media3.extractor.DiscardingTrackOutput
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import androidx.media3.extractor.ts.ElementaryStreamReader
import androidx.media3.extractor.ts.H264Reader
import androidx.media3.extractor.ts.PesReader
import androidx.media3.extractor.ts.SeiReader
import androidx.media3.extractor.ts.TsExtractor
import androidx.media3.extractor.ts.TsPayloadReader
import androidx.media3.muxer.BufferInfo
import androidx.media3.muxer.Mp4Muxer
import androidx.media3.muxer.SeekableMuxerOutput
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer

/** Turns one MPEG-TS resource into an MP4 the website player can open. */
@UnstableApi
internal object ParkRemuxer {
    fun remux(input: File, output: File) {
        check(input.isFile && input.length() > 0) { "Missing TS input" }
        check(output.createNewFile()) { "Temporary output already exists" }
        val tracks = linkedMapOf<Int, Track>()
        extract(input, object : ExtractorOutput {
            override fun track(id: Int, type: Int): TrackOutput {
                if (type != C.TRACK_TYPE_AUDIO && type != C.TRACK_TYPE_VIDEO) return DiscardingTrackOutput()
                val track = tracks.getOrPut(id) { Track(type) }
                check(track.type == type)
                return SampleOutput(track) { _, _, _, _, _ -> }
            }

            override fun endTracks() = Unit
            override fun seekMap(seekMap: SeekMap) = Unit
        })
        check(tracks.values.count { it.type == C.TRACK_TYPE_VIDEO } == 1)
        check(tracks.values.all { it.format != null && it.samples > 0 })
        val base = tracks.values.minOf { it.earliest }
        SeekableMuxerOutput.of(output.path).use { muxerOutput ->
            Mp4Muxer.Builder(muxerOutput).setSampleCopyingEnabled(true).build().use { writer ->
                val destinations = tracks.mapValues { writer.addTrack(it.value.format!!) }
                val written = linkedMapOf<Int, Track>()
                extract(input, object : ExtractorOutput {
                    override fun track(id: Int, type: Int): TrackOutput {
                        if (type != C.TRACK_TYPE_AUDIO && type != C.TRACK_TYPE_VIDEO) return DiscardingTrackOutput()
                        val source = tracks.getValue(id)
                        val actual = written.getOrPut(id) { Track(type).also { it.format = source.format } }
                        val destination = destinations.getValue(id)
                        return SampleOutput(actual) { timeUs, flags, bytes, offset, size ->
                            writer.writeSampleData(
                                destination,
                                ByteBuffer.wrap(bytes, offset, size).slice(),
                                BufferInfo(Math.subtractExact(timeUs, base), size, flags and C.BUFFER_FLAG_KEY_FRAME),
                            )
                        }
                    }

                    override fun endTracks() = Unit
                    override fun seekMap(seekMap: SeekMap) = Unit
                })
            }
        }
        check(output.length() > 0) { "Empty MP4 output" }
    }

    private class Track(val type: Int) {
        var format: Format? = null
        var samples = 0L
        var earliest = Long.MAX_VALUE
        fun sample(time: Long) {
            check(format != null && time != C.TIME_UNSET)
            earliest = minOf(earliest, time)
            samples++
        }
    }

    private class SampleOutput(
        private val track: Track,
        private val consume: (Long, Int, ByteArray, Int, Int) -> Unit,
    ) : TrackOutput {
        private var buffer = ByteArray(256 * 1024)
        private var used = 0

        override fun format(format: Format) {
            val video = track.type == C.TRACK_TYPE_VIDEO && format.sampleMimeType == MimeTypes.VIDEO_H264
            val audio = track.type == C.TRACK_TYPE_AUDIO && format.sampleMimeType == MimeTypes.AUDIO_AAC
            check(video || audio) { "Unsupported TS codec" }
            track.format = format
        }

        override fun sampleData(data: ParsableByteArray, length: Int, sampleDataPart: Int) {
            check(sampleDataPart == TrackOutput.SAMPLE_DATA_PART_MAIN)
            reserve(length)
            data.readBytes(buffer, used, length)
            used += length
        }

        override fun sampleData(input: DataReader, length: Int, allowEndOfInput: Boolean, sampleDataPart: Int): Int {
            check(sampleDataPart == TrackOutput.SAMPLE_DATA_PART_MAIN)
            reserve(length)
            val read = input.read(buffer, used, length)
            if (read == -1) {
                if (allowEndOfInput) return -1
                throw EOFException()
            }
            used += read
            return read
        }

        override fun sampleMetadata(timeUs: Long, flags: Int, size: Int, offset: Int, cryptoData: TrackOutput.CryptoData?) {
            check(cryptoData == null)
            val start = used - offset - size
            if (track.type != C.TRACK_TYPE_VIDEO || picture(buffer, start, size)) {
                track.sample(timeUs)
                consume(timeUs, flags, buffer, start, size)
            }
            buffer.copyInto(buffer, 0, used - offset, used)
            used = offset
        }

        private fun reserve(length: Int) {
            if (used + length > buffer.size) buffer = buffer.copyOf(maxOf(buffer.size * 2, used + length))
        }

        private fun picture(bytes: ByteArray, offset: Int, size: Int): Boolean {
            val end = offset + size
            for (index in offset until end - 3) {
                if (bytes[index] == 0.toByte() && bytes[index + 1] == 0.toByte() && bytes[index + 2] == 1.toByte()) {
                    if ((bytes[index + 3].toInt() and 0x1f) in 1..5) return true
                }
            }
            return false
        }
    }

    private fun extract(input: File, output: ExtractorOutput) {
        val readers = mutableListOf<EndAwareReader>()
        val defaults = DefaultTsPayloadReaderFactory()
        val factory = object : TsPayloadReader.Factory by defaults {
            override fun createPayloadReader(streamType: Int, esInfo: TsPayloadReader.EsInfo): TsPayloadReader? {
                if (streamType != TsExtractor.TS_STREAM_TYPE_H264) return defaults.createPayloadReader(streamType, esInfo)
                val reader = EndAwareReader(H264Reader(SeiReader(emptyList(), MimeTypes.VIDEO_MP2T), false, true, MimeTypes.VIDEO_MP2T))
                readers += reader
                return PesReader(reader)
            }
        }
        val extractor = TsExtractor(TsExtractor.MODE_HLS, TimestampAdjuster(TimestampAdjuster.MODE_NO_OFFSET), factory)
        try {
            FileInputStream(input).use { stream ->
                val extractorInput = DefaultExtractorInput(
                    DataReader { bytes, offset, length -> stream.read(bytes, offset, length) },
                    0,
                    input.length(),
                )
                check(extractor.sniff(extractorInput)) { "Not a MPEG-TS stream" }
                extractorInput.resetPeekPosition()
                extractor.init(output)
                val position = PositionHolder()
                while (true) {
                    when (extractor.read(extractorInput, position)) {
                        Extractor.RESULT_END_OF_INPUT -> break
                        Extractor.RESULT_SEEK -> error("Unexpected seek in HLS TS")
                    }
                }
                readers.forEach { it.finishInput() }
            }
        } finally {
            extractor.release()
        }
    }

    private class EndAwareReader(private val delegate: ElementaryStreamReader) : ElementaryStreamReader by delegate {
        private var finished = false
        override fun consume(data: ParsableByteArray) {
            finished = false
            delegate.consume(data)
        }

        override fun packetFinished(isEndOfInput: Boolean) {
            if (isEndOfInput && finished) return
            delegate.packetFinished(isEndOfInput)
            if (isEndOfInput) finished = true
        }

        fun finishInput() {
            if (!finished) packetFinished(true)
        }
    }
}

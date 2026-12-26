package com.example.audio

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Pure on-device audio extractor for user-selected local video files (.mp4, .webm, .mkv, .mov, .3gp).
 * Uses Android's standard MediaExtractor + MediaMuxer for lossless fast remuxing (AAC -> .m4a),
 * and falls back to MediaCodec -> 16-bit PCM RIFF/WAVE (.wav) for non-MP4 audio codecs (Opus, Vorbis, etc.).
 * Zero network scraping, zero extra permissions, and zero external native binaries.
 */
object VideoAudioExtractor {

    private val VIDEO_EXTENSIONS = setOf("mp4", "m4v", "webm", "mkv", "mov", "3gp", "avi", "ts")
    private const val MAX_EXTRACTION_DURATION_US = 10L * 60L * 1_000_000L // 10 minutes safety cap

    enum class ExtractionMethod {
        FAST_REMUX_M4A,
        DECODE_WAV,
    }

    data class ExtractedAudio(
        val outputFile: File,
        val durationMs: Long,
        val sampleRate: Int,
        val channels: Int,
        val sourceMime: String,
        val method: ExtractionMethod,
    )

    fun isVideoSource(displayName: String, mimeType: String? = null): Boolean {
        if (mimeType != null && mimeType.lowercase().startsWith("video/")) return true
        val ext = displayName.substringAfterLast('.', "").lowercase()
        return ext in VIDEO_EXTENSIONS
    }

    fun extractToAudioFile(
        sourceVideoFile: File,
        outputDir: File,
        baseName: String,
    ): ExtractedAudio? {
        if (!sourceVideoFile.exists() || sourceVideoFile.length() == 0L) return null
        outputDir.mkdirs()
        val safeBase = baseName
            .substringBeforeLast('.')
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .ifBlank { "extracted_audio" }
        val stamp = System.currentTimeMillis()

        val probe = probeAudioTrack(sourceVideoFile) ?: return null
        // Fast lossless stream copy when the video contains AAC audio
        if (probe.mime.equals(MediaFormat.MIMETYPE_AUDIO_AAC, ignoreCase = true)) {
            val m4aOut = File(outputDir, "${safeBase}_${stamp}.m4a")
            val remuxed = runCatching { remuxAacToM4a(sourceVideoFile, m4aOut, probe) }.getOrNull()
            if (remuxed != null && m4aOut.exists() && m4aOut.length() > 1024L) {
                return remuxed
            }
            m4aOut.delete()
        }

        // Universal lossless fallback: decode audio stream to standard 16-bit PCM WAV
        val wavOut = File(outputDir, "${safeBase}_${stamp}.wav")
        val decoded = runCatching { decodeToWav(sourceVideoFile, wavOut, probe) }.getOrNull()
        if (decoded != null && wavOut.exists() && wavOut.length() > 44L) {
            return decoded
        }
        wavOut.delete()
        return null
    }

    private data class TrackProbe(
        val trackIndex: Int,
        val format: MediaFormat,
        val mime: String,
        val sampleRate: Int,
        val channels: Int,
        val durationUs: Long,
    )

    private fun probeAudioTrack(file: File): TrackProbe? {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(file.absolutePath)
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    val sr = if (fmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE) else 44100
                    val ch = if (fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 2) else 2
                    val dur = if (fmt.containsKey(MediaFormat.KEY_DURATION)) fmt.getLong(MediaFormat.KEY_DURATION) else 0L
                    return TrackProbe(i, fmt, mime, sr, ch, dur)
                }
            }
            null
        } catch (_: Exception) {
            null
        } finally {
            runCatching { extractor.release() }
        }
    }

    private fun remuxAacToM4a(source: File, output: File, probe: TrackProbe): ExtractedAudio? {
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        return try {
            extractor.setDataSource(source.absolutePath)
            extractor.selectTrack(probe.trackIndex)
            val maxInput = if (probe.format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                probe.format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE).coerceIn(64 * 1024, 2 * 1024 * 1024)
            } else {
                256 * 1024
            }

            muxer = MediaMuxer(output.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val outTrack = muxer.addTrack(probe.format)
            muxer.start()

            val buffer = ByteBuffer.allocate(maxInput)
            val info = MediaCodec.BufferInfo()
            var lastPtsUs = 0L
            var sampleCount = 0

            while (true) {
                buffer.clear()
                val read = extractor.readSampleData(buffer, 0)
                if (read < 0) break
                val sampleTimeUs = extractor.sampleTime
                if (sampleTimeUs > MAX_EXTRACTION_DURATION_US) break
                info.offset = 0
                info.size = read
                info.presentationTimeUs = sampleTimeUs.coerceAtLeast(lastPtsUs)
                lastPtsUs = info.presentationTimeUs
                info.flags = if ((extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                    MediaCodec.BUFFER_FLAG_KEY_FRAME
                } else {
                    0
                }
                muxer.writeSampleData(outTrack, buffer, info)
                sampleCount++
                extractor.advance()
            }

            if (sampleCount == 0) return null
            val durationMs = ((if (probe.durationUs > 0L) minOf(probe.durationUs, lastPtsUs.coerceAtLeast(probe.durationUs)) else lastPtsUs) / 1000L)
                .coerceAtLeast(0L)
            ExtractedAudio(
                outputFile = output,
                durationMs = durationMs,
                sampleRate = probe.sampleRate,
                channels = probe.channels,
                sourceMime = probe.mime,
                method = ExtractionMethod.FAST_REMUX_M4A,
            )
        } finally {
            runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun decodeToWav(source: File, output: File, probe: TrackProbe): ExtractedAudio? {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        var fos: FileOutputStream? = null
        return try {
            extractor.setDataSource(source.absolutePath)
            extractor.selectTrack(probe.trackIndex)
            codec = MediaCodec.createDecoderByType(probe.mime)
            codec.configure(probe.format, null, null, 0)
            codec.start()

            fos = FileOutputStream(output)
            // Reserve 44-byte RIFF/WAVE header, backfilled once exact byte count is known
            fos.write(ByteArray(44))

            var outSampleRate = probe.sampleRate
            var outChannels = probe.channels
            var dataBytesWritten = 0L
            val maxBytes = (probe.sampleRate.toLong() * probe.channels * 2L * 600L).coerceAtLeast(16_000_000L)

            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var scratch = ByteArray(16384)

            while (!outputDone && dataBytesWritten < maxBytes) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(5000)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            val read = extractor.readSampleData(inBuf, 0)
                            val sampleTimeUs = extractor.sampleTime
                            if (read < 0 || sampleTimeUs > MAX_EXTRACTION_DURATION_US) {
                                codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                codec.queueInputBuffer(inIdx, 0, read, sampleTimeUs, 0)
                                extractor.advance()
                            }
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(info, 5000)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val fmt = codec.outputFormat
                        if (fmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            outSampleRate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        }
                        if (fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            outChannels = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 2)
                        }
                    }
                    outIdx >= 0 -> {
                        if (info.size > 0) {
                            val outBuf = codec.getOutputBuffer(outIdx)
                            if (outBuf != null) {
                                outBuf.position(info.offset)
                                outBuf.limit(info.offset + info.size)
                                if (scratch.size < info.size) scratch = ByteArray(info.size)
                                outBuf.get(scratch, 0, info.size)
                                fos.write(scratch, 0, info.size)
                                dataBytesWritten += info.size
                            }
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                    }
                    outIdx == MediaCodec.INFO_TRY_AGAIN_LATER && inputDone -> break
                }
            }

            fos.flush()
            fos.close()
            fos = null

            if (dataBytesWritten == 0L) return null
            val header = buildWavHeader(dataBytesWritten, outSampleRate, outChannels, bitsPerSample = 16)
            RandomAccessFile(output, "rw").use { raf ->
                raf.seek(0L)
                raf.write(header)
            }

            val bytesPerSec = (outSampleRate * outChannels * 2).coerceAtLeast(1)
            val durationMs = (dataBytesWritten * 1000L) / bytesPerSec
            ExtractedAudio(
                outputFile = output,
                durationMs = durationMs,
                sampleRate = outSampleRate,
                channels = outChannels,
                sourceMime = probe.mime,
                method = ExtractionMethod.DECODE_WAV,
            )
        } finally {
            runCatching { fos?.close() }
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    /** Generates a standard little-endian 44-byte RIFF/WAVE header for PCM audio. */
    fun buildWavHeader(
        pcmDataBytes: Long,
        sampleRate: Int,
        channels: Int,
        bitsPerSample: Int = 16,
    ): ByteArray {
        val byteRate = sampleRate.toLong() * channels * (bitsPerSample / 8)
        val blockAlign = (channels * (bitsPerSample / 8)).toShort()
        val totalDataLen = pcmDataBytes + 36L
        val buf = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        buf.put("RIFF".toByteArray(Charsets.US_ASCII))
        buf.putInt(totalDataLen.toInt())
        buf.put("WAVE".toByteArray(Charsets.US_ASCII))
        buf.put("fmt ".toByteArray(Charsets.US_ASCII))
        buf.putInt(16) // PCM subchunk size
        buf.putShort(1) // PCM audio format
        buf.putShort(channels.toShort())
        buf.putInt(sampleRate)
        buf.putInt(byteRate.toInt())
        buf.putShort(blockAlign)
        buf.putShort(bitsPerSample.toShort())
        buf.put("data".toByteArray(Charsets.US_ASCII))
        buf.putInt(pcmDataBytes.toInt())
        return buf.array()
    }
}

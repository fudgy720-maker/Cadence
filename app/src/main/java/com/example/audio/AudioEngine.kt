package com.example.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTimestamp
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.PlaybackParams
import android.os.Build
import android.os.SystemClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin

/**
 * Low-latency native Android AudioEngine using AudioTrack with PERFORMANCE_MODE_LOW_LATENCY
 * and a monotonic elapsedRealtimeNanos clock bridged to AudioTimestamp so gameplay timing
 * is sub-millisecond smooth and decoupled from frame rendering.
 *
 * Also decodes local .mp3/.wav/.ogg/.m4a files into mono PCM floats via MediaExtractor+MediaCodec
 * for BOTH low-latency AudioTrack playback AND spectral AutoCharter onset detection.
 */
class AudioEngine {

    private var audioTrack: AudioTrack? = null
    private var hitsoundTrack: AudioTrack? = null
    private var currentPcm: FloatArray = FloatArray(0)
    private var currentShortPcm: ShortArray = ShortArray(0)
    private var sampleRate: Int = DemoTrackGenerator.SAMPLE_RATE
    private var loadedKey: String? = null

    private var playThread: Thread? = null
    @Volatile private var isStreaming = false
    @Volatile private var isPlaying = false
    @Volatile private var currentRate: Float = 1.0f
    @Volatile private var startOffsetMs: Double = 0.0
    @Volatile private var anchorNanoTime: Long = 0L
    @Volatile private var anchorSongMs: Double = 0.0
    @Volatile private var writeFramePos: Int = 0
    @Volatile private var pausedSongMs: Double = 0.0
    @Volatile private var previewLooping: Boolean = false
    @Volatile private var previewStartMs: Double = 0.0
    @Volatile private var previewEndMs: Double = 15000.0

    private val demoCache = HashMap<Int, FloatArray>()
    private val hitClickPcm: ShortArray = buildHitClickPcm()
    private val hitThreadLock = Any()

    data class DecodedAudio(
        val samples: FloatArray,
        val sampleRate: Int,
        val durationMs: Long,
    )

    val durationMs: Long
        get() = if (sampleRate > 0) (currentPcm.size.toLong() * 1000L) / sampleRate else 0L

    val playing: Boolean get() = isPlaying

    suspend fun loadDemoTrack(index: Int): FloatArray = withContext(Dispatchers.Default) {
        val key = "demo_$index"
        if (loadedKey == key && currentPcm.isNotEmpty()) {
            return@withContext currentPcm
        }
        val pcm = demoCache.getOrPut(index) {
            DemoTrackGenerator.synthesizeTrackPcm(index)
        }
        setLoadedAudio(key, pcm, DemoTrackGenerator.SAMPLE_RATE)
        pcm
    }

    suspend fun loadLocalAudio(path: String): DecodedAudio? = withContext(Dispatchers.IO) {
        val key = "file_$path"
        if (loadedKey == key && currentPcm.isNotEmpty()) {
            return@withContext DecodedAudio(currentPcm, sampleRate, durationMs)
        }
        val decoded = decodeFileToMonoPcm(File(path)) ?: return@withContext null
        setLoadedAudio(key, decoded.samples, decoded.sampleRate)
        decoded
    }

    fun getCurrentPcm(): FloatArray = currentPcm
    fun getSampleRate(): Int = sampleRate

    private fun setLoadedAudio(key: String, pcm: FloatArray, sr: Int) {
        stop()
        loadedKey = key
        currentPcm = pcm
        sampleRate = sr.coerceIn(8000, 96000)
        val shorts = ShortArray(pcm.size)
        for (i in pcm.indices) {
            shorts[i] = (pcm[i].coerceIn(-1f, 1f) * 32767f).toInt().toShort()
        }
        currentShortPcm = shorts
    }

    fun playFrom(songMs: Double, rate: Float = 1.0f, previewLoop: Boolean = false, previewLengthMs: Double = 14000.0) {
        stop()
        if (currentShortPcm.isEmpty()) return
        previewLooping = previewLoop
        previewStartMs = songMs.coerceAtLeast(0.0)
        previewEndMs = (previewStartMs + previewLengthMs).coerceAtMost(durationMs.toDouble())
        currentRate = rate.coerceIn(0.5f, 2.0f)
        startOffsetMs = songMs.coerceAtLeast(0.0)
        writeFramePos = ((startOffsetMs / 1000.0) * sampleRate).toInt().coerceIn(0, currentShortPcm.size)
        anchorSongMs = startOffsetMs
        anchorNanoTime = SystemClock.elapsedRealtimeNanos()
        isPlaying = true
        isStreaming = true

        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        ).coerceAtLeast(2048)

        val builder = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(minBuf * 2)
            .setTransferMode(AudioTrack.MODE_STREAM)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            builder.setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
        }

        val track = runCatching { builder.build() }.getOrNull() ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && kotlin.math.abs(currentRate - 1.0f) > 0.01f) {
            runCatching {
                track.playbackParams = PlaybackParams().setSpeed(currentRate).setPitch(1.0f)
            }
        }
        audioTrack = track
        runCatching { track.play() }

        playThread = Thread({
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO)
            val chunkSize = 1024
            val ts = AudioTimestamp()
            var tsSynced = false
            while (isStreaming) {
                if (!isPlaying) {
                    Thread.sleep(10)
                    continue
                }
                val pcm = currentShortPcm
                if (writeFramePos >= pcm.size) {
                    if (previewLooping) {
                        writeFramePos = ((previewStartMs / 1000.0) * sampleRate).toInt().coerceIn(0, pcm.size)
                        anchorSongMs = previewStartMs
                        anchorNanoTime = SystemClock.elapsedRealtimeNanos()
                    } else {
                        break
                    }
                }
                if (previewLooping && (writeFramePos * 1000.0 / sampleRate) >= previewEndMs) {
                    writeFramePos = ((previewStartMs / 1000.0) * sampleRate).toInt().coerceIn(0, pcm.size)
                    anchorSongMs = previewStartMs
                    anchorNanoTime = SystemClock.elapsedRealtimeNanos()
                }
                val remaining = pcm.size - writeFramePos
                val toWrite = min(chunkSize, remaining)
                if (toWrite <= 0) continue

                val written = runCatching { track.write(pcm, writeFramePos, toWrite) }.getOrDefault(-1)
                if (written <= 0) {
                    Thread.sleep(4)
                    continue
                }
                writeFramePos += written

                // Sync monotonic anchor against hardware AudioTimestamp for drift-free timing
                if (!tsSynced && runCatching { track.getTimestamp(ts) }.getOrDefault(false)) {
                    val nowNs = SystemClock.elapsedRealtimeNanos()
                    val latencyNs = (nowNs - ts.nanoTime).coerceIn(0L, 120_000_000L)
                    val hardwareSongMs = startOffsetMs + (ts.framePosition * 1000.0 / sampleRate) * 1.0
                    if (hardwareSongMs >= 0.0 && hardwareSongMs <= durationMs + 500.0) {
                        anchorSongMs = hardwareSongMs + (latencyNs / 1_000_000.0) * currentRate * 0.0
                        anchorNanoTime = ts.nanoTime
                        tsSynced = true
                    }
                }
            }
        }, "CadenceAudioStream").also { it.start() }
    }

    /** Sub-millisecond master song clock adjusted by user global offset (ms). */
    fun getCurrentTimeMs(userOffsetMs: Int): Double {
        val rawMs = if (isPlaying) {
            val elapsedMs = (SystemClock.elapsedRealtimeNanos() - anchorNanoTime) / 1_000_000.0
            anchorSongMs + elapsedMs * currentRate
        } else {
            pausedSongMs
        }
        return rawMs - userOffsetMs
    }

    fun pause() {
        if (!isPlaying) return
        pausedSongMs = anchorSongMs + ((SystemClock.elapsedRealtimeNanos() - anchorNanoTime) / 1_000_000.0) * currentRate
        isPlaying = false
        runCatching { audioTrack?.pause() }
    }

    fun resume() {
        if (isPlaying) return
        anchorSongMs = pausedSongMs
        anchorNanoTime = SystemClock.elapsedRealtimeNanos()
        isPlaying = true
        runCatching { audioTrack?.play() }
    }

    fun stop() {
        isStreaming = false
        isPlaying = false
        previewLooping = false
        val t = playThread
        playThread = null
        runCatching {
            audioTrack?.pause()
            audioTrack?.flush()
            audioTrack?.release()
        }
        audioTrack = null
        runCatching { t?.join(80) }
    }

    fun playHitsound(volume: Float) {
        val vol = volume.coerceIn(0f, 1f)
        if (vol <= 0.01f) return
        Thread {
            synchronized(hitThreadLock) {
                runCatching {
                    val tr = ensureHitsoundTrack() ?: return@runCatching
                    tr.setVolume(vol)
                    tr.reloadStaticData()
                    tr.play()
                }
            }
        }.start()
    }

    private fun ensureHitsoundTrack(): AudioTrack? {
        hitsoundTrack?.let { return it }
        val byteSize = hitClickPcm.size * 2
        val tr = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(DemoTrackGenerator.SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(byteSize)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()
        tr.write(hitClickPcm, 0, hitClickPcm.size)
        hitsoundTrack = tr
        return tr
    }

    fun release() {
        stop()
        runCatching { hitsoundTrack?.release() }
        hitsoundTrack = null
        demoCache.clear()
    }

    private fun buildHitClickPcm(): ShortArray {
        val sr = DemoTrackGenerator.SAMPLE_RATE
        val len = (0.032 * sr).toInt()
        val arr = ShortArray(len)
        for (i in 0 until len) {
            val t = i.toDouble() / sr
            val env = exp(-t * 145.0)
            val s = sin(2.0 * PI * 1480.0 * t) * 0.6 + sin(2.0 * PI * 680.0 * t) * 0.4
            arr[i] = (s * env * 22000.0).toInt().coerceIn(-32767, 32767).toShort()
        }
        return arr
    }

    private fun decodeFileToMonoPcm(file: File): DecodedAudio? {
        if (!file.exists()) return null
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(file.absolutePath)
            var audioTrackIdx = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    audioTrackIdx = i
                    format = f
                    break
                }
            }
            if (audioTrackIdx < 0 || format == null) return null
            extractor.selectTrack(audioTrackIdx)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: return null
            val sr = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            val channels = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                format.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
            } else 1
            val codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            val info = MediaCodec.BufferInfo()
            val outChunks = ArrayList<FloatArray>()
            var totalSamples = 0
            var inputDone = false
            var outputDone = false
            val maxSamples = sr * 60 * 6 // safety cap: 6 minutes

            while (!outputDone && totalSamples < maxSamples) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(5000)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx) ?: ByteBuffer.allocate(0)
                        val read = extractor.readSampleData(inBuf, 0)
                        if (read < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(inIdx, 0, read, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val outIdx = codec.dequeueOutputBuffer(info, 5000)
                if (outIdx >= 0) {
                    if (info.size > 0) {
                        val outBuf = codec.getOutputBuffer(outIdx)
                        if (outBuf != null) {
                            outBuf.position(info.offset)
                            outBuf.limit(info.offset + info.size)
                            outBuf.order(ByteOrder.LITTLE_ENDIAN)
                            val shortCount = info.size / 2
                            val frameCount = shortCount / channels
                            val chunk = FloatArray(frameCount)
                            for (f in 0 until frameCount) {
                                var sum = 0f
                                for (c in 0 until channels) {
                                    sum += outBuf.short / 32768f
                                }
                                chunk[f] = sum / channels
                            }
                            outChunks.add(chunk)
                            totalSamples += frameCount
                        }
                    }
                    codec.releaseOutputBuffer(outIdx, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        outputDone = true
                    }
                } else if (outIdx == MediaCodec.INFO_TRY_AGAIN_LATER && inputDone) {
                    break
                }
            }

            codec.stop()
            codec.release()

            if (totalSamples == 0) return null
            val merged = FloatArray(totalSamples)
            var pos = 0
            for (c in outChunks) {
                System.arraycopy(c, 0, merged, pos, c.size)
                pos += c.size
            }
            DecodedAudio(merged, sr, (totalSamples.toLong() * 1000L) / sr)
        } catch (_: Exception) {
            null
        } finally {
            runCatching { extractor.release() }
        }
    }
}

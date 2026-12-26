package com.example.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTimestamp
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.os.Build
import android.os.SystemClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin

/**
 * Low-latency, instant-loading AudioEngine:
 * - Local audio playback uses hardware-accelerated MediaPlayer (~40ms load, ~1MB RAM)
 *   with a smoothed monotonic elapsedRealtimeNanos() clock for jitter-free rhythm timing.
 * - Synth demo tracks use low-latency AudioTrack PCM streaming.
 * - Auto-charting uses decodeForAutoChart() with fast bulk ShortBuffer decoding ONLY when
 *   generating a new chart from an audio/video file.
 * - Guarantees pausedSongMs / anchorSongMs are always reset on stop() and playFrom()
 *   so stale timestamps from a previous level can never jump straight to Results.
 */
class AudioEngine {

    private var mediaPlayer: MediaPlayer? = null
    private var usingMediaPlayer: Boolean = false
    private var localFilePath: String? = null
    @Volatile private var mediaPlayerDurationMs: Long = 0L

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
        get() = when {
            usingMediaPlayer -> mediaPlayerDurationMs
            sampleRate > 0 -> (currentPcm.size.toLong() * 1000L) / sampleRate
            else -> 0L
        }

    val playing: Boolean get() = isPlaying

    suspend fun loadDemoTrack(index: Int): FloatArray = withContext(Dispatchers.Default) {
        val key = "demo_$index"
        if (loadedKey == key && !usingMediaPlayer && currentPcm.isNotEmpty()) {
            return@withContext currentPcm
        }
        val pcm = demoCache.getOrPut(index) {
            DemoTrackGenerator.synthesizeTrackPcm(index)
        }
        releaseMediaPlayer()
        usingMediaPlayer = false
        localFilePath = null
        setLoadedAudio(key, pcm, DemoTrackGenerator.SAMPLE_RATE)
        pcm
    }

    /**
     * Instantly prepares a local audio file for hardware-accelerated playback via MediaPlayer
     * (no full-file PCM decode or multi-second wait on Song Select or Gameplay entry).
     */
    suspend fun loadLocalAudio(path: String): Boolean = withContext(Dispatchers.IO) {
        val file = File(path)
        if (!file.exists() || file.length() == 0L) return@withContext false
        val key = "file_$path"
        if (loadedKey == key && usingMediaPlayer && mediaPlayer != null) {
            return@withContext true
        }
        stop()
        releaseMediaPlayer()
        val mp = MediaPlayer()
        val prepared = runCatching {
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            mp.setDataSource(file.absolutePath)
            mp.prepare()
            true
        }.getOrDefault(false)

        if (!prepared) {
            runCatching { mp.release() }
            return@withContext false
        }
        mediaPlayer = mp
        mediaPlayerDurationMs = mp.duration.toLong().coerceAtLeast(0L)
        localFilePath = path
        usingMediaPlayer = true
        loadedKey = key
        currentPcm = FloatArray(0)
        currentShortPcm = ShortArray(0)
        true
    }

    /** Fast bulk-buffer PCM decoder used strictly for spectral Auto-Charting. */
    suspend fun decodeForAutoChart(path: String): DecodedAudio? = withContext(Dispatchers.IO) {
        decodeFileToMonoPcm(File(path))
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
        val safeStart = songMs.coerceAtLeast(0.0)
        previewLooping = previewLoop
        previewStartMs = safeStart
        val dur = durationMs.toDouble()
        previewEndMs = if (dur > 0.0) (safeStart + previewLengthMs).coerceAtMost(dur) else safeStart + previewLengthMs
        currentRate = rate.coerceIn(0.5f, 2.0f)
        startOffsetMs = safeStart
        anchorSongMs = safeStart
        pausedSongMs = safeStart
        anchorNanoTime = SystemClock.elapsedRealtimeNanos()

        if (usingMediaPlayer) {
            val mp = mediaPlayer ?: return
            isPlaying = true
            isStreaming = true
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    mp.playbackParams = PlaybackParams().setSpeed(currentRate).setPitch(1.0f)
                }
                val seekTarget = safeStart.toInt().coerceIn(0, (mediaPlayerDurationMs - 200L).coerceAtLeast(0L).toInt())
                mp.seekTo(seekTarget)
                mp.start()
            }.onFailure {
                isPlaying = false
                isStreaming = false
                return
            }
            // Reset anchor right as hardware playback begins
            anchorSongMs = safeStart
            pausedSongMs = safeStart
            anchorNanoTime = SystemClock.elapsedRealtimeNanos()

            // Lightweight 100ms drift smoother + preview loop controller
            playThread = Thread({
                while (isStreaming) {
                    try {
                        Thread.sleep(100)
                    } catch (_: InterruptedException) {
                        break
                    }
                    if (!isPlaying) continue
                    val pos = runCatching { mp.currentPosition.toDouble() }.getOrElse { continue }
                    if (previewLooping && pos >= previewEndMs) {
                        runCatching { mp.seekTo(previewStartMs.toInt()) }
                        anchorSongMs = previewStartMs
                        anchorNanoTime = SystemClock.elapsedRealtimeNanos()
                        continue
                    }
                    val now = SystemClock.elapsedRealtimeNanos()
                    val predicted = anchorSongMs + ((now - anchorNanoTime) / 1_000_000.0) * currentRate
                    val drift = pos - predicted
                    if (abs(drift) > 55.0) {
                        anchorSongMs = pos
                        anchorNanoTime = now
                    } else {
                        anchorSongMs = predicted + drift * 0.25
                        anchorNanoTime = now
                    }
                }
            }, "CadenceClockSync").also { it.start() }
            return
        }

        if (currentShortPcm.isEmpty()) return
        writeFramePos = ((safeStart / 1000.0) * sampleRate).toInt().coerceIn(0, currentShortPcm.size)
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
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && abs(currentRate - 1.0f) > 0.01f) {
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
                    try {
                        Thread.sleep(10)
                    } catch (_: InterruptedException) {
                        break
                    }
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
                    try {
                        Thread.sleep(4)
                    } catch (_: InterruptedException) {
                        break
                    }
                    continue
                }
                writeFramePos += written

                if (!tsSynced && runCatching { track.getTimestamp(ts) }.getOrDefault(false)) {
                    val hardwareSongMs = startOffsetMs + (ts.framePosition * 1000.0 / sampleRate)
                    if (hardwareSongMs >= 0.0 && hardwareSongMs <= durationMs + 500.0) {
                        anchorSongMs = hardwareSongMs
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
        if (usingMediaPlayer) {
            runCatching { mediaPlayer?.pause() }
        } else {
            runCatching { audioTrack?.pause() }
        }
    }

    fun resume() {
        if (isPlaying) return
        anchorSongMs = pausedSongMs
        anchorNanoTime = SystemClock.elapsedRealtimeNanos()
        isPlaying = true
        if (usingMediaPlayer) {
            runCatching { mediaPlayer?.start() }
        } else {
            runCatching { audioTrack?.play() }
        }
    }

    fun stop() {
        isStreaming = false
        isPlaying = false
        previewLooping = false
        // Reset clock strictly to 0 so the next level can NEVER inherit a finished timestamp!
        pausedSongMs = 0.0
        anchorSongMs = 0.0
        startOffsetMs = 0.0

        val t = playThread
        playThread = null
        t?.interrupt()

        if (usingMediaPlayer) {
            runCatching {
                val mp = mediaPlayer
                if (mp != null && mp.isPlaying) mp.pause()
            }
        }
        runCatching {
            audioTrack?.pause()
            audioTrack?.flush()
            audioTrack?.release()
        }
        audioTrack = null
        runCatching { t?.join(80) }
    }

    private fun releaseMediaPlayer() {
        runCatching { mediaPlayer?.release() }
        mediaPlayer = null
        mediaPlayerDurationMs = 0L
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
        releaseMediaPlayer()
        runCatching { hitsoundTrack?.release() }
        hitsoundTrack = null
        demoCache.clear()
        loadedKey = null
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

    /** Fast bulk-buffer PCM decoder for AutoCharter onset detection. */
    private fun decodeFileToMonoPcm(file: File): DecodedAudio? {
        if (!file.exists()) return null
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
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
            var sr = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                format.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
            } else 1
            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            val info = MediaCodec.BufferInfo()
            val outChunks = ArrayList<FloatArray>()
            var shortScratch = ShortArray(8192)
            var totalSamples = 0
            var inputDone = false
            var outputDone = false
            val maxSamples = sr * 60 * 6 // safety cap: 6 minutes

            while (!outputDone && totalSamples < maxSamples) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(1500)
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
                val outIdx = codec.dequeueOutputBuffer(info, 1500)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outFmt = codec.outputFormat
                        if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            sr = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        }
                        if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            channels = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                        }
                    }
                    outIdx >= 0 -> {
                        if (info.size > 0) {
                            val outBuf = codec.getOutputBuffer(outIdx)
                            if (outBuf != null) {
                                outBuf.position(info.offset)
                                outBuf.limit(info.offset + info.size)
                                outBuf.order(ByteOrder.LITTLE_ENDIAN)
                                val shortCount = info.size / 2
                                if (shortScratch.size < shortCount) shortScratch = ShortArray(shortCount)
                                outBuf.asShortBuffer().get(shortScratch, 0, shortCount)
                                val frameCount = shortCount / channels
                                val chunk = FloatArray(frameCount)
                                val invChannels = 1f / (32768f * channels)
                                var idx = 0
                                for (f in 0 until frameCount) {
                                    var sum = 0
                                    for (c in 0 until channels) {
                                        sum += shortScratch[idx++]
                                    }
                                    chunk[f] = sum * invChannels
                                }
                                outChunks.add(chunk)
                                totalSamples += frameCount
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
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }
}

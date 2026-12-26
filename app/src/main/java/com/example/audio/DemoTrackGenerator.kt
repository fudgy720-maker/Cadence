package com.example.audio

import com.example.R
import com.example.model.AudioSourceType
import com.example.model.Beatmap
import com.example.model.Note
import com.example.model.TimingPoint
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.sin

/**
 * Generates 3 full-length, musical, stereo-rich synthesized demo tracks in PCM 16-bit
 * AND matching handcrafted VSRG charts (with SV shifts, chords, streams, and Long Notes)
 * so Cadence is immediately exhilarating on first launch with zero external downloads.
 */
object DemoTrackGenerator {

    const val SAMPLE_RATE = 44100

    data class DemoSpec(
        val index: Int,
        val id: String,
        val title: String,
        val artist: String,
        val version: String,
        val keyCount: Int,
        val bpm: Double,
        val od: Double,
        val bars: Int,
        val coverResId: Int,
        val previewMs: Long,
    )

    val specs: List<DemoSpec> = listOf(
        DemoSpec(
            index = 0,
            id = "demo_neon_drift_4k",
            title = "Neon Drift",
            artist = "Cadence Synth",
            version = "4K Spatial",
            keyCount = 4,
            bpm = 128.0,
            od = 7.2,
            bars = 28,
            coverResId = R.drawable.img_cover_midnight_1798296194738,
            previewMs = 15000L,
        ),
        DemoSpec(
            index = 1,
            id = "demo_glass_pulse_6k",
            title = "Glass Pulse",
            artist = "Kuro & Echo",
            version = "6K Aurora",
            keyCount = 6,
            bpm = 148.0,
            od = 7.8,
            bars = 32,
            coverResId = R.drawable.img_cover_sakura_1798296194768,
            previewMs = 13000L,
        ),
        DemoSpec(
            index = 2,
            id = "demo_prism_core_7k",
            title = "Prism Core",
            artist = "Solstice Unit",
            version = "7K Hyper",
            keyCount = 7,
            bpm = 165.0,
            od = 8.4,
            bars = 36,
            coverResId = R.drawable.img_cover_prism_1798296195379,
            previewMs = 11500L,
        ),
    )

    fun createDemoBeatmaps(): List<Beatmap> = specs.map { spec ->
        val beatMs = 60000.0 / spec.bpm
        val leadInMs = 2000.0
        val totalMs = (leadInMs + spec.bars * 4 * beatMs + 2400.0).toLong()
        val notes = buildDemoNotes(spec, beatMs, leadInMs)
        val timingPoints = buildTimingPoints(spec, beatMs, leadInMs)
        Beatmap(
            id = spec.id,
            title = spec.title,
            artist = spec.artist,
            creator = "Cadence Studio",
            version = spec.version,
            keyCount = spec.keyCount,
            overallDifficulty = spec.od,
            bpm = spec.bpm,
            durationMs = totalMs,
            notes = notes,
            timingPoints = timingPoints,
            audioSourceType = AudioSourceType.SYNTH_DEMO,
            coverResId = spec.coverResId,
            demoTrackIndex = spec.index,
            previewTimeMs = spec.previewMs,
            isCustomChart = false,
        )
    }

    /** Re-maps any demo chart seamlessly to a chosen key count (2K-8K) for instant practice. */
    fun remapChartToKeyCount(base: Beatmap, targetKeys: Int): Beatmap {
        val k = targetKeys.coerceIn(2, 8)
        if (k == base.keyCount) return base
        val lastLaneEnd = DoubleArray(k) { -9999.0 }
        val remapped = ArrayList<Note>(base.notes.size)
        var id = 0
        for (n in base.notes) {
            var col = floor(n.column.toDouble() / base.keyCount * k).toInt().coerceIn(0, k - 1)
            if (n.timeMs < lastLaneEnd[col] + 50.0) {
                val alt = (0 until k).firstOrNull { n.timeMs >= lastLaneEnd[it] + 50.0 }
                if (alt == null) continue else col = alt
            }
            remapped.add(n.copy(id = id++, column = col))
            lastLaneEnd[col] = n.endTimeMs
        }
        return base.copy(
            id = "${base.id}_${k}k",
            keyCount = k,
            version = "${k}K Adapted",
            notes = remapped,
        )
    }

    private fun buildTimingPoints(spec: DemoSpec, beatMs: Double, leadInMs: Double): List<TimingPoint> {
        val list = ArrayList<TimingPoint>()
        list.add(TimingPoint(leadInMs, beatMs, true, 4))
        // Add subtle tasteful SV swells during chorus / breakdown for authentic osu!mania feel
        if (spec.index == 1) {
            list.add(TimingPoint(leadInMs + 8 * 4 * beatMs, -100.0 / 0.85, false))
            list.add(TimingPoint(leadInMs + 12 * 4 * beatMs, -100.0 / 1.18, false))
            list.add(TimingPoint(leadInMs + 24 * 4 * beatMs, -100.0 / 1.0, false))
        } else if (spec.index == 2) {
            list.add(TimingPoint(leadInMs + 8 * 4 * beatMs, -100.0 / 1.15, false))
            list.add(TimingPoint(leadInMs + 16 * 4 * beatMs, -100.0 / 0.82, false))
            list.add(TimingPoint(leadInMs + 20 * 4 * beatMs, -100.0 / 1.24, false))
            list.add(TimingPoint(leadInMs + 28 * 4 * beatMs, -100.0 / 1.0, false))
        }
        return list
    }

    private fun buildDemoNotes(spec: DemoSpec, beatMs: Double, leadInMs: Double): List<Note> {
        val notes = ArrayList<Note>()
        var id = 0
        val k = spec.keyCount
        val half = beatMs / 2.0
        val quarter = beatMs / 4.0

        val wave4 = intArrayOf(0, 1, 2, 3, 2, 1, 0, 2, 3, 1, 2, 0, 1, 3, 2, 1)
        val wave6 = intArrayOf(0, 2, 4, 5, 3, 1, 2, 4, 3, 5, 1, 0, 2, 3, 4, 5)
        val wave7 = intArrayOf(0, 1, 2, 3, 4, 5, 6, 5, 4, 3, 2, 1, 0, 3, 6, 3)

        fun patternCol(step: Int): Int = when (k) {
            4 -> wave4[step % wave4.size]
            6 -> wave6[step % wave6.size]
            else -> wave7[step % wave7.size]
        }

        for (bar in 0 until spec.bars) {
            val barTime = leadInMs + bar * 4.0 * beatMs
            val section = when {
                bar < 4 -> 0 // intro
                bar < 12 -> 1 // verse / groove
                bar < 16 -> 2 // pre-chorus / LN break
                bar < 24 -> 3 // drop / stream
                bar < 28 -> 2 // bridge
                else -> 3 // climax
            }

            when (section) {
                0 -> { // Smooth introductory LNs + gentle taps
                    val c = bar % k
                    notes.add(Note(id++, c, barTime, barTime + beatMs * 1.5))
                    notes.add(Note(id++, (c + k / 2) % k, barTime + beatMs * 2.0, barTime + beatMs * 3.0))
                }
                1 -> { // Crisp melodic 8th-note groove
                    for (sub in 0 until 8) {
                        val t = barTime + sub * half
                        val c = patternCol(bar * 8 + sub)
                        if (sub % 2 == 0) {
                            notes.add(Note(id++, c, t, t))
                            if (sub == 0) {
                                val chord = (k - 1 - c)
                                if (chord != c) notes.add(Note(id++, chord, t, t))
                            }
                        } else if (sub == 3 || sub == 7 || spec.index >= 1) {
                            notes.add(Note(id++, c, t, t))
                        }
                    }
                }
                2 -> { // Expressive Long Note chords + flowing counter-melody
                    val c1 = bar % k
                    val c2 = (k - 1 - c1)
                    notes.add(Note(id++, c1, barTime, barTime + beatMs * 1.75))
                    if (c2 != c1) {
                        notes.add(Note(id++, c2, barTime + beatMs * 0.5, barTime + beatMs * 1.75))
                    }
                    notes.add(Note(id++, (c1 + 1) % k, barTime + beatMs * 2.0, barTime + beatMs * 2.0))
                    notes.add(Note(id++, (c1 + 2) % k, barTime + beatMs * 2.5, barTime + beatMs * 3.5))
                    if (spec.index >= 1) {
                        notes.add(Note(id++, (c1 + 3) % k, barTime + beatMs * 3.0, barTime + beatMs * 3.0))
                    }
                }
                3 -> { // High-energy drop with chords, staircases, and short bursts
                    val subCount = if (spec.index == 2 && bar % 2 == 1) 16 else 8
                    val stepLen = if (subCount == 16) quarter else half
                    for (sub in 0 until subCount) {
                        val t = barTime + sub * stepLen
                        val c = patternCol(bar * 7 + sub)
                        notes.add(Note(id++, c, t, t))
                        val wantChord = (subCount == 8 && (sub == 0 || sub == 4)) ||
                            (spec.index >= 1 && subCount == 8 && sub == 6)
                        if (wantChord) {
                            val partner = (c + 2) % k
                            if (partner != c) notes.add(Note(id++, partner, t, t))
                            if (spec.index == 2 && sub == 0) {
                                val partner2 = (c + 4) % k
                                if (partner2 != c && partner2 != partner) notes.add(Note(id++, partner2, t, t))
                            }
                        }
                    }
                }
            }
        }
        return notes.sortedWith(compareBy({ it.timeMs }, { it.column }))
    }

    /** Synthesizes the full PCM float track for a demo index (stereo interleaved or mono). */
    fun synthesizeTrackPcm(specIndex: Int): FloatArray {
        val spec = specs.getOrElse(specIndex) { specs[0] }
        val beatSec = 60.0 / spec.bpm
        val leadInSec = 2.0
        val totalSec = leadInSec + spec.bars * 4.0 * beatSec + 2.4
        val totalSamples = (totalSec * SAMPLE_RATE).toInt()
        val out = FloatArray(totalSamples)

        // Musical minor/major 7th chord progressions per track (MIDI note numbers)
        val prog = when (spec.index) {
            0 -> arrayOf(
                intArrayOf(57, 60, 64, 67), // Am7
                intArrayOf(53, 57, 60, 64), // Fmaj7
                intArrayOf(60, 64, 67, 71), // Cmaj7
                intArrayOf(55, 59, 62, 67), // G6
            )
            1 -> arrayOf(
                intArrayOf(54, 57, 61, 64), // F#m7
                intArrayOf(50, 54, 57, 61), // Dmaj7
                intArrayOf(57, 61, 64, 68), // Amaj7
                intArrayOf(52, 56, 59, 64), // Eadd9
            )
            else -> arrayOf(
                intArrayOf(52, 55, 59, 62), // Em7
                intArrayOf(48, 52, 55, 59), // Cmaj7
                intArrayOf(50, 54, 57, 62), // D
                intArrayOf(59, 62, 66, 69), // Bm7
            )
        }

        // Pseudo-random deterministic noise for hi-hats & snares
        var noiseSeed = 1337 + spec.index * 991
        fun nextNoise(): Double {
            noiseSeed = noiseSeed * 1103515245 + 12345
            return ((noiseSeed shr 16) and 0x7FFF) / 16384.0 - 1.0
        }

        for (bar in 0 until spec.bars) {
            val chord = prog[bar % prog.size]
            val barStart = leadInSec + bar * 4.0 * beatSec
            val drop = bar >= 16 && bar < 24 || bar >= 28
            val breakdown = (bar >= 12 && bar < 16) || (bar >= 24 && bar < 28)

            // Pad chord wash across the bar
            val padStart = (barStart * SAMPLE_RATE).toInt()
            val padLen = (4.0 * beatSec * SAMPLE_RATE).toInt()
            val padAmp = if (breakdown) 0.14 else 0.085
            for (note in chord) {
                val freq = midiToFreq(note)
                val w = 2.0 * PI * freq / SAMPLE_RATE
                var i = 0
                while (i < padLen && padStart + i < totalSamples) {
                    val t = i.toDouble() / padLen
                    val env = sin(PI * t)
                    out[padStart + i] += ((sin(w * i) * 0.7 + sin(w * 2.0 * i) * 0.18) * env * padAmp).toFloat()
                    i++
                }
            }

            // Kick on every beat (unless breakdown)
            for (beat in 0 until 4) {
                val tBeat = barStart + beat * beatSec
                if (!breakdown) addKick(out, tBeat, if (drop) 0.48f else 0.36f)
                // Snare on 2 & 4
                if (!breakdown && bar >= 4 && (beat == 1 || beat == 3)) {
                    addSnare(out, tBeat, if (drop) 0.28f else 0.18f, ::nextNoise)
                }
            }

            // Crisp off-beat hi-hats
            if (bar >= 4 && !breakdown) {
                for (eighth in 0 until 8) {
                    val tHat = barStart + eighth * beatSec * 0.5
                    val accent = if (eighth % 2 == 1) 0.14f else 0.07f
                    addHat(out, tHat, accent, ::nextNoise)
                }
            }

            // Sub bass pulse
            val bassFreq = midiToFreq(chord[0] - 12)
            for (sub in 0 until 8) {
                val tSub = barStart + sub * beatSec * 0.5
                addBass(out, tSub, bassFreq, beatSec * 0.45, if (drop) 0.28f else 0.19f)
            }

            // Shimmering synth arpeggio / lead
            if (bar >= 2) {
                val arpSteps = if (drop && spec.index == 2) 16 else 8
                val stepDur = 4.0 * beatSec / arpSteps
                for (s in 0 until arpSteps) {
                    val tNote = barStart + s * stepDur
                    val oct = if (s % 4 == 3) 24 else 12
                    val noteMidi = chord[(s + bar) % chord.size] + oct
                    addPluck(out, tNote, midiToFreq(noteMidi), stepDur * 0.9, if (drop) 0.19f else 0.13f)
                }
            }
        }

        // Soft limiter / normalization so track sounds clean and punchy with zero clipping
        var peak = 0.001f
        for (v in out) {
            val a = kotlin.math.abs(v)
            if (a > peak) peak = a
        }
        val gain = (0.86f / peak).coerceAtMost(1.3f)
        for (i in out.indices) {
            out[i] = (out[i] * gain).coerceIn(-0.98f, 0.98f)
        }
        return out
    }

    private fun midiToFreq(midi: Int): Double = 440.0 * 2.0.pow((midi - 69) / 12.0)

    private fun addKick(buf: FloatArray, startSec: Double, amp: Float) {
        val start = (startSec * SAMPLE_RATE).toInt()
        val len = (0.18 * SAMPLE_RATE).toInt()
        var phase = 0.0
        for (i in 0 until len) {
            val idx = start + i
            if (idx >= buf.size) break
            val t = i.toDouble() / SAMPLE_RATE
            val freq = 48.0 + 135.0 * exp(-t * 36.0)
            phase += 2.0 * PI * freq / SAMPLE_RATE
            val env = exp(-t * 16.0)
            buf[idx] += (sin(phase) * env * amp).toFloat()
        }
    }

    private fun addSnare(buf: FloatArray, startSec: Double, amp: Float, noise: () -> Double) {
        val start = (startSec * SAMPLE_RATE).toInt()
        val len = (0.14 * SAMPLE_RATE).toInt()
        for (i in 0 until len) {
            val idx = start + i
            if (idx >= buf.size) break
            val t = i.toDouble() / SAMPLE_RATE
            val body = sin(2.0 * PI * 185.0 * t) * exp(-t * 28.0) * 0.45
            val snap = noise() * exp(-t * 22.0) * 0.7
            buf[idx] += ((body + snap) * amp).toFloat()
        }
    }

    private fun addHat(buf: FloatArray, startSec: Double, amp: Float, noise: () -> Double) {
        val start = (startSec * SAMPLE_RATE).toInt()
        val len = (0.045 * SAMPLE_RATE).toInt()
        var prev = 0.0
        for (i in 0 until len) {
            val idx = start + i
            if (idx >= buf.size) break
            val t = i.toDouble() / SAMPLE_RATE
            val n = noise()
            val hp = n - prev
            prev = n
            buf[idx] += (hp * exp(-t * 78.0) * amp).toFloat()
        }
    }

    private fun addBass(buf: FloatArray, startSec: Double, freq: Double, durSec: Double, amp: Float) {
        val start = (startSec * SAMPLE_RATE).toInt()
        val len = (durSec * SAMPLE_RATE).toInt()
        val w = 2.0 * PI * freq / SAMPLE_RATE
        for (i in 0 until len) {
            val idx = start + i
            if (idx >= buf.size) break
            val t = i.toDouble() / SAMPLE_RATE
            val env = (1.0 - exp(-t * 140.0)) * exp(-t * 5.2)
            val wave = sin(w * i) * 0.75 + sin(w * 2.0 * i) * 0.22
            buf[idx] += (wave * env * amp).toFloat()
        }
    }

    private fun addPluck(buf: FloatArray, startSec: Double, freq: Double, durSec: Double, amp: Float) {
        val start = (startSec * SAMPLE_RATE).toInt()
        val len = (durSec * SAMPLE_RATE).toInt()
        val w = 2.0 * PI * freq / SAMPLE_RATE
        for (i in 0 until len) {
            val idx = start + i
            if (idx >= buf.size) break
            val t = i.toDouble() / SAMPLE_RATE
            val env = (1.0 - exp(-t * 260.0)) * exp(-t * 9.0)
            val tone = sin(w * i) * 0.65 + sin(w * 2.0 * i) * 0.25 + sin(w * 3.0 * i) * 0.08
            buf[idx] += (tone * env * amp).toFloat()
        }
    }
}

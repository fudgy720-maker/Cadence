package com.example.autochart

import com.example.model.AudioSourceType
import com.example.model.AutoChartDifficulty
import com.example.model.Beatmap
import com.example.model.Note
import com.example.model.TimingPoint
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong
import kotlin.math.sqrt

/**
 * Signal-processing auto-chart generator operating on mono PCM float samples.
 * 1. Computes multi-band energy flux (low/kick, mid/body, high/hats).
 * 2. Estimates global BPM via onset autocorrelation.
 * 3. Adaptive peak-picking with beat-grid snapping.
 * 4. Ergonomic column assignment respecting key mode (2K-8K), min spacing,
 *    max chord limits, jack avoidance, and tasteful Long Notes.
 */
object AutoCharter {

    /** Re-maps any beatmap seamlessly to a chosen key count (2K-8K) for instant practice. */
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

    data class Onset(
        val timeMs: Double,
        val strength: Double,
        val band: Int, // 0=low, 1=mid, 2=high
    )

    fun generateFromPcm(
        samples: FloatArray,
        sampleRate: Int,
        title: String,
        artist: String,
        audioPath: String,
        keyCount: Int,
        difficulty: AutoChartDifficulty,
    ): Beatmap {
        val clampedKeys = keyCount.coerceIn(2, 8)
        val durationMs = ((samples.size.toDouble() / sampleRate.coerceAtLeast(1)) * 1000.0).roundToLong()

        val hopSize = (sampleRate * 0.010).toInt().coerceAtLeast(128) // 10ms hop
        val numFrames = (samples.size / hopSize).coerceAtLeast(1)

        // First-order IIR split into low (<~220Hz), mid, and high (>~2200Hz) energy envelopes
        val lowEnergy = DoubleArray(numFrames)
        val midEnergy = DoubleArray(numFrames)
        val highEnergy = DoubleArray(numFrames)
        val totalFlux = DoubleArray(numFrames)

        var lpState = 0.0
        var prevLow = 0.0
        var prevMid = 0.0
        var prevHigh = 0.0
        val lpAlpha = (2.0 * Math.PI * 220.0 / sampleRate).coerceIn(0.01, 0.45)

        var hpPrevX = 0.0
        var hpState = 0.0
        val hpAlpha = (1.0 / (1.0 + 2.0 * Math.PI * 2100.0 / sampleRate)).coerceIn(0.1, 0.95)

        for (frame in 0 until numFrames) {
            val start = frame * hopSize
            val end = min(samples.size, start + hopSize)
            var sumL = 0.0
            var sumM = 0.0
            var sumH = 0.0
            for (i in start until end) {
                val x = samples[i].toDouble()
                lpState += lpAlpha * (x - lpState)
                hpState = hpAlpha * (hpState + x - hpPrevX)
                hpPrevX = x
                val mid = x - lpState - hpState
                sumL += lpState * lpState
                sumM += mid * mid
                sumH += hpState * hpState
            }
            val inv = 1.0 / max(1, end - start)
            val l = sqrt(sumL * inv)
            val m = sqrt(sumM * inv)
            val h = sqrt(sumH * inv)
            lowEnergy[frame] = l
            midEnergy[frame] = m
            highEnergy[frame] = h

            val fL = max(0.0, l - prevLow) * 1.4
            val fM = max(0.0, m - prevMid) * 1.15
            val fH = max(0.0, h - prevHigh) * 0.9
            totalFlux[frame] = fL + fM + fH
            prevLow = l
            prevMid = m
            prevHigh = h
        }

        val hopMs = hopSize * 1000.0 / sampleRate
        val bpm = estimateBpm(totalFlux, hopMs)
        val beatMs = 60000.0 / bpm
        val gridMs = beatMs / 4.0 // 16th-note grid snap

        // Adaptive threshold onset detection
        val windowRadius = 18 // ±180ms moving baseline
        val onsets = ArrayList<Onset>()
        var lastOnsetMs = -9999.0
        val minSpacing = difficulty.minSpacingMs

        val maxFlux = totalFlux.maxOrNull()?.coerceAtLeast(1e-6) ?: 1.0
        val sensitivity = when (difficulty) {
            AutoChartDifficulty.EASY -> 1.85
            AutoChartDifficulty.NORMAL -> 1.45
            AutoChartDifficulty.HARD -> 1.18
            AutoChartDifficulty.INSANE -> 1.02
        }

        for (i in 2 until numFrames - 2) {
            val cur = totalFlux[i]
            if (cur < maxFlux * 0.06) continue
            // Local peak check
            if (cur < totalFlux[i - 1] || cur < totalFlux[i + 1]) continue

            val lo = max(0, i - windowRadius)
            val hi = min(numFrames - 1, i + windowRadius)
            var sum = 0.0
            for (j in lo..hi) sum += totalFlux[j]
            val mean = sum / (hi - lo + 1)
            val threshold = mean * sensitivity + maxFlux * 0.035
            if (cur < threshold) continue

            val rawMs = i * hopMs
            val snappedMs = (rawMs / gridMs).roundToLong() * gridMs
            val tMs = if (abs(snappedMs - rawMs) <= gridMs * 0.36) snappedMs else rawMs
            if (tMs < 900.0 || tMs > durationMs - 600.0) continue
            if (tMs - lastOnsetMs < minSpacing) continue

            val band = when {
                lowEnergy[i] >= midEnergy[i] && lowEnergy[i] >= highEnergy[i] -> 0
                midEnergy[i] >= highEnergy[i] -> 1
                else -> 2
            }
            onsets.add(Onset(tMs, (cur / maxFlux).coerceIn(0.0, 1.0), band))
            lastOnsetMs = tMs
        }

        val notes = buildErgonomicNotes(onsets, clampedKeys, difficulty, beatMs, lowEnergy, hopMs)

        val id = "auto_${title.hashCode().toUInt()}_${clampedKeys}k_${difficulty.name.lowercase()}"
        return Beatmap(
            id = id,
            title = title,
            artist = artist,
            creator = "Auto-Charter",
            version = "${clampedKeys}K ${difficulty.label}",
            keyCount = clampedKeys,
            overallDifficulty = difficulty.od,
            bpm = bpm,
            durationMs = durationMs,
            notes = notes,
            timingPoints = listOf(TimingPoint(0.0, beatMs, true)),
            audioSourceType = AudioSourceType.LOCAL_FILE,
            audioPath = audioPath,
            previewTimeMs = (durationMs * 0.22).toLong().coerceIn(5000L, 45000L),
            isCustomChart = true,
        )
    }

    /**
     * Generates a full-song, musically structured chart across the EXACT song duration
     * (Intro → Verse → Pre-Chorus → Chorus/Drop → Bridge → Final Chorus → Outro)
     * aligned to the given BPM and first-beat startOffsetMs.
     * Used for YouTube-only streams where raw PCM extraction is blocked by YouTube's player.
     */
    fun generateProceduralChart(
        id: String,
        title: String,
        artist: String,
        bpm: Double,
        durationMs: Long,
        keyCount: Int,
        difficulty: AutoChartDifficulty,
        sourceType: AudioSourceType,
        youtubeVideoId: String? = null,
        startOffsetMs: Double = 1500.0,
    ): Beatmap {
        val clampedKeys = keyCount.coerceIn(2, 8)
        val clampedBpm = bpm.coerceIn(60.0, 240.0)
        val clampedDuration = durationMs.coerceAtLeast(12_000L)
        val beatMs = 60000.0 / clampedBpm
        val barMs = beatMs * 4.0
        val startMs = startOffsetMs.coerceIn(0.0, 30_000.0)
        val endLimitMs = (clampedDuration - 1200.0).coerceAtLeast(startMs + barMs)
        val totalBars = max(1, ((endLimitMs - startMs) / barMs).toInt())

        val rng = java.util.Random(id.hashCode().toLong())
        val notes = ArrayList<Note>()
        val lastLaneEnd = DoubleArray(clampedKeys) { -9999.0 }
        var noteId = 0
        var prevCol = rng.nextInt(clampedKeys)
        var direction = if (rng.nextBoolean()) 1 else -1

        fun addNoteIfFree(col: Int, t: Double, endT: Double = t): Boolean {
            if (col !in 0 until clampedKeys || t > endLimitMs) return false
            if (t - lastLaneEnd[col] < difficulty.minSpacingMs * 0.85) return false
            notes.add(Note(noteId++, col, t, endT.coerceAtMost(endLimitMs)))
            lastLaneEnd[col] = endT + 25.0
            return true
        }

        fun nextFlowCol(isAccent: Boolean): Int {
            return if (isAccent && rng.nextDouble() < 0.45) {
                (clampedKeys - 1 - prevCol).coerceIn(0, clampedKeys - 1)
            } else {
                var c = prevCol + direction
                if (c < 0 || c >= clampedKeys) {
                    direction = -direction
                    c = (prevCol + direction).coerceIn(0, clampedKeys - 1)
                }
                c
            }
        }

        for (bar in 0 until totalBars) {
            val barT = startMs + bar * barMs
            val frac = bar.toDouble() / totalBars.coerceAtLeast(1)
            // Real musical song structure across full length
            val section = when {
                frac < 0.10 -> 0 // Intro (spacious LNs / downbeats)
                frac < 0.28 -> 1 // Verse (steady melodic groove)
                frac < 0.36 -> 2 // Pre-Chorus (building tension + LNs)
                frac < 0.56 -> 3 // Chorus / Drop (energetic chords & streams)
                frac < 0.66 -> 2 // Bridge (expressive sustained LNs)
                frac < 0.90 -> 3 // Final Climax Chorus
                else -> 0        // Outro wind-down
            }

            when (section) {
                0 -> { // Intro / Outro — warm downbeat taps & gentle holds
                    val c = nextFlowCol(true)
                    prevCol = c
                    val hold = if (difficulty.lnChance > 0) beatMs * 1.5 else 0.0
                    addNoteIfFree(c, barT, if (hold > 0) barT + hold else barT)
                    if (difficulty != AutoChartDifficulty.EASY) {
                        val c2 = (c + max(1, clampedKeys / 2)) % clampedKeys
                        addNoteIfFree(c2, barT + beatMs * 2.0, barT + beatMs * 2.0)
                    }
                }
                1 -> { // Verse — rhythmic 8th/quarter groove matching kick-snare backbeat
                    val subCount = if (difficulty == AutoChartDifficulty.EASY) 4 else 8
                    val step = barMs / subCount
                    for (s in 0 until subCount) {
                        val t = barT + s * step
                        val isBeat = (subCount == 4) || (s % 2 == 0)
                        val isSnare = (subCount == 4 && (s == 1 || s == 3)) || (subCount == 8 && (s == 2 || s == 6))
                        val play = isBeat || (difficulty.densityFactor >= 0.72 && (s == 3 || s == 7 || (difficulty == AutoChartDifficulty.INSANE && s % 2 == 1)))
                        if (play) {
                            val c = nextFlowCol(isSnare)
                            prevCol = c
                            addNoteIfFree(c, t, t)
                            if (isSnare && difficulty.maxChordSize >= 2 && rng.nextDouble() < 0.42) {
                                addNoteIfFree(clampedKeys - 1 - c, t, t)
                            }
                        }
                    }
                }
                2 -> { // Pre-Chorus / Bridge — expressive overlapping Long Notes
                    val c1 = nextFlowCol(true)
                    prevCol = c1
                    addNoteIfFree(c1, barT, barT + beatMs * 1.75)
                    val c2 = (c1 + max(1, clampedKeys / 2)) % clampedKeys
                    addNoteIfFree(c2, barT + beatMs * 0.5, barT + beatMs * 1.75)
                    if (difficulty != AutoChartDifficulty.EASY) {
                        val c3 = nextFlowCol(false)
                        prevCol = c3
                        addNoteIfFree(c3, barT + beatMs * 2.0, barT + beatMs * 2.0)
                        addNoteIfFree((c3 + 1) % clampedKeys, barT + beatMs * 2.5, barT + beatMs * 3.5)
                    }
                    if (difficulty == AutoChartDifficulty.INSANE) {
                        addNoteIfFree((c1 + 2) % clampedKeys, barT + beatMs * 3.0, barT + beatMs * 3.0)
                    }
                }
                3 -> { // Chorus / Drop — full flowing staircases, chords & accent bursts
                    val subCount = when (difficulty) {
                        AutoChartDifficulty.EASY -> 4
                        AutoChartDifficulty.NORMAL -> 8
                        AutoChartDifficulty.HARD -> if (bar % 2 == 1) 12 else 8
                        AutoChartDifficulty.INSANE -> if (bar % 2 == 1) 16 else 8
                    }
                    val step = barMs / subCount
                    for (s in 0 until subCount) {
                        val t = barT + s * step
                        val isStrong = (s == 0 || s == subCount / 2)
                        val c = nextFlowCol(isStrong)
                        prevCol = c
                        val makeLn = isStrong && subCount <= 8 && rng.nextDouble() < difficulty.lnChance * 0.6
                        val endT = if (makeLn) t + beatMs * 0.75 else t
                        addNoteIfFree(c, t, endT)

                        if (isStrong && !makeLn && difficulty.maxChordSize >= 2) {
                            val p1 = (c + max(1, clampedKeys / 2)) % clampedKeys
                            addNoteIfFree(p1, t, t)
                            if (difficulty.maxChordSize >= 3 && s == 0 && clampedKeys >= 4) {
                                val p2 = (c + 1) % clampedKeys
                                addNoteIfFree(p2, t, t)
                            }
                        }
                    }
                }
            }
        }

        return Beatmap(
            id = id,
            title = title,
            artist = artist,
            creator = "Cadence YT Auto",
            version = "${clampedKeys}K ${difficulty.label}",
            keyCount = clampedKeys,
            overallDifficulty = difficulty.od,
            bpm = clampedBpm,
            durationMs = clampedDuration,
            notes = notes.sortedWith(compareBy({ it.timeMs }, { it.column })),
            timingPoints = listOf(TimingPoint(startMs, beatMs, true)),
            audioSourceType = sourceType,
            youtubeVideoId = youtubeVideoId,
            previewTimeMs = (clampedDuration * 0.25).toLong().coerceIn(5000L, 45000L),
            isCustomChart = true,
        )
    }

    private fun estimateBpm(flux: DoubleArray, hopMs: Double): Double {
        val minLag = (60000.0 / 185.0 / hopMs).toInt().coerceAtLeast(10)
        val maxLag = (60000.0 / 78.0 / hopMs).toInt().coerceAtMost(flux.size / 2)
        if (maxLag <= minLag) return 124.0
        var bestLag = (60000.0 / 124.0 / hopMs).toInt()
        var bestScore = -1.0
        val step = 1
        val limit = min(flux.size, 9000) // analyze first ~90s for speed
        for (lag in minLag..maxLag step step) {
            var corr = 0.0
            var i = 0
            while (i + lag < limit) {
                corr += flux[i] * flux[i + lag]
                i += 2
            }
            if (corr > bestScore) {
                bestScore = corr
                bestLag = lag
            }
        }
        val rawBpm = 60000.0 / (bestLag * hopMs)
        return rawBpm.coerceIn(80.0, 190.0)
    }

    private fun buildErgonomicNotes(
        onsets: List<Onset>,
        keyCount: Int,
        diff: AutoChartDifficulty,
        beatMs: Double,
        lowEnergy: DoubleArray,
        hopMs: Double,
    ): List<Note> {
        val notes = ArrayList<Note>()
        val lastLaneEndMs = DoubleArray(keyCount) { -9999.0 }
        var prevCol = -1
        var direction = 1
        var noteId = 0

        for ((idx, onset) in onsets.withIndex()) {
            // Pick ergonomic lane avoiding jacks and held LNs
            val available = (0 until keyCount).filter { onset.timeMs - lastLaneEndMs[it] >= diff.minSpacingMs * 0.92 }
            if (available.isEmpty()) continue

            val preferredCol = when {
                onset.band == 0 && prevCol >= 0 -> {
                    // Flowing wave motion on bass/kicks
                    var next = prevCol + direction
                    if (next >= keyCount || next < 0) {
                        direction = -direction
                        next = (prevCol + direction).coerceIn(0, keyCount - 1)
                    }
                    next
                }
                onset.band == 2 -> keyCount - 1 - (idx % max(1, (keyCount + 1) / 2))
                else -> (idx * 3 + onset.band) % keyCount
            }

            val col = available.minByOrNull { c ->
                val jackPenalty = if (c == prevCol) 3.2 else 0.0
                abs(c - preferredCol) + jackPenalty
            } ?: continue

            // Decide if Long Note based on sustained energy gap before next onset
            val nextTime = onsets.getOrNull(idx + 1)?.timeMs ?: (onset.timeMs + beatMs * 2)
            val gap = nextTime - onset.timeMs
            val frame = (onset.timeMs / hopMs).toInt().coerceIn(0, lowEnergy.lastIndex)
            val sustainLen = when {
                gap >= beatMs * 1.4 && (idx % 5 == 0) && diff.lnChance >= 0.10 -> beatMs * 0.85
                gap >= beatMs * 0.95 && onset.strength > 0.45 && (idx % 7 == 0) && diff.lnChance >= 0.16 -> beatMs * 0.55
                else -> 0.0
            }
            val endTime = if (sustainLen > 120.0 && lowEnergy[frame] > 0.0) onset.timeMs + sustainLen else onset.timeMs

            notes.add(Note(noteId++, col, onset.timeMs, endTime))
            lastLaneEndMs[col] = endTime + 40.0
            prevCol = col

            // Add chords on high-strength peaks up to maxChordSize
            if (diff.maxChordSize >= 2 && onset.strength > 0.52 && endTime == onset.timeMs) {
                val chordTargets = if (diff.maxChordSize >= 3 && onset.strength > 0.78) 2 else 1
                var added = 0
                val mirrorCol = keyCount - 1 - col
                val candidates = listOf(mirrorCol) + available.shuffled(java.util.Random(idx * 31L))
                for (c2 in candidates) {
                    if (added >= chordTargets) break
                    if (c2 == col || onset.timeMs - lastLaneEndMs[c2] < diff.minSpacingMs * 0.95) continue
                    notes.add(Note(noteId++, c2, onset.timeMs, onset.timeMs))
                    lastLaneEndMs[c2] = onset.timeMs + 40.0
                    added++
                }
            }
        }
        return notes.sortedWith(compareBy({ it.timeMs }, { it.column }))
    }
}

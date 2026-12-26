package com.example.engine

import com.example.model.Beatmap
import com.example.model.GameMod
import com.example.model.GameResult
import com.example.model.GameSettings
import com.example.model.Grade
import com.example.model.HitErrorEntry
import com.example.model.HitWindows
import com.example.model.JudgmentCounts
import com.example.model.JudgmentType
import com.example.model.Note
import java.util.ArrayDeque
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

enum class NoteState {
    PENDING,
    HOLDING,
    COMPLETED,
    MISSED,
}

class RuntimeNote(
    val note: Note,
    val displayColumn: Int,
    var state: NoteState = NoteState.PENDING,
    var headJudgment: JudgmentType? = null,
    var holdMissTicks: Int = 0,
)

data class HitBurst(
    val column: Int,
    val color: androidx.compose.ui.graphics.Color,
    val spawnedAtMs: Double,
)

data class JudgmentFeedback(
    val judgment: JudgmentType,
    val deltaMs: Double?,
    val spawnedAtMs: Double,
    val seq: Int,
)

data class HudSnapshot(
    val score: Int = 0,
    val accuracy: Double = 100.0,
    val combo: Int = 0,
    val maxCombo: Int = 0,
    val health: Float = 1.0f,
    val counts: JudgmentCounts = JudgmentCounts(),
    val lastJudgment: JudgmentFeedback? = null,
    val rollingOffsetMs: Double = 0.0,
    val progress: Float = 0f,
    val failed: Boolean = false,
    val finished: Boolean = false,
    val recordedCount: Int = 0,
)

/**
 * Pure, decoupled VSRG gameplay engine.
 * - Strictly decoupled from rendering frame rate.
 * - Implements osu!mania OD-scaled hit windows + Strict/Standard/Lenient presets.
 * - Strict per-lane FIFO queue ensures one tap only hits the earliest unjudged note.
 * - Full Long Note (LN) head + tail judgment with early-release detection.
 * - Supports Mirror, Random, No-Fail, Double Time, Half Time, Autoplay.
 * - Supports Live Recording mode with optional beat-subdivision snapping.
 */
class GameEngine(
    val beatmap: Beatmap,
    val settings: GameSettings,
    val recordingMode: Boolean = false,
    val snapDivisor: Int = 4,
    val onHitsound: () -> Unit = {},
    val onHaptic: () -> Unit = {},
) {
    val keyCount: Int = beatmap.keyCount
    val rate: Float = settings.playbackRate
    val hitWindows: HitWindows = HitWindows.forChart(
        od = beatmap.overallDifficulty,
        preset = settings.judgmentPreset,
        rate = rate.toDouble(),
    )

    val isMirror: Boolean = GameMod.MIRROR in settings.activeMods
    val isRandom: Boolean = GameMod.RANDOM in settings.activeMods
    val isNoFail: Boolean = GameMod.NO_FAIL in settings.activeMods
    val isAutoplay: Boolean = GameMod.AUTOPLAY in settings.activeMods && !recordingMode

    private val columnMap: IntArray = buildColumnMap()

    val runtimeNotes: List<RuntimeNote> = if (recordingMode) {
        emptyList()
    } else {
        beatmap.notes.sortedWith(compareBy({ it.timeMs }, { it.column })).map { n ->
            RuntimeNote(
                note = n,
                displayColumn = columnMap[n.column.coerceIn(0, keyCount - 1)],
            )
        }
    }

    // Strict per-lane queues of pending notes (indices into runtimeNotes)
    private val laneQueues: Array<ArrayDeque<RuntimeNote>> = Array(keyCount) { ArrayDeque() }
    private val heldLongNotes: Array<RuntimeNote?> = arrayOfNulls(keyCount)
    val lanePressed: BooleanArray = BooleanArray(keyCount)

    // Recording buffers
    private val recordedNotes: ArrayList<Note> = ArrayList()
    private val recordingPressStartMs: DoubleArray = DoubleArray(keyCount) { -1.0 }
    private var nextRecordedId = 0

    // Scoring & telemetry
    private var totalJudgmentsTarget: Int = runtimeNotes.sumOf { if (it.note.isLongNote) 2 else 1 }.coerceAtLeast(1)
    private var weightedAccSum: Double = 0.0
    private var weightedScoreSum: Double = 0.0
    private var judgmentsDone: Int = 0
    private var counts: JudgmentCounts = JudgmentCounts()
    private var combo: Int = 0
    private var maxCombo: Int = 0
    private var health: Float = 1.0f
    private var failed: Boolean = false
    private var finished: Boolean = false

    val hitErrors: ArrayList<HitErrorEntry> = ArrayList()
    val recentBursts: ArrayList<HitBurst> = ArrayList()
    private var lastJudgment: JudgmentFeedback? = null
    private var judgmentSeq: Int = 0
    private var currentSongMs: Double = -2000.0
    private var visualNowMs: Double = 0.0

    init {
        for (rn in runtimeNotes) {
            laneQueues[rn.displayColumn].addLast(rn)
        }
    }

    private fun buildColumnMap(): IntArray {
        val base = IntArray(keyCount) { it }
        if (isRandom) {
            val rng = java.util.Random(System.nanoTime())
            for (i in keyCount - 1 downTo 1) {
                val j = rng.nextInt(i + 1)
                val tmp = base[i]
                base[i] = base[j]
                base[j] = tmp
            }
        }
        if (isMirror) {
            base.reverse()
        }
        return base
    }

    fun getVisualNowMs(): Double = visualNowMs

    fun update(songTimeMs: Double, visualClockMs: Double): HudSnapshot {
        currentSongMs = songTimeMs
        visualNowMs = visualClockMs

        if (recordingMode) {
            val progress = (songTimeMs / beatmap.durationMs.coerceAtLeast(1L)).toFloat().coerceIn(0f, 1f)
            if (songTimeMs >= beatmap.durationMs) finished = true
            return HudSnapshot(
                progress = progress,
                finished = finished,
                recordedCount = recordedNotes.size,
            )
        }

        if (failed && !isNoFail) {
            return buildSnapshot(songTimeMs)
        }

        // Autoplay bot hits at exact 0ms offset and releases LNs on exact tail
        if (isAutoplay) {
            for (col in 0 until keyCount) {
                val held = heldLongNotes[col]
                if (held != null && songTimeMs >= held.note.endTimeMs) {
                    applyJudgment(held, JudgmentType.MAX, 0.0, col, isRelease = true)
                    heldLongNotes[col] = null
                    lanePressed[col] = false
                }
                val q = laneQueues[col]
                while (q.isNotEmpty()) {
                    val front = q.peekFirst() ?: break
                    if (songTimeMs >= front.note.timeMs) {
                        q.pollFirst()
                        applyJudgment(front, JudgmentType.MAX, 0.0, col, isRelease = false)
                        if (front.note.isLongNote) {
                            front.state = NoteState.HOLDING
                            heldLongNotes[col] = front
                            lanePressed[col] = true
                        } else {
                            front.state = NoteState.COMPLETED
                            lanePressed[col] = true
                        }
                    } else break
                }
                // Release autoplay visual key flash shortly after rice hit
                if (heldLongNotes[col] == null && lanePressed[col]) {
                    val lastHit = hitErrors.lastOrNull { it.column == col }
                    if (lastHit == null || songTimeMs - lastHit.noteTimeMs > 65.0) {
                        lanePressed[col] = false
                    }
                }
            }
        } else {
            // Check missed unhit notes & over-held LN tails
            for (col in 0 until keyCount) {
                val held = heldLongNotes[col]
                if (held != null) {
                    val tailLate = songTimeMs - held.note.endTimeMs
                    if (tailLate > hitWindows.missMs * hitWindows.releaseFactor) {
                        // Released too late or held past tail window -> award MEH/MISS gracefully
                        held.state = NoteState.COMPLETED
                        heldLongNotes[col] = null
                        applyJudgment(held, JudgmentType.MEH, tailLate, col, isRelease = true)
                    }
                }

                val q = laneQueues[col]
                while (q.isNotEmpty()) {
                    val front = q.peekFirst() ?: break
                    val delta = songTimeMs - front.note.timeMs
                    if (delta > hitWindows.missMs) {
                        q.pollFirst()
                        front.state = NoteState.MISSED
                        if (front.note.isLongNote) {
                            // Missed LN counts both head and tail as miss
                            applyJudgment(front, JudgmentType.MISS, null, col, isRelease = false)
                            applyJudgment(front, JudgmentType.MISS, null, col, isRelease = true)
                        } else {
                            applyJudgment(front, JudgmentType.MISS, null, col, isRelease = false)
                        }
                    } else {
                        break
                    }
                }
            }
        }

        // Prune expired burst particles
        recentBursts.removeAll { visualClockMs - it.spawnedAtMs > 280.0 }

        // Check completion (guard against unstarted clocks or 0ms durations)
        val lastNoteEnd = runtimeNotes.maxOfOrNull { it.note.endTimeMs } ?: 0.0
        val effectiveDurationMs = maxOf(beatmap.durationMs.toDouble(), lastNoteEnd + 1500.0)
        val allJudged = laneQueues.all { it.isEmpty() } && heldLongNotes.all { it == null }
        if (runtimeNotes.isNotEmpty() && allJudged && songTimeMs >= lastNoteEnd + 800.0) {
            finished = true
        } else if (effectiveDurationMs > 2000.0 && songTimeMs >= effectiveDurationMs + 500.0) {
            finished = true
        }

        return buildSnapshot(songTimeMs)
    }

    /** Process a lane press event with exact input timestamp in song ms. */
    fun onLaneDown(column: Int, songTimeMs: Double = currentSongMs) {
        if (column !in 0 until keyCount) return
        if (lanePressed[column]) return // Anti-mash: ignore repeat presses while already held
        lanePressed[column] = true

        if (recordingMode) {
            val snapped = snapTime(songTimeMs)
            recordingPressStartMs[column] = snapped
            if (settings.hitsoundsEnabled) onHitsound()
            if (settings.hapticsEnabled) onHaptic()
            recentBursts.add(HitBurst(column, JudgmentType.MAX.color, visualNowMs))
            return
        }

        if (isAutoplay || (failed && !isNoFail) || finished) return

        val q = laneQueues[column]
        val front = q.peekFirst() ?: return
        val delta = songTimeMs - front.note.timeMs
        val absDelta = abs(delta)

        if (absDelta <= hitWindows.missMs) {
            q.pollFirst()
            val j = judgeDelta(absDelta, isRelease = false)
            if (j == JudgmentType.MISS) {
                front.state = NoteState.MISSED
                if (front.note.isLongNote) {
                    applyJudgment(front, JudgmentType.MISS, delta, column, isRelease = false)
                    applyJudgment(front, JudgmentType.MISS, null, column, isRelease = true)
                } else {
                    applyJudgment(front, JudgmentType.MISS, delta, column, isRelease = false)
                }
            } else {
                front.headJudgment = j
                applyJudgment(front, j, delta, column, isRelease = false)
                if (front.note.isLongNote) {
                    front.state = NoteState.HOLDING
                    heldLongNotes[column] = front
                } else {
                    front.state = NoteState.COMPLETED
                }
            }
        }
    }

    /** Process a lane release event with exact input timestamp in song ms. */
    fun onLaneUp(column: Int, songTimeMs: Double = currentSongMs) {
        if (column !in 0 until keyCount) return
        if (!lanePressed[column]) return
        lanePressed[column] = false

        if (recordingMode) {
            val start = recordingPressStartMs[column]
            if (start >= 0.0) {
                val endSnapped = snapTime(songTimeMs)
                val end = if (endSnapped - start >= 180.0) endSnapped else start
                recordedNotes.add(Note(nextRecordedId++, column, start, end))
                recordingPressStartMs[column] = -1.0
            }
            return
        }

        if (isAutoplay || (failed && !isNoFail) || finished) return

        val held = heldLongNotes[column] ?: return
        heldLongNotes[column] = null
        val delta = songTimeMs - held.note.endTimeMs
        val absDelta = abs(delta)

        val releaseMissWindow = hitWindows.missMs * hitWindows.releaseFactor
        val j = if (absDelta <= releaseMissWindow) {
            judgeDelta(absDelta, isRelease = true)
        } else {
            JudgmentType.MISS
        }
        held.state = if (j == JudgmentType.MISS) NoteState.MISSED else NoteState.COMPLETED
        applyJudgment(held, j, delta.coerceIn(-250.0, 250.0), column, isRelease = true)
    }

    fun finalizeRecordedNotes(): List<Note> {
        // Commit any still-held notes
        for (col in 0 until keyCount) {
            val start = recordingPressStartMs[col]
            if (start >= 0.0) {
                val end = snapTime(currentSongMs).coerceAtLeast(start)
                recordedNotes.add(Note(nextRecordedId++, col, start, if (end - start >= 180.0) end else start))
                recordingPressStartMs[col] = -1.0
            }
        }
        return recordedNotes.sortedWith(compareBy({ it.timeMs }, { it.column }))
    }

    fun releaseAllInputs() {
        for (col in 0 until keyCount) {
            if (lanePressed[col]) onLaneUp(col, currentSongMs)
        }
    }

    private fun snapTime(rawMs: Double): Double {
        if (snapDivisor <= 0) return rawMs.coerceAtLeast(0.0)
        val beatMs = (60000.0 / beatmap.bpm.coerceAtLeast(30.0))
        val grid = beatMs / (snapDivisor / 1.0)
        return ((rawMs / grid).roundToLong() * grid).coerceAtLeast(0.0)
    }

    private fun judgeDelta(absDelta: Double, isRelease: Boolean): JudgmentType {
        val f = if (isRelease) hitWindows.releaseFactor else 1.0
        return when {
            absDelta <= hitWindows.maxMs * f -> JudgmentType.MAX
            absDelta <= hitWindows.greatMs * f -> JudgmentType.GREAT
            absDelta <= hitWindows.goodMs * f -> JudgmentType.GOOD
            absDelta <= hitWindows.okMs * f -> JudgmentType.OK
            absDelta <= hitWindows.mehMs * f -> JudgmentType.MEH
            else -> JudgmentType.MISS
        }
    }

    private fun applyJudgment(
        rn: RuntimeNote,
        j: JudgmentType,
        deltaMs: Double?,
        column: Int,
        isRelease: Boolean,
    ) {
        counts = counts.increment(j)
        judgmentsDone++
        weightedAccSum += j.weight
        weightedScoreSum += j.scoreFactor

        if (j == JudgmentType.MISS) {
            combo = 0
            health = (health - 0.075f).coerceAtLeast(0f)
            if (health <= 0f && !isNoFail) {
                failed = true
            }
        } else {
            combo++
            if (combo > maxCombo) maxCombo = combo
            val heal = when (j) {
                JudgmentType.MAX -> 0.024f
                JudgmentType.GREAT -> 0.018f
                JudgmentType.GOOD -> 0.008f
                else -> -0.012f
            }
            health = (health + heal).coerceIn(0f, 1f)
            if (!isRelease) {
                if (settings.hitsoundsEnabled) onHitsound()
                if (settings.hapticsEnabled) onHaptic()
            }
            recentBursts.add(HitBurst(column, j.color, visualNowMs))
        }

        if (deltaMs != null && !isRelease) {
            hitErrors.add(HitErrorEntry(rn.note.timeMs, deltaMs, j, column))
        } else if (deltaMs != null && isRelease && j != JudgmentType.MISS) {
            hitErrors.add(HitErrorEntry(rn.note.endTimeMs, deltaMs, j, column))
        }

        judgmentSeq++
        lastJudgment = JudgmentFeedback(j, deltaMs, visualNowMs, judgmentSeq)
    }

    private fun computeScore(): Int {
        // ScoreV2-inspired 1,000,000 scale blending accuracy (88%) and combo consistency (12%)
        val ratio = weightedScoreSum / totalJudgmentsTarget
        val accPart = ratio * 880_000.0
        val comboPart = (maxCombo.toDouble() / totalJudgmentsTarget) * 120_000.0
        return (accPart + comboPart).roundToInt().coerceIn(0, 1_000_000)
    }

    private fun computeAccuracy(): Double {
        if (judgmentsDone == 0) return 100.0
        return ((weightedAccSum / judgmentsDone) * 100.0).coerceIn(0.0, 100.0)
    }

    private fun computeRollingOffset(): Double {
        if (hitErrors.isEmpty()) return 0.0
        val tail = hitErrors.takeLast(24)
        return tail.sumOf { it.deltaMs } / tail.size
    }

    private fun buildSnapshot(songTimeMs: Double): HudSnapshot {
        val lastNote = runtimeNotes.maxOfOrNull { it.note.endTimeMs } ?: beatmap.durationMs.toDouble()
        val progress = (songTimeMs / lastNote.coerceAtLeast(1.0)).toFloat().coerceIn(0f, 1f)
        return HudSnapshot(
            score = computeScore(),
            accuracy = computeAccuracy(),
            combo = combo,
            maxCombo = maxCombo,
            health = health,
            counts = counts,
            lastJudgment = lastJudgment,
            rollingOffsetMs = computeRollingOffset(),
            progress = progress,
            failed = failed,
            finished = finished,
            recordedCount = recordedNotes.size,
        )
    }

    fun buildResult(isNewBest: Boolean = false): GameResult {
        val avg = if (hitErrors.isEmpty()) 0.0 else hitErrors.sumOf { it.deltaMs } / hitErrors.size
        val acc = computeAccuracy()
        return GameResult(
            beatmapId = beatmap.id,
            beatmapTitle = beatmap.title,
            beatmapArtist = beatmap.artist,
            version = beatmap.version,
            keyCount = keyCount,
            score = computeScore(),
            accuracy = acc,
            maxCombo = maxCombo,
            grade = if (failed && !isNoFail) Grade.D else Grade.fromAccuracy(acc, counts.miss),
            counts = counts,
            hitErrors = hitErrors.toList(),
            averageOffsetMs = avg,
            mods = settings.activeMods,
            failed = failed && !isNoFail,
            isNewBest = isNewBest,
        )
    }
}

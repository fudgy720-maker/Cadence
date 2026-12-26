package com.example.model

import androidx.annotation.DrawableRes
import androidx.compose.ui.graphics.Color
import com.example.ui.theme.AmberGold
import com.example.ui.theme.CoralMiss
import com.example.ui.theme.CyanJudgment
import com.example.ui.theme.EmeraldGood
import com.example.ui.theme.GradeA
import com.example.ui.theme.GradeB
import com.example.ui.theme.GradeC
import com.example.ui.theme.GradeD
import com.example.ui.theme.GradeS
import com.example.ui.theme.GradeSS
import com.example.ui.theme.SkyOkay
import com.example.ui.theme.VioletMeh
import kotlin.math.abs

enum class NoteShape(val label: String) {
    BARS("Bars"),
    CIRCLES("Circles"),
    ARROWS("Arrows"),
}

enum class ScratchPosition(val label: String) {
    LEFT("Left"),
    RIGHT("Right"),
    STANDARD("Standard"),
}

enum class JudgmentPreset(val label: String, val subtitle: String) {
    MAP_OD("Map OD", "Uses chart's OD formula"),
    STRICT("Strict", "Tight competitive windows"),
    STANDARD("Standard", "Balanced osu!mania feel"),
    LENIENT("Lenient", "Relaxed mobile-friendly"),
}

enum class AutoChartDifficulty(
    val label: String,
    val minSpacingMs: Double,
    val maxChordSize: Int,
    val densityFactor: Double,
    val lnChance: Double,
    val od: Double,
) {
    EASY("Easy", 280.0, 1, 0.50, 0.10, 5.5),
    NORMAL("Normal", 180.0, 2, 0.72, 0.16, 6.8),
    HARD("Hard", 115.0, 2, 0.90, 0.22, 8.0),
    INSANE("Insane", 72.0, 3, 1.00, 0.26, 9.0),
}

enum class GameMod(val code: String, val label: String) {
    MIRROR("MR", "Mirror"),
    RANDOM("RD", "Random"),
    NO_FAIL("NF", "No-Fail"),
    DOUBLE_TIME("DT", "1.5x DT"),
    HALF_TIME("HT", "0.75x HT"),
    AUTOPLAY("AT", "Auto"),
}

enum class JudgmentType(val label: String, val weight: Double, val scoreFactor: Double, val color: Color) {
    MAX("MAX", 1.0, 1.0, CyanJudgment),
    GREAT("300", 1.0, 0.95, AmberGold),
    GOOD("200", 0.6667, 0.65, EmeraldGood),
    OK("100", 0.3333, 0.35, SkyOkay),
    MEH("50", 0.1667, 0.15, VioletMeh),
    MISS("MISS", 0.0, 0.0, CoralMiss),
}

enum class Grade(val label: String, val color: Color) {
    SS("SS", GradeSS),
    S("S", GradeS),
    A("A", GradeA),
    B("B", GradeB),
    C("C", GradeC),
    D("D", GradeD);

    companion object {
        fun fromAccuracy(accuracy: Double, misses: Int): Grade = when {
            accuracy >= 99.99 && misses == 0 -> SS
            accuracy >= 95.0 -> S
            accuracy >= 90.0 -> A
            accuracy >= 80.0 -> B
            accuracy >= 70.0 -> C
            else -> D
        }
    }
}

enum class AudioSourceType {
    SYNTH_DEMO,
    LOCAL_FILE,
    YOUTUBE,
}

data class Note(
    val id: Int,
    val column: Int,
    val timeMs: Double,
    val endTimeMs: Double = timeMs,
    val hitSampleSet: Int = 0,
) {
    val isLongNote: Boolean get() = endTimeMs > timeMs + 25.0
    val durationMs: Double get() = (endTimeMs - timeMs).coerceAtLeast(0.0)
}

data class TimingPoint(
    val timeMs: Double,
    val beatLength: Double, // uninherited: ms per beat; inherited: -100 / svMultiplier
    val uninherited: Boolean,
    val meter: Int = 4,
) {
    val bpm: Double get() = if (uninherited && beatLength > 0.0) 60000.0 / beatLength else 120.0
    val svMultiplier: Double
        get() = if (!uninherited && beatLength < 0.0) {
            (-100.0 / beatLength).coerceIn(0.1, 10.0)
        } else {
            1.0
        }
}

/**
 * Piecewise-linear cumulative scroll position table for O(log N) lookup of y(t).
 * Integrates effective SV multiplier over time so variable BPM / SV charts render
 * at constant screen-space precision without frame-rate drift.
 */
class ScrollPositionTable(timingPoints: List<TimingPoint>) {
    private val timesMs: DoubleArray
    private val cumulativeScaledMs: DoubleArray
    private val svAtSegment: DoubleArray

    init {
        val sorted = timingPoints.sortedBy { it.timeMs }
        if (sorted.isEmpty()) {
            timesMs = doubleArrayOf(0.0)
            cumulativeScaledMs = doubleArrayOf(0.0)
            svAtSegment = doubleArrayOf(1.0)
        } else {
            val basePoints = ArrayList<Pair<Double, Double>>()
            var currentBpm = sorted.firstOrNull { it.uninherited }?.bpm ?: 120.0
            val baseBpm = currentBpm.coerceAtLeast(1.0)
            var currentSv = 1.0

            // Ensure anchor well before zero for pre-song lead-in scrolling
            basePoints.add(-10000.0 to 1.0)
            for (tp in sorted) {
                if (tp.uninherited) {
                    currentBpm = tp.bpm.coerceIn(10.0, 1000.0)
                    currentSv = 1.0
                } else {
                    currentSv = tp.svMultiplier
                }
                val eff = ((currentBpm / baseBpm) * currentSv).coerceIn(0.05, 8.0)
                if (basePoints.isNotEmpty() && abs(basePoints.last().first - tp.timeMs) < 0.01) {
                    basePoints[basePoints.lastIndex] = tp.timeMs to eff
                } else {
                    basePoints.add(tp.timeMs to eff)
                }
            }
            val n = basePoints.size
            timesMs = DoubleArray(n)
            cumulativeScaledMs = DoubleArray(n)
            svAtSegment = DoubleArray(n)
            for (i in 0 until n) {
                timesMs[i] = basePoints[i].first
                svAtSegment[i] = basePoints[i].second
                if (i == 0) {
                    cumulativeScaledMs[0] = 0.0
                } else {
                    val dt = timesMs[i] - timesMs[i - 1]
                    cumulativeScaledMs[i] = cumulativeScaledMs[i - 1] + dt * svAtSegment[i - 1]
                }
            }
        }
    }

    /** O(log N) binary search returning integrated scroll time in ms. */
    fun positionAt(timeMs: Double, constantSv: Boolean): Double {
        if (constantSv) return timeMs
        val lastIdx = timesMs.size - 1
        if (timeMs <= timesMs[0]) {
            return cumulativeScaledMs[0] + (timeMs - timesMs[0]) * svAtSegment[0]
        }
        if (timeMs >= timesMs[lastIdx]) {
            return cumulativeScaledMs[lastIdx] + (timeMs - timesMs[lastIdx]) * svAtSegment[lastIdx]
        }
        var lo = 0
        var hi = lastIdx
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val mt = timesMs[mid]
            if (mt <= timeMs) {
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        val idx = (lo - 1).coerceIn(0, lastIdx)
        return cumulativeScaledMs[idx] + (timeMs - timesMs[idx]) * svAtSegment[idx]
    }
}

data class Beatmap(
    val id: String,
    val title: String,
    val artist: String,
    val creator: String,
    val version: String,
    val keyCount: Int,
    val overallDifficulty: Double,
    val bpm: Double,
    val durationMs: Long,
    val notes: List<Note>,
    val timingPoints: List<TimingPoint>,
    val audioSourceType: AudioSourceType,
    val audioPath: String? = null,
    val backgroundImagePath: String? = null,
    val videoPath: String? = null,
    val youtubeVideoId: String? = null,
    @DrawableRes val coverResId: Int? = null,
    val demoTrackIndex: Int? = null,
    val previewTimeMs: Long = 15000L,
    val isCustomChart: Boolean = false,
) {
    val nps: Double by lazy {
        if (notes.size < 2) return@lazy 0.0
        val spanSec = ((notes.last().timeMs - notes.first().timeMs) / 1000.0).coerceAtLeast(1.0)
        notes.size / spanSec
    }

    val scrollTable: ScrollPositionTable by lazy { ScrollPositionTable(timingPoints) }

    val longNoteCount: Int by lazy { notes.count { it.isLongNote } }

    val difficultyRating: Double by lazy {
        // Quick ergonomic difficulty estimate based on NPS, chords, and LN ratio
        val chordBonus = if (notes.isEmpty()) 0.0 else {
            val uniqueTimes = notes.map { (it.timeMs / 18.0).toLong() }.distinct().size
            ((notes.size.toDouble() / uniqueTimes.coerceAtLeast(1)) - 1.0).coerceAtLeast(0.0) * 0.85
        }
        val lnBonus = if (notes.isEmpty()) 0.0 else (longNoteCount.toDouble() / notes.size) * 0.65
        (nps * 0.42 + chordBonus + lnBonus + (keyCount - 4) * 0.12).coerceIn(0.6, 12.0)
    }
}

data class HitWindows(
    val maxMs: Double,
    val greatMs: Double,
    val goodMs: Double,
    val okMs: Double,
    val mehMs: Double,
    val missMs: Double,
    val releaseFactor: Double = 1.45,
) {
    companion object {
        fun forChart(od: Double, preset: JudgmentPreset, rate: Double): HitWindows {
            val base = when (preset) {
                JudgmentPreset.MAP_OD -> {
                    val clampedOd = od.coerceIn(0.0, 10.0)
                    HitWindows(
                        maxMs = 16.0,
                        greatMs = (64.0 - 3.0 * clampedOd).coerceAtLeast(24.0),
                        goodMs = (97.0 - 3.0 * clampedOd).coerceAtLeast(52.0),
                        okMs = (127.0 - 3.0 * clampedOd).coerceAtLeast(78.0),
                        mehMs = (151.0 - 3.0 * clampedOd).coerceAtLeast(100.0),
                        missMs = (188.0 - 3.0 * clampedOd).coerceAtLeast(130.0),
                    )
                }
                JudgmentPreset.STRICT -> HitWindows(14.0, 32.0, 62.0, 90.0, 118.0, 148.0, 1.3)
                JudgmentPreset.STANDARD -> HitWindows(16.0, 42.0, 76.0, 106.0, 132.0, 166.0, 1.45)
                JudgmentPreset.LENIENT -> HitWindows(24.0, 56.0, 96.0, 130.0, 160.0, 200.0, 1.65)
            }
            // Scale hit windows proportionally to playback rate so DT/HT maintain consistent rhythm feel
            return HitWindows(
                maxMs = base.maxMs * rate,
                greatMs = base.greatMs * rate,
                goodMs = base.goodMs * rate,
                okMs = base.okMs * rate,
                mehMs = base.mehMs * rate,
                missMs = base.missMs * rate,
                releaseFactor = base.releaseFactor,
            )
        }
    }
}

data class HitErrorEntry(
    val noteTimeMs: Double,
    val deltaMs: Double, // negative = early, positive = late
    val judgment: JudgmentType,
    val column: Int,
)

data class JudgmentCounts(
    val max: Int = 0,
    val great: Int = 0,
    val good: Int = 0,
    val ok: Int = 0,
    val meh: Int = 0,
    val miss: Int = 0,
) {
    val total: Int get() = max + great + good + ok + meh + miss
    operator fun get(type: JudgmentType): Int = when (type) {
        JudgmentType.MAX -> max
        JudgmentType.GREAT -> great
        JudgmentType.GOOD -> good
        JudgmentType.OK -> ok
        JudgmentType.MEH -> meh
        JudgmentType.MISS -> miss
    }

    fun increment(type: JudgmentType): JudgmentCounts = when (type) {
        JudgmentType.MAX -> copy(max = max + 1)
        JudgmentType.GREAT -> copy(great = great + 1)
        JudgmentType.GOOD -> copy(good = good + 1)
        JudgmentType.OK -> copy(ok = ok + 1)
        JudgmentType.MEH -> copy(meh = meh + 1)
        JudgmentType.MISS -> copy(miss = miss + 1)
    }
}

data class GameResult(
    val beatmapId: String,
    val beatmapTitle: String,
    val beatmapArtist: String,
    val version: String,
    val keyCount: Int,
    val score: Int,
    val accuracy: Double,
    val maxCombo: Int,
    val grade: Grade,
    val counts: JudgmentCounts,
    val hitErrors: List<HitErrorEntry>,
    val averageOffsetMs: Double,
    val mods: Set<GameMod>,
    val failed: Boolean,
    val isNewBest: Boolean = false,
    val timestamp: Long = System.currentTimeMillis(),
)

data class HighScoreRecord(
    val beatmapId: String,
    val score: Int,
    val accuracy: Double,
    val maxCombo: Int,
    val grade: String,
    val modsCsv: String,
    val timestamp: Long,
)

data class GameSettings(
    val scrollSpeed: Int = 22, // 10..40 mapped to px/ms
    val upscroll: Boolean = false,
    val audioOffsetMs: Int = 0, // global user offset (-300..+300)
    val backgroundDim: Float = 0.75f, // 0f..1f
    val backgroundBlur: Boolean = true,
    val laneCoverPercent: Float = 0f, // 0f..0.45f
    val fadeInHidden: Boolean = false,
    val noteShape: NoteShape = NoteShape.BARS,
    val scratchPosition: ScratchPosition = ScratchPosition.LEFT,
    val constantSv: Boolean = false,
    val judgmentPreset: JudgmentPreset = JudgmentPreset.MAP_OD,
    val hitsoundsEnabled: Boolean = true,
    val hitsoundVolume: Float = 0.65f,
    val hapticsEnabled: Boolean = true,
    val showHitErrorBar: Boolean = true,
    val showLaneLabels: Boolean = true,
    val activeMods: Set<GameMod> = emptySet(),
    val keybinds: Map<Int, List<Int>> = defaultKeybinds(),
    val linkedFolderUri: String? = null,
) {
    val playbackRate: Float
        get() = when {
            GameMod.DOUBLE_TIME in activeMods -> 1.5f
            GameMod.HALF_TIME in activeMods -> 0.75f
            else -> 1.0f
        }

    companion object {
        fun defaultKeybinds(): Map<Int, List<Int>> = mapOf(
            2 to listOf(32 /* D */, 39 /* K */),
            3 to listOf(32 /* D */, 62 /* Space */, 39 /* K */),
            4 to listOf(32 /* D */, 34 /* F */, 38 /* J */, 39 /* K */),
            5 to listOf(32 /* D */, 34 /* F */, 62 /* Space */, 38 /* J */, 39 /* K */),
            6 to listOf(47 /* S */, 32 /* D */, 34 /* F */, 38 /* J */, 39 /* K */, 40 /* L */),
            7 to listOf(47 /* S */, 32 /* D */, 34 /* F */, 62 /* Space */, 38 /* J */, 39 /* K */, 40 /* L */),
            8 to listOf(29 /* A */, 47 /* S */, 32 /* D */, 34 /* F */, 38 /* J */, 39 /* K */, 40 /* L */, 74 /* ; */),
        )
    }
}

sealed class Screen {
    data object SongSelect : Screen()
    data class Gameplay(val recordingMode: Boolean = false, val snapDivisor: Int = 4) : Screen()
    data class Results(val result: GameResult) : Screen()
}

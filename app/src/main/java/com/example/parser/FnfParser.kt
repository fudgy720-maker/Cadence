package com.example.parser

import com.example.model.AudioSourceType
import com.example.model.Beatmap
import com.example.model.Note
import com.example.model.TimingPoint
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

/**
 * Native Friday Night Funkin' (.json) chart parser supporting:
 * - Standard Base FNF & Psych Engine / Kade Engine JSON format (`song.notes[].sectionNotes`)
 * - Proper `mustHitSection` lane mapping (0..3 player BF arrows vs 4..7 opponent arrows)
 * - Long Notes / sustain tails (`[strumTimeMs, lane, sustainLengthMs]`)
 * - Per-section `changeBPM` timing points
 */
object FnfParser {

    enum class PlaySide {
        PLAYER_BF,
        OPPONENT,
    }

    fun looksLikeFnfJson(rawText: String): Boolean {
        val trimmed = rawText.trimStart('\uFEFF', ' ', '\n', '\r', '\t')
        return trimmed.startsWith("{") && trimmed.contains("\"sectionNotes\"")
    }

    fun parseFnfJson(
        rawText: String,
        sourceLabel: String = "fnf_chart.json",
        audioPath: String? = null,
        side: PlaySide = PlaySide.PLAYER_BF,
    ): Beatmap? = runCatching {
        val clean = rawText.trimStart('\uFEFF')
        val root = JSONObject(clean)
        val songObj = root.optJSONObject("song") ?: root

        val title = songObj.optString("song").ifBlank { sourceLabel.substringBeforeLast('.') }
        val baseBpm = songObj.optDouble("bpm", 120.0).coerceIn(30.0, 400.0)
        val notesSections = songObj.optJSONArray("notes") ?: return@runCatching null

        val timingPoints = ArrayList<TimingPoint>()
        var currentBpm = baseBpm
        var sectionStartMs = 0.0
        timingPoints.add(TimingPoint(0.0, 60000.0 / currentBpm, true, 4))

        val parsedNotes = ArrayList<Note>()
        var nextId = 0

        for (s in 0 until notesSections.length()) {
            val sec = notesSections.optJSONObject(s) ?: continue
            val mustHit = sec.optBoolean("mustHitSection", true)
            val lengthInSteps = sec.optInt("lengthInSteps", 16).coerceAtLeast(1)
            if (sec.optBoolean("changeBPM", false)) {
                val newBpm = sec.optDouble("bpm", currentBpm).coerceIn(30.0, 400.0)
                if (kotlin.math.abs(newBpm - currentBpm) > 0.01) {
                    currentBpm = newBpm
                    timingPoints.add(TimingPoint(sectionStartMs, 60000.0 / currentBpm, true, 4))
                }
            }

            val sectionNotes = sec.optJSONArray("sectionNotes") ?: JSONArray()
            for (i in 0 until sectionNotes.length()) {
                val entry = sectionNotes.optJSONArray(i) ?: continue
                if (entry.length() < 2) continue
                val timeMs = entry.optDouble(0, -1.0)
                val rawLane = entry.optInt(1, -1)
                val sustainMs = entry.optDouble(2, 0.0).coerceAtLeast(0.0)
                // Skip invalid / Psych Engine event notes (rawLane < 0)
                if (timeMs < 0.0 || rawLane < 0 || rawLane > 7) continue

                val isPlayerNote = if (mustHit) rawLane in 0..3 else rawLane in 4..7
                val wantNote = when (side) {
                    PlaySide.PLAYER_BF -> isPlayerNote
                    PlaySide.OPPONENT -> !isPlayerNote
                }
                if (!wantNote) continue

                val col = rawLane % 4
                val endTimeMs = if (sustainMs > 30.0) timeMs + sustainMs else timeMs
                parsedNotes.add(
                    Note(
                        id = nextId++,
                        column = col,
                        timeMs = timeMs,
                        endTimeMs = endTimeMs,
                    )
                )
            }

            val stepMs = (60000.0 / currentBpm) / 4.0
            sectionStartMs += stepMs * lengthInSteps
        }

        if (parsedNotes.isEmpty()) return@runCatching null

        val sortedNotes = parsedNotes
            .sortedWith(compareBy({ it.timeMs }, { it.column }))
            .let { dedupeSameLane(it) }

        val durationMs = ((sortedNotes.maxOfOrNull { it.endTimeMs } ?: sectionStartMs) + 2500.0).toLong()
        val idHash = sha1Short("$title|${side.name}|${sortedNotes.size}|${sortedNotes.first().timeMs}")

        Beatmap(
            id = "fnf_$idHash",
            title = title,
            artist = "Friday Night Funkin'",
            creator = "FNF Chart",
            version = if (side == PlaySide.PLAYER_BF) "4K BF" else "4K Opponent",
            keyCount = 4,
            overallDifficulty = 7.0,
            bpm = baseBpm,
            durationMs = durationMs,
            notes = sortedNotes,
            timingPoints = timingPoints,
            audioSourceType = if (!audioPath.isNullOrBlank()) AudioSourceType.LOCAL_FILE else AudioSourceType.SYNTH_DEMO,
            audioPath = audioPath,
            previewTimeMs = (durationMs * 0.25).toLong().coerceIn(5000L, 45000L),
            isCustomChart = true,
        )
    }.getOrNull()

    private fun dedupeSameLane(notes: List<Note>): List<Note> {
        val lastPerCol = HashMap<Int, Double>()
        val result = ArrayList<Note>(notes.size)
        var nextId = 0
        for (n in notes) {
            val prev = lastPerCol[n.column]
            if (prev == null || n.timeMs - prev >= 12.0) {
                result.add(n.copy(id = nextId++))
                lastPerCol[n.column] = n.timeMs
            }
        }
        return result
    }

    private fun sha1Short(input: String): String {
        val md = MessageDigest.getInstance("SHA-1")
        return md.digest(input.toByteArray(Charsets.UTF_8)).take(6).joinToString("") { "%02x".format(it) }
    }
}

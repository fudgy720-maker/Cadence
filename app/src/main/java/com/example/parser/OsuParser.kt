package com.example.parser

import com.example.model.AudioSourceType
import com.example.model.Beatmap
import com.example.model.Note
import com.example.model.TimingPoint
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.ZipInputStream
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Native .osz / .osu beatmap parser supporting:
 * - UTF-8 BOM stripping and CRLF/LF normalization
 * - Case-insensitive media matching inside .osz archives
 * - Mode 3 (osu!mania) natively + optional auto-conversion for Mode 0/1/2
 * - Rice notes and Long Notes (type & 128) with exact column mapping
 * - Uninherited (BPM) and inherited (SV) timing points
 * - BGA video (.mp4/.webm) and background image extraction
 * - Cadence JSON chart export/import for Live Recording Editor
 */
object OsuParser {

    data class OszImportResult(
        val beatmaps: List<Beatmap>,
        val skippedCount: Int,
    )

    fun parseOsz(
        inputStream: InputStream,
        extractDir: File,
        targetKeyModeOverride: Int? = null,
    ): OszImportResult {
        if (!extractDir.exists()) extractDir.mkdirs()

        val extractedFiles = HashMap<String, File>() // lowercase relative name -> File
        val osuFiles = ArrayList<Pair<String, String>>() // filename -> text

        ZipInputStream(inputStream.buffered()).use { zip ->
            var entry = zip.nextEntry
            val buffer = ByteArray(16384)
            while (entry != null) {
                if (!entry.isDirectory) {
                    val cleanName = sanitizeEntryName(entry.name)
                    if (cleanName != null) {
                        val outFile = File(extractDir, cleanName)
                        outFile.parentFile?.mkdirs()
                        if (cleanName.lowercase(Locale.ROOT).endsWith(".osu")) {
                            val bytes = zip.readBytes()
                            val text = decodeUtf8NoBom(bytes)
                            osuFiles.add(cleanName to text)
                        } else {
                            outFile.outputStream().buffered().use { out ->
                                while (true) {
                                    val read = zip.read(buffer)
                                    if (read <= 0) break
                                    out.write(buffer, 0, read)
                                }
                            }
                            extractedFiles[cleanName.lowercase(Locale.ROOT)] = outFile
                            // Also register basename for resilient case-insensitive matching
                            extractedFiles.putIfAbsent(outFile.name.lowercase(Locale.ROOT), outFile)
                        }
                    }
                }
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }

        val parsed = ArrayList<Beatmap>()
        var skipped = 0
        for ((name, text) in osuFiles) {
            val map = parseOsuText(
                rawText = text,
                fileLookup = { ref -> findFileCaseInsensitive(ref, extractedFiles) },
                sourceLabel = name,
                fallbackKeyCount = targetKeyModeOverride,
            )
            if (map != null && map.notes.isNotEmpty()) {
                parsed.add(map)
            } else {
                skipped++
            }
        }
        return OszImportResult(
            beatmaps = parsed.sortedWith(compareBy({ it.keyCount }, { it.difficultyRating })),
            skippedCount = skipped,
        )
    }

    fun parseOsuText(
        rawText: String,
        fileLookup: (String) -> File? = { null },
        sourceLabel: String = "chart.osu",
        explicitAudioPath: String? = null,
        explicitVideoPath: String? = null,
        fallbackKeyCount: Int? = null,
    ): Beatmap? {
        val text = stripBom(rawText).replace("\r\n", "\n").replace('\r', '\n')
        val lines = text.split('\n')

        var section = ""
        var audioFilename = ""
        var previewTimeMs = 15000L
        var mode = 0

        var title = sourceLabel.substringBeforeLast('.')
        var artist = "Unknown Artist"
        var creator = "Unknown"
        var version = "Normal"

        var circleSize = 4.0
        var overallDifficulty = 7.0

        var bgFilename: String? = null
        var videoFilename: String? = null

        val timingPoints = ArrayList<TimingPoint>()
        val rawObjects = ArrayList<RawHitObject>()

        for (rawLine in lines) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("//")) continue
            if (line.startsWith("[") && line.endsWith("]")) {
                section = line.substring(1, line.length - 1).trim()
                continue
            }

            when (section) {
                "General" -> {
                    val kv = splitKeyValue(line) ?: continue
                    when (kv.first) {
                        "AudioFilename" -> audioFilename = kv.second
                        "PreviewTime" -> previewTimeMs = kv.second.toLongOrNull()?.coerceAtLeast(0L) ?: 15000L
                        "Mode" -> mode = kv.second.toIntOrNull() ?: 0
                    }
                }
                "Metadata" -> {
                    val kv = splitKeyValue(line) ?: continue
                    when (kv.first) {
                        "Title", "TitleUnicode" -> if (kv.first == "TitleUnicode" && kv.second.isNotBlank()) title = kv.second else if (title.isBlank() || kv.first == "Title") title = kv.second
                        "Artist", "ArtistUnicode" -> if (kv.first == "ArtistUnicode" && kv.second.isNotBlank()) artist = kv.second else if (artist == "Unknown Artist" || kv.first == "Artist") artist = kv.second
                        "Creator" -> creator = kv.second
                        "Version" -> version = kv.second
                    }
                }
                "Difficulty" -> {
                    val kv = splitKeyValue(line) ?: continue
                    when (kv.first) {
                        "CircleSize" -> circleSize = kv.second.toDoubleOrNull() ?: 4.0
                        "OverallDifficulty" -> overallDifficulty = kv.second.toDoubleOrNull() ?: 7.0
                    }
                }
                "Events" -> {
                    val parts = line.split(',')
                    if (parts.size >= 3) {
                        val eventType = parts[0].trim()
                        val cleaned = parts[2].trim().trim('"')
                        val lower = cleaned.lowercase(Locale.ROOT)
                        when {
                            eventType == "0" && (lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".png") || lower.endsWith(".webp")) -> {
                                if (bgFilename == null) bgFilename = cleaned
                            }
                            (eventType == "Video" || eventType == "1") && (lower.endsWith(".mp4") || lower.endsWith(".webm") || lower.endsWith(".mkv")) -> {
                                if (videoFilename == null) videoFilename = cleaned
                            }
                        }
                    }
                }
                "TimingPoints" -> {
                    val parts = line.split(',')
                    if (parts.size >= 2) {
                        val time = parts[0].trim().toDoubleOrNull() ?: continue
                        val beatLength = parts[1].trim().toDoubleOrNull() ?: continue
                        val meter = parts.getOrNull(2)?.trim()?.toIntOrNull() ?: 4
                        val uninherited = parts.getOrNull(6)?.trim()?.toIntOrNull()
                            ?.let { it == 1 } ?: (beatLength > 0.0)
                        timingPoints.add(TimingPoint(time, beatLength, uninherited, meter))
                    }
                }
                "HitObjects" -> {
                    val parts = line.split(',')
                    if (parts.size >= 5) {
                        val x = parts[0].trim().toDoubleOrNull() ?: continue
                        val time = parts[2].trim().toDoubleOrNull() ?: continue
                        val type = parts[3].trim().toIntOrNull() ?: continue
                        val isLn = (type and 128) != 0
                        var endTime = time
                        if (isLn && parts.size >= 6) {
                            val endPart = parts[5].trim().substringBefore(':')
                            endTime = endPart.toDoubleOrNull() ?: time
                        } else if (!isLn && mode != 3 && (type and 2) != 0 && parts.size >= 7) {
                            // Basic hold conversion if auto-converting slider from standard mode
                            val slides = parts[6].trim().toIntOrNull()?.coerceAtLeast(1) ?: 1
                            val length = parts.getOrNull(7)?.trim()?.toDoubleOrNull() ?: 0.0
                            if (length > 40.0) {
                                val tp = timingPoints.lastOrNull { it.uninherited && it.timeMs <= time }
                                val beatLen = tp?.beatLength ?: 500.0
                                endTime = time + (length * slides / 140.0) * beatLen * 0.6
                            }
                        }
                        rawObjects.add(RawHitObject(x, time, max(time, endTime)))
                    }
                }
            }
        }

        val keyCount = when {
            mode == 3 -> circleSize.toInt().coerceIn(2, 8)
            fallbackKeyCount != null -> fallbackKeyCount.coerceIn(2, 8)
            else -> circleSize.toInt().coerceIn(4, 7) // auto-convert other modes cleanly
        }

        if (rawObjects.isEmpty()) return null

        val notes = rawObjects
            .sortedWith(compareBy({ it.timeMs }, { it.x }))
            .mapIndexed { idx, obj ->
                val col = min(keyCount - 1, max(0, floor(obj.x * keyCount / 512.0).toInt()))
                Note(
                    id = idx,
                    column = col,
                    timeMs = obj.timeMs,
                    endTimeMs = obj.endTimeMs,
                )
            }
            .let { dedupeSimultaneousLane(it) }

        val audioFile = explicitAudioPath?.let { File(it) }
            ?: if (audioFilename.isNotBlank()) fileLookup(audioFilename) else null
        val bgFile = bgFilename?.let { fileLookup(it) }
        val videoFile = explicitVideoPath?.let { File(it) }
            ?: videoFilename?.let { fileLookup(it) }

        val primaryBpm = timingPoints
            .firstOrNull { it.uninherited && it.beatLength > 0.0 }
            ?.bpm
            ?.coerceIn(30.0, 400.0) ?: 120.0

        val durationMs = ((notes.maxOfOrNull { it.endTimeMs } ?: 0.0) + 2500.0).toLong()
        val idHash = sha1Short("$artist|$title|$version|$keyCount|${notes.size}|${notes.first().timeMs}")

        return Beatmap(
            id = "osu_$idHash",
            title = title.ifBlank { "Untitled" },
            artist = artist.ifBlank { "Unknown" },
            creator = creator.ifBlank { "Unknown" },
            version = if (mode == 3) version else "$version (Auto ${keyCount}K)",
            keyCount = keyCount,
            overallDifficulty = overallDifficulty.coerceIn(0.0, 10.0),
            bpm = primaryBpm,
            durationMs = durationMs,
            notes = notes,
            timingPoints = if (timingPoints.isNotEmpty()) timingPoints else listOf(TimingPoint(0.0, 60000.0 / primaryBpm, true)),
            audioSourceType = if (audioFile != null && audioFile.exists()) AudioSourceType.LOCAL_FILE else AudioSourceType.SYNTH_DEMO,
            audioPath = audioFile?.absolutePath,
            backgroundImagePath = bgFile?.absolutePath,
            videoPath = videoFile?.absolutePath,
            demoTrackIndex = if (audioFile == null || !audioFile.exists()) 0 else null,
            previewTimeMs = previewTimeMs,
            isCustomChart = true,
        )
    }

    /** Export a Beatmap chart to portable Cadence JSON for sharing / re-import. */
    fun exportChartJson(beatmap: Beatmap): String {
        val root = JSONObject()
        root.put("format", "cadence_chart_v1")
        root.put("id", beatmap.id)
        root.put("title", beatmap.title)
        root.put("artist", beatmap.artist)
        root.put("creator", beatmap.creator)
        root.put("version", beatmap.version)
        root.put("keyCount", beatmap.keyCount)
        root.put("overallDifficulty", beatmap.overallDifficulty)
        root.put("bpm", beatmap.bpm)
        root.put("durationMs", beatmap.durationMs)
        root.put("youtubeVideoId", beatmap.youtubeVideoId ?: JSONObject.NULL)

        val tpArr = JSONArray()
        for (tp in beatmap.timingPoints) {
            tpArr.put(
                JSONObject().apply {
                    put("timeMs", tp.timeMs)
                    put("beatLength", tp.beatLength)
                    put("uninherited", tp.uninherited)
                    put("meter", tp.meter)
                }
            )
        }
        root.put("timingPoints", tpArr)

        val notesArr = JSONArray()
        for (n in beatmap.notes) {
            notesArr.put(
                JSONObject().apply {
                    put("c", n.column)
                    put("t", n.timeMs)
                    put("e", n.endTimeMs)
                }
            )
        }
        root.put("notes", notesArr)
        return root.toString(2)
    }

    /** Import a portable Cadence JSON chart. */
    fun importChartJson(rawJson: String, audioPath: String? = null): Beatmap? = runCatching {
        val root = JSONObject(stripBom(rawJson))
        val keyCount = root.optInt("keyCount", 4).coerceIn(2, 8)
        val bpm = root.optDouble("bpm", 120.0).coerceIn(30.0, 400.0)
        val tpArr = root.optJSONArray("timingPoints") ?: JSONArray()
        val timingPoints = ArrayList<TimingPoint>()
        for (i in 0 until tpArr.length()) {
            val obj = tpArr.getJSONObject(i)
            timingPoints.add(
                TimingPoint(
                    timeMs = obj.getDouble("timeMs"),
                    beatLength = obj.getDouble("beatLength"),
                    uninherited = obj.optBoolean("uninherited", true),
                    meter = obj.optInt("meter", 4),
                )
            )
        }
        val notesArr = root.getJSONArray("notes")
        val notes = ArrayList<Note>(notesArr.length())
        for (i in 0 until notesArr.length()) {
            val obj = notesArr.getJSONObject(i)
            val t = obj.getDouble("t")
            val e = obj.optDouble("e", t).coerceAtLeast(t)
            notes.add(
                Note(
                    id = i,
                    column = obj.getInt("c").coerceIn(0, keyCount - 1),
                    timeMs = t,
                    endTimeMs = e,
                )
            )
        }
        notes.sortWith(compareBy({ it.timeMs }, { it.column }))
        val ytId = root.optString("youtubeVideoId").takeIf { it.isNotBlank() && it != "null" }
        val source = when {
            ytId != null -> AudioSourceType.YOUTUBE
            !audioPath.isNullOrBlank() -> AudioSourceType.LOCAL_FILE
            else -> AudioSourceType.SYNTH_DEMO
        }
        Beatmap(
            id = "json_${sha1Short(rawJson.take(2048) + System.currentTimeMillis())}",
            title = root.optString("title", "Imported Chart"),
            artist = root.optString("artist", "Local Creator"),
            creator = root.optString("creator", "You"),
            version = root.optString("version", "${keyCount}K Custom"),
            keyCount = keyCount,
            overallDifficulty = root.optDouble("overallDifficulty", 7.5).coerceIn(0.0, 10.0),
            bpm = bpm,
            durationMs = root.optLong("durationMs", ((notes.maxOfOrNull { it.endTimeMs } ?: 30000.0) + 2500.0).toLong()),
            notes = notes,
            timingPoints = if (timingPoints.isNotEmpty()) timingPoints else listOf(TimingPoint(0.0, 60000.0 / bpm, true)),
            audioSourceType = source,
            audioPath = audioPath,
            youtubeVideoId = ytId,
            demoTrackIndex = if (source == AudioSourceType.SYNTH_DEMO) 0 else null,
            isCustomChart = true,
        )
    }.getOrNull()

    private data class RawHitObject(val x: Double, val timeMs: Double, val endTimeMs: Double)

    private fun dedupeSimultaneousLane(notes: List<Note>): List<Note> {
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

    private fun splitKeyValue(line: String): Pair<String, String>? {
        val idx = line.indexOf(':')
        if (idx <= 0) return null
        return line.substring(0, idx).trim() to line.substring(idx + 1).trim()
    }

    private fun stripBom(s: String): String = if (s.startsWith("\uFEFF")) s.substring(1) else s

    private fun decodeUtf8NoBom(bytes: ByteArray): String {
        val offset = if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) 3 else 0
        return String(bytes, offset, bytes.size - offset, Charsets.UTF_8)
    }

    private fun sanitizeEntryName(raw: String): String? {
        val normalized = raw.replace('\\', '/').trimStart('/')
        if (normalized.contains("..") || normalized.isBlank()) return null
        return normalized
    }

    private fun findFileCaseInsensitive(ref: String, map: Map<String, File>): File? {
        val lower = ref.replace('\\', '/').lowercase(Locale.ROOT)
        map[lower]?.let { return it }
        val base = lower.substringAfterLast('/')
        return map[base]
    }

    private fun sha1Short(input: String): String {
        val md = MessageDigest.getInstance("SHA-1")
        val bytes = md.digest(input.toByteArray(Charsets.UTF_8))
        return bytes.take(6).joinToString("") { "%02x".format(it) }
    }
}

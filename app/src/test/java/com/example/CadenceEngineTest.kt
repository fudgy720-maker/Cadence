package com.example

import com.example.engine.GameEngine
import com.example.model.AudioSourceType
import com.example.model.Beatmap
import com.example.model.GameMod
import com.example.model.GameSettings
import com.example.model.HitWindows
import com.example.model.JudgmentPreset
import com.example.model.JudgmentType
import com.example.model.Note
import com.example.model.ScrollPositionTable
import com.example.model.TimingPoint
import com.example.parser.OsuParser
import com.example.youtube.YouTubeController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CadenceEngineTest {

    @Test
    fun osuParserParsesManiaRiceAndLongNotes() {
        val sampleOsu = """
            |﻿osu file format v14
            |
            |[General]
            |AudioFilename: song.mp3
            |PreviewTime: 12000
            |Mode: 3
            |
            |[Metadata]
            |Title: Midnight Glass
            |Artist: Cadence
            |Creator: Tester
            |Version: 4K Test
            |
            |[Difficulty]
            |CircleSize: 4
            |OverallDifficulty: 8
            |
            |[TimingPoints]
            |0,500,4,2,0,100,1,0
            |4000,-50,4,2,0,100,0,0
            |
            |[HitObjects]
            |64,192,1000,1,0,0:0:0:0:
            |192,192,1500,128,0,2500:0:0:0:0:
            |448,192,3000,1,0,0:0:0:0:
        """.trimMargin()

        val parsed = OsuParser.parseOsuText(sampleOsu)
        assertNotNull(parsed)
        parsed!!
        assertEquals("Midnight Glass", parsed.title)
        assertEquals(4, parsed.keyCount)
        assertEquals(3, parsed.notes.size)
        assertEquals(0, parsed.notes[0].column)
        assertEquals(1, parsed.notes[1].column)
        assertTrue(parsed.notes[1].isLongNote)
        assertEquals(2500.0, parsed.notes[1].endTimeMs, 0.01)
        assertEquals(3, parsed.notes[2].column)
        assertEquals(120.0, parsed.bpm, 0.1)
    }

    @Test
    fun scrollPositionTableHandlesConstantAndSvMultipliers() {
        val table = ScrollPositionTable(
            listOf(
                TimingPoint(0.0, 500.0, true),   // 120 BPM, SV 1.0
                TimingPoint(1000.0, -50.0, false), // SV 2.0
            )
        )
        assertEquals(1000.0, table.positionAt(1000.0, constantSv = true), 0.01)
        val p1 = table.positionAt(1000.0, constantSv = false)
        val p2 = table.positionAt(1500.0, constantSv = false)
        assertEquals(1000.0, p2 - p1, 0.5) // 500ms at 2.0x SV == 1000ms distance
    }

    @Test
    fun hitWindowsFollowOsuManiaFormula() {
        val w = HitWindows.forChart(od = 8.0, preset = JudgmentPreset.MAP_OD, rate = 1.0)
        assertEquals(16.0, w.maxMs, 0.01)
        assertEquals(40.0, w.greatMs, 0.01) // 64 - 24
        assertEquals(73.0, w.goodMs, 0.01)  // 97 - 24
        assertEquals(103.0, w.okMs, 0.01)   // 127 - 24
        assertEquals(127.0, w.mehMs, 0.01)  // 151 - 24
        assertEquals(164.0, w.missMs, 0.01) // 188 - 24
    }

    @Test
    fun gameEngineScoresPerfectHitsAndLongNotes() {
        val map = Beatmap(
            id = "test_map",
            title = "Test",
            artist = "Unit",
            creator = "Unit",
            version = "4K",
            keyCount = 4,
            overallDifficulty = 7.0,
            bpm = 120.0,
            durationMs = 5000L,
            notes = listOf(
                Note(0, 0, 1000.0, 1000.0),
                Note(1, 2, 1500.0, 2200.0),
            ),
            timingPoints = listOf(TimingPoint(0.0, 500.0, true)),
            audioSourceType = AudioSourceType.SYNTH_DEMO,
        )
        val engine = GameEngine(map, GameSettings())
        engine.update(995.0, 995.0)
        engine.onLaneDown(0, 1000.0)
        engine.onLaneUp(0, 1040.0)
        engine.onLaneDown(2, 1505.0)
        engine.update(2195.0, 2195.0)
        engine.onLaneUp(2, 2200.0)
        val snap = engine.update(3200.0, 3200.0)

        assertEquals(3, snap.counts[JudgmentType.MAX])
        assertEquals(100.0, snap.accuracy, 0.01)
        assertEquals(1_000_000, snap.score)
        assertTrue(snap.finished)
    }

    @Test
    fun gameEngineAutoplayAchievesFullCombo() {
        val map = Beatmap(
            id = "auto_map",
            title = "Auto",
            artist = "Bot",
            creator = "Bot",
            version = "4K",
            keyCount = 4,
            overallDifficulty = 8.0,
            bpm = 120.0,
            durationMs = 3000L,
            notes = listOf(
                Note(0, 1, 500.0, 500.0),
                Note(1, 3, 900.0, 1400.0),
            ),
            timingPoints = listOf(TimingPoint(0.0, 500.0, true)),
            audioSourceType = AudioSourceType.SYNTH_DEMO,
        )
        val engine = GameEngine(map, GameSettings(activeMods = setOf(GameMod.AUTOPLAY)))
        engine.update(500.0, 500.0)
        engine.update(900.0, 900.0)
        engine.update(1400.0, 1400.0)
        val result = engine.buildResult()
        assertEquals(3, result.maxCombo)
        assertEquals(100.0, result.accuracy, 0.01)
    }

    @Test
    fun youtubeIdParserSupportsStandardShortAndEmbedUrls() {
        assertEquals("dQw4w9WgXcQ", YouTubeController.extractVideoId("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", YouTubeController.extractVideoId("https://youtu.be/dQw4w9WgXcQ?t=42"))
        assertEquals("dQw4w9WgXcQ", YouTubeController.extractVideoId("https://www.youtube.com/embed/dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", YouTubeController.extractVideoId("https://youtube.com/shorts/dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", YouTubeController.extractVideoId("dQw4w9WgXcQ"))
        assertNull(YouTubeController.extractVideoId("https://example.com/notyoutube"))
    }

    @Test
    fun fullSongMusicalChartSpansExactDurationAndIntroOffset() {
        val map = com.example.autochart.AutoCharter.generateProceduralChart(
            id = "yt_full_test",
            title = "Full Song",
            artist = "Test Artist",
            bpm = 140.0,
            durationMs = 270_000L, // 4:30 full song
            keyCount = 4,
            difficulty = com.example.model.AutoChartDifficulty.HARD,
            sourceType = AudioSourceType.YOUTUBE,
            youtubeVideoId = "dQw4w9WgXcQ",
            startOffsetMs = 3500.0,
        )
        assertTrue("First note should respect intro offset", map.notes.first().timeMs >= 3499.0)
        assertTrue("Last note should reach near end of 4:30 song", map.notes.last().endTimeMs >= 255_000.0)
        assertTrue("Full song should generate substantial note count", map.notes.size >= 400)
    }

    @Test
    fun videoAudioExtractorDetectsFormatsAndBuildsValidWavHeader() {
        assertTrue(com.example.audio.VideoAudioExtractor.isVideoSource("gameplay.mp4"))
        assertTrue(com.example.audio.VideoAudioExtractor.isVideoSource("fnf_week1.WEBM"))
        assertTrue(com.example.audio.VideoAudioExtractor.isVideoSource("clip.mkv"))
        assertTrue(com.example.audio.VideoAudioExtractor.isVideoSource("unknown_name", "video/mp4"))
        assertEquals(false, com.example.audio.VideoAudioExtractor.isVideoSource("song.mp3", "audio/mpeg"))

        val dataBytes = 44100L * 2 * 2 // 1 second stereo 16-bit PCM
        val header = com.example.audio.VideoAudioExtractor.buildWavHeader(dataBytes, 44100, 2, 16)
        assertEquals(44, header.size)
        val bb = java.nio.ByteBuffer.wrap(header).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        assertEquals("RIFF", String(header, 0, 4, Charsets.US_ASCII))
        assertEquals((dataBytes + 36L).toInt(), bb.getInt(4))
        assertEquals("WAVE", String(header, 8, 4, Charsets.US_ASCII))
        assertEquals("fmt ", String(header, 12, 4, Charsets.US_ASCII))
        assertEquals(16, bb.getInt(16))
        assertEquals(1.toShort(), bb.getShort(20)) // PCM
        assertEquals(2.toShort(), bb.getShort(22)) // stereo
        assertEquals(44100, bb.getInt(24))
        assertEquals(176400, bb.getInt(28)) // byteRate
        assertEquals(4.toShort(), bb.getShort(32)) // blockAlign
        assertEquals(16.toShort(), bb.getShort(34)) // bitsPerSample
        assertEquals("data", String(header, 36, 4, Charsets.US_ASCII))
        assertEquals(dataBytes.toInt(), bb.getInt(40))
    }

    @Test
    fun localFolderScannerClassifiesSupportedMediaAndFormatsSizes() {
        assertTrue(com.example.data.LocalFolderScanner.isSupportedAudio("track.mp3", "audio/mpeg"))
        assertTrue(com.example.data.LocalFolderScanner.isSupportedAudio("inst.ogg", null))
        assertTrue(com.example.data.LocalFolderScanner.isSupportedAudio("song.flac", null))
        assertTrue(com.example.data.LocalFolderScanner.isSupportedVideo("clip.mp4", "video/mp4"))
        assertTrue(com.example.data.LocalFolderScanner.isSupportedVideo("mv.webm", null))
        assertTrue(com.example.data.LocalFolderScanner.isSupportedChart("map.osz"))
        assertTrue(com.example.data.LocalFolderScanner.isSupportedChart("bopeebo.json"))
        assertEquals(false, com.example.data.LocalFolderScanner.isSupportedChart("readme.txt"))
        assertEquals("512 KB", com.example.data.LocalFolderScanner.formatFileSize(512 * 1024L))
        assertEquals("3.5 MB", com.example.data.LocalFolderScanner.formatFileSize((3.5 * 1024 * 1024).toLong()))
    }
}

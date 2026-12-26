package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

  @Test
  fun `read string from context`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertTrue("Expected non-blank app_name", appName.isNotBlank())
  }

  @Test
  fun fnfParserHandlesMustHitSustainsBpmChangesAndEventNotes() {
    val sampleFnf = """
        {
          "song": {
            "song": "Bopeebo",
            "bpm": 100,
            "notes": [
              {
                "lengthInSteps": 16,
                "mustHitSection": true,
                "sectionNotes": [
                  [0, 0, 0],
                  [250, 2, 400],
                  [500, 4, 0],
                  [600, -1, 0]
                ]
              },
              {
                "lengthInSteps": 16,
                "mustHitSection": false,
                "changeBPM": true,
                "bpm": 150,
                "sectionNotes": [
                  [2400, 5, 300],
                  [2600, 1, 0]
                ]
              }
            ]
          }
        }
    """.trimIndent()

    assertTrue(com.example.parser.FnfParser.looksLikeFnfJson(sampleFnf))

    val bfMap = com.example.parser.FnfParser.parseFnfJson(
        rawText = sampleFnf,
        sourceLabel = "bopeebo-hard.json",
        side = com.example.parser.FnfParser.PlaySide.PLAYER_BF,
    )
    assertNotNull(bfMap)
    bfMap!!
    assertEquals("Bopeebo", bfMap.title)
    assertEquals(4, bfMap.keyCount)
    assertEquals(3, bfMap.notes.size)
    assertEquals(0, bfMap.notes[0].column)
    assertEquals(2, bfMap.notes[1].column)
    assertTrue(bfMap.notes[1].isLongNote)
    assertEquals(650.0, bfMap.notes[1].endTimeMs, 0.01)
    assertEquals(1, bfMap.notes[2].column)
    assertTrue(bfMap.notes[2].isLongNote)
    assertEquals(2700.0, bfMap.notes[2].endTimeMs, 0.01)
    assertEquals(2, bfMap.timingPoints.size)
    assertEquals(400.0, bfMap.timingPoints[1].beatLength, 0.01)

    val oppMap = com.example.parser.FnfParser.parseFnfJson(
        rawText = sampleFnf,
        side = com.example.parser.FnfParser.PlaySide.OPPONENT,
    )
    assertNotNull(oppMap)
    assertEquals(2, oppMap!!.notes.size)
    assertEquals(0, oppMap.notes[0].column)
    assertEquals(1, oppMap.notes[1].column)
  }

  @Test
  fun beatmapMirrorClientParsesManiaSetsAndFiltersNsfwAndNonMania() {
    val sampleJson = """
        [
          {
            "id": 123456,
            "title": "Galaxy Collapse",
            "artist": "Kurokotei",
            "creator": "DoKo",
            "bpm": 270.0,
            "status": "loved",
            "nsfw": false,
            "video": false,
            "play_count": 500000,
            "covers": { "card": "https://assets.ppy.sh/beatmaps/123456/covers/card.jpg" },
            "beatmaps": [
              { "version": "Standard", "mode": "osu", "mode_int": 0, "cs": 4, "difficulty_rating": 9.1, "total_length": 400 },
              { "version": "4K Hard", "mode": "mania", "mode_int": 3, "cs": 4, "difficulty_rating": 4.2, "total_length": 400 },
              { "version": "7K Zenith", "mode": "mania", "mode_int": 3, "cs": 7, "difficulty_rating": 6.8, "total_length": 400 }
            ]
          },
          {
            "id": 999999,
            "title": "Filtered Out",
            "artist": "X",
            "creator": "Y",
            "nsfw": true,
            "beatmaps": [
              { "version": "4K", "mode": "mania", "mode_int": 3, "cs": 4, "difficulty_rating": 3.0, "total_length": 120 }
            ]
          },
          {
            "id": 222222,
            "title": "Standard Only",
            "artist": "Z",
            "creator": "W",
            "nsfw": false,
            "beatmaps": [
              { "version": "Insane", "mode": "osu", "mode_int": 0, "cs": 4, "difficulty_rating": 5.0, "total_length": 180 }
            ]
          }
        ]
    """.trimIndent()

    val parsed = com.example.network.BeatmapMirrorClient.parseSearchJson(sampleJson, "Nerinyan")
    assertEquals(1, parsed.size)
    val set = parsed[0]
    assertEquals(123456L, set.id)
    assertEquals("Galaxy Collapse", set.title)
    assertEquals("loved", set.status)
    assertEquals(listOf(4, 7), set.keyCounts)
    assertEquals(4.2, set.minStars, 0.01)
    assertEquals(6.8, set.maxStars, 0.01)
    assertEquals("Nerinyan", set.mirrorName)
  }
}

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
}

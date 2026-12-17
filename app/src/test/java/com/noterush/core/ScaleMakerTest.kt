package com.noterush.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScaleMakerTest {
    private val flute = FluteConfig()

    @Test fun majorDegrees() {
        assertEquals(listOf(0, 2, 4, 5, 7, 9, 11, 12), ScaleMaker.degrees(0, ScaleType.MAJOR, 1))
        assertEquals(11, ScaleMaker.degrees(0, ScaleType.PENTA_MAJOR, 2).size)
    }

    @Test fun majorFromSaIsComplete() {
        val m = ScaleMaker.make(flute, 0, ScaleType.MAJOR, ScalePattern.UP_DOWN)
        assertTrue(m.missing.isEmpty())
        val notes = SargamParser.parse(m.score.text)
        assertEquals(m.degrees, notes.take(8).map { it.swara!!.semitone + 12 * it.octave })
        assertEquals(0, notes.last().swara!!.semitone + 12 * notes.last().octave)
    }

    @Test fun everyPatternStartsAndEndsOnTonic() {
        for (p in ScalePattern.entries) {
            val notes = ScaleMaker.pattern(ScaleMaker.degrees(0, ScaleType.MAJOR, 1), p)
            assertEquals(p.name, 0, notes.first().first)
            assertEquals(p.name, 0, notes.last().first)
        }
    }

    @Test fun missingNotesDetected() {
        val m = ScaleMaker.make(flute, 1, ScaleType.MAJOR, ScalePattern.UP_DOWN, octaves = 3)
        assertFalse(m.missing.isEmpty())
    }

    @Test fun suggestionsArePlayable() {
        val s = ScaleMaker.suggestions(flute)
        assertTrue(s.isNotEmpty())
        val avail = ScaleMaker.available(flute).toSet()
        s.forEach { sug ->
            SargamParser.parse(sug.score.text).forEach { n -> assertTrue(sug.score.title, n.swara!!.semitone + 12 * n.octave in avail) }
        }
    }

    @Test fun emptyFluteGivesNothing() {
        assertTrue(ScaleMaker.suggestions(flute.copy(fingerings = emptyList())).isEmpty())
    }
}

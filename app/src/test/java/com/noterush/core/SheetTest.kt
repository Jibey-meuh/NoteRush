package com.noterush.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SheetTest {
    private val auClair = """
        # Au clair de la lune
        # 90 BPM
        C4/Au C4/clair C4/de D4/la | E4:2/lu- D4:2/ne |
        C4/mon E4/a- D4/mi D4/Pier- | C4:4/rot
    """.trimIndent()

    @Test fun parsesNotesDurationsAndLyrics() {
        val s = SimpleCode.parse(auClair)
        assertEquals("Au clair de la lune", s.title)
        assertEquals(90, s.bpm)
        assertEquals(listOf(60, 60, 60, 62, 64, 62, 60, 64, 62, 62, 60), s.notes.map { it.midi })
        assertEquals(2.0, s.notes[4].beats, 1e-9)
        assertEquals("lu-", s.notes[4].lyric)
        assertEquals("Au clair de la lune mon ami Pierrot", s.lyricsText())
        assertTrue(s.hasLyrics)
    }

    @Test fun roundTripKeepsEverything() {
        val s = SimpleCode.parse(auClair)
        val again = SimpleCode.parse(SimpleCode.format(s))
        assertEquals(s.title, again.title)
        assertEquals(s.bpm, again.bpm)
        assertEquals(s.notes, again.notes)
    }

    @Test fun acceptsRestsSharpsFlatsFrenchNamesAndTies() {
        val s = SimpleCode.parse("F#4 Bb3:0.5 r:2 Do5 - Sol#3/c'est_à")
        assertEquals(listOf(66, 58, null, 72, 56), s.notes.map { it.midi })
        assertEquals(2.0, s.notes[2].beats, 1e-9)
        assertEquals(2.0, s.notes[3].beats, 1e-9)
        assertEquals("c'est à", s.notes[4].lyric)
        assertNull(s.notes[0].lyric)
        // L'espace d'une syllabe redevient « _ » à l'export
        assertTrue(SimpleCode.format(s).contains("G#3/c'est_à"))
    }

    @Test fun plainLetterNotationStillReads() {
        val s = SimpleCode.parse("C4 D4:0.5 r")
        assertEquals(listOf(60, 62, null), s.notes.map { it.midi })
        assertFalse(s.hasLyrics)
    }

    @Test(expected = SimpleCode.CodeException::class)
    fun rejectsUnknownNote() { SimpleCode.parse("C4 H4") }

    @Test fun fluteScoreBecomesRealPitches() {
        // Bansuri en Mi (Sa = E4 = 64) : S R G .N → E4 F#4 G#4 D#4
        val score = Score("Test", 70, "S R G .N")
        val sheet = Sheet.fromFluteScore(score, 64)
        assertEquals(listOf(64, 66, 68, 63), sheet.notes.map { it.midi })
    }

    @Test fun instrumentTransposesByOctaveIntoItsRange() {
        val high = SimpleCode.parse("C6 D6 E6 G6")
        val voice = Instrument.voice(lowMidi = 48, highMidi = 72) // C3..C5
        val fitted = voice.fit(high)
        assertTrue(fitted.pitched.all { it in 48..72 })
        assertEquals(0, (fitted.pitched.first() - 84) % 12)
        // Déjà dans la plage : pas de changement
        val mid = SimpleCode.parse("C4 E4 G4")
        assertEquals(0, voice.bestShift(mid))
    }

    @Test fun fluteInstrumentRangeComesFromFingerings() {
        val flute = Instrument.flute(FluteConfig())
        assertEquals(InstrumentKind.FLUTE, flute.kind)
        assertTrue(flute.lowMidi < 64 && flute.highMidi > 64)
    }
}

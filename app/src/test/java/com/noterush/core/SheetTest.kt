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

    @Test fun builtInSongsParseWithLyrics() {
        assertEquals(3, SungSongs.all.size)
        SungSongs.all.forEach { assertTrue(it.title, it.hasLyrics); assertTrue(it.notes.all { n -> n.lyric != null }) }
        assertTrue(SungSongs.all[0].lyricsText().startsWith("Au clair de la lune mon ami Pierrot"))
    }

    @Test fun relativeScoreKeepsOneNotePerNote() {
        val s = SungSongs.all[1]
        val score = s.relativeTo(Instrument.VIRTUAL_SA)
        assertEquals(s.notes.size, score.notes.size)
        assertEquals(s.notes.map { it.midi }, Sheet.fromFluteScore(score, Instrument.VIRTUAL_SA).notes.map { it.midi })
    }

    @Test fun fluteViewAndEditKeepLyricsAndFavorite() {
        val flute = FluteConfig()   // bansuri en Mi
        val sheet = SungSongs.all[0].copy(favorite = true)
        val score = sheet.toFluteScore(flute)
        assertEquals(sheet.notes.size, score.notes.size)
        val edited = Sheet.updatedFrom(sheet, score.copy(title = "Nouveau titre"), flute.saMidi)
        assertEquals(sheet.id, edited.id)
        assertTrue(edited.favorite)
        assertEquals(sheet.lyrics, edited.lyrics)
        assertEquals("Nouveau titre", edited.title)
    }

    @Test fun voicePlayConfigRecognisesEveryNoteOfTheRange() {
        val voice = Instrument.voice(48, 72)
        val cfg = voice.playConfig()
        assertEquals(25, cfg.fingerings.size)
        for (m in 48..72) {
            val hz = 440.0 * Math.pow(2.0, (m - 69) / 12.0)
            val match = NoteMatcher.match(hz, cfg, 30)!!
            assertEquals(m, Instrument.VIRTUAL_SA + match.fingering.semitonesFromSa)
        }
    }

    @Test fun medalsNeedPitchAndRhythm() {
        fun s(p: Int, r: Int, fin: Boolean = true) = PlaySession("2026-12-17", "x", 100, p, r, 10, 10, 5, 3, 60, fin, "voice")
        assertEquals("🥇", Progress.medal(s(90, 86)))
        assertEquals("🥈", Progress.medal(s(90, 72)))
        assertEquals("🥉", Progress.medal(s(55, 99)))
        assertNull(Progress.medal(s(40, 99)))
        assertNull(Progress.medal(s(99, 99, fin = false)))
    }

    @Test fun withLyricsReplacesOnlyWhenSizesMatch() {
        val s = SimpleCode.parse("C4 D4 E4")
        assertEquals(listOf("Do", "ré", null), s.withLyrics(listOf("Do", "ré", " ")).lyrics)
        assertEquals(s, s.withLyrics(listOf("x")))
    }

    @Test fun fluteWithoutAnyNoteDoesNotCrash() {
        val empty = FluteConfig(fingerings = emptyList())
        val score = SungSongs.all[0].toFluteScore(empty)
        assertEquals(SungSongs.all[0].notes.size, score.notes.size)
        val fitted = Transposer.fit(SungSongs.all[1].toMelody(), empty)
        assertTrue(fitted.approximatedNotes > 0)
        Repertoire.scales(empty)
        Instrument.flute(empty)
    }

    @Test fun aiAnswerWithLyricsKeepsThemUpToTheEditor() {
        val answer = """{"title": "Au clair", "bpm": 90, "notes": [
            {"p": "C4", "d": 1, "l": "Au"}, {"p": "C4", "d": 1, "l": "clair"}, {"p": "rest", "d": 1},
            {"p": "E4", "d": 2, "l": "lu-"}, {"p": "D4", "d": 2, "l": "ne"}, {"p": "C4", "d": 1}]}"""
        val m = AiScoreParser.parse(answer)
        assertEquals(listOf("Au", "clair", null, "lu-", "ne", null), m.notes.map { it.lyric })
        val fitted = Transposer.direct(m, FluteConfig())
        assertEquals(m.notes.size, fitted.score.notes.size)
        assertEquals(m.notes.map { it.lyric }, fitted.lyrics)
        // Sans paroles : pas de liste
        assertNull(Transposer.direct(SimpleCode.parse("C4 D4").toMelody(), FluteConfig()).lyrics)
    }

    @Test fun musicXmlLyricsAreRead() {
        val xml = """<?xml version="1.0"?><score-partwise><part id="P1"><measure number="1">
            <attributes><divisions>1</divisions></attributes>
            <note><pitch><step>C</step><octave>4</octave></pitch><duration>1</duration><voice>1</voice>
              <lyric number="1"><syllabic>begin</syllabic><text>Frè</text></lyric></note>
            <note><pitch><step>D</step><octave>4</octave></pitch><duration>1</duration><voice>1</voice>
              <lyric number="1"><syllabic>end</syllabic><text>re</text></lyric></note>
            <note><rest/><duration>2</duration><voice>1</voice></note>
            </measure></part></score-partwise>"""
        val m = MusicXmlParser.parse(xml.toByteArray(), "x")
        assertEquals(listOf("Frè-", "re", null), m.notes.map { it.lyric })
    }
}

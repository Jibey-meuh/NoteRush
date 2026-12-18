package com.noterush.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AdaptTest {
    private val flute = FluteConfig()
    private val avail get() = flute.fingerings.map { flute.saMidi + it.semitonesFromSa }.toSet()

    @Test fun adaptKeepsNotesAndUsesFluteNotesOnly() {
        val sheet = SimpleCode.parse("# Test\nC4/Au C4/clair C4/de D4/la E4:2/lu- D4:2/ne C#4 F4 G#5")
        val (copy, fitted) = sheet.adaptedToFlute(flute)
        assertTrue(copy.title, copy.title.startsWith("Test (adapté pour "))
        assertEquals(sheet.notes.size, copy.notes.size)
        assertEquals("Au", copy.notes[0].lyric)
        copy.notes.mapNotNull { it.midi }.forEach { assertTrue("$it", it in avail) }
        assertTrue(fitted.approximatedNotes >= 0)
    }

    @Test fun scaleInFluteKeyIsNotChanged() {
        val m = flute.saMidi
        val sheet = Sheet("x", "Gamme", 90, listOf(0, 2, 4, 5, 7).map { MusicNote(m + it, 1.0) })
        val (copy, fitted) = sheet.adaptedToFlute(flute)
        assertEquals(0, fitted.shiftSemitones)
        assertEquals(sheet.notes.map { it.midi }, copy.notes.map { it.midi })
    }

    @Test fun inventedTuneFromAiIsSnapped() {
        val s = TuneMaker.fromAi("""{"title":"Le petit pont","bpm":85,"code":"C4 D4 E4:2 | F#4 G4 A4:2 | C#7"}""", flute)
        assertEquals("Le petit pont (inventé)", s.title)
        assertEquals(85, s.bpm)
        s.notes.mapNotNull { it.midi }.forEach { assertTrue(it in avail) }
    }

    @Test fun randomTuneEndsOnTonic() {
        repeat(20) { i ->
            val s = TuneMaker.random(flute, kotlin.random.Random(i))
            assertTrue(s.notes.size >= 16)
            assertEquals(0, Math.floorMod(s.notes.last().midi!! - flute.saMidi, 12))
            s.notes.forEach { assertTrue(it.midi!! in avail) }
        }
    }

    @Test fun unplayableScaleStillMade() {
        val m = ScaleMaker.make(flute, 1, ScaleType.CHROMATIC, ScalePattern.UP_DOWN, 2)
        assertTrue(m.missing.isNotEmpty())
        assertTrue(SargamParser.parse(m.score.text).isNotEmpty())
    }
}

class AiLinesTest {
    @Test fun overviewAndMerge() {
        val o = AiScoreParser.parseOverview("<think>hmm</think>```json\n{\"title\":\"Valse\",\"bpm\":100,\"systems\":3,\"clef\":\"treble\",\"key\":\"1 sharp\"}\n```")
        assertEquals(3, o.systems)
        val p = AiScoreParser.systemPrompt(2, 3, o)
        assertTrue(p.contains("line (system) number 2 of 3"))
        assertTrue(p.contains("1 sharp"))
        val a = AiScoreParser.parse("""{"notes":[{"p":"C4","d":1},{"p":"D4","d":1}]}""")
        val b = AiScoreParser.parse("""{"notes":[{"p":"E4","d":2}]}""")
        val m = AiScoreParser.merge(o, listOf(a, b))
        assertEquals("Valse", m.title); assertEquals(100, m.bpm)
        assertEquals(listOf(60, 62, 64), m.notes.map { it.midi })
    }
}

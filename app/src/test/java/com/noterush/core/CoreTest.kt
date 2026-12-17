package com.noterush.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sin

class CoreTest {
    private val sr = 44100
    private val n = 2048

    /** Son de flûte simulé : fondamentale + un peu d'harmoniques + souffle. */
    private fun fluteTone(hz: Double, amp: Double = 0.3): FloatArray {
        val rnd = java.util.Random(1)
        return FloatArray(n) { i ->
            val t = i.toDouble() / sr
            (amp * (sin(2 * PI * hz * t) + 0.3 * sin(4 * PI * hz * t) + 0.1 * sin(6 * PI * hz * t)) +
                0.01 * rnd.nextGaussian()).toFloat()
        }
    }

    @Test fun yinDetectsBansuriRange() {
        val yin = Yin(sr, n)
        for (hz in listOf(196.0, 247.0, 329.63, 440.0, 659.25, 987.77, 1318.5)) {
            val r = yin.detect(fluteTone(hz))
            assertNotNull("pas de détection à $hz", r)
            val cents = abs(NoteMatcher.centsBetween(r!!.hz, hz))
            assertTrue("$hz détecté à ${r.hz} ($cents cents)", cents < 5)
        }
    }

    @Test fun yinIgnoresSilence() {
        assertNull(Yin(sr, n).detect(FloatArray(n)))
    }

    @Test fun saFrequencyForEBansuri() {
        val c = FluteConfig()  // Sa = Mi4
        assertEquals(329.63, c.saHz, 0.01)
    }

    @Test fun matcherFindsFingeringAndCents() {
        val c = FluteConfig()
        // Pa médium = Si4 (≈ 493.88 Hz), joué 10 cents trop haut
        val hz = 493.88 * 2.0.pow(10 / 1200.0)
        val m = NoteMatcher.match(hz, c)!!
        assertEquals(Swara.PA, m.fingering.swara)
        assertEquals(Octave.MADHYA, m.fingering.octave)
        assertEquals(10, m.cents)
    }

    @Test fun matcherUsesCalibrationOffset() {
        val base = FluteConfig()
        val tweaked = base.copy(fingerings = base.fingerings.map {
            if (it.swara == Swara.GA && it.octave == 0) it.copy(centsOffset = 20) else it
        })
        val gaHz = base.saHz * 2.0.pow(4 / 12.0) * 2.0.pow(20 / 1200.0)
        assertEquals(0, NoteMatcher.match(gaHz, tweaked)!!.cents)
        assertEquals(20, NoteMatcher.match(gaHz, base)!!.cents)
    }

    @Test fun sixHoleConfigDropsLowMa() {
        val f = DefaultFingerings.forHoles(6)
        assertTrue(f.all { it.holes.size == 6 })
        assertNull(f.firstOrNull { it.swara == Swara.MA && it.octave == Octave.MANDRA })
        assertNotNull(f.firstOrNull { it.swara == Swara.SA && it.octave == 0 })
    }

    @Test fun parserHandlesNotation() {
        val notes = SargamParser.parse("S R:0.5 g - | .P 'S N' _ M:2 # commentaire\n d")
        assertEquals(
            listOf(
                ScoreNote(Swara.SA, 0, 1.0),
                ScoreNote(Swara.RE, 0, 0.5),
                ScoreNote(Swara.GA_KOMAL, 0, 2.0),
                ScoreNote(Swara.PA, -1, 1.0),
                ScoreNote(Swara.SA, 1, 1.0),
                ScoreNote(Swara.NI, 1, 1.0),
                ScoreNote(null, 0, 1.0),
                ScoreNote(Swara.MA_TIVRA, 0, 2.0),
                ScoreNote(Swara.DHA_KOMAL, 0, 1.0),
            ),
            notes,
        )
        assertEquals(notes, SargamParser.parse(SargamParser.format(notes)))
    }

    @Test fun sampleScoresParse() {
        SampleScores.all.forEach { assertTrue(it.title, it.notes.isNotEmpty()) }
    }

    @Test fun engineScoresHitsAndWaits() {
        val notes = SargamParser.parse("S R").timed()
        val e = PlayEngine(notes, bpm = 60)
        e.update(2.0, null)              // lead-in de 2 temps
        repeat(10) { e.update(0.1, Swara.SA to 0) }  // Sa bien joué pendant 1 temps
        repeat(10) { e.update(0.1, null) }           // Re raté
        assertTrue(e.finished)
        assertTrue(e.isHit(0))
        assertTrue(!e.isHit(1))
        assertEquals(50, e.scorePercent())

        val w = PlayEngine(notes, bpm = 60, waitMode = true)
        w.update(2.0, null)
        repeat(30) { w.update(0.1, null) }           // personne ne joue : on attend
        assertEquals(0, w.currentIndex())
        assertTrue(w.isWaitingOn(0))
        w.update(0.1, Swara.SA to 0)
        assertTrue(!w.isWaitingOn(0))
    }

    @Test fun noteNamesFollowSetting() {
        val sa = 64 // Mi4
        assertEquals("Re", NoteNames.pitchName(Swara.RE, sa, NoteNaming.SARGAM))
        assertEquals("Fa#", NoteNames.pitchName(Swara.RE, sa, NoteNaming.SOLFEGE))
        assertEquals("F#", NoteNames.pitchName(Swara.RE, sa, NoteNaming.LETTERS))
        assertEquals("Si", NoteNames.pitchName(Swara.PA, sa, NoteNaming.SOLFEGE))
        assertEquals("Mi4", NoteNames.tonic(sa, NoteNaming.SOLFEGE))
        assertEquals("Sa (Mi4)", NoteNames.tonic(sa, NoteNaming.SARGAM))
        val notes = SargamParser.parse("S R _ S'")
        assertEquals("Mi4  Fa#4  –  Mi5", NoteNames.preview(notes, sa, NoteNaming.SOLFEGE))
    }
}

package com.noterush.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class ImportTest {
    private val flute = FluteConfig() // Sa = Mi4 (64), 7 trous

    /** Fabrique un petit fichier MIDI : mélodie sur le canal 0, accompagnement grave sur le canal 1. */
    private fun midiFile(): ByteArray {
        fun vl(v: Int): ByteArray {
            var x = v; val out = mutableListOf(x and 0x7F); x = x shr 7
            while (x > 0) { out.add(0, (x and 0x7F) or 0x80); x = x shr 7 }
            return out.map { it.toByte() }.toByteArray()
        }
        val trk = ByteArrayOutputStream()
        fun ev(delta: Int, vararg b: Int) { trk.write(vl(delta)); b.forEach { trk.write(it) } }
        ev(0, 0xFF, 0x51, 3, 0x07, 0xA1, 0x20) // 120 BPM
        // Do Ré Mi (C4 D4 E4), noires (480 ticks), avec un accord grave en même temps
        ev(0, 0x91, 48, 80)          // basse C3 canal 1
        ev(0, 0x90, 60, 90); ev(480, 0x80, 60, 0)
        ev(0, 0x90, 62, 90); ev(480, 0x80, 62, 0)
        ev(240, 0x90, 64, 90); ev(960, 0x80, 64, 0)   // silence d'une croche puis Mi blanche
        ev(0, 0x81, 48, 0)
        ev(0, 0xFF, 0x2F, 0)
        val t = trk.toByteArray()
        val f = ByteArrayOutputStream()
        f.write("MThd".toByteArray()); f.write(byteArrayOf(0, 0, 0, 6, 0, 0, 0, 1, 0x01, 0xE0.toByte()))
        f.write("MTrk".toByteArray())
        f.write(byteArrayOf((t.size shr 24).toByte(), (t.size shr 16).toByte(), (t.size shr 8).toByte(), t.size.toByte()))
        f.write(t)
        return f.toByteArray()
    }

    @Test fun noteNames() {
        assertEquals(60, NoteParsing.midiFromName("C4"))
        assertEquals(78, NoteParsing.midiFromName("F#5"))
        assertEquals(58, NoteParsing.midiFromName("Bb3"))
        assertEquals(62, NoteParsing.midiFromName("Ré4"))
        assertEquals(67, NoteParsing.midiFromName("Sol4"))
    }

    @Test fun midiMelodyExtracted() {
        val m = MidiParser.parse(midiFile())
        assertEquals(120, m.bpm)
        assertEquals(listOf(60, 62, null, 64), m.notes.map { it.midi })
        assertEquals(listOf(1.0, 1.0, 0.5, 2.0), m.notes.map { it.beats })
    }

    @Test fun transposeToFluteKey() {
        // Do majeur -> sur une flûte en Mi, il faut +4 demi-tons : Do Ré Mi = Sa Re Ga
        val fit = Transposer.fit(MidiParser.parse(midiFile()), flute)
        assertEquals(4, fit.shiftSemitones)
        assertEquals("S R _:0.5 G:2", fit.score.text)
        assertEquals(0, fit.foldedNotes)
    }

    @Test fun outOfRangeNotesFolded() {
        // Mélodie en Mi, mais une note très aiguë (Mi7) qui n'existe pas sur la flûte
        val mel = Melody("t", 80, listOf(64, 66, 68, 69, 71, 100).map { MelodyNote(it, 1.0) })
        val fit = Transposer.fit(mel, flute)
        assertEquals(1, fit.foldedNotes)
        assertEquals(0, fit.approximatedNotes)
        assertTrue(fit.report().isNotBlank())
    }

    @Test fun musicXml() {
        val xml = """<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE score-partwise PUBLIC "-//Recordare//DTD MusicXML 4.0 Partwise//EN" "http://www.musicxml.org/dtds/partwise.dtd">
<score-partwise version="4.0">
  <work><work-title>Petit air</work-title></work>
  <part-list><score-part id="P1"><part-name>Flute</part-name></score-part></part-list>
  <part id="P1">
    <measure number="1">
      <attributes><divisions>2</divisions></attributes>
      <direction><sound tempo="96"/></direction>
      <note><pitch><step>E</step><octave>4</octave></pitch><duration>2</duration><voice>1</voice></note>
      <note><pitch><step>F</step><alter>1</alter><octave>4</octave></pitch><duration>1</duration><voice>1</voice></note>
      <note><chord/><pitch><step>A</step><octave>4</octave></pitch><duration>1</duration><voice>1</voice></note>
      <note><rest/><duration>1</duration><voice>1</voice></note>
      <note><pitch><step>B</step><octave>4</octave></pitch><duration>2</duration><tie type="start"/><voice>1</voice></note>
    </measure>
    <measure number="2">
      <note><pitch><step>B</step><octave>4</octave></pitch><duration>2</duration><tie type="stop"/><voice>1</voice></note>
    </measure>
  </part>
</score-partwise>"""
        val m = MusicXmlParser.parse(xml.toByteArray())
        assertEquals("Petit air", m.title)
        assertEquals(96, m.bpm)
        assertEquals(listOf(64, 66, null, 71), m.notes.map { it.midi })
        assertEquals(listOf(1.0, 0.5, 0.5, 2.0), m.notes.map { it.beats })
        val fit = ScoreImporter.import("air.musicxml", xml.toByteArray(), flute)
        assertEquals("S R:0.5 _:0.5 P:2", fit.score.text)
    }

    @Test fun aiAnswer() {
        val m = AiScoreParser.parse("""```json
{"title":"Au clair de la lune","bpm":90,"notes":[{"p":"C4","d":1},{"p":"C4","d":1},{"p":"C4","d":1},{"p":"D4","d":1},{"p":"E4","d":2},{"p":"D4","d":2},{"p":"rest","d":1}]}
```""")
        assertEquals("Au clair de la lune", m.title)
        assertEquals(7, m.notes.size)
        val fit = Transposer.fit(m, flute)
        assertEquals("S S S R G:2 R:2 _", fit.score.text)
    }

    @Test(expected = AiScoreParser.AiException::class)
    fun aiError() { AiScoreParser.parse("""{"error":"pas de partition"}""") }
}

class SoundTest {
    @Test fun metronomeAndNoteEvents() {
        val e = PlayEngine(SargamParser.parse("S R:2 G").timed(), bpm = 60)
        assertEquals(listOf(-1, 0, 1), e.beatsCrossed(-2.0, 1.2))
        assertEquals(listOf(0, 1), e.notesStarting(-0.5, 1.0))
        assertEquals(listOf(2), e.notesStarting(1.0, 3.0))
    }

    @Test fun voicesRenderAndEnd() {
        val sr = 8000
        val mixer = Mixer()
        mixer.add(BufferVoice(Sounds.woodClick(sr, true), 1f))
        mixer.add(FluteVoice(440.0, 0.2, sr, 0.5f))
        mixer.add(SampleVoice(FloatArray(800) { 0.1f }, 0.3, sr, 1f))  // échantillon court, note plus longue : boucle
        val buf = FloatArray(512)
        var maxAbs = 0f
        repeat(20) { mixer.render(buf, buf.size); buf.forEach { maxAbs = maxOf(maxAbs, kotlin.math.abs(it)) } }
        assertTrue(maxAbs in 0.05f..1f)
        mixer.render(buf, buf.size)
        assertTrue(buf.all { it == 0f })   // tout est fini après ~1,3 s
    }
}

class ScoringTest {
    @Test fun perfectLateAndMissedNotes() {
        val notes = SargamParser.parse("S R G P").timed()
        val sc = PerformanceScorer(notes, 40)
        val step = 0.05
        var beat = 0.0
        fun play(until: Double, heard: Pair<Swara, Int>?, cents: Int) {
            while (beat < until - 1e-9) { sc.observe(beat, step, heard, cents); beat += step }
        }
        play(1.0, Swara.SA to 0, 3)      // Sa : juste et à l'heure
        play(1.6, null, 0)               // Re : attaqué en retard...
        play(2.0, Swara.RE to 0, 25)     // ... et un peu faux
        play(3.0, null, 0)               // Ga : pas joué
        play(4.0, Swara.PA to 0, 2)      // Pa : juste
        val res = sc.finalizeUpTo(4.0)
        assertEquals(listOf(Grade.PERFECT, Grade.GOOD, Grade.MISS, Grade.PERFECT), res.map { it.grade })
        assertEquals(1, res[3].combo)     // le combo repart de zéro après le raté
        assertEquals(2, sc.maxCombo)
        assertTrue(res[0].quality > res[1].quality)
        assertEquals(sc.total, res.sumOf { it.points })
        val s = sc.summary()
        assertEquals(2, s.perfect); assertEquals(3, s.played); assertEquals(4, s.count)
    }
}

class HoleByHoleTest {
    @org.junit.Test
    fun stepsMeasureAndApply() {
        val steps = HoleByHole.steps(7)
        org.junit.Assert.assertEquals(8, steps.size)
        org.junit.Assert.assertTrue(steps.first().all { it == HoleState.CLOSED })
        org.junit.Assert.assertEquals(HoleState.OPEN, steps[1][6])
        org.junit.Assert.assertTrue(steps.last().all { it == HoleState.OPEN })

        val flute = FluteConfig()
        // Sa médium joué 10 cents trop haut, avec 3 trous bouchés
        val hz = flute.saHz * Math.pow(2.0, 10.0 / 1200)
        val m = HoleByHole.measure(flute, hz, steps[4])
        org.junit.Assert.assertEquals(Swara.SA, m.swara)
        org.junit.Assert.assertEquals(Octave.MADHYA, m.octave)
        org.junit.Assert.assertEquals(10, m.centsOffset)
        val (updated, added) = HoleByHole.applyTo(flute, m)
        org.junit.Assert.assertFalse(added)
        org.junit.Assert.assertEquals(flute.fingerings.size, updated.fingerings.size)
        // Un doigté inconnu est ajouté
        val odd = HoleByHole.measure(flute, flute.saHz / 2, List(7) { if (it == 0) HoleState.OPEN else HoleState.CLOSED })
        org.junit.Assert.assertEquals(Octave.MANDRA, odd.octave)
        org.junit.Assert.assertTrue(HoleByHole.applyTo(flute, odd).second)
    }
}

class StableExtractTest {
    @org.junit.Test
    fun keepsSteadyMiddle() {
        val sr = 44100
        // 0,5 s de silence, attaque bruyante 0,4 s, puis note régulière 2 s, puis fin qui baisse
        val data = FloatArray(sr * 4) { i ->
            val t = i.toDouble() / sr
            val amp = when {
                t < 0.5 -> 0.0
                t < 0.9 -> 0.8 * kotlin.math.abs(kotlin.math.sin(t * 40))
                t < 2.9 -> 0.5
                t < 3.4 -> 0.5 * (3.4 - t) / 0.5
                else -> 0.0
            }
            (amp * kotlin.math.sin(2 * Math.PI * 440 * t)).toFloat()
        }
        val r = StableExtract.find(data, sr, 1.5)!!
        val start = r.first.toDouble() / sr
        val end = (r.first + r.second).toDouble() / sr
        org.junit.Assert.assertTrue("début $start", start >= 0.85)
        org.junit.Assert.assertTrue("fin $end", end <= 3.0)
        org.junit.Assert.assertEquals(1.5, r.second.toDouble() / sr, 0.05)
    }
}

class AbcAndRepertoireTest {
    @org.junit.Test
    fun abcKeyRepeatsAndRhythm() {
        org.junit.Assert.assertEquals(mapOf('F' to 1, 'C' to 1), AbcParser.keySignature("D"))
        org.junit.Assert.assertEquals(mapOf('F' to 1), AbcParser.keySignature("Em"))
        org.junit.Assert.assertEquals(mapOf('F' to 1), AbcParser.keySignature("Ador"))
        org.junit.Assert.assertEquals(mapOf('B' to -1), AbcParser.keySignature("Gm").let { it.filterValues { v -> v < 0 }.filterKeys { k -> k == 'B' } })
        val abc = """
            X:1
            T:Essai
            M:4/4
            L:1/8
            K:D
            |:DE F2 A>B c2-|c4 z4:|
        """.trimIndent()
        val m = AbcParser.parse(abc)
        org.junit.Assert.assertEquals("Essai", m.title)
        // D E F# A B C# (liée) + silence, deux fois
        val pitches = m.notes.mapNotNull { it.midi }
        org.junit.Assert.assertEquals(listOf(62, 64, 66, 69, 71, 73, 62, 64, 66, 69, 71, 73), pitches)
        org.junit.Assert.assertEquals(0.75, m.notes[3].beats, 1e-9)   // A> = 1,5 croche
        org.junit.Assert.assertEquals(0.25, m.notes[4].beats, 1e-9)
        org.junit.Assert.assertEquals(3.0, m.notes[5].beats, 1e-9)    // c2-c4 lié
        // 1re et 2e fins
        val e = AbcParser.parseBody("|:C D|1 E:|2 F|", emptyMap(), 1.0).mapNotNull { it.midi }
        org.junit.Assert.assertEquals(listOf(60, 62, 64, 60, 62, 65), e)
    }

    @org.junit.Test
    fun suggestionsForDefaultFlute() {
        val flute = FluteConfig()
        val t = Repertoire.tunes(flute)
        org.junit.Assert.assertTrue(t.size >= 7)
        org.junit.Assert.assertTrue(t.count { it.level != Playability.NO } >= 6)
        val s = Repertoire.scales(flute)
        org.junit.Assert.assertTrue(s.any { it.score.title.startsWith("Bhupali") && it.level != Playability.NO })
        s.filter { it.level != Playability.NO }.forEach { SargamParser.parse(it.score.text) }
    }
}

class SheetMusicTest {
    @org.junit.Test
    fun measuresAndAbcRoundTrip() {
        val score = Score("Essai", 80, "S R:2.5 G:0.5 | m:3 P | M M m _ | .N S'")
        val bars = SheetMusic.measures(score.notes, 64, 4)
        bars.dropLast(1).forEach { b -> org.junit.Assert.assertEquals(4.0, b.sumOf { it.beats }, 1e-9) }
        org.junit.Assert.assertEquals(listOf(2.0, 0.5), SheetMusic.split(2.5))
        val abc = SheetMusic.toAbc(score, 64, 4)
        val back = AbcParser.parse(abc)
        val orig = score.notes.map { n -> n.swara?.let { 64 + it.semitone + 12 * n.octave } to n.beats }
        val got = back.notes.map { it.midi to it.beats }
        org.junit.Assert.assertEquals(orig, got)
    }
}

class ProgressTest {
    @org.junit.Test
    fun levelsStreaksAchievements() {
        val today = java.time.LocalDate.of(2026, 12, 16)
        fun s(day: Long, pts: Int, pitch: Int, rhythm: Int, combo: Int = 3, fin: Boolean = true) =
            PlaySession(today.minusDays(day).toString(), "Air", pts, pitch, rhythm, 18, 20, 5, combo, 300, fin)
        val d = ProgressData(listOf(s(3, 500, 50, 40), s(2, 900, 70, 60), s(1, 1500, 85, 82, 12), s(0, 1800, 92, 88, 26)))
        org.junit.Assert.assertEquals(4, Progress.streak(d, today))
        org.junit.Assert.assertEquals(4, Progress.bestStreak(d))
        val xp = Progress.xp(d)
        org.junit.Assert.assertTrue(Progress.level(xp) >= 2)
        org.junit.Assert.assertTrue(xp >= Progress.xpFor(Progress.level(xp)) && xp < Progress.xpFor(Progress.level(xp) + 1))
        val (a, b) = Progress.startVsNow(d)!!
        org.junit.Assert.assertTrue(b > a)
        val ach = Progress.achievements(d, today).filter { it.unlocked }.map { it.id }
        org.junit.Assert.assertTrue(ach.containsAll(listOf("first", "finish", "streak3", "combo10", "combo25", "pitch90", "master1")))
        org.junit.Assert.assertNotNull(Progress.dailyChallenge(d, listOf("Air", "Autre"), today))
        org.junit.Assert.assertEquals(14, Progress.lastDays(d, today).size)
        // Air trouvé en ligne : conversion en Sa = Do puis proposition
        val m = Melody("Test", 90, listOf(MelodyNote(62, 1.0), MelodyNote(64, 1.0), MelodyNote(null, 1.0), MelodyNote(67, 2.0)))
        val sc = Repertoire.toCSargam(m)
        org.junit.Assert.assertEquals("R G _ P:2", sc.text)
        org.junit.Assert.assertTrue(Repertoire.tunes(FluteConfig(), listOf(sc)).any { it.score.title == "Test" })
    }
}

class NearestFingeringTest {
    @org.junit.Test
    fun nearestWhenMissing() {
        val f = FluteConfig()
        // Re komal aigu n'existe pas : on prend la note voisine la plus proche
        org.junit.Assert.assertNull(f.fingeringFor(Swara.RE_KOMAL, Octave.TAR))
        val n = f.nearestFingering(Swara.RE_KOMAL, Octave.TAR)!!
        org.junit.Assert.assertEquals(Swara.RE_KOMAL, n.swara)   // même note, autre octave
        org.junit.Assert.assertEquals(f.fingeringFor(Swara.SA, Octave.MADHYA), f.nearestFingering(Swara.SA, Octave.MADHYA))
    }
}

class SeekTest {
    @org.junit.Test
    fun seekSkipsWithoutMissing() {
        val notes = Score("t", 60, "S R G m P D N S'").notes.timed()
        val e = PlayEngine(notes, 60)
        val sc = PerformanceScorer(notes)
        e.seek(4.0)
        sc.seek(4.0)
        org.junit.Assert.assertEquals(4.0, e.beat, 1e-9)
        org.junit.Assert.assertTrue(sc.finalizeUpTo(5.0).size == 1)   // seule la note 5 (P) compte
        org.junit.Assert.assertEquals(4, sc.summary().count)
        e.seek(-10.0); org.junit.Assert.assertEquals(-2.0, e.beat, 1e-9)
    }
}

class HoleByHoleOctaveTest {
    @org.junit.Test
    fun octaveAnchoredAndTonic() {
        val f = FluteConfig()   // Sa = Mi4
        val sa = List(7) { if (it < 3) HoleState.CLOSED else HoleState.OPEN }
        // le micro entend le Sa une octave trop haut : on garde Sa médium
        val m = HoleByHole.measure(f, f.saHz * 2, sa)
        org.junit.Assert.assertEquals(Swara.SA, m.swara)
        org.junit.Assert.assertEquals(Octave.MADHYA, m.octave)
        // flûte réelle en Ré (2 demi-tons plus bas) : tonalité proposée = Ré4 (62)
        val hz = f.saHz / Math.pow(2.0, 2 / 12.0)
        org.junit.Assert.assertEquals(62, HoleByHole.suggestTonic(f, mapOf(sa to hz)))
        org.junit.Assert.assertNull(HoleByHole.suggestTonic(f, mapOf(sa to f.saHz)))
    }
}

class FluteTypesTest {
    @org.junit.Test fun everyTypeHasAConsistentMediumOctave() {
        for (t in FluteType.entries) {
            val f = DefaultFingerings.forType(t)
            org.junit.Assert.assertTrue(t.name, f.all { it.holes.size == t.holeCount })
            org.junit.Assert.assertEquals(t.holeCount, t.holeNames.size)
            val med = f.filter { it.octave == Octave.MADHYA }.map { it.swara }.toSet()
            org.junit.Assert.assertTrue("$t lacks Sa", Swara.SA in med)
            for (sw in listOf(Swara.RE, Swara.GA, Swara.MA, Swara.PA, Swara.DHA, Swara.NI))
                org.junit.Assert.assertTrue("$t lacks $sw", sw in med)
            // Pas deux doigtés identiques (mêmes trous, même souffle)
            org.junit.Assert.assertEquals(t.name, f.size, f.map { it.holes to it.breath }.distinct().size)
        }
    }

    @org.junit.Test fun whistleExpectedIsUsedForMeasure() {
        val fl = FluteConfig(type = FluteType.TIN_WHISTLE, holeCount = 6, saMidi = 74, fingerings = DefaultFingerings.forType(FluteType.TIN_WHISTLE))
        val all = List(6) { HoleState.CLOSED }
        // Le micro entend le Ré une octave trop bas : on garde Sa médium
        val m = HoleByHole.measure(fl, fl.saHz / 2, all)
        org.junit.Assert.assertEquals(Swara.SA, m.swara); org.junit.Assert.assertEquals(0, m.octave)
        val hi = HoleByHole.measure(fl, fl.saHz * 2, all, Breath.STRONG)
        org.junit.Assert.assertEquals(1, hi.octave)
    }
}

class TuningTest {
    @org.junit.Test fun suggestsTonicAndCents() {
        val f = FluteConfig() // réglée en Mi4
        // Flûte réelle en Ré4, 20 cents trop haute
        val sa = 62.2
        fun hz(m: Double) = 440.0 * Math.pow(2.0, (m - 69) / 12)
        val heard = listOf(hz(sa) to 0, hz(sa + 2) to 2, hz(sa + 4) to 4, hz(sa + 7 + 0.05) to 7)
        val (midi, cents) = HoleByHole.suggestTuning(f, heard)
        org.junit.Assert.assertEquals(62, midi)
        org.junit.Assert.assertTrue("$cents", cents in 18..25)
        val (m2, c2) = HoleByHole.suggestTuning(f, listOf(hz(64.0) to 0))
        org.junit.Assert.assertEquals(64, m2); org.junit.Assert.assertEquals(0, c2)
    }

    @org.junit.Test fun secondaryNaming() {
        try {
            NoteNames.secondary = NoteNaming.LETTERS
            org.junit.Assert.assertEquals("Ré4(D4)", NoteNames.display(Swara.RE, 0, 60, NoteNaming.SOLFEGE))
            org.junit.Assert.assertEquals("Ré(D)", NoteNames.pitchName(Swara.RE, 60, NoteNaming.SOLFEGE))
            NoteNames.secondary = NoteNaming.SOLFEGE
            org.junit.Assert.assertEquals("Ré4", NoteNames.display(Swara.RE, 0, 60, NoteNaming.SOLFEGE))
        } finally { NoteNames.secondary = null }
    }
}

class DifficultyTest {
    /** Points d'une note jouée juste, attaquée à [late] temps après le début. */
    private fun points(d: Difficulty, late: Double): Int {
        val notes = SargamParser.parse("S").timed()
        val sc = PerformanceScorer(notes, 40, difficulty = d)
        val step = 0.05
        var beat = 0.0
        while (beat < 1.0 - 1e-9) {
            val heard = if (beat >= late) Swara.SA to 0 else null
            sc.observe(beat, step, heard, 0)
            beat += step
        }
        return sc.finalizeUpTo(1.0).single().points
    }

    @Test fun perfectTimingPaysMostOnHardLeastOnEasy() {
        val e = points(Difficulty.EASY, 0.0); val m = points(Difficulty.MEDIUM, 0.0); val h = points(Difficulty.HARD, 0.0)
        assertTrue("easy $e medium $m hard $h", e < m && m < h)
    }

    @Test fun easyForgivesALateAttack() {
        assertTrue(points(Difficulty.EASY, 0.3) > 0)
        assertTrue(points(Difficulty.HARD, 0.3) < points(Difficulty.HARD, 0.0))
    }
}

class AudioTranscriberTest {
    private val sr = 44100

    /** Fabrique un son de flûte simple : (midi ou null, secondes). Petite coupure entre deux notes. */
    private fun synth(parts: List<Pair<Int?, Double>>): FloatArray {
        val out = ArrayList<Float>()
        val rnd = java.util.Random(1)
        for ((m, sec) in parts) {
            val n = (sec * sr).toInt()
            val gap = if (m != null) (0.03 * sr).toInt() else 0
            val hz = m?.let { 440.0 * Math.pow(2.0, (it - 69) / 12.0) }
            for (i in 0 until n) {
                val v = if (hz == null || i >= n - gap) 0.0005 * (rnd.nextDouble() - 0.5)
                else 0.3 * Math.sin(2 * Math.PI * hz * i / sr) + 0.05 * Math.sin(4 * Math.PI * hz * i / sr)
                out += v.toFloat()
            }
        }
        return out.toFloatArray()
    }

    @Test fun transcribesASimpleTune() {
        val beat = 60.0 / 100
        val tune = listOf<Pair<Int?, Double>>(
            null to 0.4,
            72 to beat, 74 to beat, 76 to beat / 2, 76 to beat / 2, 79 to 2 * beat,
            null to beat, 72 to beat, null to 0.3,
        )
        val m = AudioTranscriber.transcribe(synth(tune), sr, "Test")
        val pitched = m.notes.filter { it.midi != null }
        assertEquals(listOf(72, 74, 76, 76, 79, 72), pitched.map { it.midi })
        // Rythme relatif juste, quel que soit le tempo choisi
        val unit = pitched[0].beats
        assertEquals(listOf(1.0, 1.0, 0.5, 0.5, 2.0, 1.0), pitched.map { it.beats / unit })
        assertTrue("bpm ${m.bpm}", m.bpm in 90..110 || m.bpm in 45..55)
        assertEquals(1, m.notes.count { it.midi == null })
    }

    @Test fun silenceIsRejected() {
        val r = runCatching { AudioTranscriber.transcribe(FloatArray(sr), sr, "x") }
        assertTrue(r.isFailure)
    }
}

class LetterAndComposerTest {
    @Test fun lettersRoundTrip() {
        val sc = Score("Essai", 100, "S R:0.5 G:0.5 _ P:2 S'")
        val txt = LetterNotation.format(sc, 64)   // flûte en Mi : Sa = E4
        assertTrue(txt, txt.contains("E4 F#4:0.5 G#4:0.5 r B4:2"))
        assertTrue(LetterNotation.looksLikeLetters(txt))
        assertTrue(!LetterNotation.looksLikeLetters("S R G m P"))
        val m = LetterNotation.parse(txt, "x")
        assertEquals(100, m.bpm); assertEquals("Essai", m.title)
        assertEquals(listOf(64, 66, 68, null, 71, 76), m.notes.map { it.midi })
        assertEquals(listOf(1.0, 0.5, 0.5, 1.0, 2.0, 1.0), m.notes.map { it.beats })
        val f = ScoreImporter.import("a.txt", txt.toByteArray(), FluteConfig())
        assertEquals(0, f.shiftSemitones)
        assertEquals("S R:0.5 G:0.5 _ P:2 S'", f.score.text)
    }

    @Test fun composerFillsGapsAndTrimsOverlaps() {
        val p = listOf(
            PlacedNote(1, 0.0, 1.0, Swara.SA),
            PlacedNote(2, 2.0, 1.0, Swara.RE),      // trou d'un temps avant
            PlacedNote(3, 2.5, 1.0, Swara.GA),      // chevauche Re : Re raccourci à ½
        )
        val n = Composer.toScoreNotes(p)
        assertEquals("S _ R:0.5 G", SargamParser.format(n))
        val back = Composer.place(SargamParser.parse("S _ R:0.5 G"))
        assertEquals(listOf(0.0, 1.0, 2.0, 2.5), back.map { it.start })
        assertEquals(0.75, Composer.snap(0.8, 0.25), 1e-9)
        assertEquals(1.0, Composer.snap(0.8, 1.0), 1e-9)
        assertEquals("_:0.5 S", SargamParser.format(Composer.toScoreNotes(listOf(PlacedNote(1, 0.5, 1.0, Swara.SA)))))
    }
}

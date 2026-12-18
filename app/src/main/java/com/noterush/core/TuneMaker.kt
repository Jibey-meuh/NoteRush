package com.noterush.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlin.math.abs
import kotlin.random.Random

/** Création d'airs faciles et originaux avec les notes de la flûte (par l'IA, ou par tirage au sort sans IA). */
object TuneMaker {
    /** Notes faciles de la flûte (sans demi-trou), en MIDI ; toutes les notes si aucune n'est facile. */
    fun easyPitches(flute: FluteConfig): List<Int> {
        val easy = flute.fingerings.filter { f -> f.holes.none { it == HoleState.HALF } }
        return (easy.ifEmpty { flute.fingerings }).map { flute.saMidi + it.semitonesFromSa }.distinct().sorted()
    }

    /** Niveaux proposés : facile, moyen, difficile. */
    val LEVELS = listOf("facile", "moyen", "difficile")

    /** Consigne pour l'IA, selon le niveau (0 = facile, 1 = moyen, 2 = difficile). */
    fun prompt(flute: FluteConfig, seed: Int, level: Int = 0): String {
        val lv = LEVELS[level.coerceIn(0, 2)]
        val shape = when (lv) {
            "facile" -> "8 bars of 4/4 (32 beats), mostly stepwise motion, small leaps only, durations 1, 2 and 0.5 beats, one octave at most"
            "moyen" -> "16 bars of 4/4 (64 beats) in two phrases, stepwise motion with leaps of a third or a fifth, eighth notes (0.5) allowed, a repeated phrase"
            else -> "16 to 24 bars of 4/4, more leaps, syncopation (off-beat notes), dotted rhythms (1.5), phrases that come back with variations"
        }
        val pitches = easyPitches(flute)
        val tonic = pitches.firstOrNull { (it - flute.saMidi) % 12 == 0 } ?: pitches.first()
        val moods = listOf("joyeux", "doux", "dansant", "berceuse", "marche", "rêveur", "celtique", "printanier")
        return """
            Compose an ORIGINAL, very easy melody for a beginner flute player (not an existing song).
            Level: $lv. Mood: ${moods[Math.floorMod(seed, moods.size)]}. Random seed: $seed.
            Use ONLY these pitches: ${pitches.joinToString(" ") { SimpleCode.noteName(it) }}.
            Rules: $shape, start and end on ${SimpleCode.noteName(tonic)}.
            Answer only with JSON: {"title": "short original French title", "bpm": 80, "code": "notes separated by spaces, e.g. E4 F#4 G4:2 | A4 G4 F#4 E4:2"}.
        """.trimIndent()
    }

    /** Lit la réponse de l'IA et ramène chaque note sur la note de la flûte la plus proche. */
    fun fromAi(answer: String, flute: FluteConfig): Sheet {
        val o = Json.parseToJsonElement(answer).jsonObject
        val title = o["title"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() } ?: "Air inventé"
        val bpm = o["bpm"]?.jsonPrimitive?.intOrNull?.coerceIn(50, 140) ?: 80
        val code = o["code"]?.jsonPrimitive?.content ?: error("Réponse de l'IA sans notes")
        val sheet = SimpleCode.parse(code, title)
        return snap(sheet.copy(title = "$title (inventé)", bpm = bpm), flute)
    }

    /** Remplace chaque note absente de la flûte par la note de la flûte la plus proche. */
    fun snap(sheet: Sheet, flute: FluteConfig): Sheet {
        val avail = flute.fingerings.map { flute.saMidi + it.semitonesFromSa }.distinct().sorted()
        if (avail.isEmpty()) return sheet
        return sheet.copy(notes = sheet.notes.map { n ->
            n.midi?.let { m -> n.copy(midi = avail.minWith(compareBy({ abs(it - m) }, { it }))) } ?: n
        })
    }

    /** Air tiré au sort (sans IA) : 8 mesures, marche par degrés, finit sur la tonique. */
    fun random(flute: FluteConfig, rnd: Random = Random.Default): Sheet {
        val p = easyPitches(flute)
        if (p.isEmpty()) return Sheet(Sheet.newId(), "Air au hasard", 80, emptyList())
        val tonicIdx = p.indexOfFirst { (it - flute.saMidi) % 12 == 0 }.coerceAtLeast(0)
        val lo = (tonicIdx - 2).coerceAtLeast(0); val hi = (tonicIdx + 5).coerceAtMost(p.size - 1)
        val rhythms = listOf(listOf(1.0, 1.0, 1.0, 1.0), listOf(1.0, 1.0, 2.0), listOf(0.5, 0.5, 1.0, 2.0), listOf(2.0, 1.0, 1.0), listOf(1.0, 0.5, 0.5, 2.0))
        fun phrase(start: Int, end: Int): List<MusicNote> {
            val out = ArrayList<MusicNote>(); var i = start
            for (bar in 0 until 4) {
                val r = rhythms[rnd.nextInt(rhythms.size)]
                for ((k, b) in r.withIndex()) {
                    val last = bar == 3 && k == r.lastIndex
                    if (last) i = end
                    out += MusicNote(p[i], if (last) maxOf(b, 2.0) else b)
                    if (!last) i = (i + listOf(-2, -1, -1, 1, 1, 2, 0)[rnd.nextInt(7)]).coerceIn(lo, hi)
                }
            }
            return out
        }
        val a = phrase(tonicIdx, (tonicIdx + 2).coerceAtMost(hi))
        val notes = a + phrase(tonicIdx, tonicIdx)
        return Sheet(Sheet.newId(), "Air au hasard n°${rnd.nextInt(100, 999)}", 80, notes)
    }
}

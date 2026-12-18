package com.noterush.core

import kotlin.math.abs
import kotlin.math.roundToInt

/** Une note "occidentale" importée : hauteur MIDI (null = silence), durée en temps (noires) et syllabe chantée éventuelle. */
data class MelodyNote(val midi: Int?, val beats: Double, val lyric: String? = null)

/** Mélodie importée (fichier, photo…) avant adaptation à la flûte. */
data class Melody(val title: String, val bpm: Int, val notes: List<MelodyNote>)

/** Résultat de l'adaptation : la partition prête à jouer + ce qui a été changé. */
data class FittedScore(
    val score: Score, val shiftSemitones: Int, val foldedNotes: Int, val approximatedNotes: Int,
    val asWritten: Boolean = false,
    /** Une syllabe par note de [score] (null = pas de parole), ou null si la partition importée n'a pas de paroles. */
    val lyrics: List<String?>? = null,
    /** Remarque ajoutée à l'explication (ex. lignes de la photo que l'IA n'a pas pu lire). */
    val note: String? = null,
) {
    /** Explication en français simple de ce qui a été fait. */
    fun report(): String = (note?.let { "$it " } ?: "") + if (asWritten) {
        "Partition gardée telle qu'elle est écrite." +
            (if (lyrics != null) " Paroles lues : ${lyrics.count { it != null }} syllabes (à vérifier après « / » dans le code)." else "") +
            if (approximatedNotes > 0) " $approximatedNotes note(s) n'existent pas sur votre flûte : vous pourrez utiliser « Adapter » dans la bibliothèque." else ""
    } else buildList {
        if (shiftSemitones == 0) add("Aucune transposition nécessaire.")
        else add("Transposé de ${if (shiftSemitones > 0) "+" else ""}$shiftSemitones demi-tons pour tomber dans la tonalité de votre flûte.")
        if (foldedNotes > 0) add("$foldedNotes note(s) trop graves ou trop aiguës déplacées d'une octave.")
        if (approximatedNotes > 0) add("$approximatedNotes note(s) sans doigté remplacées par la plus proche.")
    }.joinToString(" ")
}

object NoteParsing {
    private val steps = mapOf('C' to 0, 'D' to 2, 'E' to 4, 'F' to 5, 'G' to 7, 'A' to 9, 'B' to 11)

    /** "C4" -> 60, "F#5" -> 78, "Bb3" -> 58. Accepte aussi Do/Ré/Mi… Renvoie null si illisible. */
    fun midiFromName(name: String): Int? {
        val s = name.trim()
            .replace("♯", "#").replace("♭", "b")
            .replace(Regex("^(Do|DO|do)"), "C").replace(Regex("^(Ré|Re|RÉ|RE|ré|re)"), "D")
            .replace(Regex("^(Mi|MI|mi)"), "E").replace(Regex("^(Fa|FA|fa)"), "F")
            .replace(Regex("^(Sol|SOL|sol)"), "G").replace(Regex("^(La|LA|la)"), "A")
            .replace(Regex("^(Si|SI|si)"), "B")
        val m = Regex("^([A-Ga-g])([#b]*)(-?\\d)$").find(s) ?: return null
        val base = steps[m.groupValues[1][0].uppercaseChar()] ?: return null
        val alter = m.groupValues[2].count { it == '#' } - m.groupValues[2].count { it == 'b' }
        val octave = m.groupValues[3].toInt()
        return (octave + 1) * 12 + base + alter
    }
}

object Transposer {
    /**
     * Garde la mélodie telle qu'elle est écrite (aucune transposition) : chaque note est simplement
     * écrite par rapport au Sa de la flûte. [FittedScore.approximatedNotes] = notes sans doigté sur la flûte.
     */
    fun direct(melody: Melody, flute: FluteConfig): FittedScore {
        val sa = flute.saMidi
        val notes = melody.notes.map { n ->
            val beats = quantize(n.beats).takeIf { it > 0 } ?: n.beats
            if (n.midi == null) ScoreNote(null, beats = beats)
            else ScoreNote(Swara.fromSemitone(n.midi - sa), Math.floorDiv(n.midi - sa, 12), beats)
        }
        val missing = notes.count { it.swara != null && flute.fingeringFor(it.swara, it.octave) == null }
        return FittedScore(
            Score(melody.title.ifBlank { "Partition importée" }, melody.bpm.coerceIn(20, 300), SargamParser.format(notes).ifBlank { "_" }),
            0, 0, missing, asWritten = true,
            lyrics = melody.notes.map { it.lyric?.trim()?.takeIf { l -> l.isNotEmpty() } }.takeIf { l -> l.any { it != null } },
        )
    }

    /**
     * Adapte une mélodie à VOTRE flûte :
     * 1. cherche le décalage (en demi-tons) qui fait tomber le plus de notes sur des doigtés existants,
     *    en préférant les petits décalages ;
     * 2. les notes encore hors tessiture sont ramenées d'une ou plusieurs octaves ;
     * 3. les notes sans doigté (ex. une note chromatique) sont remplacées par la plus proche.
     */
    fun fit(melody: Melody, flute: FluteConfig): FittedScore {
        val available = flute.fingerings.map { it.semitonesFromSa }.toSortedSet()
        val pitched = melody.notes.mapNotNull { it.midi }
        // Flûte sans aucune note configurée : on garde la mélodie telle quelle (rien n'est jouable)
        if (available.isEmpty()) {
            val notes = melody.notes.map { n ->
                if (n.midi == null) ScoreNote(null, beats = n.beats)
                else ScoreNote(Swara.fromSemitone(n.midi - flute.saMidi), Math.floorDiv(n.midi - flute.saMidi, 12), n.beats)
            }
            return FittedScore(Score(melody.title.ifBlank { "Partition importée" }, melody.bpm.coerceIn(20, 300),
                SargamParser.format(notes).ifBlank { "_" }), 0, 0, pitched.size)
        }
        if (pitched.isEmpty()) return FittedScore(Score(melody.title, melody.bpm, "_"), 0, 0, 0)

        fun place(rel: Int): Pair<Int, Int> { // (position finale, coût) 0 = direct, 1 = octave, 3 = approx
            if (rel in available) return rel to 0
            for (k in 1..4) for (sign in intArrayOf(1, -1)) {
                val r = rel + sign * 12 * k
                if (r in available) return r to k
            }
            // note absente : la plus proche disponible (à l'octave la plus proche)
            val best = available.minBy { abs(it - rel) }
            return best to 3 + abs(best - rel)
        }

        var bestShift = 0
        var bestCost = Double.MAX_VALUE
        for (shift in -24..24) {
            var cost = 0.0
            for (p in pitched) {
                val (pos, c) = place(p + shift - flute.saMidi)
                cost += c
                // Préférences : notes naturelles (pas de demi-trou), octave médium, souffle normal
                if (Swara.fromSemitone(pos).isAltered) cost += 0.3
                if (pos !in 0..11) cost += 0.1
            }
            cost += abs(shift) * 0.01 // à égalité, le plus petit décalage
            if (cost < bestCost) { bestCost = cost; bestShift = shift }
        }

        var folded = 0
        var approx = 0
        val notes = melody.notes.map { n ->
            val beats = quantize(n.beats)
            if (n.midi == null) ScoreNote(null, beats = beats)
            else {
                val rel = n.midi + bestShift - flute.saMidi
                val (pos, cost) = place(rel)
                when {
                    cost == 0 -> {}
                    cost < 3 -> folded++
                    else -> approx++
                }
                ScoreNote(Swara.fromSemitone(pos), Math.floorDiv(pos, 12), beats)
            }
        }.filter { it.beats > 0 }
        val text = SargamParser.format(notes)
        return FittedScore(Score(melody.title.ifBlank { "Partition importée" }, melody.bpm.coerceIn(20, 300), text), bestShift, folded, approx)
    }

    /**
     * « Adapter » une partition à la flûte (bouton de la bibliothèque) :
     * 1. transpose toute la partition pour que sa gamme tombe le mieux possible sur la gamme de la flûte
     *    (le moins de notes à remplacer, puis le plus petit décalage, puis les notes sans demi-trou) ;
     * 2. chaque note qui n'existe pas sur la flûte est remplacée par la note de la flûte la plus proche.
     * Le nombre de notes et les durées ne changent pas (les paroles restent alignées).
     */
    fun adapt(melody: Melody, flute: FluteConfig): FittedScore {
        val available = flute.fingerings.map { it.semitonesFromSa }.toSortedSet()
        val easy = flute.fingerings.filter { f -> f.holes.none { it == HoleState.HALF } }.map { it.semitonesFromSa }.toSet()
        val pitched = melody.notes.mapNotNull { it.midi }
        if (available.isEmpty() || pitched.isEmpty()) return fit(melody, flute)

        fun nearest(rel: Int): Int = if (rel in available) rel else available.minWith(compareBy({ abs(it - rel) }, { it }))

        var bestShift = 0
        var bestCost = Double.MAX_VALUE
        for (shift in -24..24) {
            var cost = 0.0
            for (p in pitched) {
                val rel = p + shift - flute.saMidi
                val pos = nearest(rel)
                if (pos != rel) cost += 100.0 + 10.0 * abs(pos - rel)
                if (pos !in easy) cost += 0.001
            }
            cost += abs(shift) * 1.0
            if (cost < bestCost) { bestCost = cost; bestShift = shift }
        }

        var approx = 0
        val notes = melody.notes.map { n ->
            if (n.midi == null) ScoreNote(null, beats = n.beats)
            else {
                val rel = n.midi + bestShift - flute.saMidi
                val pos = nearest(rel)
                if (pos != rel) approx++
                ScoreNote(Swara.fromSemitone(pos), Math.floorDiv(pos, 12), n.beats)
            }
        }
        return FittedScore(Score(melody.title.ifBlank { "Partition" }, melody.bpm.coerceIn(20, 300),
            SargamParser.format(notes).ifBlank { "_" }), bestShift, 0, approx)
    }

    /** Arrondit au quart de temps (double-croche). */
    fun quantize(beats: Double): Double = (beats * 4).roundToInt() / 4.0
}

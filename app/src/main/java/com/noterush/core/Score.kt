package com.noterush.core

import kotlinx.serialization.Serializable

/** Une note de partition. [swara] null = silence. Durée en temps (beats). */
@Serializable
data class ScoreNote(
    val swara: Swara?,
    val octave: Int = Octave.MADHYA,
    val beats: Double = 1.0,
)

@Serializable
data class Score(
    val title: String,
    val bpm: Int = 70,
    val text: String,
) {
    val notes: List<ScoreNote> get() = SargamParser.parse(text)
}

/** Une note placée dans le temps (en temps / beats depuis le début). */
data class TimedNote(val note: ScoreNote, val startBeat: Double) {
    val endBeat get() = startBeat + note.beats
}

fun List<ScoreNote>.timed(): List<TimedNote> {
    var t = 0.0
    return map { n -> TimedNote(n, t).also { t += n.beats } }
}

/**
 * Notation texte simple pour écrire (ou faire écrire par une IA) une partition :
 *
 *   S R G m P D N        notes (majuscule = naturelle)
 *   r g d n              komal (bémol) : minuscule
 *   m = Ma, M = Ma tivra (dièse)
 *   'S  ou S'            octave aiguë      .N ou N.   octave grave
 *   S -                  un tiret seul prolonge la note précédente d'un temps
 *   S:2  S:0.5           durée explicite en temps
 *   _                    silence d'un temps (ou _:2)
 *   |                    barre de mesure (ignorée, juste pour la lisibilité)
 *   # ...                commentaire jusqu'à la fin de la ligne
 */
object SargamParser {
    class ParseException(msg: String) : Exception(msg)

    fun parse(text: String): List<ScoreNote> {
        val out = mutableListOf<ScoreNote>()
        val tokens = text.lines()
            .map { it.substringBefore('#') }
            .flatMap { it.split(Regex("\\s+")) }
            .filter { it.isNotBlank() && it != "|" && it != "||" }
        for (raw in tokens) {
            if (raw.all { it == '-' }) {
                val last = out.removeLastOrNull()
                    ?: throw ParseException("« - » au début : il faut une note avant")
                out += last.copy(beats = last.beats + raw.length)
                continue
            }
            val (body, durStr) = raw.split(':', limit = 2).let { it[0] to it.getOrNull(1) }
            val beats = durStr?.let {
                it.replace(',', '.').toDoubleOrNull()?.takeIf { d -> d > 0 }
                    ?: throw ParseException("Durée invalide dans « $raw »")
            } ?: 1.0
            if (body == "_") {
                out += ScoreNote(null, beats = beats)
                continue
            }
            var octave = 0
            val letters = StringBuilder()
            for (c in body) when (c) {
                '\'', '’' -> octave++
                '.' -> octave--
                else -> letters.append(c)
            }
            val swara = Swara.fromCode(letters.toString())
                ?: throw ParseException("Note inconnue « $raw » (utilisez S r R g G m M P d D n N)")
            out += ScoreNote(swara, octave, beats)
        }
        return out
    }

    /** Opération inverse : partition -> texte. */
    fun format(notes: List<ScoreNote>): String = notes.joinToString(" ") { n ->
        val core = n.swara?.let { s ->
            when {
                n.octave > 0 -> s.code + "'".repeat(n.octave)
                n.octave < 0 -> ".".repeat(-n.octave) + s.code
                else -> s.code
            }
        } ?: "_"
        if (n.beats == 1.0) core else "$core:${n.beats.toString().removeSuffix(".0")}"
    }
}

object SampleScores {
    val all = listOf(
        Score(
            title = "Gamme (aller-retour)",
            bpm = 60,
            text = "S R G m | P D N S' | S' N D P | m G R S",
        ),
        Score(
            title = "Exercice du grave",
            bpm = 60,
            text = ".P .D .N S | R S .N .D | .P - - - ",
        ),
        Score(
            title = "Frère Jacques (en Sa)",
            bpm = 90,
            text = """
                # Do = Sa
                S R G S | S R G S | G m P - | G m P -
                P:0.5 D:0.5 P:0.5 m:0.5 G S | P:0.5 D:0.5 P:0.5 m:0.5 G S
                S .P S - | S .P S -
            """.trimIndent(),
        ),
    )
}

package com.noterush.core

/**
 * Les 12 notes (swaras) d'une octave, repérées par leur écart en demi-tons depuis Sa.
 * [lane] = la colonne (0..6) dans la partition défilante : une colonne par note de base,
 * les notes komal/tivra partagent la colonne de leur note naturelle.
 */
enum class Swara(
    val semitone: Int,
    val lane: Int,
    val sargam: String,
    val code: String,
    val isAltered: Boolean = false,
) {
    SA(0, 0, "Sa", "S"),
    RE_KOMAL(1, 1, "Re komal", "r", true),
    RE(2, 1, "Re", "R"),
    GA_KOMAL(3, 2, "Ga komal", "g", true),
    GA(4, 2, "Ga", "G"),
    MA(5, 3, "Ma", "m"),
    MA_TIVRA(6, 3, "Ma tivra", "M", true),
    PA(7, 4, "Pa", "P"),
    DHA_KOMAL(8, 5, "Dha komal", "d", true),
    DHA(9, 5, "Dha", "D"),
    NI_KOMAL(10, 6, "Ni komal", "n", true),
    NI(11, 6, "Ni", "N");

    companion object {
        fun fromSemitone(st: Int): Swara = entries.first { it.semitone == Math.floorMod(st, 12) }
        fun fromCode(c: String): Swara? = entries.firstOrNull { it.code == c }
        const val LANE_COUNT = 7
    }
}

/** Octave : -1 = mandra (grave), 0 = madhya (médium), 1 = tar (aigu). */
object Octave {
    const val MANDRA = -1
    const val MADHYA = 0
    const val TAR = 1
    fun label(o: Int) = when (o) {
        MANDRA -> "grave"
        MADHYA -> "médium"
        TAR -> "aigu"
        else -> "octave $o"
    }
}

/** Façon d'afficher le nom des notes. */
enum class NoteNaming(val label: String) {
    /** Ancienne notation de BansuriFlow : n'est plus proposée dans NoteRush (les anciens réglages passent en Do Ré Mi). */
    SARGAM("Sargam (Sa Re Ga)"),
    SOLFEGE("Solfège (Do Ré Mi)"),
    LETTERS("Lettres (C D E)");

    companion object
}

/** Notations proposées dans l'app (le sargam n'en fait plus partie). */
val NoteNaming.Companion.offered get() = listOf(NoteNaming.SOLFEGE, NoteNaming.LETTERS)

object NoteNames {
    private val solfege = listOf("Do", "Do#", "Ré", "Ré#", "Mi", "Fa", "Fa#", "Sol", "Sol#", "La", "La#", "Si")
    private val letters = listOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")

    /** Nom occidental d'une note MIDI, ex. 64 -> "Mi4". */
    fun western(midi: Int, naming: NoteNaming): String {
        val names = if (naming == NoteNaming.LETTERS) letters else solfege
        return names[Math.floorMod(midi, 12)] + (Math.floorDiv(midi, 12) - 1)
    }

    fun midiName(midi: Int) = western(midi, NoteNaming.LETTERS)

    /**
     * Seconde notation, affichée entre parenthèses après la première (ex. « Ré4(D4) »).
     * Null = une seule notation. Réglée par l'app à partir des Réglages.
     */
    @Volatile var secondary: NoteNaming? = null

    /** Notation principale (Réglages), pour les textes générés hors de l'interface. */
    @Volatile var mainNaming: NoteNaming = NoteNaming.LETTERS

    private fun withSecond(first: String, naming: NoteNaming, other: (NoteNaming) -> String): String {
        val sec = secondary ?: return first
        return if (sec == naming) first else first + "(" + other(sec) + ")"
    }

    /** Nom d'une note sans octave (ex. "Re", "Fa#" ou "F#"), selon la préférence. */
    fun pitchName(swara: Swara, saMidi: Int, naming: NoteNaming): String =
        withSecond(pitchName1(swara, saMidi, naming), naming) { pitchName1(swara, saMidi, it) }

    private fun pitchName1(swara: Swara, saMidi: Int, naming: NoteNaming): String = when (naming) {
        NoteNaming.SARGAM -> swara.sargam
        else -> western(saMidi + swara.semitone, naming).trimEnd { it.isDigit() || it == '-' }
    }

    /** Nom de la note de base (Sa) de la flûte : "Sa (Mi4)" en Sargam, "Mi4" sinon. */
    fun tonic(saMidi: Int, naming: NoteNaming): String = when (naming) {
        NoteNaming.SARGAM -> "Sa (" + western(saMidi, NoteNaming.SOLFEGE) + ")"
        else -> western(saMidi, naming)
    }

    /** Aperçu lisible d'une partition dans la notation choisie (silence = "·"). */
    fun preview(notes: List<com.noterush.core.ScoreNote>, saMidi: Int, naming: NoteNaming, max: Int = 16): String {
        val shown = notes.take(max).joinToString("  ") { n ->
            n.swara?.let { display(it, n.octave, saMidi, naming) } ?: "–"
        }
        return if (notes.size > max) "$shown …" else shown
    }

    /** Nom affiché pour une note jouée sur la flûte (swara + octave), selon la préférence (+ la seconde entre parenthèses). */
    fun display(swara: Swara, octave: Int, saMidi: Int, naming: NoteNaming): String =
        withSecond(display1(swara, octave, saMidi, naming), naming) { display1(swara, octave, saMidi, it) }

    private fun display1(swara: Swara, octave: Int, saMidi: Int, naming: NoteNaming): String = when (naming) {
        NoteNaming.SARGAM -> swara.sargam + when (octave) {
            Octave.MANDRA -> " ·"   // point dessous = grave (on l'écrit après)
            Octave.TAR -> " '"
            else -> ""
        }
        else -> western(saMidi + swara.semitone + 12 * octave, naming)
    }
}

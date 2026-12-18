package com.noterush.core

import kotlinx.serialization.Serializable

/**
 * Modèle de partition commun à la voix et à tous les instruments de NoteRush.
 *
 * Contrairement à l'ancien modèle de BansuriFlow ([Score], écrit en sargam par rapport au Sa de la flûte),
 * une [Sheet] garde la hauteur réelle de chaque note (numéro MIDI : 60 = C4 = Do du milieu du piano)
 * et une syllabe de paroles éventuelle. Chaque instrument l'adapte ensuite à sa tessiture
 * (transposition, octave, doigtés) au moment de jouer.
 */
@Serializable
data class MusicNote(
    /** Hauteur MIDI, null = silence. */
    val midi: Int?,
    /** Durée en temps (1 = une noire). */
    val beats: Double = 1.0,
    /** Syllabe chantée sur cette note. Se termine par « - » si le mot continue sur la note suivante. */
    val lyric: String? = null,
)

/** D'où vient une partition (pour l'afficher et la trier dans la bibliothèque). */
@Serializable
enum class SheetOrigin(val label: String) {
    BUILT_IN("Fournie"),
    MINE("Créée par moi"),
    IMPORTED("Importée"),
    AI("Lue par l'IA"),
    RECORDED("Depuis un enregistrement"),
}

@Serializable
data class Sheet(
    val id: String,
    val title: String,
    val bpm: Int = 90,
    val notes: List<MusicNote> = emptyList(),
    val favorite: Boolean = false,
    val origin: SheetOrigin = SheetOrigin.MINE,
    /** Difficulté choisie dans l'éditeur (0 facile, 1 moyen, 2 difficile) ; null = estimée automatiquement. */
    val level: Int? = null,
) {
    val pitched: List<Int> get() = notes.mapNotNull { it.midi }

    /** Difficulté affichée : celle choisie, sinon une estimation (nombre de notes, étendue, notes rapides, sauts). */
    val difficulty: Int get() = level ?: SheetLevel.estimate(this)
    val lowest: Int? get() = pitched.minOrNull()
    val highest: Int? get() = pitched.maxOrNull()
    val hasLyrics: Boolean get() = notes.any { !it.lyric.isNullOrBlank() }
    val totalBeats: Double get() = notes.sumOf { it.beats }

    /** Partition transposée de [semitones] demi-tons (les silences et les paroles ne bougent pas). */
    fun transposed(semitones: Int): Sheet =
        if (semitones == 0) this else copy(notes = notes.map { n -> n.copy(midi = n.midi?.plus(semitones)) })

    /** Paroles reconstituées en texte (les syllabes « lu- » + « ne » redonnent « lune »). */
    fun lyricsText(): String {
        val sb = StringBuilder()
        for (n in notes) {
            val l = n.lyric?.trim()?.takeIf { it.isNotEmpty() } ?: continue
            if (sb.isNotEmpty() && !sb.endsWith("-")) sb.append(' ')
            if (sb.endsWith("-")) sb.setLength(sb.length - 1)
            sb.append(l)
        }
        return sb.toString().removeSuffix("-")
    }

    /** Remplace les paroles (une syllabe par note). Ignoré si [lyrics] est null ou n'a pas le bon nombre de syllabes. */
    fun withLyrics(lyrics: List<String?>?): Sheet =
        if (lyrics == null || lyrics.size != notes.size) this
        else copy(notes = notes.mapIndexed { i, n -> n.copy(lyric = lyrics[i]?.takeIf { it.isNotBlank() }) })

    /** Syllabes, une par note (null = pas de parole), dans l'ordre des notes. */
    val lyrics: List<String?> get() = notes.map { it.lyric?.takeIf { l -> l.isNotBlank() } }

    /**
     * Partition vue par la flûte (écrite par rapport à son Sa), SANS rien changer aux hauteurs :
     * la partition reste toujours la même. Pour la transposer, utiliser [adaptedToFlute].
     */
    fun toFluteScore(flute: FluteConfig): Score = relativeTo(flute.saMidi)

    /**
     * Copie adaptée à la flûte (transposition, octaves, notes les plus proches) par [Transposer],
     * avec les paroles gardées quand le nombre de notes ne change pas.
     */
    fun adaptedToFlute(flute: FluteConfig, newId: String = Sheet.newId()): Pair<Sheet, FittedScore> {
        val fitted = Transposer.adapt(toMelody(), flute)
        val adapted = fromFluteScore(fitted.score, flute.saMidi, id = newId, origin = origin)
        val withLyrics = if (adapted.notes.size == notes.size) adapted.copy(notes = adapted.notes.mapIndexed { i, n -> n.copy(lyric = notes[i].lyric) }) else adapted
        return withLyrics.copy(title = "$title (adapté pour ${flute.name.ifBlank { "ma flûte" }})", bpm = bpm) to fitted
    }

    /** Partition écrite par rapport à [saMidi], sans rien changer aux hauteurs (une note = une note). */
    fun relativeTo(saMidi: Int): Score = Score(
        title, bpm,
        SargamParser.format(notes.map { n ->
            if (n.midi == null) ScoreNote(null, beats = n.beats)
            else ScoreNote(Swara.fromSemitone(n.midi - saMidi), Math.floorDiv(n.midi - saMidi, 12), n.beats)
        }).ifBlank { "_" },
    )

    /** Mélodie sans paroles, pour les outils hérités de BansuriFlow (adaptation à la flûte, export ABC…). */
    fun toMelody(): Melody = Melody(title, bpm, notes.map { MelodyNote(it.midi, it.beats, it.lyric) })

    companion object {
        /** Partition de flûte modifiée → partition commune, en gardant l'identité, les favoris et les paroles de [old]. */
        fun updatedFrom(old: Sheet, score: Score, saMidi: Int): Sheet {
            val fresh = fromFluteScore(score, saMidi, id = old.id, origin = old.origin)
            val keepLyrics = fresh.notes.size == old.notes.size
            return fresh.copy(
                favorite = old.favorite,
                level = old.level,
                notes = if (keepLyrics) fresh.notes.mapIndexed { i, n -> n.copy(lyric = old.notes[i].lyric) } else fresh.notes,
            )
        }

        fun newId(): String = "s" + System.currentTimeMillis().toString(36) + (0..9999).random().toString(36)

        /** Ancienne partition de flûte (sargam, relative au Sa) → partition commune, à la hauteur réelle. */
        fun fromFluteScore(score: Score, saMidi: Int, id: String = newId(), origin: SheetOrigin = SheetOrigin.MINE): Sheet =
            Sheet(
                id = id,
                title = score.title,
                bpm = score.bpm,
                notes = score.notes.map { n ->
                    MusicNote(n.swara?.let { saMidi + it.semitone + 12 * n.octave }, n.beats)
                },
                origin = origin,
            )
    }
}

/**
 * Le « code simple » de NoteRush : une partition en texte, lisible et facile à partager,
 * avec les noms de notes internationaux.
 *
 *   # Au clair de la lune          première ligne de commentaire = titre
 *   # 90 BPM                       tempo
 *   C4/Au C4/clair C4/de D4/la | E4:2/lu- D4:2/ne
 *
 * - Note : lettre C D E F G A B, dièse « # » ou bémol « b », numéro d'octave (C4 = Do du milieu).
 *   Les noms français sont aussi acceptés à la lecture (Do4, Ré4, Sol#3…).
 * - « :durée » en temps (C4:2, C4:0.5). Sans durée = 1 temps.
 * - « /syllabe » : la parole chantée sur cette note. Un mot coupé se termine par « - » (lu- ne).
 *   Pour mettre une espace dans une syllabe, écrire « _ » (ex. « /c'est_à »).
 * - « r » = silence (r:2 = silence de 2 temps). Un « - » seul prolonge la note précédente d'un temps.
 * - « | » = barre de mesure (juste pour la lisibilité). « # » en début de ligne = commentaire.
 */
object SimpleCode {
    class CodeException(msg: String) : Exception(msg)

    private val NAMES = listOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")

    /** Nom international d'une note MIDI : 60 → « C4 », 61 → « C#4 ». */
    fun noteName(midi: Int): String = NAMES[Math.floorMod(midi, 12)] + (Math.floorDiv(midi, 12) - 1)

    private fun dur(b: Double): String =
        if (b == 1.0) "" else ":" + (if (b == b.toLong().toDouble()) b.toLong().toString() else b.toString())

    /** Partition → code simple, avec en-tête (titre, tempo), barres de mesure et 4 mesures par ligne. */
    fun format(sheet: Sheet, beatsPerBar: Int = 4): String {
        val sb = StringBuilder()
        sb.append("# ").append(sheet.title.replace('\n', ' ')).append('\n')
        sb.append("# ").append(sheet.bpm).append(" BPM\n")
        var beat = 0.0
        val line = ArrayList<String>()
        for (n in sheet.notes) {
            val lyric = n.lyric?.trim()?.takeIf { it.isNotEmpty() }?.let { "/" + it.replace(' ', '_') } ?: ""
            line += (n.midi?.let { noteName(it) } ?: "r") + dur(n.beats) + lyric
            beat += n.beats
            if (beatsPerBar > 0 && Math.abs(beat / beatsPerBar - Math.round(beat / beatsPerBar)) < 1e-6) {
                line += "|"
                if (Math.round(beat / beatsPerBar) % 4 == 0L) {
                    sb.append(line.joinToString(" ")).append('\n'); line.clear()
                }
            }
        }
        if (line.isNotEmpty()) sb.append(line.joinToString(" ")).append('\n')
        return sb.toString()
    }

    /** Code simple → partition. Le titre et le tempo sont lus dans les commentaires d'en-tête s'ils y sont. */
    fun parse(text: String, defaultTitle: String = "Partition", id: String = Sheet.newId(), origin: SheetOrigin = SheetOrigin.IMPORTED): Sheet {
        var bpm = 90
        var title = defaultTitle
        var firstComment = true
        val notes = ArrayList<MusicNote>()
        for (rawLine in text.lines()) {
            val line = rawLine.trim()
            if (line.startsWith("#")) {
                val c = line.removePrefix("#").trim()
                val tempo = Regex("^(\\d{2,3})\\s*BPM", RegexOption.IGNORE_CASE).find(c)
                    ?: Regex("(\\d{2,3})\\s*BPM", RegexOption.IGNORE_CASE).find(c)
                if (tempo != null) bpm = tempo.groupValues[1].toInt()
                else if (firstComment && c.isNotBlank()) title = c
                firstComment = false
                continue
            }
            for (tok in line.split(Regex("\\s+"))) {
                if (tok.isBlank() || tok == "|" || tok == "||") continue
                if (tok.all { it == '-' }) {
                    val last = notes.removeLastOrNull() ?: throw CodeException("« - » au début : il faut une note avant")
                    notes += last.copy(beats = last.beats + tok.length)
                    continue
                }
                val slash = tok.indexOf('/')
                val head = if (slash >= 0) tok.substring(0, slash) else tok
                val lyric = if (slash >= 0) tok.substring(slash + 1).replace('_', ' ').takeIf { it.isNotBlank() } else null
                val (body, d) = head.split(':', limit = 2).let { it[0] to it.getOrNull(1) }
                val beats = if (d == null) 1.0
                else d.replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 } ?: throw CodeException("Durée invalide dans « $tok »")
                if (body.equals("r", ignoreCase = true) || body == "_") {
                    notes += MusicNote(null, beats, lyric); continue
                }
                val midi = NoteParsing.midiFromName(body)
                    ?: throw CodeException("Note inconnue « $tok » (exemples : C4, F#4, Bb3, Do4, r)")
                notes += MusicNote(midi, beats, lyric)
            }
        }
        if (notes.none { it.midi != null }) throw CodeException("Aucune note trouvée")
        return Sheet(id = id, title = title, bpm = bpm.coerceIn(20, 300), notes = notes, origin = origin)
    }
}

/** Niveau d'une partition : 0 facile 🟢, 1 moyen 🟡, 2 difficile 🔴. */
object SheetLevel {
    val labels = listOf("Facile", "Moyen", "Difficile")
    val emojis = listOf("🟢", "🟡", "🔴")

    fun label(level: Int) = emojis[level.coerceIn(0, 2)] + " " + labels[level.coerceIn(0, 2)]

    fun estimate(sheet: Sheet): Int {
        val p = sheet.pitched
        if (p.isEmpty()) return 0
        val range = p.max() - p.min()
        val short = sheet.notes.count { it.midi != null && it.beats < 1.0 }.toDouble() / p.size
        val leaps = p.zipWithNext().count { (a, b) -> kotlin.math.abs(a - b) > 4 }.toDouble() / maxOf(1, p.size - 1)
        var score = 0
        if (p.size > 40) score++
        if (p.size > 90) score++
        if (range > 12) score++
        if (short > 0.3) score++
        if (leaps > 0.15) score++
        if (sheet.bpm > 130) score++
        return when { score <= 1 -> 0; score <= 3 -> 1; else -> 2 }
    }
}

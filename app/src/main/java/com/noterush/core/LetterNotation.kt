package com.noterush.core

/**
 * Notation texte internationale pour l'import et l'export : lettres C D E F G A B,
 * dièse « # » (ou bémol « b »), numéro d'octave (C4 = do du milieu du piano), « :durée » en temps.
 * Exemple : « C4 D4:0.5 E4:0.5 | G4:2 r C5 » (r = silence). Les lignes commençant par # sont des commentaires.
 * Indépendant de la flûte : la partition est adaptée à la flûte à l'import.
 */
object LetterNotation {
    class LetterException(msg: String) : Exception(msg)

    private val NAMES = listOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")

    fun name(midi: Int) = NAMES[Math.floorMod(midi, 12)] + (Math.floorDiv(midi, 12) - 1)

    private fun dur(b: Double) = if (b == 1.0) "" else ":" + (if (b == b.toLong().toDouble()) b.toLong().toString() else b.toString())

    /** Partition (relative au Sa de la flûte) → texte en lettres, avec en-tête et mesures. */
    fun format(score: Score, saMidi: Int, beatsPerBar: Int = 4): String {
        val sb = StringBuilder()
        sb.append("# ").append(score.title).append('\n')
        sb.append("# ").append(score.bpm).append(" BPM · notation internationale : C4 = do du milieu, :0.5 = demi-temps, r = silence\n")
        var beat = 0.0
        val line = ArrayList<String>()
        for (n in score.notes) {
            val tok = (n.swara?.let { name(saMidi + it.semitone + 12 * n.octave) } ?: "r") + dur(n.beats)
            line += tok
            beat += n.beats
            if (beatsPerBar > 0 && beat > 0 && Math.abs(beat / beatsPerBar - Math.round(beat / beatsPerBar)) < 1e-6) {
                line += "|"
                if (Math.round(beat / beatsPerBar) % 4 == 0L) { sb.append(line.joinToString(" ")).append('\n'); line.clear() }
            }
        }
        if (line.isNotEmpty()) sb.append(line.joinToString(" ")).append('\n')
        return sb.toString()
    }

    /** Le texte ressemble-t-il à des lettres (C4, D#5…) plutôt qu'à la notation sargam ? */
    fun looksLikeLetters(text: String): Boolean {
        val toks = text.lines().filterNot { it.trimStart().startsWith("#") }
            .flatMap { it.split(Regex("\\s+")) }.filter { it.isNotBlank() && it != "|" }
            .map { it.substringBefore('/') } // « C4/Au » : la syllabe ne compte pas
        if (toks.isEmpty()) return false
        val letter = Regex("^[A-Ga-g][#b]?-?\\d(:[\\d.,]+)?$|^[rR](:[\\d.,]+)?$")
        return toks.count { letter.matches(it) } * 2 > toks.size
    }

    /** Texte en lettres → mélodie (hauteurs MIDI), à adapter ensuite à la flûte. */
    fun parse(text: String, title: String): Melody {
        var bpm = 90
        var t = title
        val notes = ArrayList<MelodyNote>()
        var firstComment = true
        for (rawLine in text.lines()) {
            val line = rawLine.trim()
            if (line.startsWith("#")) {
                val c = line.removePrefix("#").trim()
                Regex("(\\d{2,3})\\s*BPM", RegexOption.IGNORE_CASE).find(c)?.let { bpm = it.groupValues[1].toInt() }
                    ?: run { if (firstComment && c.isNotBlank()) t = c }
                firstComment = false
                continue
            }
            for (tok in line.split(Regex("\\s+"))) {
                if (tok.isBlank() || tok == "|" || tok == "||") continue
                if (tok.all { it == '-' }) {
                    val last = notes.removeLastOrNull() ?: throw LetterException("« - » au début : il faut une note avant")
                    notes += last.copy(beats = last.beats + tok.length); continue
                }
                val (body, d) = tok.split(':', limit = 2).let { it[0] to it.getOrNull(1) }
                val beats = d?.replace(',', '.')?.toDoubleOrNull()?.takeIf { it > 0 }
                    ?: if (d == null) 1.0 else throw LetterException("Durée invalide dans « $tok »")
                if (body.equals("r", true) || body == "_") { notes += MelodyNote(null, beats); continue }
                val midi = NoteParsing.midiFromName(body) ?: throw LetterException("Note inconnue « $tok » (exemple : C4, F#4, Bb3, r)")
                notes += MelodyNote(midi, beats)
            }
        }
        if (notes.none { it.midi != null }) throw LetterException("Aucune note trouvée")
        return Melody(t, bpm, notes)
    }
}

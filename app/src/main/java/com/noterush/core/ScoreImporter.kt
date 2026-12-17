package com.noterush.core

/** Choisit le bon lecteur selon le nom / le contenu du fichier. */
object ScoreImporter {
    class ImportException(msg: String) : Exception(msg)

    fun import(fileName: String, bytes: ByteArray, flute: FluteConfig): FittedScore {
        val name = fileName.lowercase()
        val baseTitle = fileName.substringBeforeLast('.').ifBlank { "Partition importée" }
        val isMidi = bytes.size > 4 && String(bytes, 0, 4, Charsets.ISO_8859_1) == "MThd"
        return when {
            isMidi || name.endsWith(".mid") || name.endsWith(".midi") ->
                Transposer.direct(MidiParser.parse(bytes, baseTitle), flute)
            name.endsWith(".mxl") || name.endsWith(".musicxml") || name.endsWith(".xml") ||
                String(bytes, 0, minOf(bytes.size, 400), Charsets.UTF_8).contains("score-partwise") ->
                Transposer.direct(MusicXmlParser.parse(bytes, baseTitle), flute)
            name.endsWith(".txt") || name.endsWith(".sargam") -> {
                val text = bytes.toString(Charsets.UTF_8)
                if (LetterNotation.looksLikeLetters(text)) return Transposer.direct(SimpleCode.parse(text, baseTitle).toMelody(), flute)
                SargamParser.parse(text) // vérifie
                FittedScore(Score(baseTitle, 70, text), 0, 0, 0)
            }
            else -> throw ImportException("Format non reconnu. Formats acceptés : MIDI (.mid), MusicXML (.musicxml, .mxl), texte (.txt, lettres C4 D4 E4… ou sargam)")
        }
    }
}

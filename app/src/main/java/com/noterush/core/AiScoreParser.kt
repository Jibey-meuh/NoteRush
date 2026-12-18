package com.noterush.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Lit la réponse JSON de l'IA qui a déchiffré une photo de partition. */
object AiScoreParser {
    class AiException(msg: String) : Exception(msg)

    const val PROMPT = """You are reading a photo of sheet music for a flute player.
Transcribe ONLY the main melody: the top voice of the melody staff, all lines (systems) in reading order, including repeats written out once.
Apply the clef, key signature and accidentals, and write the actual pitch of every note.
Merge tied notes. Ignore chord symbols and fingering marks.
If there are lyrics under the melody, give for each note the syllable sung on it ("l"), taken from the FIRST verse only.
When a word is split across several notes, end each syllable except the last with "-" (example: "lu-", "ne").
Notes with no syllable of their own (melisma, rests, instrumental parts) have no "l".
If the image uses Indian sargam notation (Sa Re Ga...), convert it to Western pitches with Sa = C4.
Answer with JSON only, in this exact shape:
{"title": "<title if visible, else empty>", "bpm": <tempo if marked, else 80>,
 "notes": [{"p": "C4", "d": 1, "l": "Au"}, {"p": "F#4", "d": 0.5, "l": "clair"}, {"p": "rest", "d": 1}]}
"p" is the pitch (letter, optional # or b, octave number; middle C = C4) or "rest".
"d" is the duration in quarter notes (quarter = 1, eighth = 0.5, half = 2, dotted quarter = 1.5, whole = 4).
"l" (optional) is the lyric syllable, copied exactly as written (keep accents and apostrophes).
If the image contains no readable music, answer {"error": "<short reason in French>"}."""

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** Ce que l'IA voit d'abord sur la photo : titre, tempo, nombre de lignes de musique, clé et armure. */
    data class Overview(val title: String, val bpm: Int, val systems: Int, val clef: String, val key: String)

    /** 1re étape : compter les lignes (portées) de la mélodie, pour ensuite les lire une par une. */
    const val OVERVIEW_PROMPT = """You are looking at a photo of sheet music.
Do NOT transcribe the notes yet. Count the systems (lines of music, from top to bottom) that contain the melody,
and read the general information. Answer with JSON only:
{"title": "<title if visible, else empty>", "bpm": <tempo if marked, else 80>, "systems": <number of lines of music>,
 "clef": "<treble, bass...>", "key": "<key signature, e.g. 2 sharps (F#, C#), or none>"}
If the image contains no readable music, answer {"error": "<short reason in French>"}."""

    /** 2e étape : transcrire seulement la ligne [index] (à partir de 1) sur [total]. */
    fun systemPrompt(index: Int, total: Int, o: Overview): String = PROMPT
        .replace("all lines (systems) in reading order, including repeats written out once.",
            "ONLY line (system) number $index of $total, counted from the top of the page. Transcribe EVERY note of that line, from its first bar to its last bar, without skipping anything. Do not include notes from other lines.") +
        "\nContext for the whole page: clef ${o.clef.ifBlank { "treble" }}, key signature ${o.key.ifBlank { "none" }} (apply it to every note of this line)." +
        (if (index > 1) "\nThe title and bpm fields can be left empty for this line." else "")

    fun parseOverview(text: String): Overview {
        val obj = runCatching { json.parseToJsonElement(clean(text)).jsonObject }
            .getOrElse { throw AiException("Réponse de l'IA illisible") }
        obj["error"]?.jsonPrimitive?.contentOrNull?.let { throw AiException("L'IA n'a pas pu lire la partition : $it") }
        return Overview(
            obj["title"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            obj["bpm"]?.jsonPrimitive?.intOrNull ?: 80,
            (obj["systems"]?.jsonPrimitive?.intOrNull ?: 1).coerceIn(1, 20),
            obj["clef"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            obj["key"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        )
    }

    /** Recolle les lignes lues une par une. */
    fun merge(o: Overview, lines: List<Melody>): Melody = Melody(
        o.title.ifBlank { lines.firstOrNull()?.title?.takeIf { it != "Partition photographiée" }.orEmpty() }.ifBlank { "Partition photographiée" },
        o.bpm,
        lines.flatMap { it.notes },
    )

    /** Retire ce qui entoure le JSON (balises de réflexion, blocs de code…). */
    fun clean(t: String): String {
        var s = t.replace(Regex("(?s)<think>.*?</think>"), "").trim()
        s = s.removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        val a = s.indexOf('{'); val b = s.lastIndexOf('}')
        return if (a >= 0 && b > a) s.substring(a, b + 1) else s
    }

    fun parse(text: String): Melody {
        val cleaned = clean(text)
        val obj = runCatching { json.parseToJsonElement(cleaned).jsonObject }
            .getOrElse { throw AiException("Réponse de l'IA illisible") }
        obj["error"]?.jsonPrimitive?.contentOrNull?.let { throw AiException("L'IA n'a pas pu lire la partition : $it") }
        val notes = (obj["notes"] as? JsonArray ?: throw AiException("Aucune note dans la réponse")).mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val p = o["p"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val d = o["d"]?.jsonPrimitive?.doubleOrNull ?: 1.0
            val l = o["l"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() && !it.equals("null", true) }
            if (p.equals("rest", true) || p == "_") MelodyNote(null, d)
            else NoteParsing.midiFromName(p)?.let { MelodyNote(it, d, l) }
        }
        if (notes.none { it.midi != null }) throw AiException("Aucune note reconnue sur la photo")
        return Melody(
            obj["title"]?.jsonPrimitive?.contentOrNull.orEmpty().ifBlank { "Partition photographiée" },
            obj["bpm"]?.jsonPrimitive?.intOrNull ?: 80,
            notes,
        )
    }
}

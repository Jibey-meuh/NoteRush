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
Merge tied notes. Ignore lyrics, chords symbols and fingering marks.
If the image uses Indian sargam notation (Sa Re Ga...), convert it to Western pitches with Sa = C4.
Answer with JSON only, in this exact shape:
{"title": "<title if visible, else empty>", "bpm": <tempo if marked, else 80>,
 "notes": [{"p": "C4", "d": 1}, {"p": "F#4", "d": 0.5}, {"p": "rest", "d": 1}]}
"p" is the pitch (letter, optional # or b, octave number; middle C = C4) or "rest".
"d" is the duration in quarter notes (quarter = 1, eighth = 0.5, half = 2, dotted quarter = 1.5, whole = 4).
If the image contains no readable music, answer {"error": "<short reason in French>"}."""

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun parse(text: String): Melody {
        val cleaned = text.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        val obj = runCatching { json.parseToJsonElement(cleaned).jsonObject }
            .getOrElse { throw AiException("Réponse de l'IA illisible") }
        obj["error"]?.jsonPrimitive?.contentOrNull?.let { throw AiException("L'IA n'a pas pu lire la partition : $it") }
        val notes = (obj["notes"] as? JsonArray ?: throw AiException("Aucune note dans la réponse")).mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val p = o["p"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val d = o["d"]?.jsonPrimitive?.doubleOrNull ?: 1.0
            if (p.equals("rest", true) || p == "_") MelodyNote(null, d)
            else NoteParsing.midiFromName(p)?.let { MelodyNote(it, d) }
        }
        if (notes.none { it.midi != null }) throw AiException("Aucune note reconnue sur la photo")
        return Melody(
            obj["title"]?.jsonPrimitive?.contentOrNull.orEmpty().ifBlank { "Partition photographiée" },
            obj["bpm"]?.jsonPrimitive?.intOrNull ?: 80,
            notes,
        )
    }
}

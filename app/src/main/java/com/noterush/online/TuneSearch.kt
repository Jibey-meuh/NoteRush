package com.noterush.online

import com.noterush.ai.GeminiClient
import com.noterush.core.AbcParser
import com.noterush.core.AiScoreParser
import com.noterush.core.Melody
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Un air trouvé en ligne. [melody] est rempli quand ses notes ont été récupérées. */
data class FoundTune(
    val title: String,
    val source: String,
    val note: String,
    val sessionId: Int? = null,
    val sessionType: String? = null,
    val melody: Melody? = null,
)

/**
 * Recherche d'airs gratuits et légaux :
 * - The Session (thesession.org) : des milliers d'airs traditionnels (irlandais, écossais…) en notation ABC ;
 * - l'IA Gemini (avec votre clé gratuite) : airs connus du domaine public (comptines, chants traditionnels, classique ancien).
 */
object TuneSearch {
    class SearchException(msg: String) : Exception(msg)

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private fun get(url: String): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000; readTimeout = 30_000
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "NoteRush (application Android)")
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw SearchException("Le site a répondu avec une erreur ($code).")
            return conn.inputStream.bufferedReader().use { it.readText() }
        } catch (e: java.io.IOException) {
            throw SearchException("Pas de connexion internet, ou le site ne répond pas.")
        } finally { conn.disconnect() }
    }

    /** Cherche des airs traditionnels sur The Session. */
    suspend fun searchSession(query: String): List<FoundTune> = withContext(Dispatchers.IO) {
        val q = URLEncoder.encode(query.trim(), "UTF-8")
        val root = json.parseToJsonElement(get("https://thesession.org/tunes/search?q=$q&format=json&perpage=15")).jsonObject
        (root["tunes"] as? JsonArray).orEmpty().mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val id = o["id"]?.jsonPrimitive?.intOrNull ?: return@mapNotNull null
            val name = o["name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val type = o["type"]?.jsonPrimitive?.contentOrNull.orEmpty()
            FoundTune(name, "The Session", typeFr(type), id, type)
        }
    }

    /** Récupère les notes d'un air de The Session (première version publiée). */
    suspend fun loadSession(t: FoundTune): FoundTune = withContext(Dispatchers.IO) {
        val root = json.parseToJsonElement(get("https://thesession.org/tunes/${t.sessionId}?format=json")).jsonObject
        val setting = root["settings"]?.jsonArray?.firstOrNull()?.jsonObject
            ?: throw SearchException("Pas de partition pour cet air.")
        val abc = setting["abc"]?.jsonPrimitive?.contentOrNull ?: throw SearchException("Pas de partition pour cet air.")
        val key = abcKey(setting["key"]?.jsonPrimitive?.contentOrNull.orEmpty())
        val meter = meterFor(t.sessionType.orEmpty())
        val melody = AbcParser.parse(abc, t.title, key, meter)
        val bpm = when (t.sessionType) { "reel", "hornpipe" -> 90; "jig", "slide" -> 100; "waltz" -> 110; else -> 90 }
        t.copy(melody = melody.copy(title = t.title, bpm = bpm))
    }

    private val AI_PROMPT = """You help a beginner bansuri flute player find well-known melodies.
The user searches for: "%s".
Return up to 4 matching melodies that are in the PUBLIC DOMAIN only (traditional or folk songs, children's songs,
hymns, classical works by composers who died more than 70 years ago). Never return copyrighted songs:
if the search names one, return public-domain melodies with a similar mood instead and say so in "why".
For each melody give the main tune (first verse or first theme, at most 40 notes), accurately.
Keep the JSON compact (no comments, no extra fields).
Answer with JSON only:
{"tunes": [{"title": "<usual French title if any>", "why": "<one short sentence in French: origin, why it matches>",
 "bpm": 90, "notes": [{"p": "C4", "d": 1}, {"p": "rest", "d": 0.5}]}]}
"p" = pitch with octave (middle C = C4) or "rest"; "d" = duration in quarter notes."""

    /** Demande à Gemini des airs connus du domaine public. */
    suspend fun searchAi(settings: com.noterush.data.AppSettings, query: String): List<FoundTune> {
        val text = com.noterush.ai.AiClient.ask(settings, AI_PROMPT.format(query.replace("\"", "'")))
        val cleaned = text.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        val root = runCatching { json.parseToJsonElement(cleaned).jsonObject }.getOrElse { throw SearchException("Réponse de l'IA illisible.") }
        return (root["tunes"] as? JsonArray).orEmpty().mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val m = runCatching { AiScoreParser.parse(o.toString()) }.getOrNull() ?: return@mapNotNull null
            val title = o["title"]?.jsonPrimitive?.contentOrNull.orEmpty().ifBlank { m.title }
            FoundTune(title, "IA (à vérifier à l'oreille)", o["why"]?.jsonPrimitive?.contentOrNull.orEmpty(), melody = m.copy(title = title))
        }
    }

    private fun typeFr(t: String) = when (t) {
        "reel" -> "reel (danse rapide)"; "jig" -> "gigue"; "slip jig" -> "slip jig"; "hornpipe" -> "hornpipe"
        "polka" -> "polka"; "waltz" -> "valse"; "slide" -> "slide"; "mazurka" -> "mazurka"; "march" -> "marche"
        "strathspey" -> "strathspey"; "barndance" -> "barndance"; else -> t
    }

    private fun meterFor(type: String) = when (type) {
        "jig" -> "6/8"; "slip jig" -> "9/8"; "slide" -> "12/8"; "waltz", "mazurka", "three-two" -> "3/4"
        "polka" -> "2/4"; "march" -> "2/4"; else -> "4/4"
    }

    /** « Gmajor » -> « G », « Edorian » -> « Edor », « Aminor » -> « Am », « Dmixolydian » -> « Dmix ». */
    fun abcKey(k: String): String {
        val m = Regex("^([A-G][#b]?)(.*)$").find(k.trim()) ?: return "C"
        val mode = m.groupValues[2].lowercase()
        return m.groupValues[1] + when {
            mode.startsWith("maj") || mode.isEmpty() -> ""
            mode.startsWith("min") -> "m"
            else -> mode.take(3)
        }
    }
}

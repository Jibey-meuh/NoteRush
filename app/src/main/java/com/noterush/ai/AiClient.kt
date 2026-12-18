package com.noterush.ai

import com.noterush.BuildConfig
import com.noterush.data.AppSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.net.HttpURLConnection
import java.net.URL

/** Fournisseurs d'IA possibles pour votre clé personnelle. */
@Serializable
enum class AiProvider(
    val label: String,
    val baseUrl: String,
    val textModel: String,
    val visionModel: String,
    val keyUrl: String,
) {
    GROQ("Groq", "https://api.groq.com/openai/v1", "openai/gpt-oss-120b", "qwen/qwen3.8-27b", "https://console.groq.com/keys"),
    GEMINI("Google Gemini", "", "gemini-3.5-flash", "gemini-3.5-flash", "https://aistudio.google.com/apikey"),
    OPENROUTER("OpenRouter", "https://openrouter.ai/api/v1", "", "", "https://openrouter.ai/keys"),
    CUSTOM("Autre (compatible OpenAI)", "", "", "", ""),
}

/** Ce qu'il faut pour appeler une IA : fournisseur, clé, modèles, adresse. */
data class AiConfig(val provider: AiProvider, val key: String, val textModel: String, val visionModel: String, val baseUrl: String, val builtIn: Boolean)

/**
 * Point d'entrée unique pour l'IA de l'app.
 * L'app utilise uniquement Groq.
 * La clé est intégrée à l'APK au moment de la compilation (secret GitHub GROQ_API_KEY).
 */
object AiClient {
    class AiError(msg: String) : Exception(msg)

    private val json = Json { ignoreUnknownKeys = true }

    val builtInKey: String get() = BuildConfig.GROQ_API_KEY

    /** L'app utilise uniquement Groq, avec la clé intégrée à l'APK. */
    @Suppress("UNUSED_PARAMETER")
    fun configFor(s: AppSettings): AiConfig? {
        if (builtInKey.isBlank()) return null
        val p = AiProvider.GROQ
        return AiConfig(p, builtInKey, chosenText ?: p.textModel, chosenVision ?: p.visionModel, p.baseUrl, builtIn = true)
    }

    fun available(s: AppSettings) = configFor(s) != null

    private fun need(s: AppSettings) = configFor(s)
        ?: throw AiError("L'IA n'est pas disponible dans cette version de l'app.")

    /** Texte (inventer un air, etc.) : toujours gpt-oss-120b sur Groq. */
    suspend fun ask(s: AppSettings, prompt: String): String = run(need(s), prompt, null)

    /** Photos de partitions : Gemini Flash si l'utilisateur a mis sa clé, sinon l'IA intégrée (Groq). */
    suspend fun readImage(s: AppSettings, prompt: String, jpegBase64: String): String {
        val gk = s.geminiApiKey.trim()
        if (gk.isNotBlank()) {
            val raw = try { GeminiClient.readPhoto(gk, prompt, jpegBase64) }
                catch (e: GeminiClient.GeminiException) { throw AiError(e.message ?: "Erreur Gemini") }
            return clean(raw)
        }
        return run(need(s), prompt, jpegBase64)
    }

    /** Vrai si l'app peut lire les photos (clé Gemini perso ou IA intégrée). */
    fun canReadPhotos(s: AppSettings) = s.geminiApiKey.isNotBlank() || available(s)

    private suspend fun run(c: AiConfig, prompt: String, image: String?): String {
        val raw = if (c.provider == AiProvider.GEMINI) {
            try {
                GeminiClient.readImage(c.key, if (image != null) c.visionModel else c.textModel, prompt, image)
            } catch (e: GeminiClient.GeminiException) { throw AiError(e.message ?: "Erreur Gemini") }
        } else openAi(c, prompt, image)
        return clean(raw)
    }

    /** Enlève les réflexions <think>…</think> et les balises ```json éventuelles. */
    fun clean(t: String): String {
        var s = t.replace(Regex("(?s)<think>.*?</think>"), "").trim()
        s = s.removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        val a = s.indexOf('{'); val b = s.lastIndexOf('}')
        return if (a >= 0 && b > a) s.substring(a, b + 1) else s
    }

    private suspend fun openAi(c: AiConfig, prompt: String, image: String?, retries: Int = 2): String = withContext(Dispatchers.IO) {
        if (c.baseUrl.isBlank()) throw AiError("Indiquez l'adresse du service dans Réglages › IA.")
        val model = if (image != null) c.visionModel else c.textModel
        if (model.isBlank()) throw AiError("Indiquez le nom du modèle dans Réglages › IA.")
        fun body(jsonMode: Boolean) = buildJsonObject {
            put("model", model)
            putJsonArray("messages") {
                addJsonObject {
                    put("role", "user")
                    putJsonArray("content") {
                        addJsonObject { put("type", "text"); put("text", prompt) }
                        if (image != null) addJsonObject {
                            put("type", "image_url")
                            putJsonObject("image_url") { put("url", "data:image/jpeg;base64,$image") }
                        }
                    }
                }
            }
            put("temperature", 0.1)
            put("max_tokens", 8192)
            if (jsonMode) putJsonObject("response_format") { put("type", "json_object") }
        }.toString()

        var (code, text) = post(c, body(true))
        // Certains modèles refusent le mode JSON : on réessaie sans
        if (code == 400 && !modelGone(code, text)) { val r = post(c, body(false)); code = r.first; text = r.second }
        // Modèle retiré par le fournisseur : on en choisit un autre parmi ceux qu'il propose aujourd'hui
        if (modelGone(code, text) && retries > 0) {
            val ids = runCatching { listModels(c) }.getOrDefault(emptyList())
            val other = pickModel(ids, image != null, exclude = model)
            if (other != null) {
                if (image != null) chosenVision = other else chosenText = other
                return@withContext openAi(c.copy(textModel = chosenText ?: c.textModel, visionModel = chosenVision ?: c.visionModel), prompt, image, retries - 1)
            }
        }
        if (code !in 200..299) throw AiError(explain(c, code, text, model))
        val root = runCatching { json.parseToJsonElement(text).jsonObject }.getOrElse { throw AiError("Réponse de l'IA illisible.") }
        root["choices"]?.jsonArray?.firstOrNull()?.jsonObject?.get("message")?.jsonObject
            ?.get("content")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: throw AiError("L'IA n'a rien répondu.")
    }

    /** Modèles choisis automatiquement pendant cette session, quand ceux prévus ont été retirés. */
    @Volatile private var chosenText: String? = null
    @Volatile private var chosenVision: String? = null

    private fun modelGone(code: Int, body: String): Boolean =
        code == 404 || (code == 400 && Regex("model_(decommissioned|not_found)|does not exist|decommissioned", RegexOption.IGNORE_CASE).containsMatchIn(body))

    /** Liste des modèles proposés par le fournisseur avec cette clé. */
    private fun listModels(c: AiConfig): List<String> {
        val conn = (URL("${c.baseUrl}/models").openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000; readTimeout = 30_000
            setRequestProperty("Authorization", "Bearer ${c.key}")
        }
        return try {
            if (conn.responseCode !in 200..299) return emptyList()
            val root = json.parseToJsonElement(conn.inputStream.bufferedReader().use { it.readText() }).jsonObject
            root["data"]?.jsonArray?.mapNotNull { it.jsonObject["id"]?.jsonPrimitive?.contentOrNull } ?: emptyList()
        } finally { conn.disconnect() }
    }

    /**
     * Choisit un modèle de remplacement : pour une photo, un modèle qui voit les images (Qwen, Llama 4, « vision »…) ;
     * pour du texte, de préférence un gros modèle généraliste. Les modèles audio, de modération ou de synthèse sont écartés.
     */
    fun pickModel(ids: List<String>, needsVision: Boolean, exclude: String? = null): String? {
        val usable = ids.filter { id ->
            id != exclude && listOf("whisper", "tts", "guard", "safeguard", "orpheus", "playai", "embed", "compound")
                .none { id.contains(it, ignoreCase = true) }
        }
        val prefs = if (needsVision) listOf("qwen3.8", "qwen3.7", "qwen3.6", "vision", "llama-4", "qwen", "gemma")
        else listOf("gpt-oss-120b", "qwen3.8", "qwen", "llama", "gpt-oss", "kimi", "deepseek", "mistral")
        for (p in prefs) usable.firstOrNull { it.contains(p, ignoreCase = true) }?.let { return it }
        return if (needsVision) null else usable.firstOrNull()
    }

    private fun post(c: AiConfig, body: String): Pair<Int, String> {
        val conn = (URL("${c.baseUrl}/chat/completions").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 20_000
            readTimeout = 120_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Authorization", "Bearer ${c.key}")
        }
        return try {
            conn.outputStream.use { it.write(body.toByteArray()) }
            val code = conn.responseCode
            val text = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            code to text
        } catch (e: java.io.IOException) {
            throw AiError("Pas de connexion internet, ou ${c.provider.label} ne répond pas.")
        } finally {
            conn.disconnect()
        }
    }

    private fun explain(c: AiConfig, code: Int, body: String, model: String): String {
        val who = if (c.builtIn) "la clé intégrée de l'app" else "votre clé ${c.provider.label}"
        return when (code) {
            401, 403 -> "Clé refusée ($who). Il faut mettre à jour l'app."
            404 -> "Modèle « $model » introuvable chez ${c.provider.label}. Il faut mettre à jour l'app."
            413 -> "Photo trop lourde pour ${c.provider.label}. Essayez une photo plus petite ou recadrée."
            429 -> "Limite gratuite de Groq atteinte. Réessayez dans une minute (ou demain si ça dure)."
            else -> "Erreur de ${c.provider.label} (code $code). " + body.take(160)
        }
    }
}

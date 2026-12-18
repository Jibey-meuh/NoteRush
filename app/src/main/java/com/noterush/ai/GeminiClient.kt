package com.noterush.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import kotlinx.serialization.json.addJsonObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Envoie une image + une consigne à Google Gemini (offre gratuite, clé personnelle)
 * et renvoie le texte de la réponse. La clé n'est envoyée qu'à Google.
 */
object GeminiClient {
    class GeminiException(msg: String) : Exception(msg)

    private val json = Json { ignoreUnknownKeys = true }

    /** Modèles Flash essayés dans l'ordre (le premier qui répond est gardé). */
    val FLASH_MODELS = listOf("gemini-3.8-flash", "gemini-3.6-flash")

    /** Lit une image avec le premier modèle Flash disponible. */
    suspend fun readPhoto(apiKey: String, prompt: String, jpegBase64: String): String {
        var last: GeminiException? = null
        for (m in FLASH_MODELS) {
            try { return readImage(apiKey, m, prompt, jpegBase64) }
            catch (e: GeminiException) { last = e; if (e.message?.contains("introuvable") != true) throw e }
        }
        throw last ?: GeminiException("Aucun modèle Gemini disponible.")
    }

    /** Pose une question en texte seul (sans image). */
    suspend fun ask(apiKey: String, model: String, prompt: String): String = readImage(apiKey, model, prompt, null)

    suspend fun readImage(apiKey: String, model: String, prompt: String, jpegBase64: String?): String =
        withContext(Dispatchers.IO) {
            if (apiKey.isBlank()) throw GeminiException("Ajoutez d'abord votre clé gratuite dans Réglages › IA.")
            val body = buildJsonObject {
                putJsonArray("contents") {
                    addJsonObject {
                        putJsonArray("parts") {
                            addJsonObject { put("text", prompt) }
                            if (jpegBase64 != null) addJsonObject {
                                putJsonObject("inline_data") {
                                    put("mime_type", "image/jpeg")
                                    put("data", jpegBase64)
                                }
                            }
                        }
                    }
                }
                putJsonObject("generationConfig") {
                    put("responseMimeType", "application/json")
                    put("temperature", 0.1)
                    put("maxOutputTokens", 16384)
                }
            }.toString()

            val url = URL("https://generativelanguage.googleapis.com/v1beta/models/${model.trim()}:generateContent")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 20_000
                readTimeout = 120_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("x-goog-api-key", apiKey.trim())
            }
            try {
                conn.outputStream.use { it.write(body.toByteArray()) }
                val code = conn.responseCode
                val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                    ?.bufferedReader()?.use { it.readText() }.orEmpty()
                if (code !in 200..299) throw GeminiException(explain(code, text))
                val root = json.parseToJsonElement(text).jsonObject
                root["candidates"]?.jsonArray?.firstOrNull()?.jsonObject
                    ?.get("content")?.jsonObject?.get("parts")?.jsonArray
                    ?.mapNotNull { (it as? JsonObject)?.get("text")?.jsonPrimitive?.contentOrNull }
                    ?.joinToString("")
                    ?.takeIf { it.isNotBlank() }
                    ?: throw GeminiException("L'IA n'a rien répondu (image refusée ou illisible).")
            } catch (e: java.io.IOException) {
                throw GeminiException("Pas de connexion internet, ou Google ne répond pas.")
            } finally {
                conn.disconnect()
            }
        }

    private fun explain(code: Int, body: String): String = when (code) {
        400 -> if (body.contains("API_KEY_INVALID") || body.contains("API key not valid"))
            "Clé invalide : vérifiez-la dans Réglages › IA." else "Requête refusée par Google (code 400)."
        401, 403 -> "Clé refusée par Google : vérifiez-la dans Réglages › IA."
        404 -> "Modèle d'IA introuvable."
        429 -> "Limite gratuite atteinte pour le moment. Réessayez dans une minute (ou demain)."
        else -> "Erreur de Google (code $code). Réessayez plus tard."
    }
}

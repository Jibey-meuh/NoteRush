package com.noterush.data

import android.content.Context
import com.noterush.core.FluteConfig
import com.noterush.core.SampleScores
import com.noterush.core.Score
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Un profil : chacun a sa flûte, ses partitions, ses sons et sa progression. */
@Serializable
data class Profile(val id: String, val name: String)

/** Sauvegarde locale (sur le téléphone) de la flûte, des partitions et des réglages, au format JSON. */
class Storage(context: Context) {
    private val prefs = context.getSharedPreferences("noterush", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = false }

    private inline fun <reified T> load(key: String, default: () -> T): T =
        prefs.getString(key, null)?.let { runCatching { json.decodeFromString<T>(it) }.getOrNull() } ?: default()

    private inline fun <reified T> save(key: String, value: T) =
        prefs.edit().putString(key, json.encodeToString(value)).apply()

    // ---------- Profils ----------
    fun loadProfiles(): List<Profile> = load("profiles") { listOf(Profile("default", "Moi")) }.ifEmpty { listOf(Profile("default", "Moi")) }
    fun saveProfiles(l: List<Profile>) = save("profiles", l)
    /** Profil actif : les données « par profil » sont rangées sous une clé qui lui est propre. */
    var profile: String = prefs.getString("activeProfile", null) ?: "default"
        set(v) { field = v; prefs.edit().putString("activeProfile", v).apply() }
    private fun k(key: String, id: String = profile) = if (id == "default") key else "p_${id}_$key"

    /** Efface toutes les données d'un profil. */
    fun deleteProfileData(id: String) {
        prefs.edit().apply { listOf("flute", "fluteList", "fluteIndex", "scores", "progress", "extraTunes", "sheets", "instruments").forEach { remove(k(it, id)) } }.apply()
    }
    /** Prépare un nouveau profil avec cette flûte et ces partitions. */
    fun initProfile(id: String, flute: FluteConfig, scores: List<Score>) {
        prefs.edit().putString(k("flute", id), json.encodeToString(flute)).putString(k("scores", id), json.encodeToString(scores)).apply()
    }

    fun loadFlute(): FluteConfig = load(k("flute")) { FluteConfig() }
    fun saveFlute(c: FluteConfig) = save(k("flute"), c)

    /** Plusieurs instruments pour un même profil (flûtes, tin whistle…). L'instrument actif est aussi dans « flute ». */
    fun loadFluteList(): List<FluteConfig> = load(k("fluteList")) { listOf(loadFlute()) }.ifEmpty { listOf(loadFlute()) }
    fun saveFluteList(l: List<FluteConfig>) = save(k("fluteList"), l)
    fun loadFluteIndex(): Int = load(k("fluteIndex")) { 0 }
    fun saveFluteIndex(i: Int) = save(k("fluteIndex"), i)

    fun loadScores(): List<Score> = load(k("scores")) { SampleScores.all }

    fun loadProgress(): com.noterush.core.ProgressData = load(k("progress")) { com.noterush.core.ProgressData() }
    fun saveProgress(p: com.noterush.core.ProgressData) = save(k("progress"), p)

    /** Airs faciles trouvés en ligne (écrits avec Sa = Do). */
    fun loadExtraTunes(): List<Score> = load(k("extraTunes")) { emptyList<Score>() }
    fun saveExtraTunes(l: List<Score>) = save(k("extraTunes"), l)
    fun saveScores(s: List<Score>) = save(k("scores"), s)

    // ---------- NoteRush : bibliothèque commune voix / instruments ----------
    /**
     * Partitions communes (hauteur réelle + paroles). La première fois, elles sont créées
     * à partir des partitions de flûte existantes, converties avec la tonalité de la flûte.
     */
    fun loadSheets(): List<com.noterush.core.Sheet> = load(k("sheets")) {
        val sa = loadFlute().saMidi
        loadScores().mapIndexed { i, sc -> com.noterush.core.Sheet.fromFluteScore(sc, sa, id = "migr$i") } +
            com.noterush.core.SungSongs.all
    }
    fun saveSheets(l: List<com.noterush.core.Sheet>) = save(k("sheets"), l)

    /** Instruments du joueur : la voix et la flûte personnalisée au départ. */
    fun loadInstruments(): List<com.noterush.core.Instrument> = load(k("instruments")) {
        listOf(com.noterush.core.Instrument.voice(), com.noterush.core.Instrument.flute(loadFlute()))
    }
    fun saveInstruments(l: List<com.noterush.core.Instrument>) = save(k("instruments"), l)

    fun loadSettings(): AppSettings = load("settings") { AppSettings() }.let { s ->
        // NoteRush ne propose plus le sargam : lettres internationales à la place
        s.copy(
            naming = if (s.naming == com.noterush.core.NoteNaming.SARGAM) com.noterush.core.NoteNaming.LETTERS else s.naming,
            secondaryNaming = s.secondaryNaming.takeIf { it != com.noterush.core.NoteNaming.SARGAM },
        )
    }.let { s ->
        // Anciennes versions : une couleur changée à la main reste la vôtre
        if (s.customLanes.isNotEmpty()) s
        else s.copy(customLanes = s.laneColors.indices.filter { s.laneColors[it] != AppSettings.DEFAULT_COLORS.getOrNull(it) }.toSet())
    }
    fun saveSettings(s: AppSettings) = save("settings", s)

    /** Export / import de la configuration de la flûte (pour la partager ou la sauvegarder). */
    fun exportFlute(c: FluteConfig): String = Json { prettyPrint = true; encodeDefaults = true }.encodeToString(c)
    fun importFlute(text: String): FluteConfig = json.decodeFromString(text)
}

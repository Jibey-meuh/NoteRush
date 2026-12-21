package com.noterush.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.noterush.audio.PitchListener
import com.noterush.core.FluteConfig
import com.noterush.core.MatchedNote
import com.noterush.core.NoteMatcher
import com.noterush.core.Score
import com.noterush.data.AppSettings
import com.noterush.data.Storage
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import com.noterush.ai.GeminiClient
import com.noterush.core.AiScoreParser
import com.noterush.core.FittedScore
import com.noterush.core.ScoreImporter
import com.noterush.core.Transposer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

/** Ce que le micro entend en ce moment. */
data class LiveState(
    val listening: Boolean = false,
    val hz: Double? = null,
    val rms: Double = 0.0,
    val match: MatchedNote? = null,
    val error: String? = null,
)

/**
 * Tout ce qu'il faut pour jouer une partition : la partition adaptée à l'instrument choisi,
 * la configuration d'écoute (la flûte, ou une « flûte virtuelle » pour la voix) et les paroles.
 */
data class PlayData(
    val score: Score,
    val config: FluteConfig,
    val voice: Boolean,
    /** Une syllabe par note de [score] (null = pas de parole), ou null si la partition n'a pas de paroles. */
    val lyrics: List<String?>?,
    val minHz: Double,
    val maxHz: Double,
)

/** Où en est un import de partition. */
sealed interface ImportState {
    data object Idle : ImportState
    data class Busy(val message: String) : ImportState
    data class Ready(val fitted: FittedScore) : ImportState
    data class Failed(val message: String) : ImportState
}

private const val MAX_TAKE_CHUNKS = 10 * 60 * 44100 / 1024  // 10 minutes max

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val storage = Storage(app)

    private val _flute = MutableStateFlow(storage.loadFlute())
    /** Tous les instruments du profil, et l'indice de celui qui est joué (son FluteConfig est dans _flute). */
    private val _fluteList = MutableStateFlow(storage.loadFluteList())
    val fluteList: StateFlow<List<FluteConfig>> = _fluteList.asStateFlow()
    private var fluteIdx = storage.loadFluteIndex().coerceIn(0, (_fluteList.value.size - 1).coerceAtLeast(0))
    val fluteIndex: Int get() = fluteIdx
    val flute: StateFlow<FluteConfig> = _flute.asStateFlow()

    private val _progress = MutableStateFlow(storage.loadProgress())
    /** Historique de jeu : niveau, séries, succès… */
    val progress: StateFlow<com.noterush.core.ProgressData> = _progress.asStateFlow()

    /**
     * Enregistre une séance de jeu et renvoie les succès qu'elle vient de débloquer.
     * Les séances trop courtes (moins de 3 notes jouées et 20 s) ne comptent pas.
     */
    fun recordSession(title: String, s: com.noterush.core.PerformanceScorer.Summary, seconds: Int, finished: Boolean, instrument: String = "flute:main"):
        List<com.noterush.core.Achievement> {
        if (s.played < 3 && seconds < 20) return emptyList()
        val today = java.time.LocalDate.now()
        val before = unlockedIds(_progress.value, today, instrument)
        val session = com.noterush.core.PlaySession(today.toString(), title, s.total, s.pitchAvg, s.rhythmAvg,
            s.played, s.count, s.perfect, s.maxCombo, seconds, finished, instrument)
        val p = _progress.value.copy(sessions = (_progress.value.sessions + session).takeLast(3000))
        _progress.value = p; storage.saveProgress(p)
        val after = com.noterush.core.Progress.achievements(p, today, instrument).filter { it.unlocked } +
            com.noterush.core.Progress.globalAchievements(p, today).filter { it.unlocked }
        return after.filter { it.id !in before }
    }

    /** Identifiants des succès débloqués pour [instrument] et les succès globaux. */
    fun unlockedIds(d: com.noterush.core.ProgressData, today: java.time.LocalDate, instrument: String?): Set<String> =
        (com.noterush.core.Progress.achievements(d, today, instrument) + com.noterush.core.Progress.globalAchievements(d, today))
            .filter { it.unlocked }.map { it.id }.toSet()

    /** Écoute la voix pendant [seconds] secondes et renvoie les hauteurs chantées (en MIDI). */
    suspend fun sampleVoice(seconds: Int, onTick: (Int) -> Unit = {}): List<Double> {
        startListening(null, 65.0, 1100.0)
        val out = ArrayList<Double>()
        try {
            val end = System.currentTimeMillis() + seconds * 1000L
            while (System.currentTimeMillis() < end) {
                _live.value.hz?.let { out += 69.0 + 12.0 * kotlin.math.ln(it / 440.0) / kotlin.math.ln(2.0) }
                onTick(((end - System.currentTimeMillis()) / 1000).toInt().coerceAtLeast(0))
                kotlinx.coroutines.delay(30)
            }
        } finally { stopListening() }
        return out
    }

    /** Crée une copie de la partition [idx] déplacée d'une octave (+12 au-dessus, -12 en dessous). */
    fun transposeOctave(idx: Int, semis: Int): String? {
        val sh = _sheets.value.getOrNull(idx) ?: return null
        val label = if (semis > 0) "octave au-dessus" else "octave en dessous"
        val copy = sh.copy(id = com.noterush.core.Sheet.newId(), favorite = false, title = "${sh.title} ($label)",
            notes = sh.notes.map { n -> n.midi?.let { n.copy(midi = it + semis) } ?: n })
        setSheets(_sheets.value.toMutableList().also { it.add(idx + 1, copy) })
        return "« ${copy.title} » ajoutée juste en dessous."
    }

    /** Crée une copie de la partition [idx] transposée dans la tessiture de voix. */
    fun transposeForVoice(idx: Int): String? {
        val sh = _sheets.value.getOrNull(idx) ?: return null
        val st = _settings.value
        val copy = com.noterush.core.VoiceFit.transpose(sh, st.voiceLow, st.voiceHigh)
        setSheets(_sheets.value.toMutableList().also { it.add(idx + 1, copy) })
        return "« ${copy.title} » ajoutée, dans ta tessiture (${st.voiceLow}–${st.voiceHigh})."
    }

    fun setDailyGoal(minutes: Int) {
        val p = _progress.value.copy(dailyGoalMinutes = minutes.coerceIn(5, 120))
        _progress.value = p; storage.saveProgress(p)
    }

    private val _extraTunes = MutableStateFlow(storage.loadExtraTunes())
    /** Airs faciles trouvés en ligne et gardés dans la liste. */
    val extraTunes: StateFlow<List<Score>> = _extraTunes.asStateFlow()
    fun addExtraTunes(l: List<Score>) {
        val known = (_extraTunes.value.map { it.title } + com.noterush.core.Repertoire.builtinTitles).map { it.lowercase() }.toSet()
        val v = _extraTunes.value + l.filter { it.title.lowercase() !in known }.distinctBy { it.title.lowercase() }
        _extraTunes.value = v; storage.saveExtraTunes(v)
    }

    // ---------- Bibliothèque commune (voix et instruments) ----------
    private val _sheets = MutableStateFlow(storage.loadSheets())
    /** Partitions communes : hauteur réelle, paroles, favoris. */
    val sheets: StateFlow<List<com.noterush.core.Sheet>> = _sheets.asStateFlow()

    /** Les mêmes partitions, vues par la flûte (notation sargam, adaptées à ses doigtés). Même ordre que [sheets]. */
    private val _scores = MutableStateFlow(_sheets.value.map { it.toFluteScore(storage.loadFlute()) })
    val scores: StateFlow<List<Score>> = _scores.asStateFlow()

    private fun setSheets(l: List<com.noterush.core.Sheet>) {
        _sheets.value = l; storage.saveSheets(l)
        _scores.value = l.map { it.toFluteScore(_flute.value) }
    }

    /** Ajoute une partition écrite pour la flûte (éditeur, import, découverte). */
    fun addScore(s: Score, origin: com.noterush.core.SheetOrigin = com.noterush.core.SheetOrigin.MINE, lyrics: List<String?>? = null) =
        setSheets(_sheets.value + com.noterush.core.Sheet.fromFluteScore(s, _flute.value.saMidi, origin = origin).withLyrics(lyrics))

    /** Ajoute une partition commune (code simple avec paroles…). Renvoie sa position dans la liste. */
    fun addSheet(sheet: com.noterush.core.Sheet): Int { setSheets(_sheets.value + sheet); return _sheets.value.size - 1 }

    /** Remplace la partition [idx] après modification (les favoris et, si possible, les paroles sont gardés). */
    fun replaceScore(idx: Int, s: Score, lyrics: List<String?>? = null) {
        val old = _sheets.value.getOrNull(idx) ?: return addScore(s, lyrics = lyrics)
        setSheets(_sheets.value.toMutableList().also { it[idx] = com.noterush.core.Sheet.updatedFrom(old, s, _flute.value.saMidi).withLyrics(lyrics) })
    }

    /** Duplique la partition [idx] (la copie est placée juste après). */
    /** Règle la difficulté de la partition [idx] (null = automatique). */
    fun setLevel(idx: Int, level: Int?) =
        setSheets(_sheets.value.mapIndexed { j, sh -> if (j == idx) sh.copy(level = level) else sh })

    /** Supprime plusieurs partitions d'un coup (par identifiant). */
    fun deleteSheets(ids: Set<String>) = setSheets(_sheets.value.filter { it.id !in ids })

    fun duplicateScore(idx: Int) {
        val sh = _sheets.value.getOrNull(idx) ?: return
        val copy = sh.copy(id = com.noterush.core.Sheet.newId(), title = sh.title + " (copie)", favorite = false,
            origin = com.noterush.core.SheetOrigin.MINE)
        setSheets(_sheets.value.toMutableList().also { it.add(idx + 1, copy) })
    }

    /** Crée une copie de la partition [idx] adaptée à la flûte (placée juste après). Renvoie l'explication de ce qui a changé. */
    fun adaptScoreToFlute(idx: Int): String? {
        val sh = _sheets.value.getOrNull(idx) ?: return null
        val (adapted, fitted) = sh.adaptedToFlute(_flute.value)
        setSheets(_sheets.value.toMutableList().also { it.add(idx + 1, adapted) })
        return "« ${adapted.title} » ajoutée. " + fitted.report()
    }

    fun deleteScore(idx: Int) = setSheets(_sheets.value.filterIndexed { j, _ -> j != idx })

    fun toggleFavorite(idx: Int) = setSheets(_sheets.value.mapIndexed { j, sh -> if (j == idx) sh.copy(favorite = !sh.favorite) else sh })

    /** Instrument choisi dans la bibliothèque (voix ou flûte). */
    fun currentInstrument(): com.noterush.core.Instrument {
        val st = _settings.value
        return if (st.voiceSelected) com.noterush.core.Instrument.voice(st.voiceLow, st.voiceHigh)
        else com.noterush.core.Instrument.flute(_flute.value)
    }

    /** Prépare la partition [idx] pour l'instrument choisi. */
    fun playData(idx: Int): PlayData? {
        val sheet = _sheets.value.getOrNull(idx) ?: return null
        val inst = currentInstrument()
        return if (inst.kind == com.noterush.core.InstrumentKind.FLUTE) {
            val score = _scores.value.getOrNull(idx) ?: sheet.toFluteScore(_flute.value)
            val lyrics = sheet.lyrics.takeIf { sheet.hasLyrics && it.size == score.notes.size }
            PlayData(score, _flute.value, false, lyrics, inst.minHz, inst.maxHz)
        } else {
            val fitted = inst.fit(sheet)
            PlayData(fitted.relativeTo(com.noterush.core.Instrument.VIRTUAL_SA), inst.playConfig(), true,
                fitted.lyrics.takeIf { sheet.hasLyrics }, inst.minHz, inst.maxHz)
        }
    }

    private val _settings = MutableStateFlow(storage.loadSettings().also { com.noterush.core.NoteNames.secondary = it.secondaryNaming; com.noterush.core.NoteNames.mainNaming = it.naming })
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private val _live = MutableStateFlow(LiveState())
    val live: StateFlow<LiveState> = _live.asStateFlow()

    /** Sortie son (métronome, accompagnement, écoute des enregistrements). */
    val audio = com.noterush.audio.AudioOut()
    val samples = com.noterush.audio.SampleStore(app).apply { setProfile(storage.profile) }

    // ---------- Profils ----------
    private val _profiles = MutableStateFlow(storage.loadProfiles())
    val profiles: StateFlow<List<com.noterush.data.Profile>> = _profiles.asStateFlow()
    private val _activeProfile = MutableStateFlow(storage.profile)
    val activeProfile: StateFlow<String> = _activeProfile.asStateFlow()

    /** Passe sur un autre profil : sa flûte, ses partitions, ses sons et sa progression. */
    fun switchProfile(id: String) {
        if (_profiles.value.none { it.id == id }) return
        stopListening()
        storage.profile = id
        _activeProfile.value = id
        _flute.value = storage.loadFlute()
        _fluteList.value = storage.loadFluteList()
        fluteIdx = storage.loadFluteIndex().coerceIn(0, (_fluteList.value.size - 1).coerceAtLeast(0))
        _sheets.value = storage.loadSheets()
        _scores.value = _sheets.value.map { it.toFluteScore(_flute.value) }
        _progress.value = storage.loadProgress()
        _extraTunes.value = storage.loadExtraTunes()
        samples.setProfile(id)
        _sampleVersion.value++
    }

    /** Crée un profil (avec une copie de la flûte actuelle, ou une flûte par défaut) et passe dessus. */
    fun addProfile(name: String, copyFlute: Boolean) {
        val id = "p" + System.currentTimeMillis()
        storage.initProfile(id, if (copyFlute) _flute.value else FluteConfig(), com.noterush.core.SampleScores.all)
        val l = _profiles.value + com.noterush.data.Profile(id, name.trim().ifBlank { "Profil ${_profiles.value.size + 1}" })
        _profiles.value = l; storage.saveProfiles(l)
        switchProfile(id)
    }

    fun renameProfile(id: String, name: String) {
        val l = _profiles.value.map { if (it.id == id) it.copy(name = name.trim().ifBlank { it.name }) else it }
        _profiles.value = l; storage.saveProfiles(l)
    }

    /** Supprime un profil (pas le profil actif). */
    fun deleteProfile(id: String) {
        if (id == _activeProfile.value || _profiles.value.size <= 1) return
        storage.deleteProfileData(id); samples.deleteProfile(id)
        val l = _profiles.value.filter { it.id != id }
        _profiles.value = l; storage.saveProfiles(l)
    }
    private val _recording = MutableStateFlow<String?>(null)  // clé de la note en cours d'enregistrement
    val recording: StateFlow<String?> = _recording.asStateFlow()
    private val _sampleVersion = MutableStateFlow(0)          // change quand un enregistrement change
    val sampleVersion: StateFlow<Int> = _sampleVersion.asStateFlow()

    /** Enregistre le son d'un doigté ([seconds] s, on n'en garde qu'un extrait). Le micro d'écoute est coupé pendant ce temps. */
    fun recordSample(f: com.noterush.core.Fingering, seconds: Double = 10.0, onResult: (String?) -> Unit) {
        if (_recording.value != null) return
        val wasListening = listenJob?.isActive == true
        stopListening()
        _recording.value = samples.key(f)
        viewModelScope.launch {
            val err = runCatching { samples.record(f, seconds) }.getOrElse { it.message ?: "Erreur d'enregistrement" }
            _recording.value = null
            _sampleVersion.value++
            if (wasListening) startListening()
            onResult(err)
        }
    }

    fun deleteSample(f: com.noterush.core.Fingering) { samples.delete(f); _sampleVersion.value++ }

    /** Fait entendre l'enregistrement d'un doigté (ou le son synthétisé s'il n'y en a pas). */
    fun previewSample(f: com.noterush.core.Fingering) {
        audio.start()
        val sr = com.noterush.audio.AudioOut.SAMPLE_RATE
        val data = samples.load(samples.key(f))
        audio.mixer.add(
            if (data != null) com.noterush.core.SampleVoice(data, data.size.toDouble() / sr, sr, 0.9f)
            else com.noterush.core.FluteVoice(_flute.value.expectedHz(f), 1.2, sr, 0.6f),
        )
    }

    // ---------- Enregistrement de votre prise pendant le jeu ----------
    @Volatile private var takeOn = false
    private val takeChunks = ArrayList<FloatArray>()
    private val _takeSeconds = MutableStateFlow(0.0)
    /** Durée de la dernière prise enregistrée, en secondes (0 = aucune). */
    val takeSeconds: StateFlow<Double> = _takeSeconds.asStateFlow()

    /** Commence une nouvelle prise (efface la précédente). */
    fun newTake() { synchronized(takeChunks) { takeChunks.clear() }; _takeSeconds.value = 0.0 }
    /** Met en route / en pause l'enregistrement de la prise (le micro d'écoute doit être actif). */
    fun setTakeRecording(on: Boolean) {
        takeOn = on
        if (!on) _takeSeconds.value = synchronized(takeChunks) { takeChunks.sumOf { it.size } } / com.noterush.audio.AudioOut.SAMPLE_RATE.toDouble()
    }
    private fun takeSamples(): FloatArray = synchronized(takeChunks) {
        val out = FloatArray(takeChunks.sumOf { it.size }); var p = 0
        takeChunks.forEach { System.arraycopy(it, 0, out, p, it.size); p += it.size }; out
    }
    /** Fait réécouter la prise (volume remonté pour bien s'entendre). */
    fun playTake() {
        val data = takeSamples(); if (data.isEmpty()) return
        val peak = data.maxOf { kotlin.math.abs(it) }.coerceAtLeast(1e-4f)
        audio.start(); audio.mixer.clear()
        audio.mixer.add(com.noterush.core.BufferVoice(data, (0.9f / peak).coerceAtMost(8f)))
    }
    fun stopPlayback() = audio.mixer.clear()
    /** Écrit la prise en .wav dans le cache et renvoie le fichier (pour la partager). */
    fun takeWav(): java.io.File? {
        val data = takeSamples(); if (data.isEmpty()) return null
        val peak = data.maxOf { kotlin.math.abs(it) }.coerceAtLeast(1e-4f)
        val g = (0.9f / peak).coerceAtMost(8f)
        val sr = com.noterush.audio.AudioOut.SAMPLE_RATE
        val dir = java.io.File(getApplication<Application>().cacheDir, "takes").apply { mkdirs() }
        val f = java.io.File(dir, "ma-prise.wav")
        val bb = java.nio.ByteBuffer.allocate(44 + data.size * 2).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        bb.put("RIFF".toByteArray()).putInt(36 + data.size * 2).put("WAVE".toByteArray())
        bb.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(sr).putInt(sr * 2).putShort(2).putShort(16)
        bb.put("data".toByteArray()).putInt(data.size * 2)
        data.forEach { bb.putShort((it * g * 32767f).coerceIn(-32768f, 32767f).toInt().toShort()) }
        f.writeBytes(bb.array())
        return f
    }

    private val _import = MutableStateFlow<ImportState>(ImportState.Idle)
    val importState: StateFlow<ImportState> = _import.asStateFlow()
    fun clearImport() { _import.value = ImportState.Idle }

    /** Importe un fichier choisi par l'utilisateur (MIDI, MusicXML, texte) et l'adapte à la flûte. */
    fun importFile(uri: Uri) {
        _import.value = ImportState.Busy("Lecture du fichier…")
        viewModelScope.launch {
            _import.value = try {
                val app = getApplication<Application>()
                val (name, bytes) = withContext(Dispatchers.IO) {
                    val name = app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                        ?.use { c -> if (c.moveToFirst()) c.getString(0) else null } ?: "partition"
                    val bytes = app.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: throw IllegalStateException("Fichier illisible")
                    if (bytes.size > 5_000_000) throw IllegalStateException("Fichier trop gros")
                    name to bytes
                }
                ImportState.Ready(withContext(Dispatchers.Default) { ScoreImporter.import(name, bytes, _flute.value) })
            } catch (e: Exception) {
                ImportState.Failed(e.message ?: "Import impossible")
            }
        }
    }

    /** Crée une partition à partir d'un fichier audio du téléphone (analyse sur le téléphone, sans internet). */
    fun scoreFromAudio(uri: Uri) {
        _import.value = ImportState.Busy("Lecture du son…")
        viewModelScope.launch {
            _import.value = try {
                val app = getApplication<Application>()
                val (name, pcm) = withContext(Dispatchers.IO) {
                    val name = app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                        ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }?.substringBeforeLast('.') ?: "Mon enregistrement"
                    name to com.noterush.audio.AudioDecoder.decode(app, uri, com.noterush.core.AudioTranscriber.MAX_SECONDS)
                }
                _import.value = ImportState.Busy("Je repère les notes et le rythme…")
                ImportState.Ready(withContext(Dispatchers.Default) {
                    Transposer.direct(com.noterush.core.AudioTranscriber.transcribe(pcm.samples, pcm.sampleRate, name, 0.005, _flute.value.a4Hz), _flute.value)
                })
            } catch (e: Exception) {
                ImportState.Failed(e.message ?: "Analyse impossible")
            }
        }
    }

    /** Crée une partition à partir de ce qui vient d'être enregistré au micro (voir [newTake]). */
    fun scoreFromTake(title: String) {
        val data = takeSamples()
        _import.value = ImportState.Busy("Je repère les notes et le rythme…")
        viewModelScope.launch {
            _import.value = try {
                ImportState.Ready(withContext(Dispatchers.Default) {
                    Transposer.direct(
                        com.noterush.core.AudioTranscriber.transcribe(data, com.noterush.audio.AudioOut.SAMPLE_RATE, title, _settings.value.minRms / 2, _flute.value.a4Hz),
                        _flute.value,
                    )
                })
            } catch (e: Exception) {
                ImportState.Failed(e.message ?: "Analyse impossible")
            }
        }
    }

    /**
     * Lecture d'une photo en plusieurs passages, pour ne rien perdre des longues partitions :
     * l'IA compte d'abord les lignes de musique, puis transcrit chaque ligne séparément.
     * Si le comptage échoue, on revient à une lecture de la page entière d'un coup.
     */
    private suspend fun readPhotoLineByLine(s: com.noterush.data.AppSettings, b64: String): Pair<com.noterush.core.Melody, String?> {
        _import.value = ImportState.Busy("L'IA regarde la partition…")
        val overview = runCatching { AiScoreParser.parseOverview(com.noterush.ai.AiClient.readImage(s, AiScoreParser.OVERVIEW_PROMPT, b64)) }
            .getOrElse { e -> if (e is AiScoreParser.AiException && e.message?.startsWith("L'IA n'a pas pu") == true) throw e else null }
        if (overview == null || overview.systems <= 1) {
            _import.value = ImportState.Busy("L'IA lit la partition… (jusqu'à une minute)")
            val m = AiScoreParser.parse(com.noterush.ai.AiClient.readImage(s, AiScoreParser.PROMPT, b64))
            return (if (overview != null && overview.title.isNotBlank()) m.copy(title = overview.title) else m) to null
        }
        val lines = ArrayList<com.noterush.core.Melody>()
        val missed = ArrayList<Int>()
        var lastError: Exception? = null
        for (i in 1..overview.systems) {
            _import.value = ImportState.Busy("L'IA lit la ligne $i sur ${overview.systems}…")
            var line: com.noterush.core.Melody? = null
            for (attempt in 0..1) {
                line = try {
                    AiScoreParser.parse(com.noterush.ai.AiClient.readImage(s, AiScoreParser.systemPrompt(i, overview.systems, overview), b64))
                } catch (e: Exception) { lastError = e; null }
                if (line != null) break
            }
            if (line != null) lines += line else missed += i
        }
        if (lines.isEmpty()) throw lastError ?: AiScoreParser.AiException("Aucune note reconnue sur la photo")
        val note = if (missed.isEmpty()) "L'IA a lu les ${overview.systems} lignes de la partition."
            else "⚠ L'IA n'a pas pu lire la ou les ligne(s) ${missed.joinToString(", ")} sur ${overview.systems} : complète-les dans le code ou réessaie."
        return AiScoreParser.merge(overview, lines) to note
    }

    /** Envoie la photo d'une partition à l'IA gratuite, puis adapte la mélodie lue à la flûte. */
    fun importPhoto(uri: Uri) {
        _import.value = ImportState.Busy("Préparation de la photo…")
        viewModelScope.launch {
            _import.value = try {
                val app = getApplication<Application>()
                val b64 = withContext(Dispatchers.IO) {
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    app.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                    var sample = 1
                    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 2400) sample *= 2
                    val bmp = app.contentResolver.openInputStream(uri)?.use {
                        BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
                    } ?: throw IllegalStateException("Image illisible")
                    val out = ByteArrayOutputStream()
                    bmp.compress(Bitmap.CompressFormat.JPEG, 85, out)
                    bmp.recycle()
                    Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
                }
                val s = _settings.value
                val (melody, note) = readPhotoLineByLine(s, b64)
                ImportState.Ready(withContext(Dispatchers.Default) { Transposer.direct(melody, _flute.value).copy(note = note) })
            } catch (e: Exception) {
                ImportState.Failed(e.message ?: "Lecture impossible")
            }
        }
    }

    private var listenJob: Job? = null
    private var smoothedHz: Double? = null
    private val pitchStabilizer = com.noterush.core.PitchStabilizer()

    fun updateFlute(c: FluteConfig) {
        _flute.value = c; storage.saveFlute(c)
        _fluteList.value = _fluteList.value.toMutableList().also { if (fluteIdx in it.indices) it[fluteIdx] = c }
        storage.saveFluteList(_fluteList.value)
        _scores.value = _sheets.value.map { it.toFluteScore(c) }
    }

    /** Ajoute un instrument au profil et le choisit. */
    fun addFlute(c0: FluteConfig) {
        stopListening()
        val c = c0.copy(uid = java.util.UUID.randomUUID().toString().take(8))
        _fluteList.value = _fluteList.value + c
        fluteIdx = _fluteList.value.lastIndex
        storage.saveFluteList(_fluteList.value); storage.saveFluteIndex(fluteIdx)
        selectFluteInternal(c)
    }

    /** Choisit l'instrument joué (ses doigtés et sa tonalité). */
    fun switchFlute(i: Int) {
        val c = _fluteList.value.getOrNull(i) ?: return
        if (i == fluteIdx) return
        stopListening()
        fluteIdx = i; storage.saveFluteIndex(i)
        selectFluteInternal(c)
    }

    /** Retire l'instrument [i] (il faut en garder au moins un). */
    fun removeFlute(i: Int) {
        if (_fluteList.value.size <= 1 || i !in _fluteList.value.indices) return
        _fluteList.value = _fluteList.value.filterIndexed { j, _ -> j != i }
        storage.saveFluteList(_fluteList.value)
        val next = if (i <= fluteIdx) (fluteIdx - 1).coerceAtLeast(0) else fluteIdx
        fluteIdx = next; storage.saveFluteIndex(next)
        selectFluteInternal(_fluteList.value[next])
    }

    private fun selectFluteInternal(c: FluteConfig) {
        _flute.value = c; storage.saveFlute(c)
        _scores.value = _sheets.value.map { it.toFluteScore(c) }
    }
    fun updateSettings(s: AppSettings) {
        com.noterush.core.NoteNames.secondary = s.secondaryNaming
        com.noterush.core.NoteNames.mainNaming = s.naming
        _settings.value = s; storage.saveSettings(s)
    }

    fun exportFlute(): String = storage.exportFlute(_flute.value)
    fun importFlute(text: String): Boolean =
        runCatching { updateFlute(storage.importFlute(text)) }.isSuccess

    /** Configuration utilisée pour reconnaître les notes (null = la flûte). Le jeu à la voix y met sa « flûte virtuelle ». */
    @Volatile private var listenAs: FluteConfig? = null

    /**
     * Écoute le micro. [config] : instrument à reconnaître (par défaut la flûte) ;
     * [minHz]..[maxHz] : plage de fréquences analysée (la voix descend plus bas que la flûte).
     */
    fun startListening(config: FluteConfig? = null, minHz: Double = 150.0, maxHz: Double = 3000.0) {
        if (listenJob?.isActive == true) {
            if (config === listenAs) return
            stopListening()
        }
        listenAs = config
        listenJob = viewModelScope.launch {
            _live.value = LiveState(listening = true)
            try {
                PitchListener.readings({ _settings.value.minRms }, { buf -> if (takeOn) synchronized(takeChunks) { if (takeChunks.size < MAX_TAKE_CHUNKS) takeChunks += buf } }, minHz, maxHz).collect { r ->
                    // Léger lissage pour un affichage stable, remis à zéro si la note change franchement
                    // Filtre les pics et les erreurs d'octave de la détection (voir PitchStabilizer)
                    val hz = pitchStabilizer.feed(r.hz)
                    val match = hz?.let { NoteMatcher.match(it, listenAs ?: _flute.value, _settings.value.toleranceCents) }
                    _live.value = LiveState(true, hz, r.rms, match)
                }
            } catch (e: Exception) {
                _live.value = LiveState(false, error = e.message ?: "Micro indisponible")
            }
        }
    }

    fun stopListening() {
        listenJob?.cancel()
        listenJob = null
        listenAs = null
        smoothedHz = null
        pitchStabilizer.reset()
        _live.value = LiveState()
    }

    override fun onCleared() { stopListening(); audio.stop() }
}

package com.noterush.data

import com.noterush.core.NoteNaming
import kotlinx.serialization.Serializable

@Serializable
enum class Accompaniment(val label: String) {
    NONE("Pas de son"),
    SYNTH("Son de piano"),
    SAMPLES("Mes enregistrements"),
}

/** Réglages généraux de l'application (écran "Réglages"). */
@Serializable
data class AppSettings(
    val naming: NoteNaming = NoteNaming.LETTERS,
    /** (Ancien) Seconde notation, toujours affichée entre parenthèses à côté de la première (null = aucune). */
    val secondaryNaming: NoteNaming? = null,
    /** Une couleur par colonne : Sa, Re, Ga, Ma, Pa, Dha, Ni (format 0xAARRGGBB). */
    val laneColors: List<Long> = DEFAULT_COLORS,
    /** Colonnes dont vous avez choisi la couleur. Les autres suivent l'arc-en-ciel : grave = rouge, aigu = violet. */
    val customLanes: Set<Int> = emptySet(),
    /** Volume minimum pour qu'un son soit analysé (évite de réagir au bruit). */
    val minRms: Double = 0.01,
    /** Écart de justesse toléré pour reconnaître une note, en cents. */
    val toleranceCents: Int = 40,
    /** Niveau de jeu : facile, moyen ou difficile (timing et points). */
    val difficulty: com.noterush.core.Difficulty = com.noterush.core.Difficulty.MEDIUM,
    /** Hauteur d'un temps dans la partition défilante, en dp (plus grand = défile plus vite). */
    val pixelsPerBeat: Int = 110,
    val showFingeringsInPlay: Boolean = true,
    /** Métronome pendant le jeu. */
    val metronomeOn: Boolean = false,
    val metronomeVolume: Float = 0.6f,
    /** Son qui accompagne la partition : aucun, flûte synthétisée, ou vos enregistrements. */
    val accompaniment: Accompaniment = Accompaniment.NONE,
    val accompanimentVolume: Float = 0.6f,
    /** Nombre de temps par mesure (lignes de mesure + accent du métronome). */
    val beatsPerBar: Int = 4,
    /** Votre propre clé d'IA (facultative : sinon l'app utilise sa clé Groq intégrée). Reste sur le téléphone. */
    val geminiApiKey: String = "",
    /** Modèle utilisé avec votre clé (vide = modèle conseillé du fournisseur). */
    val aiModel: String = "",
    /** Fournisseur de votre clé personnelle. */
    val aiProvider: com.noterush.ai.AiProvider = com.noterush.ai.AiProvider.GEMINI,
    /** Adresse du service, pour un fournisseur « compatible OpenAI » au choix. */
    val aiBaseUrl: String = "",
    /** Instrument choisi pour jouer les partitions : « voice » ou « flute ». */
    val instrument: String = "flute",
    /** Tessiture de la voix (notes MIDI), réglée dans la bibliothèque. Par défaut : ténor / alto (Do3–Do5). */
    val voiceLow: Int = 48,
    val voiceHigh: Int = 72,
    /** Couleur de chaque note, de C à B (arc-en-ciel : C rouge … B violet). Les dièses prennent la couleur entre deux. */
    val noteColors: List<Long> = RAINBOW,
) {
    val voiceSelected: Boolean get() = instrument == "voice"

    /** Choisit la couleur d'une colonne (elle ne suit plus l'arc-en-ciel automatique). */
    fun withLaneColor(lane: Int, c: Long) =
        copy(laneColors = laneColors.toMutableList().also { it[lane] = c }, customLanes = customLanes + lane)

    /** Revient à l'arc-en-ciel automatique pour toutes les notes. */
    fun withDefaultColors() = copy(laneColors = DEFAULT_COLORS, customLanes = emptySet(), noteColors = RAINBOW)

    /** Change la couleur d'une note (0 = C … 6 = B). */
    fun withNoteColor(letter: Int, c: Long) =
        copy(noteColors = (noteColors.takeIf { it.size == 7 } ?: RAINBOW).toMutableList().also { it[letter] = c })

    companion object {
        /** Arc-en-ciel de NoteRush : C rouge, D orange, E jaune, F vert, G bleu, A indigo, B violet. */
        val RAINBOW = listOf(
            0xFFE53935, // C rouge
            0xFFFB8C00, // D orange
            0xFFFDD835, // E jaune
            0xFF43A047, // F vert
            0xFF1E88E5, // G bleu
            0xFF3949AB, // A indigo
            0xFF8E24AA, // B violet
        )
        val DEFAULT_COLORS = listOf(
            0xFFE53935, // Sa  rouge
            0xFFFB8C00, // Re  orange
            0xFFFDD835, // Ga  jaune
            0xFF43A047, // Ma  vert
            0xFF00ACC1, // Pa  turquoise
            0xFF1E88E5, // Dha bleu
            0xFF8E24AA, // Ni  violet
        )
        /** Couleurs proposées quand on touche une pastille pour la changer. */
        val PALETTE = DEFAULT_COLORS + listOf(0xFFD81B60, 0xFF6D4C41, 0xFF546E7A, 0xFFFFFFFF, 0xFF7CB342)
    }
}

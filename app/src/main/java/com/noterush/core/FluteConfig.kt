package com.noterush.core

import kotlinx.serialization.Serializable
import kotlin.math.pow

@Serializable
enum class HoleState { OPEN, HALF, CLOSED }

@Serializable
enum class Breath(val label: String) { NORMAL("souffle normal"), STRONG("souffle fort") }

/**
 * Un doigté : l'état de chaque trou (trou 1 = le plus proche de l'embouchure)
 * et la note qu'il produit.
 * [centsOffset] permet d'ajuster la justesse réelle de VOTRE flûte pour ce doigté
 * (ex. +12 si la note sort un peu haute). Rempli à la main ou par l'étalonnage.
 */
@Serializable
data class Fingering(
    val holes: List<HoleState>,
    val swara: Swara,
    val octave: Int,
    val breath: Breath = Breath.NORMAL,
    val centsOffset: Int = 0,
) {
    /** Écart en demi-tons depuis Sa médium. */
    val semitonesFromSa: Int get() = swara.semitone + 12 * octave
}

/**
 * Tout ce qui décrit votre flûte. Entièrement modifiable dans l'écran "Ma flûte".
 *
 * [saMidi] : note MIDI du Sa médium (la "tonalité" de la bansuri). Une bansuri "en Mi" médium = Mi4 = 64.
 * [saCents] : réglage fin de la tonalité, en cents (100 cents = 1 demi-ton).
 * [a4Hz] : diapason de référence (440 Hz en général).
 */
/** Types de flûtes proposés dans « Ma flûte ». Chacun a ses doigtés de départ et sa tonalité habituelle. */
@Serializable
enum class FluteType(val label: String, val holeCount: Int, val saMidi: Int, val defaultName: String, val holeNames: List<String>) {
    BANSURI_7("Bansuri 7 trous", 7, 64, "Ma bansuri", (1..7).map { "Trou $it" }),
    BANSURI_6("Bansuri 6 trous", 6, 64, "Ma bansuri", (1..6).map { "Trou $it" }),
    TIN_WHISTLE("Tin whistle (en Ré)", 6, 74, "Mon tin whistle", (1..6).map { "Trou $it" }),
    TRAVERSIERE("Flûte traversière (en Do)", 9, 72, "Ma flûte traversière",
        listOf("Pouce", "Index G", "Majeur G", "Annulaire G", "Clé sol# (auric. G)", "Index D", "Majeur D", "Annulaire D", "Clé ré# (auric. D)")),
    FLUTE_A_BEC("Flûte à bec soprano (en Do)", 8, 72, "Ma flûte à bec", listOf("Pouce") + (1..7).map { "Trou $it" }),
}

@Serializable
data class FluteConfig(
    val name: String = "Ma bansuri",
    /** Identifiant de l'instrument (records et succès propres à chaque instrument). */
    val uid: String = "main",
    val type: FluteType = FluteType.BANSURI_7,
    val holeCount: Int = 7,
    val saMidi: Int = 64,
    val saCents: Int = 0,
    val a4Hz: Double = 440.0,
    val fingerings: List<Fingering> = DefaultFingerings.forHoles(7),
) {
    /** Fréquence du Sa médium en Hz. */
    val saHz: Double get() = a4Hz * 2.0.pow((saMidi - 69 + saCents / 100.0) / 12.0)

    /** Fréquence attendue pour un doigté, en tenant compte de son réglage fin. */
    fun expectedHz(f: Fingering): Double =
        saHz * 2.0.pow((f.semitonesFromSa * 100 + f.centsOffset) / 1200.0)

    /**
     * Doigté de cette note, ou à défaut celui de la note la plus proche sur la flûte
     * (au demi-ton le plus proche, souffle normal de préférence). Null seulement si aucun doigté n'existe.
     */
    fun nearestFingering(swara: Swara, octave: Int): Fingering? = fingeringFor(swara, octave) ?: run {
        val target = swara.semitone + 12 * octave
        // Même note à une autre octave d'abord (c'est le même doigté, souffle différent)
        fingerings.filter { it.swara == swara }.minByOrNull { kotlin.math.abs(it.octave - octave) * 10 + (if (it.breath == Breath.STRONG) 1 else 0) }
            ?.let { return@run it }
        fingerings.minByOrNull { kotlin.math.abs(it.semitonesFromSa - target) * 10 + (if (it.breath == Breath.STRONG) 1 else 0) }
    }

    /** Doigtés de départ pour ce type de flûte (et ce nombre de trous). */
    fun defaults(): List<Fingering> = DefaultFingerings.forType(type, holeCount)

    fun fingeringFor(swara: Swara, octave: Int): Fingering? =
        fingerings.firstOrNull { it.swara == swara && it.octave == octave }

    /** Change le nombre de trous en adaptant les doigtés existants (ajoute/retire des trous en bas). */
    fun withHoleCount(n: Int): FluteConfig {
        require(n in 1..12)
        val fixed = fingerings.map { f ->
            val h = if (f.holes.size >= n) f.holes.take(n) else f.holes + List(n - f.holes.size) { HoleState.CLOSED }
            f.copy(holes = h)
        }
        return copy(holeCount = n, fingerings = fixed)
    }
}

/**
 * Doigtés de départ, les plus courants sur une bansuri.
 * Ce sont des valeurs de départ : chaque flûte est différente, tout se modifie dans l'app.
 * Avec 6 trous, Sa = 3 trous du haut bouchés. Le 7e trou (petit doigt) permet de descendre au Ma grave.
 */
object DefaultFingerings {
    private fun parse(s: String): List<HoleState> = s.map {
        when (it) {
            'X' -> HoleState.CLOSED
            'H' -> HoleState.HALF
            else -> HoleState.OPEN
        }
    }

    // Motifs pour 7 trous (X = bouché, H = à moitié, O = ouvert)
    private val base7 = listOf(
        Triple("XXXXXXX", Swara.MA, Octave.MANDRA),
        Triple("XXXXXXO", Swara.PA, Octave.MANDRA),
        Triple("XXXXHOO", Swara.DHA_KOMAL, Octave.MANDRA),
        Triple("XXXXXOO", Swara.DHA, Octave.MANDRA),
        Triple("XXXHOOO", Swara.NI_KOMAL, Octave.MANDRA),
        Triple("XXXXOOO", Swara.NI, Octave.MANDRA),
        Triple("XXXOOOO", Swara.SA, Octave.MADHYA),
        Triple("XXHOOOO", Swara.RE_KOMAL, Octave.MADHYA),
        Triple("XXOOOOO", Swara.RE, Octave.MADHYA),
        Triple("XHOOOOO", Swara.GA_KOMAL, Octave.MADHYA),
        Triple("XOOOOOO", Swara.GA, Octave.MADHYA),
        Triple("HOOOOOO", Swara.MA, Octave.MADHYA),
        Triple("OOOOOOO", Swara.MA_TIVRA, Octave.MADHYA),
    )

    // Notes obtenues en soufflant plus fort (octave au-dessus des doigtés graves)
    private val strong7 = listOf(
        Triple("XXXXXXO", Swara.PA, Octave.MADHYA),
        Triple("XXXXXOO", Swara.DHA, Octave.MADHYA),
        Triple("XXXHOOO", Swara.NI_KOMAL, Octave.MADHYA),
        Triple("XXXXOOO", Swara.NI, Octave.MADHYA),
        Triple("XXXOOOO", Swara.SA, Octave.TAR),
        Triple("XXOOOOO", Swara.RE, Octave.TAR),
        Triple("XOOOOOO", Swara.GA, Octave.TAR),
        Triple("HOOOOOO", Swara.MA, Octave.TAR),
    )

    private fun list(vararg rows: Triple<String, Swara, Int>, breath: Breath = Breath.NORMAL) =
        rows.map { (p, sw, o) -> Fingering(parse(p), sw, o, breath) }
    private fun t(p: String, sw: Swara, o: Int) = Triple(p, sw, o)

    /** Tin whistle en Ré (Sa = Ré5) : 6 trous, octave du haut en soufflant plus fort. */
    private val whistle = list(
        t("XXXXXX", Swara.SA, 0), t("XXXXXO", Swara.RE, 0), t("XXXXHO", Swara.GA_KOMAL, 0), t("XXXXOO", Swara.GA, 0),
        t("XXXOOO", Swara.MA, 0), t("XXHOOO", Swara.MA_TIVRA, 0), t("XXOOOO", Swara.PA, 0), t("XHOOOO", Swara.DHA_KOMAL, 0),
        t("XOOOOO", Swara.DHA, 0), t("OXXOOO", Swara.NI_KOMAL, 0), t("OOOOOO", Swara.NI, 0),
    ) + list(
        t("XXXXXX", Swara.SA, 1), t("XXXXXO", Swara.RE, 1), t("XXXXOO", Swara.GA, 1), t("XXXOOO", Swara.MA, 1),
        t("XXOOOO", Swara.PA, 1), t("XOOOOO", Swara.DHA, 1), t("OXOOOO", Swara.NI_KOMAL, 1), t("OOOOOO", Swara.NI, 1),
        breath = Breath.STRONG,
    )

    /**
     * Flûte traversière en Do (Sa = Do5). 9 clés dans l'ordre : pouce, index/majeur/annulaire gauches,
     * clé de sol# (auriculaire gauche), index/majeur/annulaire droits, clé de ré# (auriculaire droit).
     * Grave = 1er registre, médium à partir du Do5 (souffle plus fort pour Ré5 à Si5).
     */
    private val traversiere = list(
        t("XXXXOXXXO", Swara.RE, -1), t("XXXXOXXXX", Swara.GA_KOMAL, -1), t("XXXXOXXOX", Swara.GA, -1),
        t("XXXXOXOOX", Swara.MA, -1), t("XXXXOOOXX", Swara.MA_TIVRA, -1), t("XXXXOOOOX", Swara.PA, -1),
        t("XXXXXOOOX", Swara.DHA_KOMAL, -1), t("XXXOOOOOX", Swara.DHA, -1), t("XXOOOXOOX", Swara.NI_KOMAL, -1),
        t("XXOOOOOOX", Swara.NI, -1), t("OXOOOOOOX", Swara.SA, 0), t("OOOOOOOOX", Swara.RE_KOMAL, 0),
    ) + list(
        t("XOXXOXXXO", Swara.RE, 0), t("XOXXOXXXX", Swara.GA_KOMAL, 0), t("XXXXOXXOX", Swara.GA, 0),
        t("XXXXOXOOX", Swara.MA, 0), t("XXXXOOOXX", Swara.MA_TIVRA, 0), t("XXXXOOOOX", Swara.PA, 0),
        t("XXXXXOOOX", Swara.DHA_KOMAL, 0), t("XXXOOOOOX", Swara.DHA, 0), t("XXOOOXOOX", Swara.NI_KOMAL, 0),
        t("XXOOOOOOX", Swara.NI, 0), t("OXOOOOOOX", Swara.SA, 1),
        breath = Breath.STRONG,
    )

    /** Flûte à bec soprano baroque en Do (Sa = Do5) : pouce + 7 trous. H sur le pouce = pouce entrouvert. */
    private val recorder = list(
        t("XXXXXXXX", Swara.SA, 0), t("XXXXXXXO", Swara.RE, 0), t("XXXXXXOX", Swara.GA_KOMAL, 0), t("XXXXXXOO", Swara.GA, 0),
        t("XXXXXOXX", Swara.MA, 0), t("XXXXOXXO", Swara.MA_TIVRA, 0), t("XXXXOOOO", Swara.PA, 0), t("XXXOXXOO", Swara.DHA_KOMAL, 0),
        t("XXXOOOOO", Swara.DHA, 0), t("XXOXXOOO", Swara.NI_KOMAL, 0), t("XXOOOOOO", Swara.NI, 0),
        t("XOXOOOOO", Swara.SA, 1), t("OXXOOOOO", Swara.RE_KOMAL, 1), t("OOXOOOOO", Swara.RE, 1),
    ) + list(
        t("HXXXXXOO", Swara.GA, 1), t("HXXXXOXO", Swara.MA, 1), t("HXXXOOOO", Swara.PA, 1), t("HXXOOOOO", Swara.DHA, 1),
        breath = Breath.STRONG,
    )

    fun forType(type: FluteType, n: Int = type.holeCount): List<Fingering> = when (type) {
        FluteType.BANSURI_7, FluteType.BANSURI_6 -> forHoles(n)
        FluteType.TIN_WHISTLE -> whistle
        FluteType.TRAVERSIERE -> traversiere
        FluteType.FLUTE_A_BEC -> recorder
    }.map { f -> if (f.holes.size == n) f else f.copy(holes = if (n >= f.holes.size) f.holes + List(n - f.holes.size) { HoleState.OPEN } else f.holes.take(n)) }

    fun forHoles(n: Int): List<Fingering> {
        val all = base7.map { (p, s, o) -> Fingering(parse(p), s, o, Breath.NORMAL) } +
            strong7.map { (p, s, o) -> Fingering(parse(p), s, o, Breath.STRONG) }
        // Pour moins de 7 trous, on retire les trous du bas : le Ma grave (petit doigt) disparaît.
        return all
            .filterNot { n < 7 && it.swara == Swara.MA && it.octave == Octave.MANDRA }
            .map { f ->
                val h = if (n >= f.holes.size) f.holes + List(n - f.holes.size) { HoleState.OPEN } else f.holes.take(n)
                f.copy(holes = h)
            }
    }
}

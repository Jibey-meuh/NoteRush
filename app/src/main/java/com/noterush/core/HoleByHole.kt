package com.noterush.core

import kotlin.math.roundToInt

/**
 * Enregistrement « trou par trou » : on part de tous les trous bouchés,
 * puis on ouvre un trou de plus à chaque étape, du bas (pied de la flûte) vers l'embouchure.
 */
object HoleByHole {
    /** Les doigtés à parcourir : n+1 étapes pour une flûte à n trous. */
    fun steps(holeCount: Int): List<List<HoleState>> =
        (0..holeCount).map { open -> List(holeCount) { i -> if (i < holeCount - open) HoleState.CLOSED else HoleState.OPEN } }

    /** Écart en demi-tons depuis Sa attendu pour ce doigté sur une bansuri classique (null si inconnu). */
    fun expectedRel(flute: FluteConfig, holes: List<HoleState>, breath: Breath = Breath.NORMAL): Int? =
        flute.defaults().firstOrNull { it.holes == holes && it.breath == breath }?.semitonesFromSa

    /**
     * Note la plus proche d'une fréquence mesurée, avec l'écart en cents (= ajustement).
     * L'octave est choisie pour rester cohérente avec le doigté (le micro peut entendre une octave
     * trop haut ou trop bas) : on garde le nom de la note, à l'octave attendue pour ces trous.
     */
    fun measure(
        flute: FluteConfig, hz: Double, holes: List<HoleState>, breath: Breath = Breath.NORMAL,
        /** Écart attendu si le type de flûte ne le connaît pas (ex. note aiguë = note normale + 12). */
        fallbackRel: Int? = null,
    ): Fingering {
        val semis = NoteMatcher.centsBetween(hz, flute.saHz) / 100.0
        var n = semis.roundToInt()
        (expectedRel(flute, holes, breath) ?: fallbackRel)?.let { e ->
            while (n - e > 6) n -= 12
            while (e - n > 6) n += 12
        }
        val raw = semis.roundToInt()
        val frac = semis - raw
        return Fingering(
            holes = holes,
            swara = Swara.fromSemitone(n),
            octave = Math.floorDiv(n, 12),
            breath = breath,
            centsOffset = (frac * 100).roundToInt(),
        )
    }

    /**
     * Tonalité suggérée d'après les mesures : la note jouée avec le doigté du Sa (3 trous bouchés sur 7)
     * devient le Sa de la flûte. Renvoie la note MIDI proposée, ou null si elle correspond déjà au réglage.
     */
    fun suggestTonic(flute: FluteConfig, measured: Map<List<HoleState>, Double>): Int? {
        val saHoles = flute.defaults()
            .firstOrNull { it.swara == Swara.SA && it.octave == Octave.MADHYA && it.breath == Breath.NORMAL }?.holes ?: return null
        val hz = measured[saHoles] ?: return null
        val midi = 69 + 12 * kotlin.math.ln(hz / flute.a4Hz) / kotlin.math.ln(2.0)
        var m = midi.roundToInt()
        while (m - flute.saMidi > 6) m -= 12
        while (flute.saMidi - m > 6) m += 12
        return if (m == flute.saMidi) null else m
    }

    /** Hauteur MIDI (avec décimales) d'une fréquence. */
    fun midiOf(hz: Double, a4Hz: Double = 440.0): Double = 69 + 12 * kotlin.math.ln(hz / a4Hz) / kotlin.math.ln(2.0)

    /**
     * Tonalité et réglage fin proposés d'après toutes les notes entendues.
     * [measured] : pour chaque doigté enregistré, la fréquence entendue et l'écart (en demi-tons depuis Sa) retenu.
     * La tonalité vient du doigté du Sa (sinon on garde la tonalité actuelle) ; le réglage fin est l'écart médian,
     * en cents, de toutes les notes par rapport à cette tonalité. Renvoie (saMidi, saCents).
     */
    fun suggestTuning(flute: FluteConfig, measured: List<Pair<Double, Int>>): Pair<Int, Int> {
        if (measured.isEmpty()) return flute.saMidi to flute.saCents
        val implied = measured.map { (hz, rel) -> midiOf(hz, flute.a4Hz) - rel }
        val saRef = measured.firstOrNull { it.second == 0 }?.let { midiOf(it.first, flute.a4Hz) }
            ?: implied.sorted()[implied.size / 2]
        var m = saRef.roundToInt()
        while (m - flute.saMidi > 6) m -= 12
        while (flute.saMidi - m > 6) m += 12
        val cents = implied.map { v ->
            var d = (v - m) * 100
            while (d > 600) d -= 1200
            while (d < -600) d += 1200
            d
        }.sorted()
        val med = cents[cents.size / 2].roundToInt()
        // Plus d'un demi-ton d'écart : on change de tonalité plutôt que de régler finement
        return if (med > 50) (m + 1) to (med - 100) else if (med < -50) (m - 1) to (med + 100) else m to med
    }

    /** Met à jour le doigté qui a ces trous (et ce souffle), ou l'ajoute s'il n'existe pas encore. */
    fun applyTo(flute: FluteConfig, measured: Fingering): Pair<FluteConfig, Boolean> {
        val i = flute.fingerings.indexOfFirst { it.holes == measured.holes && it.breath == measured.breath }
        return if (i >= 0) {
            flute.copy(fingerings = flute.fingerings.toMutableList().also { it[i] = measured }) to false
        } else {
            flute.copy(fingerings = flute.fingerings + measured) to true
        }
    }
}

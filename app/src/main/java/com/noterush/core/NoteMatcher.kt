package com.noterush.core

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.roundToInt

/** Note reconnue : le doigté le plus proche et l'écart de justesse en cents (+ = trop haut). */
data class MatchedNote(
    val fingering: Fingering,
    val hz: Double,
    val cents: Int,
)

object NoteMatcher {
    fun centsBetween(hz: Double, refHz: Double): Double = 1200.0 * ln(hz / refHz) / ln(2.0)

    /**
     * Cherche, parmi les doigtés configurés, celui dont la fréquence attendue est la plus proche.
     * Si plusieurs doigtés donnent la même note, le premier est gardé.
     * @param toleranceCents au-delà, on considère qu'aucune note de la flûte ne correspond.
     */
    fun match(hz: Double, config: FluteConfig, toleranceCents: Int = 50): MatchedNote? {
        var best: Fingering? = null
        var bestCents = Double.MAX_VALUE
        for (f in config.fingerings) {
            val c = centsBetween(hz, config.expectedHz(f))
            if (abs(c) < abs(bestCents)) {
                best = f
                bestCents = c
            }
        }
        return if (best != null && abs(bestCents) <= toleranceCents) {
            MatchedNote(best, hz, bestCents.roundToInt())
        } else null
    }

    /** Note "libre" (hors doigtés) : demi-tons depuis Sa + cents. Utile pour l'accordeur. */
    fun semitonesFromSa(hz: Double, config: FluteConfig): Pair<Int, Int> {
        val total = centsBetween(hz, config.saHz)
        val st = (total / 100.0).roundToInt()
        return st to (total - st * 100).roundToInt()
    }
}

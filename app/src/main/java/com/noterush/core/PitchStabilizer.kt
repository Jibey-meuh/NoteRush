package com.noterush.core

import kotlin.math.abs
import kotlin.math.log2
import kotlin.math.pow

/**
 * Stabilise les mesures de hauteur de la voix, environ 43 fois par seconde.
 * - Un saut brusque (plus de 1,5 demi-ton, souvent une erreur d'octave de la détection) n'est accepté
 *   que s'il se confirme à la mesure suivante. Sinon la mesure est ignorée : pas de pic parasite.
 * - Les petites variations sont lissées par une médiane sur les 3 dernières mesures.
 * - Le silence (null) est transmis tel quel.
 */
class PitchStabilizer {
    private val recent = ArrayList<Double>(3)   // en demi-tons MIDI
    private var pending: Double? = null

    fun reset() { recent.clear(); pending = null }

    /** Reçoit une fréquence brute (ou null) et renvoie la fréquence stabilisée. */
    fun feed(hz: Double?): Double? {
        if (hz == null || hz <= 0.0) { pending = null; return null }
        val m = midiOf(hz)
        if (recent.isEmpty()) { push(m); return hzOf(median()) }
        val ref = median()
        if (abs(m - ref) <= JUMP) {
            pending = null
            push(m)
            return hzOf(median())
        }
        val p = pending
        if (p != null && abs(m - p) <= CONFIRM) {
            // Changement de note confirmé : on repart de cette nouvelle note
            pending = null
            recent.clear()
            push(m)
            return hzOf(m)
        }
        // Mesure isolée et incohérente : on garde la note précédente et on attend la suivante
        pending = m
        return hzOf(ref)
    }

    private fun push(m: Double) {
        recent += m
        if (recent.size > 3) recent.removeAt(0)
    }

    private fun median(): Double = recent.sorted().let { it[it.size / 2] }

    companion object {
        /** Écart (en demi-tons) au-delà duquel une mesure est suspecte. */
        const val JUMP = 1.5
        /** Écart maximal entre deux mesures suspectes pour qu'elles comptent comme confirmées. */
        const val CONFIRM = 0.8

        fun midiOf(hz: Double) = 69.0 + 12.0 * log2(hz / 440.0)
        fun hzOf(midi: Double) = 440.0 * 2.0.pow((midi - 69.0) / 12.0)
    }
}

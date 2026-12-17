package com.noterush.core

import kotlin.math.sqrt

/**
 * Détection de hauteur YIN (de Cheveigné & Kawahara, 2002), écrite en Kotlin pur, sans dépendance.
 * Bien adaptée à la flûte : son presque pur, une seule note à la fois.
 *
 * @param sampleRate fréquence d'échantillonnage (ex. 44100)
 * @param bufferSize taille de la fenêtre analysée (ex. 2048 ≈ 46 ms à 44,1 kHz)
 * @param threshold seuil YIN (0.10–0.20 ; plus bas = plus strict)
 */
class Yin(
    private val sampleRate: Int,
    private val bufferSize: Int,
    private val threshold: Double = 0.15,
    minHz: Double = 150.0,
    maxHz: Double = 3000.0,
) {
    private val half = bufferSize / 2
    private val yinBuffer = DoubleArray(half)
    private val minTau = (sampleRate / maxHz).toInt().coerceAtLeast(2)
    private val maxTau = (sampleRate / minHz).toInt().coerceAtMost(half - 1)

    data class Result(val hz: Double, val probability: Double, val rms: Double)

    /** Renvoie la fréquence détectée, ou null si le son n'est pas assez "tonal" ou trop faible. */
    fun detect(samples: FloatArray, minRms: Double = 0.01): Result? {
        require(samples.size >= bufferSize)
        var sumSq = 0.0
        for (i in 0 until bufferSize) sumSq += samples[i] * samples[i]
        val rms = sqrt(sumSq / bufferSize)
        if (rms < minRms) return null

        // 1-2. Fonction de différence
        for (tau in 0 until half) yinBuffer[tau] = 0.0
        for (tau in 1 until half) {
            var s = 0.0
            for (i in 0 until half) {
                val d = samples[i] - samples[i + tau]
                s += d * d
            }
            yinBuffer[tau] = s
        }
        // 3. Différence normalisée cumulée
        yinBuffer[0] = 1.0
        var running = 0.0
        for (tau in 1 until half) {
            running += yinBuffer[tau]
            yinBuffer[tau] = if (running == 0.0) 1.0 else yinBuffer[tau] * tau / running
        }
        // 4. Premier minimum sous le seuil
        var tauEst = -1
        var tau = minTau
        while (tau < maxTau) {
            if (yinBuffer[tau] < threshold) {
                while (tau + 1 < maxTau && yinBuffer[tau + 1] < yinBuffer[tau]) tau++
                tauEst = tau
                break
            }
            tau++
        }
        if (tauEst == -1) return null
        // 5. Interpolation parabolique pour plus de précision
        val better = if (tauEst in 1 until half - 1) {
            val s0 = yinBuffer[tauEst - 1]
            val s1 = yinBuffer[tauEst]
            val s2 = yinBuffer[tauEst + 1]
            val denom = 2 * (2 * s1 - s2 - s0)
            if (denom != 0.0) tauEst + (s2 - s0) / denom else tauEst.toDouble()
        } else tauEst.toDouble()
        return Result(sampleRate / better, 1.0 - yinBuffer[tauEst], rms)
    }
}

package com.noterush.core

import kotlin.math.abs

/** Tessiture de la voix : analyse de la voix chantée, et transposition d'une partition dans cette tessiture. */
object VoiceFit {
    /** Tessiture à partir des hauteurs chantées (en MIDI) : du 5e au 95e centile, pour ignorer les accidents. */
    fun range(midis: List<Double>): Pair<Int, Int>? {
        if (midis.size < 20) return null
        val s = midis.sorted()
        fun pct(p: Double) = s[((s.size - 1) * p).toInt()]
        var lo = Math.round(pct(0.05)).toInt().coerceIn(36, 84)
        var hi = Math.round(pct(0.95)).toInt().coerceIn(36, 84)
        if (hi - lo < 12) { val mid = (lo + hi) / 2; lo = (mid - 6).coerceAtLeast(36); hi = (lo + 12).coerceAtMost(84) }
        return lo to hi
    }

    /**
     * Décalage (en demi-tons) qui place la mélodie au milieu de la tessiture :
     * d'abord par octaves entières (une voix basse descend d'une octave), puis un petit ajustement
     * de quelques demi-tons seulement si des notes dépassent encore.
     */
    fun bestShift(midis: List<Int>, low: Int, high: Int): Int {
        if (midis.isEmpty()) return 0
        val mc = (midis.min() + midis.max()) / 2.0
        val vc = (low + high) / 2.0
        val octave = 12 * Math.round((vc - mc) / 12.0).toInt()
        var best = octave; var bestCost = Double.MAX_VALUE
        for (s in octave - 5..octave + 5) {
            val out = midis.count { it + s !in low..high }
            // Peu de notes hors tessiture d'abord, puis rester proche de l'octave et du centre de la voix
            val cost = out * 100.0 + abs(s - octave) * 2.0 + abs(mc + s - vc) * 0.1
            if (cost < bestCost) { bestCost = cost; best = s }
        }
        return best
    }

    /** Ramène une note dans la tessiture par octaves ; si elle est trop large, on la bloque au bord. */
    fun fold(m: Int, low: Int, high: Int): Int {
        var x = m
        while (x > high && x - 12 >= low) x -= 12
        while (x < low && x + 12 <= high) x += 12
        return x.coerceIn(low, high)
    }

    /** Copie de la partition transposée et ramenée dans la tessiture [low]..[high]. */
    fun transpose(sheet: Sheet, low: Int, high: Int): Sheet {
        val pitched = sheet.notes.mapNotNull { it.midi }
        if (pitched.isEmpty()) return sheet
        val shift = bestShift(pitched, low, high)
        return sheet.copy(
            id = Sheet.newId(),
            notes = sheet.notes.map { n -> n.midi?.let { n.copy(midi = fold(it + shift, low, high)) } ?: n },
            title = "${sheet.title} (transposé pour ma voix)",
        )
    }
}

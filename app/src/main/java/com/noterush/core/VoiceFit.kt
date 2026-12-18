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

    /** Décalage (en demi-tons, entre -12 et +12) qui met le moins de notes hors tessiture. */
    fun bestShift(midis: List<Int>, low: Int, high: Int): Int {
        var best = 0; var bestCost = Double.MAX_VALUE
        for (s in -12..12) {
            val out = midis.count { it + s !in low..high }
            val cost = out * 10.0 + abs(s) * 0.1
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

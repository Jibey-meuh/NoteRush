package com.noterush.core

import kotlin.math.sqrt

/** Trouve, dans un enregistrement, le passage où la note est la plus régulière. */
object StableExtract {
    /**
     * Renvoie (début, longueur) en échantillons du passage de [keepSeconds] secondes où le volume
     * est le plus stable, en sautant l'attaque et la fin. Null si la note est trop courte ou trop faible.
     */
    fun find(data: FloatArray, sampleRate: Int, keepSeconds: Double): Pair<Int, Int>? {
        val frame = 1024
        val n = data.size / frame
        if (n == 0) return null
        val rms = DoubleArray(n) { k ->
            var s = 0.0
            for (j in 0 until frame) { val v = data[k * frame + j].toDouble(); s += v * v }
            sqrt(s / frame)
        }
        val loud = rms.max()
        val on = rms.map { it > loud * 0.25 }
        val first = on.indexOfFirst { it }
        val last = on.indexOfLast { it }
        if (first < 0) return null
        // On saute l'attaque (0,3 s) et la fin (0,2 s)
        val a = first + (0.3 * sampleRate / frame).toInt()
        val b = last - (0.2 * sampleRate / frame).toInt()
        val win = (keepSeconds * sampleRate / frame).toInt().coerceAtLeast(1)
        val avail = b - a + 1
        if (avail < (win / 3).coerceAtLeast(4)) return null
        val w = minOf(win, avail)
        var best = a
        var bestScore = Double.MAX_VALUE
        for (st in a..(b - w + 1)) {
            var m = 0.0
            for (k in st until st + w) m += rms[k]
            m /= w
            if (m < loud * 0.25) continue
            var v = 0.0
            for (k in st until st + w) { val d = rms[k] - m; v += d * d }
            val cv = sqrt(v / w) / m          // irrégularité du volume
            val score = cv - 0.15 * m / loud  // à égalité, on préfère le passage le plus franc
            if (score < bestScore) { bestScore = score; best = st }
        }
        if (bestScore == Double.MAX_VALUE) return null
        return best * frame to w * frame
    }
}

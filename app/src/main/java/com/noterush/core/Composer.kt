package com.noterush.core

/**
 * Modèle de l'éditeur visuel : chaque note a une position dans le temps (en temps), une durée
 * et une hauteur (null = silence). Les trous entre les notes deviennent des silences à l'enregistrement.
 */
data class PlacedNote(val id: Long, val start: Double, val beats: Double, val swara: Swara?, val octave: Int = Octave.MADHYA) {
    val end get() = start + beats
}

object Composer {
    private const val EPS = 1e-6

    /** Partition → notes placées (les silences gardent leur place, pour pouvoir les déplacer aussi). */
    fun place(notes: List<ScoreNote>): List<PlacedNote> {
        var t = 0.0
        var id = 1L
        return notes.map { n -> PlacedNote(id++, t, n.beats, n.swara, n.octave).also { t += n.beats } }
    }

    /** Arrondit une position au pas choisi (1, ½ ou ¼ de temps), jamais avant le début. */
    fun snap(beat: Double, step: Double): Double = (Math.round(beat / step) * step).coerceAtLeast(0.0)

    /**
     * Notes placées → suite de notes jouables : tri par position, silences ajoutés dans les trous,
     * et si deux notes se chevauchent, la première est raccourcie (supprimée si elle n'a plus de durée).
     */
    fun toScoreNotes(placed: List<PlacedNote>): List<ScoreNote> {
        val sorted = placed.sortedWith(compareBy({ it.start }, { it.id }))
        val out = ArrayList<Pair<Double, ScoreNote>>()   // (début, note)
        for (p in sorted) {
            val last = out.lastOrNull()
            if (last != null) {
                val lastEnd = last.first + last.second.beats
                if (p.start < lastEnd - EPS) {
                    val nb = p.start - last.first
                    out.removeAt(out.size - 1)
                    if (nb > EPS) out += last.first to last.second.copy(beats = nb)
                } else if (p.start > lastEnd + EPS) out += lastEnd to ScoreNote(null, beats = p.start - lastEnd)
            } else if (p.start > EPS) out += 0.0 to ScoreNote(null, beats = p.start)
            out += p.start to ScoreNote(p.swara, p.octave, p.beats)
        }
        // Silences voisins fusionnés
        val merged = ArrayList<ScoreNote>()
        for ((_, n) in out) {
            val l = merged.lastOrNull()
            if (l != null && l.swara == null && n.swara == null) merged[merged.size - 1] = l.copy(beats = l.beats + n.beats)
            else merged += n
        }
        return merged
    }

    /** Décale de [delta] temps toutes les notes qui commencent à partir de [from] (sauf [except]). */
    fun shiftFrom(list: List<PlacedNote>, from: Double, delta: Double, except: Long? = null): List<PlacedNote> =
        list.map { if (it.id != except && it.start >= from - EPS) it.copy(start = (it.start + delta).coerceAtLeast(0.0)) else it }

    /** Fin de la partition (en temps). */
    fun length(list: List<PlacedNote>) = list.maxOfOrNull { it.end } ?: 0.0
}

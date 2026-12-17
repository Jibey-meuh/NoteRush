package com.noterush.core

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Niveau de jeu. Facile : on n'a pas besoin d'être pile au bon moment, mais on gagne moins de points.
 * Difficile : il faut attaquer exactement au bon moment, et on gagne beaucoup plus de points.
 * [fullBeats] = avance (ou retard) toléré sans perdre de points sur le rythme ;
 * [zeroBeats] = au-delà, le rythme ne rapporte plus rien.
 */
@kotlinx.serialization.Serializable
enum class Difficulty(
    val label: String, val fullBeats: Double, val zeroBeats: Double,
    /** Multiplicateur de points. */
    val multiplier: Double,
    /** Poids du rythme dans la note (le reste est la justesse). */
    val rhythmWeight: Double,
) {
    EASY("Facile", 0.35, 1.0, 0.5, 0.3),
    MEDIUM("Moyen", 0.12, 0.87, 1.0, 0.5),
    HARD("Difficile", 0.04, 0.2, 2.0, 0.7),
}

enum class Grade(val label: String) {
    PERFECT("Parfait !"),
    GREAT("Très bien"),
    GOOD("Bien"),
    MISS("Raté"),
}

/** Résultat d'une note jouée. [quality] va de 0 (raté) à 1 (parfait) : il règle la brillance de la note. */
data class NoteResult(
    val index: Int,
    val points: Int,
    val pitch: Double,
    val rhythm: Double,
    val quality: Double,
    val grade: Grade,
    val combo: Int,
)

/**
 * Compte les points pendant que la partition défile.
 * - Justesse : écart moyen (en cents) pendant que la bonne note sonne.
 * - Rythme : la note commence-t-elle au bon moment, et est-elle tenue assez longtemps ?
 * - Combo : nombre de notes réussies d'affilée ; il multiplie les points (jusqu'à ×3).
 */
class PerformanceScorer(
    private val notes: List<TimedNote>,
    private val toleranceCents: Int = 40,
    var waitMode: Boolean = false,
    private val difficulty: Difficulty = Difficulty.MEDIUM,
) {
    private val n = notes.size
    private val firstHit = DoubleArray(n) { Double.NaN }
    private val heardBeats = DoubleArray(n)
    private val centsSum = DoubleArray(n)
    private val centsCount = IntArray(n)
    private val results = arrayOfNulls<NoteResult>(n)
    private val skipped = BooleanArray(n)   // notes sautées en faisant glisser la partition

    var total = 0; private set
    var combo = 0; private set
    var maxCombo = 0; private set

    fun reset() {
        firstHit.fill(Double.NaN); heardBeats.fill(0.0); centsSum.fill(0.0); centsCount.fill(0)
        results.fill(null); skipped.fill(false); total = 0; combo = 0; maxCombo = 0
    }

    /**
     * La lecture a été déplacée à [beat] : les notes à venir sont effacées (on pourra les rejouer),
     * celles qu'on a sautées sans les jouer ne comptent pas comme ratées.
     */
    fun seek(beat: Double) {
        for (i in 0 until n) {
            val tn = notes[i]
            if (tn.endBeat > beat) {
                results[i]?.let { total -= it.points }
                results[i] = null; skipped[i] = false
                firstHit[i] = Double.NaN; heardBeats[i] = 0.0; centsSum[i] = 0.0; centsCount[i] = 0
            } else if (results[i] == null) skipped[i] = true
        }
        combo = 0
    }

    fun result(i: Int): NoteResult? = results.getOrNull(i)

    /** Brillance en direct (0..1) de la note en cours, avant son résultat final. */
    fun liveQuality(i: Int): Double {
        results[i]?.let { return it.quality }
        val note = notes.getOrNull(i)?.note ?: return 0.0
        return (heardBeats[i] / note.beats).coerceIn(0.0, 1.0)
    }

    /**
     * À appeler à chaque image. [heard] = note entendue (doigté reconnu), [cents] = son écart de justesse.
     * [dBeat] = temps écoulé depuis l'image précédente, en temps.
     */
    fun observe(beat: Double, dBeat: Double, heard: Pair<Swara, Int>?, cents: Int?) {
        if (heard == null) return
        val idx = notes.indexOfFirst { beat >= it.startBeat && beat < it.endBeat }
        val target = notes.getOrNull(idx)?.note
        if (idx >= 0 && target?.swara != null && heard == (target.swara to target.octave)) {
            heardBeats[idx] += dBeat
            if (firstHit[idx].isNaN()) firstHit[idx] = beat
            if (cents != null) { centsSum[idx] += abs(cents) * dBeat; centsCount[idx]++ }
            return
        }
        // Note suivante attaquée un peu en avance (jusqu'à 1/4 de temps) : on note l'attaque
        val next = idx + 1
        val nn = notes.getOrNull(next) ?: return
        if (nn.note.swara != null && heard == (nn.note.swara to nn.note.octave) &&
            nn.startBeat - beat in 0.0..0.25 && firstHit[next].isNaN()
        ) {
            firstHit[next] = beat
        }
    }

    /** Calcule le résultat des notes terminées avant [beat]. Renvoie les nouveaux résultats. */
    fun finalizeUpTo(beat: Double): List<NoteResult> {
        val out = mutableListOf<NoteResult>()
        for (i in 0 until n) {
            val tn = notes[i]
            if (tn.endBeat > beat) break
            if (results[i] != null || tn.note.swara == null || skipped[i]) continue
            out += finalize(i)
        }
        return out
    }

    private fun finalize(i: Int): NoteResult {
        val tn = notes[i]
        val coverage = (heardBeats[i] / tn.note.beats).coerceIn(0.0, 1.0)
        val r = if (coverage < 0.15 || firstHit[i].isNaN()) {
            combo = 0
            NoteResult(i, 0, 0.0, 0.0, 0.0, Grade.MISS, 0)
        } else {
            val avgCents = if (heardBeats[i] > 0) centsSum[i] / heardBeats[i] else toleranceCents.toDouble()
            val pitch = 1.0 - ((avgCents - 8.0) / (toleranceCents - 8.0)).coerceIn(0.0, 1.0)
            val hold = (coverage / 0.8).coerceAtMost(1.0)
            val rhythm = if (waitMode) hold else {
                val delta = abs(firstHit[i] - tn.startBeat)
                val onset = 1.0 - ((delta - difficulty.fullBeats) / (difficulty.zeroBeats - difficulty.fullBeats)).coerceIn(0.0, 1.0)
                0.6 * onset + 0.4 * hold
            }
            val w = difficulty.rhythmWeight
            val q = (1 - w) * pitch + w * rhythm
            val grade = when {
                q >= 0.85 -> Grade.PERFECT
                q >= 0.65 -> Grade.GREAT
                q >= 0.35 -> Grade.GOOD
                else -> Grade.MISS
            }
            if (grade == Grade.MISS) combo = 0 else combo++
            val mult = 1.0 + minOf(combo, 20) / 10.0
            val pts = if (grade == Grade.MISS) 0 else (q * 100 * mult * difficulty.multiplier).roundToInt()
            NoteResult(i, pts, pitch, rhythm, q, grade, combo)
        }
        maxCombo = maxOf(maxCombo, combo)
        total += r.points
        results[i] = r
        return r
    }

    /** Bilan de la partie. */
    data class Summary(val total: Int, val maxCombo: Int, val perfect: Int, val played: Int, val count: Int,
                       val pitchAvg: Int, val rhythmAvg: Int)

    fun summary(): Summary {
        val rs = results.filterNotNull()
        val ok = rs.filter { it.grade != Grade.MISS }
        return Summary(
            total, maxCombo, rs.count { it.grade == Grade.PERFECT }, ok.size,
            notes.indices.count { notes[it].note.swara != null && !skipped[it] },
            if (ok.isEmpty()) 0 else (ok.map { it.pitch }.average() * 100).roundToInt(),
            if (ok.isEmpty()) 0 else (ok.map { it.rhythm }.average() * 100).roundToInt(),
        )
    }
}

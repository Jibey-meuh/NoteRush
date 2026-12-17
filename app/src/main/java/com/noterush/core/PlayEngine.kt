package com.noterush.core

/**
 * Moteur de jeu de la partition défilante (logique pure, testable sans téléphone).
 *
 * - Le temps avance selon le tempo ([bpm] × [speedFactor]).
 * - Une note est "réussie" si la bonne note est entendue pendant au moins [hitRatio] de sa durée.
 * - Mode attente ([waitMode]) : le défilement s'arrête au début de chaque note
 *   jusqu'à ce que vous la jouiez. Idéal pour apprendre un morceau.
 */
class PlayEngine(
    val notes: List<TimedNote>,
    var bpm: Int,
    var speedFactor: Double = 1.0,
    var waitMode: Boolean = false,
    private val hitRatio: Double = 0.4,
) {
    var beat: Double = -2.0   // 2 temps d'avance avant la première note
        private set
    private val heardBeats = DoubleArray(notes.size)
    private var waitingOnIndex = -1

    val totalBeats: Double = notes.lastOrNull()?.endBeat ?: 0.0
    val finished get() = beat >= totalBeats

    fun reset() {
        beat = -2.0
        heardBeats.fill(0.0)
        waitingOnIndex = -1
    }

    /** Déplace la lecture (glissement au doigt). Les notes à venir sont « remises à zéro ». */
    fun seek(toBeat: Double) {
        beat = toBeat.coerceIn(-2.0, maxOf(-2.0, totalBeats - 0.01))
        waitingOnIndex = -1
        notes.forEachIndexed { i, n -> if (n.endBeat > beat) heardBeats[i] = 0.0 }
    }

    fun currentIndex(): Int = notes.indexOfFirst { beat >= it.startBeat && beat < it.endBeat }

    /** true si la note [i] est à jouer et qu'on l'attend (mode attente). */
    fun isWaitingOn(i: Int) = waitingOnIndex == i

    /**
     * Fait avancer le jeu de [dtSeconds].
     * @param heard la note entendue au micro (swara + octave), ou null si silence.
     */
    fun update(dtSeconds: Double, heard: Pair<Swara, Int>?) {
        if (finished) return
        val idx = currentIndex()
        val target = notes.getOrNull(idx)?.note
        val matches = target != null && (
            (target.swara == null && heard == null) ||
                (target.swara != null && heard == (target.swara to target.octave))
            )

        if (waitMode && idx >= 0 && target?.swara != null && waitingOnIndex != idx && heardBeats[idx] == 0.0 &&
            beat >= notes[idx].startBeat
        ) {
            waitingOnIndex = idx
        }
        if (waitingOnIndex >= 0) {
            if (matches) waitingOnIndex = -1 else return  // on reste figé tant que la note n'est pas jouée
        }

        val dBeat = dtSeconds * bpm * speedFactor / 60.0
        if (idx >= 0 && matches) heardBeats[idx] += dBeat
        beat += dBeat
    }

    /** Temps entiers franchis entre deux instants, from exclu, to inclus (pour le métronome). */
    fun beatsCrossed(from: Double, to: Double): List<Int> {
        if (to <= from) return emptyList()
        return ((kotlin.math.floor(from).toInt() + 1)..kotlin.math.floor(to).toInt()).toList()
    }

    /** Notes qui commencent entre deux instants, from exclu, to inclus (pour l'accompagnement). */
    fun notesStarting(from: Double, to: Double): List<Int> =
        notes.indices.filter { notes[it].startBeat > from && notes[it].startBeat <= to }

    fun isHit(i: Int): Boolean {
        val n = notes[i]
        return n.note.swara != null && heardBeats[i] >= n.note.beats * hitRatio
    }

    /** Pourcentage de notes réussies parmi celles déjà passées. */
    fun scorePercent(): Int {
        val passed = notes.indices.filter { notes[it].note.swara != null && notes[it].endBeat <= beat }
        if (passed.isEmpty()) return 0
        return passed.count { isHit(it) } * 100 / passed.size
    }
}

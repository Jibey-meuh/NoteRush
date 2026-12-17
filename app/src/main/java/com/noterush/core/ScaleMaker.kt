package com.noterush.core

/** Types de gammes proposés (demi-tons depuis la tonique). */
enum class ScaleType(val label: String, val semis: List<Int>, val hint: String) {
    MAJOR("Majeure", listOf(0, 2, 4, 5, 7, 9, 11), "la gamme de base (do ré mi fa sol la si)"),
    MINOR("Mineure naturelle", listOf(0, 2, 3, 5, 7, 8, 10), "couleur douce et mélancolique"),
    HARMONIC_MINOR("Mineure harmonique", listOf(0, 2, 3, 5, 7, 8, 11), "mineure avec la sensible, couleur orientale"),
    PENTA_MAJOR("Pentatonique majeure", listOf(0, 2, 4, 7, 9), "5 notes, très chantante, idéale pour débuter (raag Bhupali)"),
    PENTA_MINOR("Pentatonique mineure", listOf(0, 3, 5, 7, 10), "5 notes, couleur blues et folk"),
    BLUES("Blues", listOf(0, 3, 5, 6, 7, 10), "pentatonique mineure + la « blue note »"),
    DORIAN("Dorienne", listOf(0, 2, 3, 5, 7, 9, 10), "mineure lumineuse (raag Kafi)"),
    LYDIAN("Lydienne", listOf(0, 2, 4, 6, 7, 9, 11), "majeure avec la quarte augmentée (raag Yaman)"),
    MIXOLYDIAN("Mixolydienne", listOf(0, 2, 4, 5, 7, 9, 10), "majeure avec la 7e mineure, couleur folk et celtique"),
    CHROMATIC("Chromatique", (0..11).toList(), "tous les demi-tons : pour la justesse et l'agilité"),
}

/** Façons de parcourir la gamme. */
enum class ScalePattern(val label: String, val hint: String) {
    UP_DOWN("Aller-retour", "monter puis redescendre la gamme"),
    PAIRS("Par deux", "deux notes voisines, en montant puis en descendant"),
    THREES("Par trois", "trois notes à la suite, en montant puis en descendant"),
    THIRDS("Par tierces", "une note sur deux : 1-3, 2-4, 3-5…"),
    ARPEGGIO("Arpèges", "les accords de la gamme, note par note"),
    LONG_NOTES("Notes longues", "chaque note tenue 2 temps : pour le son et la justesse"),
}

/**
 * Fabrique des gammes et exercices avec les notes réellement disponibles sur la flûte.
 * Les hauteurs sont repérées en demi-tons depuis le Sa de la flûte (comme les doigtés).
 */
object ScaleMaker {
    /** Résultat : la partition, les notes de la gamme (demi-tons depuis Sa) et celles qui manquent sur la flûte. */
    data class Made(val score: Score, val degrees: List<Int>, val missing: List<Int>, val needsHalfHoles: Boolean)

    /** Notes de la flûte (demi-tons depuis Sa), de la plus grave à la plus aiguë. */
    fun available(flute: FluteConfig): List<Int> = flute.fingerings.map { it.semitonesFromSa }.distinct().sorted()

    /** Notes de la gamme sur [octaves] octaves à partir de [tonic] (demi-tons depuis Sa), tonique d'arrivée comprise. */
    fun degrees(tonic: Int, type: ScaleType, octaves: Int): List<Int> =
        (0 until octaves).flatMap { o -> type.semis.map { tonic + 12 * o + it } } + (tonic + 12 * octaves)

    fun make(flute: FluteConfig, tonic: Int, type: ScaleType, pattern: ScalePattern, octaves: Int = 1, bpm: Int = 70): Made {
        val deg = degrees(tonic, type, octaves.coerceIn(1, 3))
        val all = available(flute).toSet()
        val half = flute.fingerings.filter { f -> f.holes.any { it == HoleState.HALF } }.map { it.semitonesFromSa }.toSet()
        val easy = flute.fingerings.filter { f -> f.holes.none { it == HoleState.HALF } }.map { it.semitonesFromSa }.toSet()
        val notes = pattern(deg, pattern)
        val text = SargamParser.format(notes.map { (r, b) -> ScoreNote(Swara.fromSemitone(r), Math.floorDiv(r, 12), b) })
        val title = "${type.label} de ${pitchName(flute, tonic)} : ${pattern.label.lowercase()}" + if (octaves > 1) " ($octaves octaves)" else ""
        return Made(
            Score(title, bpm, text),
            deg,
            deg.filter { it !in all }.distinct(),
            deg.any { it in half && it !in easy },
        )
    }

    /** Suite de (note, durée en temps) selon le motif. */
    fun pattern(deg: List<Int>, p: ScalePattern): List<Pair<Int, Double>> {
        val up = deg
        val down = deg.reversed()
        val out = ArrayList<Pair<Int, Double>>()
        when (p) {
            ScalePattern.UP_DOWN -> {
                up.forEach { out += it to 1.0 }
                down.drop(1).dropLast(1).forEach { out += it to 1.0 }
                out += deg.first() to 2.0
            }
            ScalePattern.LONG_NOTES -> {
                up.forEach { out += it to 2.0 }
                down.drop(1).forEach { out += it to 2.0 }
            }
            ScalePattern.PAIRS -> {
                for (k in 0 until up.size - 1) { out += up[k] to 0.5; out += up[k + 1] to 0.5 }
                for (k in 0 until down.size - 1) { out += down[k] to 0.5; out += down[k + 1] to 0.5 }
                out += deg.first() to 2.0
            }
            ScalePattern.THREES -> {
                for (k in 0 until up.size - 2) for (d in 0..2) out += up[k + d] to 0.5
                for (k in 0 until down.size - 2) for (d in 0..2) out += down[k + d] to 0.5
                out += deg.first() to 2.0
            }
            ScalePattern.THIRDS -> {
                for (k in 0 until up.size - 2) { out += up[k] to 0.5; out += up[k + 2] to 0.5 }
                for (k in 0 until down.size - 2) { out += down[k] to 0.5; out += down[k + 2] to 0.5 }
                out += deg.first() to 2.0
            }
            ScalePattern.ARPEGGIO -> {
                // Accord de chaque degré (1-3-5) dans la gamme, en montant puis on redescend sur la tonique
                val n = deg.size - 1   // notes par octave (la tonique d'arrivée est la dernière)
                for (k in 0 until n) {
                    for (d in intArrayOf(0, 2, 4)) {
                        val i = k + d
                        val r = if (i < deg.size) deg[i] else deg[i % n] + 12 * (i / n)
                        out += r to (if (d == 4) 1.0 else 0.5)
                    }
                }
                out += deg.last() to 1.0
                out += deg.first() to 2.0
            }
        }
        return out
    }

    /**
     * Gammes complètes (une octave, aller-retour) jouables sans aucune note manquante, pour chaque note
     * de départ possible sur la flûte. Les plus faciles (sans demi-trou) d'abord.
     */
    fun suggestions(flute: FluteConfig, octaves: Int = 1): List<Suggestion> {
        val avail = available(flute)
        val out = ArrayList<Suggestion>()
        for (tonic in avail) for (type in ScaleType.entries) {
            if (type == ScaleType.CHROMATIC && octaves > 1) continue
            val m = make(flute, tonic, type, ScalePattern.UP_DOWN, octaves)
            if (m.missing.isNotEmpty()) continue
            val level = if (m.needsHalfHoles) Playability.OK else Playability.EASY
            val range = "de ${noteName(flute, m.degrees.first())} à ${noteName(flute, m.degrees.last())}"
            out += Suggestion(m.score, level, "${type.hint}, $range", true)
        }
        // Tonique de la flûte d'abord, puis les gammes faciles, puis par type
        return out.sortedWith(compareBy({ it.level.rank }, { !it.score.title.contains("de ${pitchName(flute, 0)} ") }))
    }

    private fun pitchName(flute: FluteConfig, rel: Int) =
        NoteNames.western(flute.saMidi + rel, NoteNames.mainNaming).trimEnd { it.isDigit() || it == '-' }

    fun noteName(flute: FluteConfig, rel: Int) = NoteNames.western(flute.saMidi + rel, NoteNames.mainNaming)
}

package com.noterush.core

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Une figure de note sur la partition standard : hauteur MIDI (null = silence), durée « écrivable »
 * (ronde, blanche pointée, blanche, noire pointée, noire, croche pointée, croche, double croche),
 * liaison vers la suivante, et la note de la flûte d'origine (pour écrire son nom dessous).
 */
data class SheetNote(val midi: Int?, val beats: Double, val tieNext: Boolean, val source: ScoreNote?)

object SheetMusic {
    /** Durées qu'on sait écrire avec une seule figure, de la plus longue à la plus courte (en noires). */
    val WRITABLE = listOf(4.0, 3.0, 2.0, 1.5, 1.0, 0.75, 0.5, 0.25)

    /** Décompose une durée en figures écrivables (liées entre elles). */
    fun split(beats: Double): List<Double> {
        val out = ArrayList<Double>()
        var left = (beats * 4).roundToInt() / 4.0
        while (left > 0.124) {
            val d = WRITABLE.first { it <= left + 1e-9 }
            out += d; left -= d
        }
        return out
    }

    /**
     * Range la partition de la flûte en mesures de [beatsPerBar] noires.
     * Une note qui déborde sur la mesure suivante est coupée et liée.
     */
    fun measures(notes: List<ScoreNote>, saMidi: Int, beatsPerBar: Int): List<List<SheetNote>> {
        val bars = ArrayList<MutableList<SheetNote>>()
        var cur = ArrayList<SheetNote>()
        var pos = 0.0
        for (n in notes) {
            val midi = n.swara?.let { saMidi + it.semitone + 12 * n.octave }
            var left = (n.beats * 4).roundToInt() / 4.0
            while (left > 0.124) {
                val room = beatsPerBar - pos
                val take = minOf(left, room)
                val parts = split(take)
                parts.forEachIndexed { k, d ->
                    val more = k < parts.size - 1 || left - take > 0.124
                    cur += SheetNote(midi, d, more && midi != null, n)
                }
                pos += take; left -= take
                if (pos >= beatsPerBar - 1e-9) { bars += cur; cur = ArrayList(); pos = 0.0 }
            }
        }
        if (cur.isNotEmpty()) bars += cur
        return bars
    }

    private val sharpNames = listOf("C", "^C", "D", "^D", "E", "F", "^F", "G", "^G", "A", "^A", "B")

    private fun abcLength(beats: Double): String {
        val sixteenths = (beats * 4).roundToInt()
        return if (sixteenths == 1) "" else sixteenths.toString()
    }

    /** Hauteur MIDI -> note ABC (C = Do4, c = Do5, C, = Do3, c' = Do6). */
    private fun abcPitch(midi: Int): String {
        val pc = Math.floorMod(midi, 12)
        val oct = Math.floorDiv(midi, 12) - 1
        val name = sharpNames[pc]
        val acc = name.dropLast(1)
        val letter = name.last()
        return when {
            oct >= 5 -> acc + letter.lowercaseChar() + "'".repeat(oct - 5)
            else -> acc + letter + ",".repeat(4 - oct)
        }
    }

    /** Écrit la partition au format ABC (format texte standard, lisible par de nombreux logiciels). */
    fun toAbc(score: Score, saMidi: Int, beatsPerBar: Int, composerLine: String? = null): String {
        val bars = measures(score.notes, saMidi, beatsPerBar)
        val sb = StringBuilder()
        sb.append("X:1\n")
        sb.append("T:").append(score.title.replace('\n', ' ')).append('\n')
        composerLine?.let { sb.append("C:").append(it).append('\n') }
        sb.append("M:").append(beatsPerBar).append("/4\n")
        sb.append("L:1/16\n")
        sb.append("Q:1/4=").append(score.bpm).append('\n')
        sb.append("K:C\n")
        bars.forEachIndexed { bi, bar ->
            val sharpened = HashSet<Pair<Char, Int>>()   // dièses déjà posés dans la mesure
            for (n in bar) {
                if (n.midi == null) { sb.append('z').append(abcLength(n.beats)).append(' '); continue }
                var p = abcPitch(n.midi)
                val letter = p.first { it.isLetter() }.uppercaseChar()
                val oct = Math.floorDiv(n.midi, 12)
                val key = letter to oct
                if (p.startsWith("^")) {
                    if (key in sharpened) p = p.drop(1) else sharpened += key
                } else if (key in sharpened) {
                    p = "=$p"; sharpened -= key
                }
                sb.append(p).append(abcLength(n.beats))
                if (n.tieNext) sb.append('-')
                sb.append(' ')
            }
            sb.append(if (bi == bars.size - 1) "|]" else "|")
            sb.append(if ((bi + 1) % 4 == 0) "\n" else " ")
        }
        return sb.toString().trimEnd() + "\n"
    }

    /** Degré sur la portée en clé de sol (Mi4, 1re ligne = 30 ; Fa5, 5e ligne = 38). */
    private val LETTER = intArrayOf(0, 0, 1, 1, 2, 3, 3, 4, 4, 5, 5, 6)
    fun staffStep(midi: Int) = LETTER[Math.floorMod(midi, 12)] + 7 * (Math.floorDiv(midi, 12) - 1)
    fun isSharp(midi: Int) = Math.floorMod(midi, 12) in setOf(1, 3, 6, 8, 10)

    /** Largeur relative d'une figure (les longues prennent plus de place, sans excès). */
    fun widthOf(beats: Double) = 1.6f + 2.2f * kotlin.math.sqrt(beats.toFloat())

    /** Répartit les mesures en lignes (systèmes) de largeur [lineUnits]. Renvoie les indices des mesures par ligne. */
    fun systems(bars: List<List<SheetNote>>, lineUnits: Float): List<List<Int>> {
        val out = ArrayList<List<Int>>()
        var cur = ArrayList<Int>()
        var w = 0f
        bars.forEachIndexed { i, b ->
            val bw = b.sumOf { widthOf(it.beats).toDouble() }.toFloat() + 1.2f
            if (cur.isNotEmpty() && w + bw > lineUnits) { out += cur; cur = ArrayList(); w = 0f }
            cur += i; w += bw
        }
        if (cur.isNotEmpty()) out += cur
        return out
    }

    @Suppress("unused")
    private fun near(a: Double, b: Double) = abs(a - b) < 1e-6
}

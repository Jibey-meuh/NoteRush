package com.noterush.core

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Transforme un enregistrement sonore (une seule mélodie : flûte, voix, sifflement…) en partition.
 * 1. suit la hauteur toutes les ~20 ms (YIN, sur le téléphone, sans internet) ;
 * 2. découpe en notes (une note change quand la hauteur change, ou quand le son se coupe puis repart) ;
 * 3. devine le tempo qui fait tomber le plus de durées sur des valeurs simples (croche, noire, blanche…).
 * Marche mieux avec un son propre, sans accompagnement, une note à la fois.
 */
object AudioTranscriber {
    /** On travaille à ~22 kHz : largement assez pour une flûte, et 4 fois plus rapide. */
    private const val TARGET_RATE = 22050
    private const val WINDOW = 1024
    /** Durée minimale d'une note (plus court = petit raté de détection, fusionné avec sa voisine). */
    private const val MIN_NOTE_SEC = 0.09
    /** Silence minimal pour écrire un soupir (plus court = simple respiration entre deux notes). */
    private const val MIN_REST_SEC = 0.18
    const val MAX_SECONDS = 600

    data class Track(val midi: List<Int?>, val rms: List<Double>, val hopSec: Double)

    /** Une note détectée, avant mise en rythme : hauteur MIDI (null = silence) et durée en secondes. */
    data class RawNote(val midi: Int?, val seconds: Double)

    class TranscribeException(msg: String) : Exception(msg)

    /** Suivi de hauteur : une valeur MIDI arrondie (ou null) par pas d'analyse. */
    fun pitchTrack(samples: FloatArray, sampleRate: Int, minRms: Double = 0.01, a4Hz: Double = 440.0): Track {
        val factor = (sampleRate / TARGET_RATE.toDouble()).roundToInt().coerceAtLeast(1)
        val rate = sampleRate / factor
        val maxLen = MAX_SECONDS * sampleRate
        val n = minOf(samples.size, maxLen) / factor
        // Réduction simple : moyenne de [factor] échantillons (évite le repliement des aigus)
        val x = FloatArray(n) { i ->
            var s = 0f
            for (k in 0 until factor) s += samples[i * factor + k]
            s / factor
        }
        // Normalise le volume : un enregistrement faible reste analysable
        var peak = 0f
        for (v in x) if (abs(v) > peak) peak = abs(v)
        if (peak < 1e-4f) throw TranscribeException("Enregistrement silencieux : aucune note entendue.")
        val gain = (0.5f / peak).coerceAtMost(20f)
        for (i in x.indices) x[i] *= gain

        val hop = rate / 50   // une mesure toutes les 20 ms
        val yin = Yin(rate, WINDOW, 0.15, 80.0, 2500.0)
        val frame = FloatArray(WINDOW)
        val midi = ArrayList<Int?>()
        val rms = ArrayList<Double>()
        var pos = 0
        while (pos + WINDOW <= x.size) {
            System.arraycopy(x, pos, frame, 0, WINDOW)
            var sum = 0.0
            for (v in frame) sum += v * v
            val r = sqrt(sum / WINDOW)
            // Volume sur un pas seulement (20 ms) : assez fin pour voir les coups de langue
            var hs = 0.0
            for (k in pos until pos + hop) hs += x[k] * x[k]
            rms += sqrt(hs / hop)
            val res = if (r < minRms * gain.coerceAtMost(4f)) null else yin.detect(frame, 0.0)
            midi += res?.let { (69 + 12 * ln(it.hz / a4Hz) / ln(2.0)).roundToInt() }
            pos += hop
        }
        return Track(median5(midi), rms, hop.toDouble() / rate)
    }

    /** Filtre médian sur 5 mesures : enlève les sauts d'octave et les ratés isolés. */
    private fun median5(v: List<Int?>): List<Int?> = v.indices.map { i ->
        val w = (maxOf(0, i - 2)..minOf(v.size - 1, i + 2)).map { v[it] }
        val nulls = w.count { it == null }
        if (nulls * 2 > w.size) null else w.filterNotNull().sorted().let { it[it.size / 2] }
    }

    /** Découpe le suivi de hauteur en notes et silences (durées en secondes). */
    fun segment(t: Track): List<RawNote> {
        if (t.midi.isEmpty()) return emptyList()
        // 1) Plages de même valeur ; on coupe aussi une note répétée quand le volume retombe puis remonte (coup de langue)
        data class Run(var midi: Int?, var frames: Int)
        val runs = ArrayList<Run>()
        for (i in t.midi.indices) {
            val m = t.midi[i]
            val last = runs.lastOrNull()
            val reattack = m != null && last?.midi == m && isReattack(t.rms, i)
            if (last != null && last.midi == m && !reattack) last.frames++ else runs += Run(m, 1)
        }
        // 2) Les plages trop courtes rejoignent leur voisine (la précédente de préférence)
        val minNote = (MIN_NOTE_SEC / t.hopSec).roundToInt().coerceAtLeast(1)
        val minRest = (MIN_REST_SEC / t.hopSec).roundToInt().coerceAtLeast(1)
        var changed = true
        while (changed) {
            changed = false
            for (i in runs.indices) {
                val r = runs[i]
                val tooShort = if (r.midi == null) r.frames < minRest else r.frames < minNote
                if (!tooShort || runs.size == 1) continue
                // Petit raté au milieu d'une note tenue : on recolle les deux morceaux
                if (r.midi != null && i > 0 && i + 1 < runs.size && runs[i - 1].midi == runs[i + 1].midi) {
                    runs[i - 1].frames += r.frames + runs[i + 1].frames
                    runs.removeAt(i + 1); runs.removeAt(i)
                    changed = true
                    break
                }
                val target = if (i > 0) runs[i - 1] else runs[i + 1]
                // Un court silence entre deux notes est une respiration : il allonge la note d'avant
                target.frames += r.frames
                runs.removeAt(i)
                changed = true
                break
            }
            // Fusionne les voisines devenues identiques
            var j = 1
            while (j < runs.size) {
                if (runs[j].midi == runs[j - 1].midi && runs[j].midi == null) {
                    runs[j - 1].frames += runs[j].frames; runs.removeAt(j)
                } else j++
            }
        }
        // 3) On enlève les silences du début et de la fin
        while (runs.isNotEmpty() && runs.first().midi == null) runs.removeAt(0)
        while (runs.isNotEmpty() && runs.last().midi == null) runs.removeAt(runs.size - 1)
        return runs.map { RawNote(it.midi, it.frames * t.hopSec) }
    }

    /** Le volume a nettement baissé juste avant cette mesure, puis remonte : nouvelle attaque de la même note. */
    private fun isReattack(rms: List<Double>, i: Int): Boolean {
        if (i < 3 || i + 3 >= rms.size) return false
        val dip = rms[i]
        if (dip > rms[i - 1] || dip > rms[i + 1]) return false   // seulement au creux
        val before = maxOf(rms[i - 3], rms[i - 2], rms[i - 1])
        val after = maxOf(rms[i + 1], rms[i + 2], rms[i + 3])
        return dip < 0.45 * before && dip < 0.45 * after
    }

    /** Valeurs rythmiques simples, en temps : croche … ronde. */
    private val grid = doubleArrayOf(0.5, 1.0, 1.5, 2.0, 3.0, 4.0)

    private fun snap(beats: Double): Double {
        if (beats > 4.0) return (beats * 2).roundToInt() / 2.0
        return grid.minBy { abs(it - beats) }
    }

    /** Tempo (BPM) qui fait tomber le plus de durées sur des valeurs simples ; préfère un tempo modéré. */
    fun guessBpm(notes: List<RawNote>): Int {
        val d = notes.filter { it.midi != null }.map { it.seconds }
        if (d.isEmpty()) return 90
        var best = 90
        var bestCost = Double.MAX_VALUE
        for (bpm in 50..160) {
            val beat = 60.0 / bpm
            var cost = 0.0
            for (s in d) {
                val b = s / beat
                val q = snap(b)
                cost += abs(b - q) / q
            }
            cost = cost / d.size + abs(bpm - 90) / 400.0
            if (cost < bestCost) { bestCost = cost; best = bpm }
        }
        return best
    }

    /** Met les notes en rythme avec le tempo trouvé. */
    fun quantize(notes: List<RawNote>, bpm: Int): List<MelodyNote> {
        val beat = 60.0 / bpm
        return notes.map { MelodyNote(it.midi, snap(it.seconds / beat)) }
    }

    /** Tout en un : enregistrement → mélodie prête à adapter à la flûte. */
    fun transcribe(samples: FloatArray, sampleRate: Int, title: String, minRms: Double = 0.01, a4Hz: Double = 440.0): Melody {
        val raw = segment(pitchTrack(samples, sampleRate, minRms, a4Hz))
        if (raw.count { it.midi != null } < 2)
            throw TranscribeException("Je n'ai pas reconnu assez de notes. Essayez un son plus fort et plus net, une note à la fois.")
        val bpm = guessBpm(raw)
        return Melody(title, bpm, quantize(raw, bpm))
    }
}

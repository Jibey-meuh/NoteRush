package com.noterush.core

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin

/** Un son en cours de lecture. [render] AJOUTE ses échantillons dans out[0 until n] et renvoie false quand il est fini. */
interface Voice {
    fun render(out: FloatArray, n: Int): Boolean
}

/** Mélangeur : additionne toutes les voix actives (appelé par le fil audio). */
class Mixer {
    private val voices = mutableListOf<Voice>()

    @Synchronized fun add(v: Voice) { voices += v }
    @Synchronized fun clear() { voices.clear() }

    @Synchronized fun render(out: FloatArray, n: Int) {
        java.util.Arrays.fill(out, 0, n, 0f)
        voices.removeAll { !it.render(out, n) }
        for (i in 0 until n) out[i] = out[i].coerceIn(-1f, 1f)
    }
}

/** Joue un tableau d'échantillons tel quel (ex. le clic du métronome). */
class BufferVoice(private val data: FloatArray, private val volume: Float) : Voice {
    private var pos = 0
    override fun render(out: FloatArray, n: Int): Boolean {
        val m = min(n, data.size - pos)
        for (i in 0 until m) out[i] += data[pos + i] * volume
        pos += m
        return pos < data.size
    }
}

object Sounds {
    /**
     * Clic de métronome "boisé" et doux : un petit coup de bois (deux sinus amortis)
     * plutôt qu'un bip. [accent] = premier temps de la mesure, un peu plus clair.
     */
    fun woodClick(sampleRate: Int, accent: Boolean): FloatArray {
        val n = (sampleRate * 0.09).toInt()
        val f1 = if (accent) 1250.0 else 950.0
        val body = if (accent) 520.0 else 400.0
        return FloatArray(n) { i ->
            val t = i.toDouble() / sampleRate
            val attack = min(1.0, t / 0.0015)
            (attack * (0.55 * sin(2 * PI * f1 * t) * exp(-t / 0.010) +
                0.45 * sin(2 * PI * body * t) * exp(-t / 0.028) +
                0.12 * sin(2 * PI * f1 * 2.01 * t) * exp(-t / 0.006))).toFloat() * 0.8f
        }
    }
}

/**
 * Son de flûte synthétisé, proche d'une bansuri : fondamentale ronde, peu d'harmoniques,
 * un souffle léger, une attaque douce et un vibrato discret sur les notes longues.
 */
class FluteVoice(
    private val hz: Double,
    durationSec: Double,
    private val sampleRate: Int,
    private val volume: Float,
    seed: Long = 7,
) : Voice {
    private val total = ((durationSec + RELEASE) * sampleRate).toInt()
    private val holdEnd = (durationSec * sampleRate).toInt()
    private var i = 0
    private var phase = 0.0
    private var noiseState = 0.0
    private val rnd = java.util.Random(seed)

    override fun render(out: FloatArray, n: Int): Boolean {
        for (k in 0 until n) {
            if (i >= total) return false
            val t = i.toDouble() / sampleRate
            val env = when {
                t < ATTACK -> t / ATTACK
                i < holdEnd -> 1.0
                else -> 1.0 - (i - holdEnd).toDouble() / (total - holdEnd)
            }
            val vib = if (t > 0.35) 1.0 + 0.004 * sin(2 * PI * 5.0 * t) * min(1.0, (t - 0.35) / 0.3) else 1.0
            phase += 2 * PI * hz * vib / sampleRate
            if (phase > 2 * PI) phase -= 2 * PI
            val tone = sin(phase) + 0.22 * sin(2 * phase) + 0.07 * sin(3 * phase)
            noiseState += 0.08 * (rnd.nextGaussian() - noiseState)   // souffle (bruit filtré)
            val breath = noiseState * (0.35 + 0.65 * exp(-t / 0.08))
            out[k] += (volume * env * (0.42 * tone + 0.5 * breath)).toFloat()
            i++
        }
        return i < total
    }

    companion object {
        const val ATTACK = 0.06
        const val RELEASE = 0.12
    }
}

/**
 * Joue VOTRE enregistrement d'une note pendant la durée voulue.
 * Si la note est plus longue que l'enregistrement, la partie centrale est répétée.
 */
class SampleVoice(
    private val data: FloatArray,
    durationSec: Double,
    private val sampleRate: Int,
    private val volume: Float,
) : Voice {
    private val holdEnd = (durationSec * sampleRate).toInt()
    private val total = holdEnd + (0.1 * sampleRate).toInt()
    private val loopStart = (data.size * 0.35).toInt()
    private val loopEnd = (data.size * 0.85).toInt().coerceAtLeast(loopStart + 1)
    private var src = 0
    private var i = 0

    override fun render(out: FloatArray, n: Int): Boolean {
        if (data.isEmpty()) return false
        for (k in 0 until n) {
            if (i >= total) return false
            val env = if (i < holdEnd) 1f else 1f - (i - holdEnd).toFloat() / (total - holdEnd)
            out[k] += data[src] * env * volume
            src++
            if (src >= loopEnd) src = loopStart
            i++
        }
        return i < total
    }
}

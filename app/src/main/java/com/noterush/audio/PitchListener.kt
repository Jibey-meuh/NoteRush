package com.noterush.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.noterush.core.Yin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlin.coroutines.coroutineContext

/** Une mesure du micro : fréquence (null = pas de note nette) et volume (RMS). */
data class PitchReading(val hz: Double?, val rms: Double)

/**
 * Écoute le micro et émet une mesure de hauteur environ 43 fois par seconde.
 * L'analyse se fait entièrement sur le téléphone (aucune connexion internet).
 */
object PitchListener {
    private const val SAMPLE_RATE = 44100
    private const val WINDOW = 2048   // ~46 ms analysés à chaque fois
    private const val HOP = 1024      // nouvelle mesure toutes les ~23 ms

    /** La permission RECORD_AUDIO doit déjà être accordée. */
    @SuppressLint("MissingPermission")
    fun readings(minRms: () -> Double, onSamples: ((FloatArray) -> Unit)? = null, minHz: Double = 150.0, maxHz: Double = 3000.0): Flow<PitchReading> = flow {
        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT,
        )
        val record = AudioRecord(
            MediaRecorder.AudioSource.MIC,
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_FLOAT,
            maxOf(minBuf, WINDOW * 4 * 4),
        )
        val yin = Yin(SAMPLE_RATE, WINDOW, minHz = minHz, maxHz = maxHz)
        val window = FloatArray(WINDOW)
        val hop = FloatArray(HOP)
        try {
            record.startRecording()
            while (coroutineContext.isActive) {
                var read = 0
                while (read < HOP) {
                    val r = record.read(hop, read, HOP - read, AudioRecord.READ_BLOCKING)
                    if (r < 0) throw IllegalStateException("Erreur micro ($r)")
                    read += r
                }
                onSamples?.invoke(hop.copyOf())
                // Fenêtre glissante : on décale et on ajoute les nouveaux échantillons
                System.arraycopy(window, HOP, window, 0, WINDOW - HOP)
                System.arraycopy(hop, 0, window, WINDOW - HOP, HOP)
                val res = yin.detect(window, minRms())
                var sum = 0.0
                for (v in hop) sum += v * v
                emit(PitchReading(res?.hz, kotlin.math.sqrt(sum / HOP)))
            }
        } finally {
            runCatching { record.stop() }
            record.release()
        }
    }.flowOn(Dispatchers.Default)
}

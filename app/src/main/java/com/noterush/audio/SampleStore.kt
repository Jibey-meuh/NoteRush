package com.noterush.audio

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.noterush.core.Fingering
import com.noterush.core.StableExtract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

/** Vos enregistrements de chaque note, rangés sur le téléphone (un petit fichier par note). */
class SampleStore(context: Context) {
    private val root = context.filesDir
    private val cache = HashMap<String, FloatArray?>()
    private var dir = File(root, "samples").apply { mkdirs() }

    /** Chaque profil a ses propres sons. */
    fun setProfile(id: String) {
        dir = File(root, if (id == "default") "samples" else "samples_$id").apply { mkdirs() }
        cache.clear()
    }

    fun deleteProfile(id: String) { if (id != "default") File(root, "samples_$id").deleteRecursively() }

    fun key(f: Fingering) = "${f.swara.name}_${f.octave}"
    private fun file(key: String) = File(dir, "$key.f32")

    fun has(f: Fingering) = file(key(f)).exists()

    fun delete(f: Fingering) { file(key(f)).delete(); cache.remove(key(f)) }

    fun load(key: String): FloatArray? = cache.getOrPut(key) {
        val file = file(key)
        if (!file.exists()) null else {
            val bb = ByteBuffer.wrap(file.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
            FloatArray(bb.remaining() / 4) { bb.float }
        }
    }

    /**
     * Enregistre [seconds] secondes au micro, puis ne garde que l'extrait le plus stable de la note
     * ([KEEP_SECONDS] s, sans l'attaque ni la fin), et règle le volume.
     * Renvoie un message d'erreur, ou null si tout va bien.
     */
    @SuppressLint("MissingPermission")
    suspend fun record(f: Fingering, seconds: Double = 10.0): String? = withContext(Dispatchers.IO) {
        val sr = AudioOut.SAMPLE_RATE
        val total = (sr * seconds).toInt()
        val minBuf = AudioRecord.getMinBufferSize(sr, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT)
        val rec = AudioRecord(MediaRecorder.AudioSource.MIC, sr, AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_FLOAT, maxOf(minBuf, 8192 * 4))
        val data = FloatArray(total)
        try {
            rec.startRecording()
            var read = 0
            while (read < total) {
                val r = rec.read(data, read, minOf(4096, total - read), AudioRecord.READ_BLOCKING)
                if (r < 0) return@withContext "Micro indisponible"
                read += r
            }
        } finally {
            runCatching { rec.stop() }
            rec.release()
        }
        val peakAll = data.maxOf { abs(it) }
        if (peakAll < 0.02f) return@withContext "Son trop faible : jouez la note plus près du téléphone."
        val range = StableExtract.find(data, sr, KEEP_SECONDS)
            ?: return@withContext "Note trop courte ou trop irrégulière : tenez-la bien droite pendant tout l'enregistrement."
        val (start, len) = range
        var peak = 0f
        for (i in start until start + len) peak = maxOf(peak, abs(data[i]))
        val gain = 0.7f / peak.coerceAtLeast(1e-4f)
        val fade = sr / 50
        val out = FloatArray(len) { i ->
            val env = if (i < fade) i.toFloat() / fade else if (i > len - fade) (len - i).toFloat() / fade else 1f
            data[start + i] * gain * env
        }
        val bb = ByteBuffer.allocate(out.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        out.forEach { bb.putFloat(it) }
        file(key(f)).writeBytes(bb.array())
        cache.remove(key(f))
        null
    }

    companion object {
        /** Longueur de l'extrait gardé pour chaque note, en secondes. */
        const val KEEP_SECONDS = 1.5
    }
}

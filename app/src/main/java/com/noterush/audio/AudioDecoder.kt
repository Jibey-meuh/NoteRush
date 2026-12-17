package com.noterush.audio

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.nio.ByteOrder

/**
 * Lit un fichier audio du téléphone (mp3, m4a/aac, ogg, wav, flac…) et le convertit
 * en échantillons mono, avec le décodeur intégré d'Android. Rien n'est envoyé sur internet.
 */
object AudioDecoder {
    class DecodeException(msg: String) : Exception(msg)

    data class Pcm(val samples: FloatArray, val sampleRate: Int)

    fun decode(context: Context, uri: Uri, maxSeconds: Int): Pcm {
        val ex = MediaExtractor()
        try {
            ex.setDataSource(context, uri, null)
        } catch (e: Exception) {
            throw DecodeException("Fichier audio illisible.")
        }
        try {
            val track = (0 until ex.trackCount).firstOrNull {
                ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: throw DecodeException("Ce fichier ne contient pas de son.")
            ex.selectTrack(track)
            val fmt = ex.getTrackFormat(track)
            val mime = fmt.getString(MediaFormat.KEY_MIME)!!
            var rate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var pcmFloat = false
            val codec = try { MediaCodec.createDecoderByType(mime) } catch (e: Exception) {
                throw DecodeException("Format audio non pris en charge par ce téléphone ($mime).")
            }
            val out = FloatList()
            val maxSamples = maxSeconds.toLong() * rate
            try {
                codec.configure(fmt, null, null, 0)
                codec.start()
                val info = MediaCodec.BufferInfo()
                var inputDone = false
                var outputDone = false
                while (!outputDone && out.size < maxSamples) {
                    if (!inputDone) {
                        val i = codec.dequeueInputBuffer(10_000)
                        if (i >= 0) {
                            val buf = codec.getInputBuffer(i)!!
                            val n = ex.readSampleData(buf, 0)
                            if (n < 0) {
                                codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                codec.queueInputBuffer(i, 0, n, ex.sampleTime, 0)
                                ex.advance()
                            }
                        }
                    }
                    val o = codec.dequeueOutputBuffer(info, 10_000)
                    when {
                        o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val f = codec.outputFormat
                            rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                            pcmFloat = f.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                                f.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                        }
                        o >= 0 -> {
                            val buf = codec.getOutputBuffer(o)!!.order(ByteOrder.LITTLE_ENDIAN)
                            buf.position(info.offset); buf.limit(info.offset + info.size)
                            if (pcmFloat) {
                                val fb = buf.asFloatBuffer()
                                while (fb.remaining() >= channels) {
                                    var s = 0f
                                    repeat(channels) { s += fb.get() }
                                    out.add(s / channels)
                                }
                            } else {
                                val sb = buf.asShortBuffer()
                                while (sb.remaining() >= channels) {
                                    var s = 0f
                                    repeat(channels) { s += sb.get() / 32768f }
                                    out.add(s / channels)
                                }
                            }
                            codec.releaseOutputBuffer(o, false)
                            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                        }
                    }
                }
            } finally {
                runCatching { codec.stop() }
                codec.release()
            }
            if (out.size == 0) throw DecodeException("Aucun son lu dans ce fichier.")
            return Pcm(out.toArray(), rate)
        } finally {
            ex.release()
        }
    }

    /** Petite liste de flottants qui grandit sans créer un objet par échantillon. */
    private class FloatList {
        private var a = FloatArray(1 shl 16)
        var size = 0; private set
        fun add(v: Float) {
            if (size == a.size) a = a.copyOf(a.size * 2)
            a[size++] = v
        }
        fun toArray(): FloatArray = a.copyOf(size)
    }
}

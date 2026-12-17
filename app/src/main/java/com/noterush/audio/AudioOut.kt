package com.noterush.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.noterush.core.Mixer

/** Sortie son : un fil qui envoie en continu le mélange de [mixer] au haut-parleur. */
class AudioOut {
    val mixer = Mixer()
    @Volatile private var running = false
    private var thread: Thread? = null

    @Synchronized fun start() {
        if (running) return
        running = true
        thread = Thread({ loop() }, "NoteRush-audio").apply { priority = Thread.MAX_PRIORITY; start() }
    }

    @Synchronized fun stop() {
        running = false
        thread?.join(500)
        thread = null
        mixer.clear()
    }

    private fun loop() {
        val minBuf = AudioTrack.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT)
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            )
            .setBufferSizeInBytes(maxOf(minBuf, BLOCK * 4 * 2))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
            .build()
        val buf = FloatArray(BLOCK)
        try {
            track.play()
            while (running) {
                mixer.render(buf, BLOCK)
                track.write(buf, 0, BLOCK, AudioTrack.WRITE_BLOCKING)
            }
        } finally {
            runCatching { track.stop() }
            track.release()
        }
    }

    companion object {
        const val SAMPLE_RATE = 44100
        private const val BLOCK = 512
    }
}

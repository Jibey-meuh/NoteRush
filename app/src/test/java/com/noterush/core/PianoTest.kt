package com.noterush.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class PianoTest {
    @Test fun pianoNoteHasTheRightPitchAndEnds() {
        val sr = 44100
        for (hz in listOf(130.81, 261.63, 523.25)) {
            val v = PianoVoice(hz, 0.5, sr, 0.8f)
            val buf = FloatArray(sr)               // 1 s > 0,5 s + fin
            var alive = true
            var pos = 0
            while (pos < buf.size && alive) {
                val chunk = FloatArray(1024)
                alive = v.render(chunk, 1024)
                System.arraycopy(chunk, 0, buf, pos, minOf(1024, buf.size - pos)); pos += 1024
            }
            assertFalse("la note doit finir", alive)
            assertTrue(buf.all { abs(it) <= 1f })
            val win = buf.copyOfRange(4410, 4410 + 2048)   // après l'attaque
            val r = Yin(sr, 2048, minHz = 60.0).detect(win)
            assertNotNull("pas de hauteur à $hz", r)
            assertTrue("$hz détecté à ${r!!.hz}", abs(NoteMatcher.centsBetween(r.hz, hz)) < 20)
        }
    }
}

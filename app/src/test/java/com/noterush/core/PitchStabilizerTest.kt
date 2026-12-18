package com.noterush.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PitchStabilizerTest {
    private fun hz(midi: Double) = PitchStabilizer.hzOf(midi)
    private fun midi(h: Double?) = h?.let { PitchStabilizer.midiOf(it) }

    @Test fun singleOctaveSpikeIgnored() {
        val s = PitchStabilizer()
        repeat(4) { s.feed(hz(60.0)) }
        val out = s.feed(hz(72.0))          // erreur d'octave isolée
        assertEquals(60.0, midi(out)!!, 0.05)
        assertEquals(60.0, midi(s.feed(hz(60.0)))!!, 0.05)
    }

    @Test fun genuineLeapAcceptedAfterTwoFrames() {
        val s = PitchStabilizer()
        repeat(4) { s.feed(hz(60.0)) }
        s.feed(hz(67.0))
        assertEquals(67.0, midi(s.feed(hz(67.0)))!!, 0.05)
    }

    @Test fun jitterIsSmoothed() {
        val s = PitchStabilizer()
        s.feed(hz(64.0)); s.feed(hz(64.3)); val o = s.feed(hz(63.8))
        assertEquals(64.0, midi(o)!!, 0.3)
    }

    @Test fun silencePassesThrough() {
        val s = PitchStabilizer()
        s.feed(hz(60.0))
        assertNull(s.feed(null))
    }
}

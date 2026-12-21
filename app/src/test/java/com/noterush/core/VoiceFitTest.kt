package com.noterush.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceFitTest {
    @Test fun rangeFromSung() {
        val sung = (0 until 100).map { 50.0 + it * 0.3 }   // 50 → 79.7
        val (lo, hi) = VoiceFit.range(sung)!!
        assertTrue(lo in 50..53); assertTrue(hi in 76..80)
        assertNull(VoiceFit.range(listOf(60.0, 61.0)))
    }

    @Test fun transposeFitsRange() {
        val sheet = Sheet("x", "Test", 90, listOf(36, 40, 43, 48, 52, 60, 70, 72).map { MusicNote(it, 1.0) })
        val copy = VoiceFit.transpose(sheet, 55, 72)
        copy.notes.forEach { assertTrue("${it.midi}", it.midi!! in 55..72) }
        assertTrue(copy.title.endsWith("(transposé pour ma voix)"))
        assertEquals(sheet.notes.size, copy.notes.size)
    }

    @Test fun foldKeepsOctaveClass() {
        assertEquals(60, VoiceFit.fold(72, 48, 64))
        assertEquals(52, VoiceFit.fold(40, 52, 64))
    }
}

class VoiceFitBassTest {
    @Test fun bassVoiceGoesDownAnOctave() {
        // Au clair de la lune autour de Do4-Sol4, voix de basse Mi2-Mi4
        val sheet = Sheet("x", "Lune", 90, listOf(60, 60, 60, 62, 64, 62, 60, 64, 62, 62, 60, 67).map { MusicNote(it, 1.0) })
        val copy = VoiceFit.transpose(sheet, 40, 64)
        assertEquals(listOf(48, 48, 48, 50, 52, 50, 48, 52, 50, 50, 48, 55), copy.notes.map { it.midi })
    }

    @Test fun highVoiceStaysOrGoesUp() {
        val sheet = Sheet("x", "Lune", 90, listOf(48, 50, 52, 55).map { MusicNote(it, 1.0) })
        val copy = VoiceFit.transpose(sheet, 60, 81)
        assertTrue(copy.notes.all { it.midi!! >= 60 })
    }
}

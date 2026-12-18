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

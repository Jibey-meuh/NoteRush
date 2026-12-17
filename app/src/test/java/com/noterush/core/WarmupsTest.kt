package com.noterush.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WarmupsTest {
    @Test fun patternClimbsAndComesBack() {
        val p = Warmups.all.first { it.id == "gamme5" }.pattern!!
        val n = p.notes(50)
        val refs = n.filter { it.syllable == null }.map { it.midi }
        assertEquals(50, refs.first()); assertEquals(50, refs.last())
        assertEquals(55, refs.max())
        assertTrue(n.zipWithNext().all { it.second.startBeat >= it.first.startBeat })
    }

    @Test fun respectsTopOfRange() {
        val p = Warmups.all.first { it.id == "arpege" }.pattern!!
        assertTrue(p.notes(50, 66).all { it.midi <= 66 })
    }

    @Test fun everyExerciseHasSteps() {
        assertTrue(Warmups.all.all { it.howTo.isNotEmpty() })
        assertTrue(Warmups.all.count { it.pattern != null } >= 5)
    }
}

package com.smartscroll.probe

import org.junit.Assert.*
import org.junit.Test

class ReelEndTest {
    private val detector = ReelEnd()
    private var now = 0L
    private fun step(position: Long, length: Long = 44820): Boolean {
        now += 500
        return detector.sample(now, length, position)
    }

    private fun approach() {
        for (p in listOf(42992L, 43492L, 43992L, 44492L)) assertFalse(step(p))
    }

    @Test fun observedLoopOnce() {
        approach()
        assertFalse(step(174))
        assertTrue(step(676))
        approach()
        assertFalse(step(174))
        assertFalse(step(676))
    }

    @Test fun pause() {
        approach()
        assertFalse(step(174))
        assertFalse(step(174))
        assertFalse(step(676))
    }

    @Test fun interaction() {
        approach()
        detector.reset()
        assertFalse(step(174))
        assertFalse(step(676))
    }

    @Test fun otherLength() {
        approach()
        assertFalse(step(174, 12000))
        assertFalse(step(676, 12000))
    }

    @Test fun gap() {
        approach()
        now += 1500
        assertFalse(step(174))
        assertFalse(step(676))
    }

    @Test fun seekOrGlitch() {
        approach()
        assertFalse(step(2500))
        assertFalse(step(3000))
        approach()
        assertFalse(step(174))
        assertFalse(step(44492))
    }
}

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

    @Test fun seekEndBetweenSamplesRequiresPlayback() {
        assertFalse(detector.sample(0, 30509, 22289))
        detector.observe(381, 30509, 30508)
        assertFalse(detector.sample(561, 30509, 60))
        assertTrue(detector.sample(1091, 30509, 550))
    }

    @Test fun incompleteSeekEvidence() {
        for ((time, length, position) in listOf(
            Triple(100L, 30509L, 30508L),
            Triple(800L, 30600L, 30600L),
            Triple(800L, 30509L, 29800L)
        )) {
            detector.reset()
            assertFalse(step(22289, 30509))
            detector.observe(time, length, position)
            assertFalse(step(60, 30509))
            assertFalse(step(550, 30509))
            now = 0
        }
    }

    @Test fun seekBackAfterEndEvent() {
        assertFalse(step(22289, 30509))
        detector.observe(650, 30509, 30508)
        detector.observe(800, 30509, 25000)
        assertFalse(step(60, 30509))
        assertFalse(step(550, 30509))
    }

    @Test fun repeatedFinalSampleAfterSeek() {
        val trace = listOf(2579L, 29212L, 29396L, 29396L, 332L)
        for (p in trace) assertFalse(step(p, 29396))
        assertTrue(step(827, 29396))
    }

    @Test fun prolongedStopAtEnd() {
        for (p in listOf(2579L, 29212L, 29396L, 29396L, 29396L, 332L, 827L))
            assertFalse(step(p, 29396))
    }

    @Test fun seekCorrectionBeforeLoop() {
        for (p in listOf(3025L, 21750L, 50517L, 50271L, 349L))
            assertFalse(step(p, 50517))
        assertTrue(step(841, 50517))
    }

    @Test fun rewindIsNotEndCorrection() {
        for (p in listOf(3025L, 21750L, 50517L, 49000L, 349L, 841L))
            assertFalse(step(p, 50517))
    }

    @Test fun restartEventRequiresLiveBarAndFiresOnce() {
        assertFalse(step(44000))
        assertFalse(detector.observe(850, 44820, 44545))
        assertFalse(detector.observe(950, 44820, 44645))
        assertTrue(detector.observe(1200, 44820, 75))
        assertTrue(detector.sample(1210, 44820, 75))
        assertFalse(detector.sample(1410, 44820, 275))
    }

    @Test fun staleRestartAndRewind() {
        assertFalse(step(44000))
        detector.observe(800, 44820, 44600)
        detector.observe(900, 44820, 44700)
        assertFalse(detector.observe(910, 44820, 320))
        assertFalse(detector.observe(1400, 44820, 50))
        assertFalse(detector.sample(1410, 44820, 50))
    }

    @Test fun earlyConfirmationAfterWrap() {
        approach()
        assertFalse(step(174))
        assertTrue(detector.pending)
        assertTrue(detector.sample(now + 180, 44820, 350))
        assertFalse(detector.pending)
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

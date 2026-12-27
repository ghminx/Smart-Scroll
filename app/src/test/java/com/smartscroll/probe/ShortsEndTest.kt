package com.smartscroll.probe

import org.junit.Assert.*
import org.junit.Test

class ShortsEndTest {
    private val detector = ShortsEnd()
    private var now = 0L

    private fun step(position: Int, duration: Int = 37): Boolean {
        now += 1000
        return detector.sample(now, ShortsTime(duration, position))
    }

    @Test fun koreanSeekBar() {
        assertEquals(ShortsTime(68, 7), ShortsTime.parse("1분 8초, 0분 7초"))
        assertNull(ShortsTime.parse("0분 60초, 0분 2초"))
        assertNull(ShortsTime.parse("0분 7초, 1분 8초"))
        assertNull(ShortsTime.parse(null))
    }

    @Test fun seekThenMissingLastSecond() {
        for (p in listOf(12, 34, 35, 0, 0)) assertFalse(step(p))
        assertTrue(step(1))
        for (p in listOf(34, 35, 36, 0, 1)) assertFalse(step(p))
    }

    @Test fun rapidRewindRequiresConfirmation() {
        for (p in listOf(34, 35, 36)) assertFalse(step(p))
        assertFalse(detector.sample(now + 200, ShortsTime(37, 0)))
        assertFalse(detector.sample(now + 400, ShortsTime(37, 32)))
    }

    @Test fun shortLastSecond() {
        for (p in listOf(42, 43, 44)) assertFalse(step(p, 45))
        assertFalse(detector.sample(now + 223, ShortsTime(45, 0)))
        assertTrue(detector.sample(now + 363, ShortsTime(45, 0)))
    }

    @Test fun directSeekToLastSecond() {
        for (p in listOf(7, 36, 0)) assertFalse(step(p))
        assertTrue(step(1))
    }

    @Test fun consecutiveVideosWithSameDuration() {
        for (p in listOf(3, 48, 49, 50, 51)) assertFalse(step(p, 52))
        assertFalse(step(0, 52))
        assertTrue(detector.sample(now + 140, ShortsTime(52, 0)))
        assertFalse(step(1, 52))
        detector.reset()
        for (p in listOf(49, 50, 51, 0, 1)) assertFalse(step(p, 52))
        detector.newPage()
        for (p in listOf(7, 48, 49, 50, 51)) assertFalse(step(p, 52))
        assertFalse(step(0, 52))
        assertTrue(detector.sample(now + 140, ShortsTime(52, 0)))
        assertFalse(step(1, 52))
    }

    @Test fun rewindAndPauseAreNotLoops() {
        for (p in listOf(13, 14, 0, 1, 35, 36, 36, 36, 0, 1)) assertFalse(step(p))
    }

    @Test fun changedVideoAndInteraction() {
        for (p in listOf(35, 36)) assertFalse(step(p))
        assertFalse(step(0, 45))
        assertFalse(step(1, 45))
        for (p in listOf(35, 36)) assertFalse(step(p))
        detector.reset()
        assertFalse(step(0))
        assertFalse(step(1))
    }

    @Test fun reelSeekToEnd() {
        val reel = ReelEnd()
        assertFalse(reel.sample(0, 53739, 22727))
        assertFalse(reel.sample(749, 53739, 53739))
        assertFalse(reel.sample(1266, 53739, 28))
        assertTrue(reel.sample(1782, 53739, 287))
    }
}

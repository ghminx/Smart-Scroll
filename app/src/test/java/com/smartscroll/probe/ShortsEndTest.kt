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

    @Test fun cumulativeClockAfterPip() {
        for (p in listOf(50, 51, 53, 54, 55)) assertFalse(step(p, 54))
        assertTrue(step(56, 54))
        for (p in 57..65) assertFalse(step(p, 54))
    }

    @Test fun resumeWithAlreadyOverdueClock() {
        for (p in 114..116) {
            now += 1000
            val description = "0분 54초, 1분 ${p - 60}초"
            val time = ShortsTime.parse(description, allowOverrun = true)
            assertNotNull(time)
            assertEquals(p == 116, detector.sample(now, time!!))
        }
    }

    @Test fun overrunNeedsTwoAdvancesOnTheSamePage() {
        for (p in listOf(34, 34, 35)) assertFalse(step(p, 34))
        detector.newPage()
        for (p in listOf(36, 37)) assertFalse(step(p, 34))
        assertFalse(step(38, 33))
        assertFalse(step(39, 33))
        assertTrue(step(40, 33))
    }

    @Test fun stalledOrJumpingClockDoesNotTrigger() {
        for (p in listOf(51, 52, 53, 102, 103, 103, 103, 104, 22, 55, 56)) assertFalse(step(p, 54))
        detector.reset()
        assertFalse(step(57, 54))
        assertFalse(detector.sample(now + 200, ShortsTime(54, 58)))
        assertFalse(detector.sample(now + 400, ShortsTime(54, 59)))
    }

    @Test fun sameLengthWithoutPageEventRecoversAfterPlayback() {
        for (p in listOf(34, 35, 36, 0)) assertFalse(step(p))
        assertTrue(step(1))
        detector.reset()
        for (p in 0..36) assertFalse(step(p))
        assertFalse(step(0))
        assertTrue(step(1))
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

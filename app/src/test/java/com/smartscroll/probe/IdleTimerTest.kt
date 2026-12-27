package com.smartscroll.probe

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IdleTimerTest {
    private val timer = IdleTimer()

    @Test fun waitsForSelectedDurationAndFiresOnce() {
        for (seconds in listOf(30, 60, 90, 120)) {
            timer.newPage()
            val end = seconds * 1000L
            for (time in 0L until end step 500L) assertFalse(timer.due(time, seconds))
            assertTrue(timer.due(end, seconds))
            for (time in end + 500..end * 3 step 500L) assertFalse(timer.due(time, seconds))
        }
    }

    @Test fun disabled() {
        for (time in 0L..180000 step 500L) assertFalse(timer.due(time, 0))
    }

    @Test fun interactionOrBarRestartsCountdown() {
        for (time in 0L..89000 step 1000L) assertFalse(timer.due(time, 90))
        timer.reset()
        for (time in 90000L..179000 step 1000L) assertFalse(timer.due(time, 90))
        assertTrue(timer.due(180000, 90))
    }

    @Test fun gapIsNotIdleTime() {
        assertFalse(timer.due(0, 30))
        assertFalse(timer.due(31000, 30))
        for (time in 32000L..60000 step 1000L) assertFalse(timer.due(time, 30))
        assertTrue(timer.due(61000, 30))
    }

    @Test fun onlyPageChangeRearmsAfterRequest() {
        for (time in 0L until 30000 step 1000L) assertFalse(timer.due(time, 30))
        assertTrue(timer.due(30000, 30))
        timer.reset()
        for (time in 31000L..62000 step 1000L) assertFalse(timer.due(time, 30))
        timer.newPage()
        for (time in 63000L until 93000 step 1000L) assertFalse(timer.due(time, 30))
        assertTrue(timer.due(93000, 30))
    }
}

package com.smartscroll.probe

import org.junit.Assert.assertEquals
import org.junit.Test

class DiagnosticHistoryTest {
    private val history = DiagnosticHistory()

    @Test fun repeatedStateAndImmediateChange() {
        history.record(0, "playing")
        history.record(4999, "playing")
        history.record(5000, "playing")
        history.record(5001, "blocked")
        assertEquals(listOf("0 playing", "5000 playing", "5001 blocked"), history.snapshot())
    }

    @Test fun keepsLatestEntriesInOrder() {
        repeat(1803) { history.record(it.toLong(), "position=$it") }
        assertEquals((3..1802).map { "$it position=$it" }, history.snapshot())
    }
}

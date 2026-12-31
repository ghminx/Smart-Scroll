package com.smartscroll.probe

import org.junit.Assert.*
import org.junit.Test

class ProgressTest {
    @Test fun missingClassNameKeepsRangeInformation() {
        org.junit.Assert.assertFalse(isProgressNode(null, false))
        org.junit.Assert.assertTrue(isProgressNode(null, true))
    }

    @Test fun recognizesProgressClassesWithoutRange() {
        org.junit.Assert.assertTrue(isProgressNode(StringBuilder("android.widget.SeekBar"), false))
        org.junit.Assert.assertTrue(isProgressNode("android.widget.ProgressBar", false))
        org.junit.Assert.assertFalse(isProgressNode("android.view.View", false))
    }

    private val probe = Progress()
    private var time = 0L
    private fun next(value: Double?, id: String? = "a", playing: Boolean = true, touch: Boolean = false) =
        probe.sample(time.also { time += 500 }, value, id, playing, touch)

    @Test fun repeatNeedsFollowUp() {
        next(.98)
        assertEquals("reset_candidate", next(.01))
        assertEquals("repeat_possible", next(.03))
    }

    @Test fun newVideo() {
        next(.99)
        assertEquals("id_changed", next(.01, "b"))
    }

    @Test fun seek() {
        next(.98)
        assertEquals("interaction_possible", next(.01, touch = true))
        assertEquals("initial", next(.02))
    }

    @Test fun pause() {
        next(.98)
        assertEquals("not_playing", next(.01, playing = false))
        assertEquals("initial", next(.03))
    }

    @Test fun missingOrLate() {
        next(.99)
        assertEquals("missing", next(null))
        assertEquals("initial", next(.01))
        next(.99)
        time += 3000
        assertEquals("gap", next(.01))
    }

    @Test fun glitch() {
        next(.99)
        next(.01)
        assertEquals("uncertain", next(.99))
    }

    @Test fun noIdentity() {
        next(.99, null)
        next(.01, null)
        assertNotEquals("repeat_possible", next(.03, null))
    }

    @Test fun invalidRanges() {
        assertNull(fraction(1.0, 1.0, 1.0))
        assertNull(fraction(-1.0, 0.0, 100.0))
        assertNull(fraction(Double.NaN, 0.0, 1.0))
        assertEquals(.5, fraction(15.0, 10.0, 20.0)!!, 0.0)
    }
}

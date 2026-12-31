package com.smartscroll.probe

import org.junit.Assert.*
import org.junit.Test

class ShortsOverlayTest {
    @Test fun collapsedOrOffscreenContainersDoNotBlock() {
        assertFalse(coversShorts("app_engagement_panel", 1440, 2, 1440, 3120))
        assertFalse(coversShorts("engagement_panel_content", 0, 1900, 1440, 3120))
        assertFalse(coversShorts("bottom_sheet_list", 1380, 0, 1440, 3120))
    }

    @Test fun visiblePanelsAndPauseBlock() {
        assertTrue(coversShorts("app_engagement_panel", 1440, 1650, 1440, 3120))
        assertTrue(coversShorts("engagement_panel_content", 900, 1440, 3120, 1440))
        assertTrue(coversShorts("design_bottom_sheet", 1440, 1872, 1440, 3120))
        assertTrue(coversShorts("bottom_sheet_list", 1380, 1220, 1440, 3120))
        assertTrue(coversShorts("reel_feedback_pause", 96, 96, 1440, 3120))
    }
}

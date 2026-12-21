package com.tmwrath.elysiumhome

import org.junit.Assert.*
import org.junit.Test

class LauncherPolishPolicyTest {
    @Test fun clockAlignsToTheNextMinuteInsteadOfThirtySecondsAfterMount() {
        assertEquals(1L, ClockRefreshPolicy.nextMinuteDelay(59_999L))
        assertEquals(43_000L, ClockRefreshPolicy.nextMinuteDelay(17_000L))
        assertEquals(60_000L, ClockRefreshPolicy.nextMinuteDelay(60_000L))
    }
    @Test fun railOnlyClaimsTheVisibleEdgeNotItsAnimationSpace() {
        assertFalse(AlphabetRailTouchPolicy.acceptsDown(30f, 74f, 1f, 1f, true))
        assertTrue(AlphabetRailTouchPolicy.acceptsDown(60f, 74f, 1f, 1f, true))
        assertFalse(AlphabetRailTouchPolicy.acceptsDown(60f, 74f, 1f, 0f, true))
        assertFalse(AlphabetRailTouchPolicy.acceptsDown(60f, 74f, 1f, 1f, false))
        assertTrue(AlphabetRailTouchPolicy.acceptsDown(120f, 148f, 2f, 1f, true))
    }
    @Test fun mediaFillsWideShortAndTallContainersWithoutDistortingControls() {
        for ((width, height) in listOf(420 to 120, 280 to 240, 800 to 180, 180 to 80)) {
            val layout = WidgetResponsiveSizingPolicy.fillBounds(width, height, 280, 160)
            assertEquals(width.toFloat(), layout.width * layout.scale, 1f)
            assertEquals(height.toFloat(), layout.height * layout.scale, 1f)
            assertTrue(layout.width >= 280)
            assertTrue(layout.height >= 160)
        }
    }
    @Test fun mediaHandlesUnmeasuredBoundsSafely() {
        val layout = WidgetResponsiveSizingPolicy.fillBounds(0, 0, 280, 160)
        assertTrue(layout.scale > 0f)
        assertTrue(layout.width > 0 && layout.height > 0)
    }
}

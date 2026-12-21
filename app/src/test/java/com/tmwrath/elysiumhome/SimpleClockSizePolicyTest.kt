package com.tmwrath.elysiumhome

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SimpleClockSizePolicyTest {
    @Test fun `three clock size options preserve the approved small medium and large dimensions`() {
        assertEquals(listOf("Small", "Medium", "Large"), SimpleClockSizePolicy.options.map { it.label })
        assertEquals(listOf(62f, 76f, 96f), SimpleClockSizePolicy.options.map { it.timeSp })
        assertEquals(listOf(13.5f, 15.5f, 18f), SimpleClockSizePolicy.options.map { it.dateSp })
    }

    @Test fun `large is the default and unknown persisted values fail safely to large`() {
        assertEquals(SimpleClockSizePolicy.LARGE, SimpleClockSizePolicy.fromKey(null))
        assertEquals(SimpleClockSizePolicy.LARGE, SimpleClockSizePolicy.fromKey("unexpected"))
    }

    @Test fun `persisted size keys restore their matching option`() {
        assertEquals(SimpleClockSizePolicy.SMALL, SimpleClockSizePolicy.fromKey("small"))
        assertEquals(SimpleClockSizePolicy.MEDIUM, SimpleClockSizePolicy.fromKey("medium"))
        assertEquals(SimpleClockSizePolicy.LARGE, SimpleClockSizePolicy.fromKey("large"))
    }

    @Test fun `each size maps to a deterministic top carousel height at default font scale`() {
        assertEquals(130, SimpleClockSizePolicy.SMALL.topCarouselHeightDp())
        assertEquals(153, SimpleClockSizePolicy.MEDIUM.topCarouselHeightDp())
        assertEquals(184, SimpleClockSizePolicy.LARGE.topCarouselHeightDp())
    }

    @Test fun `carousel heights grow monotonically with the selected clock size`() {
        val heights = SimpleClockSizePolicy.options.map { it.topCarouselHeightDp() }
        assertEquals(heights.sorted(), heights)
        assertTrue(heights.distinct() == heights)
    }

    @Test fun `large clock gets more room than the legacy fixed box that clipped its date`() {
        assertTrue(SimpleClockSizePolicy.LARGE.topCarouselHeightDp() > 166)
    }

    @Test fun `carousel heights grow with accessibility font scale and never shrink below the base design`() {
        for (size in SimpleClockSizePolicy.options) {
            val base = size.topCarouselHeightDp(1f)
            assertTrue(size.topCarouselHeightDp(1.3f) > base)
            assertEquals(base, size.topCarouselHeightDp(0.85f))
        }
    }

    @Test fun `time line auto-size floor is strictly below the selected maximum for every size`() {
        for (size in SimpleClockSizePolicy.options) {
            assertTrue(size.minTimeSp < size.timeSp)
            assertEquals(size.timeSp * SimpleClockSizePolicy.MIN_TIME_SCALE, size.minTimeSp, 0.0001f)
        }
    }

    @Test fun `time line auto-size floor stays readable for the worst-case double-digit time`() {
        // Half of the smallest approved clock is still a large, legible display size.
        for (size in SimpleClockSizePolicy.options) {
            assertTrue(size.minTimeSp >= 30f)
        }
        assertEquals(31f, SimpleClockSizePolicy.SMALL.minTimeSp, 0.0001f)
        assertEquals(38f, SimpleClockSizePolicy.MEDIUM.minTimeSp, 0.0001f)
        assertEquals(48f, SimpleClockSizePolicy.LARGE.minTimeSp, 0.0001f)
    }

    @Test fun `auto-size granularity is one sp so any integer size in min to max is a valid fit`() {
        assertEquals(1, SimpleClockSizePolicy.AUTOSIZE_STEP_GRANULARITY_SP)
    }
}

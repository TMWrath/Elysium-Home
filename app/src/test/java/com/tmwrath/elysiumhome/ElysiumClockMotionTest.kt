package com.tmwrath.elysiumhome

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ElysiumClockMotionTest {
    @Test
    fun `glide is brief enough to leave most of each tick idle`() {
        assertTrue(ElysiumClockMotion.GLIDE_MS <= ElysiumClockMotion.TICK_MS / 4)
    }

    @Test
    fun `ease starts at zero ends at one and never overshoots`() {
        assertEquals(0f, ElysiumClockMotion.ease(0f), 0f)
        assertEquals(1f, ElysiumClockMotion.ease(1f), 0f)
        assertEquals(1f, ElysiumClockMotion.ease(1.5f), 0f)
        assertEquals(0f, ElysiumClockMotion.ease(-0.5f), 0f)
        var previous = -1f
        for (i in 0..20) {
            val value = ElysiumClockMotion.ease(i / 20f)
            assertTrue("ease must be monotonic", value >= previous)
            previous = value
        }
    }

    @Test
    fun `glide lands exactly on target through the wrap-safe shortest path`() {
        assertEquals(10f, ElysiumClockMotion.glideDegrees(350f, 10f, 1f), 0.0001f)
        assertEquals(354f, ElysiumClockMotion.glideDegrees(354f, 0f, 0f), 0.0001f)
        // 354 -> 0 must travel forward through the wrap, not 354 degrees backwards
        assertEquals(0f, ElysiumClockMotion.glideDegrees(354f, 0f, 1f), 0.0001f)
        val quarter = ElysiumClockMotion.glideDegrees(354f, 0f, 0.5f)
        assertEquals(359.25f, quarter, 0.01f)
        // output stays normalized into [0, 360)
        assertEquals(270f, ElysiumClockMotion.glideDegrees(-90f, -90f, 1f), 0.0001f)
        // negative-direction steps take the short way too
        assertEquals(0f, ElysiumClockMotion.glideDegrees(6f, 0f, 1f), 0.0001f)
    }

    @Test
    fun `glide value interpolates fills linearly under the ease curve`() {
        assertEquals(0f, ElysiumClockMotion.glideValue(0f, 1f, 0f), 0.0001f)
        assertEquals(1f, ElysiumClockMotion.glideValue(0f, 1f, 1f), 0.0001f)
        assertEquals(0.875f, ElysiumClockMotion.glideValue(0f, 1f, 0.5f), 0.001f)
    }

    @Test
    fun `glide fraction clamps to the glide window`() {
        assertEquals(0f, ElysiumClockMotion.glideFraction(1000L, 1000L), 0f)
        assertEquals(0.5f, ElysiumClockMotion.glideFraction(1000L, 1000L + ElysiumClockMotion.GLIDE_MS / 2), 0.001f)
        assertEquals(1f, ElysiumClockMotion.glideFraction(1000L, 1000L + ElysiumClockMotion.GLIDE_MS + 5000L), 0f)
    }

    @Test
    fun `next tick lands on the shared second boundary`() {
        assertEquals(300L, ElysiumClockMotion.msUntilNextTick(12_000L - 300L))
        assertEquals(ElysiumClockMotion.TICK_MS, ElysiumClockMotion.msUntilNextTick(12_000L))
        val now = System.currentTimeMillis()
        val wait = ElysiumClockMotion.msUntilNextTick(now)
        assertTrue(wait in 1..ElysiumClockMotion.TICK_MS)
        assertEquals(0L, (now + wait) % ElysiumClockMotion.TICK_MS)
    }
}

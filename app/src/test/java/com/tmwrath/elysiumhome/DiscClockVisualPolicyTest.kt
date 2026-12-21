package com.tmwrath.elysiumhome

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DiscClockVisualPolicyTest {
    @Test
    fun `clock face reserves enough edge inset for its lower shadow`() {
        assertEquals(0.88f, DiscClockVisualPolicy.faceDiameterFraction, 0.001f)
        assertTrue(DiscClockVisualPolicy.centerYOffsetFraction <= 0f)
    }

    @Test
    fun `disc labels receive no counter rotation and remain fixed to their disc`() {
        assertEquals(0f, DiscClockVisualPolicy.labelCounterRotationDegrees(-137f), 0.001f)
        assertEquals(0f, DiscClockVisualPolicy.labelCounterRotationDegrees(82f), 0.001f)
    }

    @Test
    fun `numerals are engraved tangent to the dial before the whole dial rotates`() {
        assertEquals(0f, DiscClockVisualPolicy.labelOrientationOnDial(-90f), 0.001f)
        assertEquals(90f, DiscClockVisualPolicy.labelOrientationOnDial(0f), 0.001f)
        assertEquals(180f, DiscClockVisualPolicy.labelOrientationOnDial(90f), 0.001f)
    }

    @Test
    fun `numerals share their major tick centerline and sit below the tick band`() {
        assertEquals(-30f, DiscClockVisualPolicy.labelAngleForTick(-30f), 0.001f)
        val labelRadius = DiscClockVisualPolicy.labelRadius(outer = 100f, inner = 70f)
        val majorTickStart = DiscClockVisualPolicy.majorTickStartRadius(outer = 100f, inner = 70f)
        assertEquals(78.4f, labelRadius, 0.001f)
        assertTrue(labelRadius < majorTickStart - 8f)
    }

    @Test
    fun `center hub uses two lower fasteners and split vertical datum lines`() {
        val layout = DiscClockVisualPolicy.centerHubLayout(radius = 100f)

        assertEquals(listOf(-48f to 42f, 48f to 42f), layout.fastenerCenters)
        assertEquals(-78f to -35f, layout.upperDatum)
        assertEquals(35f to 78f, layout.lowerDatum)
        assertEquals(0.72f, layout.wordmarkWidthFraction, 0.001f)
    }

    @Test
    fun `readout is one continuous tapered cavity with two internal separators`() {
        val cavity = DiscClockVisualPolicy.readoutCavity(radius = 100f)

        assertTrue(cavity.topHalfWidth > cavity.bottomHalfWidth)
        assertTrue(cavity.top < cavity.bottom)
        assertEquals(0.225f, cavity.topHalfWidth / 100f, 0.001f)
        assertEquals(0.115f, cavity.bottomHalfWidth / 100f, 0.001f)
        assertEquals(-0.975f, cavity.top / 100f, 0.001f)
        assertEquals(-0.235f, cavity.bottom / 100f, 0.001f)
        assertEquals(0.016f, cavity.crownRise / 100f, 0.001f)
        assertEquals(2, cavity.separatorY.size)
        assertTrue(cavity.separatorY[0] in cavity.top..cavity.bottom)
        assertTrue(cavity.separatorY[1] in cavity.top..cavity.bottom)
        assertTrue(cavity.separatorY[0] < cavity.separatorY[1])
        assertEquals(-84.5f, cavity.readoutCenterY[0], 0.001f)
        assertEquals(-59.5f, cavity.readoutCenterY[1], 0.001f)
        assertEquals(-35.5f, cavity.readoutCenterY[2], 0.001f)
    }
}

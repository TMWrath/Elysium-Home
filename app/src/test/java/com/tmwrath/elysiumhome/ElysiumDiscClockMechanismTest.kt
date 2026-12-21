package com.tmwrath.elysiumhome

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ElysiumDiscClockMechanismTest {
    @Test
    fun `outer and inner discs rotate counterclockwise while middle rotates clockwise`() {
        val pose = ElysiumDiscClockMechanism.pose(
            hour24 = 3,
            minute = 15,
            second = 30,
            millisecond = 500
        )

        assertEquals(-97.754, pose.hourDegrees, 0.001)
        assertEquals(93.050, pose.minuteDegrees, 0.001)
        assertEquals(-183.000, pose.secondDegrees, 0.001)
    }

    @Test
    fun `counterclockwise hour and second faces read normally while clockwise minute face is reversed`() {
        assertEquals(3, ElysiumDiscClockMechanism.dialValueForTick(3, 12, reversePrintedOrder = false))
        assertEquals(45, ElysiumDiscClockMechanism.dialValueForTick(15, 60, reversePrintedOrder = true))
        assertEquals(15, ElysiumDiscClockMechanism.dialValueForTick(15, 60, reversePrintedOrder = false))
    }

    @Test
    fun `tick pose steps each disc exactly once per mechanical boundary`() {
        val at = ElysiumDiscClockMechanism.tickPose(10, 9, 14)
        val nextSecond = ElysiumDiscClockMechanism.tickPose(10, 9, 15)
        val nextMinute = ElysiumDiscClockMechanism.tickPose(10, 10, 0)

        assertEquals(-84.0, at.secondDegrees, 0.001)
        assertEquals(-90.0, nextSecond.secondDegrees, 0.001)
        assertEquals(at.hourDegrees, nextSecond.hourDegrees, 0.0)
        assertEquals(at.minuteDegrees, nextSecond.minuteDegrees, 0.0)
        assertTrue(at.minuteDegrees != nextMinute.minuteDegrees)
        assertTrue(at.hourDegrees != nextMinute.hourDegrees)
    }

    @Test
    fun `readout uses twelve hour time and fixed width fields`() {
        val readout = ElysiumDiscClockMechanism.readout(hour24 = 0, minute = 7, second = 4)

        assertEquals("12", readout.hours)
        assertEquals("07", readout.minutes)
        assertEquals("04", readout.seconds)
    }

    @Test
    fun `angles wrap continuously at their own cycle boundaries`() {
        val nearEnd = ElysiumDiscClockMechanism.pose(23, 59, 59, 999)

        assertTrue(nearEnd.hourDegrees < 360.0)
        assertTrue(nearEnd.minuteDegrees > -360.0)
        assertTrue(nearEnd.secondDegrees < 360.0)
        assertEquals(0.0, ElysiumDiscClockMechanism.pose(0, 0, 0, 0).hourDegrees, 0.0)
    }
}

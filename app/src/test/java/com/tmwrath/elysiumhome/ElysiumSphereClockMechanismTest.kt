package com.tmwrath.elysiumhome

import org.junit.Assert.assertEquals
import org.junit.Test

class ElysiumSphereClockMechanismTest {
    @Test fun `hour spheres follow a real analog clock face`() {
        assertEquals(0, ElysiumSphereClockMechanism.state(0, 0, 0).activeHourBall)  // 12 at top
        assertEquals(3, ElysiumSphereClockMechanism.state(3, 0, 0).activeHourBall)  // 3 at right
        assertEquals(6, ElysiumSphereClockMechanism.state(6, 0, 0).activeHourBall)  // 6 at bottom
        assertEquals(9, ElysiumSphereClockMechanism.state(9, 0, 0).activeHourBall)  // 9 at left
        assertEquals(10, ElysiumSphereClockMechanism.state(22, 0, 0).activeHourBall) // 10 upper-left
    }

    @Test fun `minute selects one of sixty physical spheres`() {
        assertEquals(37, ElysiumSphereClockMechanism.state(10, 37, 0).activeMinuteBall)
    }

    @Test fun `seconds illuminate cumulatively then reset`() {
        assertEquals(1, ElysiumSphereClockMechanism.state(10, 9, 0).illuminatedSecondBalls)
        assertEquals(60, ElysiumSphereClockMechanism.state(10, 9, 59).illuminatedSecondBalls)
        assertEquals(1, ElysiumSphereClockMechanism.state(10, 10, 0).illuminatedSecondBalls)
    }

    @Test fun `period follows twenty four hour time`() {
        assertEquals("AM", ElysiumSphereClockMechanism.state(11, 0, 0).period)
        assertEquals("PM", ElysiumSphereClockMechanism.state(12, 0, 0).period)
    }
}

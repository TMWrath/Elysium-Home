package com.tmwrath.elysiumhome

import org.junit.Assert.assertEquals
import org.junit.Test

class ElysiumGaugeClockMechanismTest {
    @Test fun `readout uses twelve hour time with period`() {
        val morning = ElysiumGaugeClockMechanism.readout(0, 9, 36)
        val evening = ElysiumGaugeClockMechanism.readout(22, 9, 36)

        assertEquals("12", morning.hour)
        assertEquals("AM", morning.period)
        assertEquals("10", evening.hour)
        assertEquals("PM", evening.period)
    }

    @Test fun `each gauge represents progress through its own cycle`() {
        val readout = ElysiumGaugeClockMechanism.readout(10, 9, 36)

        assertEquals(10f / 12f, readout.hourProgress, 0.0001f)
        assertEquals((9f + 36f / 60f) / 60f, readout.minuteProgress, 0.0001f)
        assertEquals(36f / 60f, readout.secondProgress, 0.0001f)
    }

    @Test fun `milliseconds smoothly advance the seconds gauge`() {
        val readout = ElysiumGaugeClockMechanism.readout(10, 9, 36, 500)
        assertEquals(36.5f / 60f, readout.secondProgress, 0.0001f)
    }
}

package com.tmwrath.elysiumhome

data class DiscClockPose(
    val hourDegrees: Double,
    val minuteDegrees: Double,
    val secondDegrees: Double
)

data class DiscClockReadout(val hours: String, val minutes: String, val seconds: String)

object ElysiumDiscClockMechanism {
    fun dialValueForTick(tick: Int, divisions: Int, reversePrintedOrder: Boolean): Int =
        if (reversePrintedOrder) (divisions - tick) % divisions else tick

    fun pose(hour24: Int, minute: Int, second: Int, millisecond: Int): DiscClockPose {
        val seconds = second + millisecond / 1000.0
        val minutes = minute + seconds / 60.0
        val hours = (hour24 % 12) + minutes / 60.0
        return DiscClockPose(
            hourDegrees = -((hours * 30.0) % 360.0),
            minuteDegrees = (minutes * 6.0) % 360.0,
            secondDegrees = -((seconds * 6.0) % 360.0)
        )
    }

    /**
     * Target pose the disc clock glides toward on each shared second boundary
     * (see [ElysiumClockMotion]). Everything advances in discrete mechanical
     * steps — the view animates each step instead of snapping to it.
     */
    fun tickPose(hour24: Int, minute: Int, second: Int): DiscClockPose {
        val hours = (hour24 % 12) + minute / 60.0
        return DiscClockPose(
            hourDegrees = -((hours * 30.0) % 360.0),
            minuteDegrees = (minute * 6.0) % 360.0,
            secondDegrees = -((second * 6.0) % 360.0)
        )
    }

    fun readout(hour24: Int, minute: Int, second: Int): DiscClockReadout = DiscClockReadout(
        hours = ((hour24 % 12).takeIf { it != 0 } ?: 12).toString().padStart(2, '0'),
        minutes = minute.toString().padStart(2, '0'),
        seconds = second.toString().padStart(2, '0')
    )
}

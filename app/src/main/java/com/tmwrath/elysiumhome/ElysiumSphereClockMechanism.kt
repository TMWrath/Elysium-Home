package com.tmwrath.elysiumhome

data class SphereClockState(
    val hour12: Int,
    val minute: Int,
    val second: Int,
    val period: String,
    val activeHourBall: Int,
    val activeMinuteBall: Int,
    val illuminatedSecondBalls: Int,
)

object ElysiumSphereClockMechanism {
    fun state(hour24: Int, minute: Int, second: Int): SphereClockState {
        val hour12 = (hour24 % 12).takeIf { it != 0 } ?: 12
        return SphereClockState(
            hour12 = hour12,
            minute = minute.coerceIn(0, 59),
            second = second.coerceIn(0, 59),
            period = if (hour24 < 12) "AM" else "PM",
            activeHourBall = hour12 % 12,
            activeMinuteBall = minute.coerceIn(0, 59),
            illuminatedSecondBalls = second.coerceIn(0, 59) + 1,
        )
    }
}

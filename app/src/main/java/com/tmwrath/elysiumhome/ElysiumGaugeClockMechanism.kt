package com.tmwrath.elysiumhome

data class GaugeClockReadout(
    val hour: String,
    val minute: String,
    val second: String,
    val period: String,
    val hourProgress: Float,
    val minuteProgress: Float,
    val secondProgress: Float,
)

object ElysiumGaugeClockMechanism {
    fun readout(hour24: Int, minute: Int, second: Int, millisecond: Int = 0): GaugeClockReadout {
        val hour12 = (hour24 % 12).takeIf { it != 0 } ?: 12
        return GaugeClockReadout(
            hour = hour12.toString().padStart(2, '0'),
            minute = minute.toString().padStart(2, '0'),
            second = second.toString().padStart(2, '0'),
            period = if (hour24 < 12) "AM" else "PM",
            hourProgress = hour12 / 12f,
            minuteProgress = (minute + second / 60f) / 60f,
            secondProgress = (second + millisecond / 1000f) / 60f,
        )
    }
}

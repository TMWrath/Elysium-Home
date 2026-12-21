package com.tmwrath.elysiumhome

object ClockRefreshPolicy {
    fun nextMinuteDelay(nowWall: Long): Long = 60_000L - Math.floorMod(nowWall, 60_000L)
}

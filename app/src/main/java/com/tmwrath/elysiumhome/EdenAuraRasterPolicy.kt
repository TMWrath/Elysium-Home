package com.tmwrath.elysiumhome

import kotlin.math.roundToInt

data class EdenAuraRasterSize(val width: Int, val height: Int)

object EdenAuraRasterPolicy {
    fun sizeFor(width: Int, height: Int): EdenAuraRasterSize = EdenAuraRasterSize(
        (width * EdenAuraContract.RESOLUTION_FRACTION).roundToInt().coerceAtLeast(1),
        (height * EdenAuraContract.RESOLUTION_FRACTION).roundToInt().coerceAtLeast(1)
    )
}

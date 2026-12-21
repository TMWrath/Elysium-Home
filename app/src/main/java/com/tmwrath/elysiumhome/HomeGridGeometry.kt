package com.tmwrath.elysiumhome

/** Pure, Android-free geometry for vertically centering Home items in distributed row slots. */
object HomeGridGeometry {
    fun verticalCenterInsetPx(rowStepPx: Int, itemHeightPx: Int): Int =
        ((rowStepPx - itemHeightPx) / 2).coerceAtLeast(0)

    fun itemTopMarginPx(gridTopPx: Int, row: Int, rowStepPx: Int, itemHeightPx: Int): Int =
        gridTopPx + row.coerceAtLeast(0) * rowStepPx.coerceAtLeast(1) +
            verticalCenterInsetPx(rowStepPx, itemHeightPx)

    fun rowForCenterPx(centerYPx: Float, gridTopPx: Int, rowStepPx: Int, rows: Int): Int {
        val safeRows = rows.coerceAtLeast(1)
        return ((centerYPx - gridTopPx) / rowStepPx.coerceAtLeast(1)).toInt()
            .coerceIn(0, safeRows - 1)
    }
}

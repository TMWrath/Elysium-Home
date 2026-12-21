package com.tmwrath.elysiumhome

data class HomeGridHorizontalMetrics(
    val columns: Int,
    val cellWidthPx: Int,
    val leftPx: Int,
) {
    val rightPx: Int get() = leftPx + columns * cellWidthPx
}

object HomeGridHorizontalGeometry {
    fun calculate(
        availableWidthPx: Int,
        columns: Int,
        desiredHorizontalPaddingPx: Int,
    ): HomeGridHorizontalMetrics {
        val safeColumns = columns.coerceAtLeast(1)
        val usableWidth = (availableWidthPx - desiredHorizontalPaddingPx).coerceAtLeast(safeColumns)
        val cellWidth = (usableWidth / safeColumns).coerceAtLeast(1)
        val gridWidth = cellWidth * safeColumns
        return HomeGridHorizontalMetrics(
            columns = safeColumns,
            cellWidthPx = cellWidth,
            leftPx = (availableWidthPx - gridWidth) / 2,
        )
    }
}

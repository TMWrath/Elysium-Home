package com.tmwrath.elysiumhome

data class HomeWidgetGridMetrics(
    val columns: Int,
    val cellWidthPx: Int,
)

object HomeWidgetGridGeometry {
    fun calculate(
        availableWidthPx: Int,
        desiredCellWidthPx: Int,
        minimumColumns: Int,
    ): HomeWidgetGridMetrics {
        val safeWidth = availableWidthPx.coerceAtLeast(1)
        val safeDesiredCell = desiredCellWidthPx.coerceAtLeast(1)
        val columns = (safeWidth / safeDesiredCell).coerceAtLeast(minimumColumns.coerceAtLeast(1))
        return HomeWidgetGridMetrics(
            columns = columns,
            cellWidthPx = (safeWidth / columns).coerceAtLeast(1),
        )
    }
}

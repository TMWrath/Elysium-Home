package com.tmwrath.elysiumhome

/**
 * Pure geometry math for the widget sidebar grid. Kept Android-free so it is unit-testable on
 * the JVM. Two independent metrics, mirroring the home grid's width/height split:
 *  - horizontal cell width derives from the panel's usable width so columns always fill it;
 *  - vertical row step is a fixed condensed value, never derived from the cell width, so
 *    changing the column count cannot inflate row height and vertical scrolling is preserved.
 */
object SidebarGridGeometry {

    /** Horizontal cell width in px: [cols] columns evenly fill [usableWidthPx]. */
    fun cellWidthPx(usableWidthPx: Int, cols: Int): Int =
        (usableWidthPx / cols.coerceAtLeast(1)).coerceAtLeast(1)

    /**
     * Vertical row step in px. Deliberately independent of the horizontal cell width — callers
     * pass a fixed condensed row height and it is used verbatim.
     */
    fun rowStepPx(condensedRowPx: Int): Int = condensedRowPx.coerceAtLeast(1)

    /** Total scrollable content height for [rows] rows of [rowStepPx]. */
    fun contentHeightPx(rows: Int, rowStepPx: Int): Int =
        rows.coerceAtLeast(0) * rowStepPx.coerceAtLeast(1)

    /** A widget's grid cell: position (col/row) plus size in cells (spanCols × spanRows). */
    data class CellGeometry(val col: Int, val row: Int, val spanCols: Int, val spanRows: Int)

    /**
     * Clamps a stored widget cell safely inside the current grid dimensions. Spans shrink to the
     * grid first, then positions clamp into the remaining valid range, so drag/resize bounds are
     * never negative even when the grid shrank since the widget was placed.
     */
    fun clampGeometry(col: Int, row: Int, spanCols: Int, spanRows: Int, gridCols: Int, gridRows: Int): CellGeometry {
        val cols = gridCols.coerceAtLeast(1)
        val rows = gridRows.coerceAtLeast(1)
        val sc = spanCols.coerceIn(1, cols)
        val sr = spanRows.coerceIn(1, rows)
        return CellGeometry(
            col = col.coerceIn(0, cols - sc),
            row = row.coerceIn(0, rows - sr),
            spanCols = sc,
            spanRows = sr
        )
    }
}

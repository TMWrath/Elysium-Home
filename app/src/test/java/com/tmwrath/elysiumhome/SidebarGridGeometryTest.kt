package com.tmwrath.elysiumhome

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SidebarGridGeometryTest {

    @Test
    fun columnsEvenlyFillUsableWidth() {
        val usable = 922
        val cols = 2
        val cellWidth = SidebarGridGeometry.cellWidthPx(usable, cols)

        assertEquals(461, cellWidth)
        // Fills the width: leftover slack is smaller than one column step.
        assertTrue(cellWidth * cols <= usable)
        assertTrue(usable - cellWidth * cols < cols)
    }

    @Test
    fun cellWidthShrinksAsColumnCountGrows() {
        val usable = 922
        val twoCol = SidebarGridGeometry.cellWidthPx(usable, 2)
        val sixCol = SidebarGridGeometry.cellWidthPx(usable, 6)

        assertTrue(twoCol > sixCol)
        assertEquals(153, sixCol)
    }

    @Test
    fun rowStepIsCondensedAndIndependentOfColumnCount() {
        val usable = 922
        val condensedRow = 144
        val rowStep = SidebarGridGeometry.rowStepPx(condensedRow)

        assertEquals(144, rowStep)
        // Rectangular, not square: wide 2-column cells keep the same condensed row height.
        assertTrue(SidebarGridGeometry.cellWidthPx(usable, 2) > rowStep)
        assertTrue(SidebarGridGeometry.cellWidthPx(usable, 6) != rowStep || rowStep == condensedRow)
        assertEquals(rowStep, SidebarGridGeometry.rowStepPx(condensedRow))
    }

    @Test
    fun scrollContentHeightDerivesFromRowCountAndRowStep() {
        val rowStep = SidebarGridGeometry.rowStepPx(144)

        assertEquals(10 * 144, SidebarGridGeometry.contentHeightPx(10, rowStep))
        // More rows → taller scrollable content, so vertical scrolling stays available.
        assertTrue(
            SidebarGridGeometry.contentHeightPx(30, rowStep) >
                SidebarGridGeometry.contentHeightPx(10, rowStep)
        )
    }

    @Test
    fun clampGeometryKeepsWidgetsInsideShrunkGrid() {
        // Saved on a 6-column grid, rendered on a 3-column grid (the drag-bounds crash case).
        val clamped = SidebarGridGeometry.clampGeometry(
            col = 4, row = 3, spanCols = 6, spanRows = 2,
            gridCols = 3, gridRows = 4
        )

        assertEquals(3, clamped.spanCols)
        assertEquals(2, clamped.spanRows)
        assertEquals(0, clamped.col)
        assertEquals(2, clamped.row)
        assertTrue(clamped.col + clamped.spanCols <= 3)
        assertTrue(clamped.row + clamped.spanRows <= 4)
    }

    @Test
    fun clampGeometryLeavesValidGeometryUntouched() {
        val clamped = SidebarGridGeometry.clampGeometry(
            col = 1, row = 2, spanCols = 2, spanRows = 2,
            gridCols = 4, gridRows = 6
        )

        assertEquals(SidebarGridGeometry.CellGeometry(1, 2, 2, 2), clamped)
    }
}

package com.tmwrath.elysiumhome

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeGridHorizontalGeometryTest {
    @Test fun `eight columns fit and remain centered on narrow portrait width`() {
        val geometry = HomeGridHorizontalGeometry.calculate(
            availableWidthPx = 1080,
            columns = 8,
            desiredHorizontalPaddingPx = 60,
        )

        assertTrue(geometry.leftPx >= 0)
        assertTrue(geometry.rightPx <= 1080)
        assertTrue(kotlin.math.abs(geometry.leftPx - (1080 - geometry.rightPx)) <= 1)
        assertEquals(8, geometry.columns)
    }

    @Test fun `integer remainder is shared by both outer margins`() {
        val geometry = HomeGridHorizontalGeometry.calculate(
            availableWidthPx = 1001,
            columns = 7,
            desiredHorizontalPaddingPx = 24,
        )

        assertTrue(kotlin.math.abs(geometry.leftPx - (1001 - geometry.rightPx)) <= 1)
        assertEquals(geometry.cellWidthPx * 7, geometry.rightPx - geometry.leftPx)
    }
}

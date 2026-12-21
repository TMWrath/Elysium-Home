package com.tmwrath.elysiumhome

import org.junit.Assert.assertEquals
import org.junit.Test

class HomeWidgetGridGeometryTest {
    @Test fun `home widget cells divide the entire measured layer width`() {
        val geometry = HomeWidgetGridGeometry.calculate(
            availableWidthPx = 1080,
            desiredCellWidthPx = 117,
            minimumColumns = 4,
        )

        assertEquals(9, geometry.columns)
        assertEquals(120, geometry.cellWidthPx)
        assertEquals(1080, geometry.columns * geometry.cellWidthPx)
    }
}

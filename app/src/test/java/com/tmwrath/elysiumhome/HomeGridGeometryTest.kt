package com.tmwrath.elysiumhome

import org.junit.Assert.assertEquals
import org.junit.Test

class HomeGridGeometryTest {

    @Test
    fun verticalCenterInsetCentersShortItemAndClampsTallItem() {
        assertEquals(66, HomeGridGeometry.verticalCenterInsetPx(rowStepPx = 200, itemHeightPx = 68))
        assertEquals(0, HomeGridGeometry.verticalCenterInsetPx(rowStepPx = 60, itemHeightPx = 68))
    }

    @Test
    fun itemTopMarginCentersItemInsideRequestedRow() {
        assertEquals(
            16 + 2 * 200 + 66,
            HomeGridGeometry.itemTopMarginPx(
                gridTopPx = 16,
                row = 2,
                rowStepPx = 200,
                itemHeightPx = 68
            )
        )
    }

    @Test
    fun centeredItemRoundTripsBackToSameDropRow() {
        val gridTop = 16
        val rowStep = 200
        val itemHeight = 68
        val row = 2
        val top = HomeGridGeometry.itemTopMarginPx(gridTop, row, rowStep, itemHeight)
        val centerY = top + itemHeight / 2f

        assertEquals(row, HomeGridGeometry.rowForCenterPx(centerY, gridTop, rowStep, rows = 4))
    }

    @Test
    fun dropRowClampsToGridEdges() {
        assertEquals(0, HomeGridGeometry.rowForCenterPx(-100f, gridTopPx = 16, rowStepPx = 200, rows = 4))
        assertEquals(3, HomeGridGeometry.rowForCenterPx(9999f, gridTopPx = 16, rowStepPx = 200, rows = 4))
    }
}

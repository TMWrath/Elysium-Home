package com.tmwrath.elysiumhome

import org.junit.Assert.assertEquals
import org.junit.Test

class WidgetResponsiveSizingPolicyTest {
    @Test
    fun `hosted widget receives exact resized bounds in dp`() {
        assertEquals(
            WidgetResponsiveSizingPolicy.BoundsDp(140, 90),
            WidgetResponsiveSizingPolicy.boundsDp(widthPx = 420, heightPx = 270, density = 3f)
        )
    }

    @Test
    fun `hosted widget bounds never collapse below one dp`() {
        assertEquals(
            WidgetResponsiveSizingPolicy.BoundsDp(1, 1),
            WidgetResponsiveSizingPolicy.boundsDp(widthPx = 0, heightPx = -5, density = 2f)
        )
    }

    @Test
    fun `internal fixed content scales down uniformly to fit both axes`() {
        assertEquals(
            0.5f,
            WidgetResponsiveSizingPolicy.uniformScale(
                availableWidthPx = 200,
                availableHeightPx = 100,
                designWidthPx = 300,
                designHeightPx = 200
            ),
            0.0001f
        )
    }

    @Test
    fun `internal fixed content can expand uniformly with its bounds`() {
        assertEquals(
            2f,
            WidgetResponsiveSizingPolicy.uniformScale(
                availableWidthPx = 600,
                availableHeightPx = 500,
                designWidthPx = 300,
                designHeightPx = 200
            ),
            0.0001f
        )
    }
}

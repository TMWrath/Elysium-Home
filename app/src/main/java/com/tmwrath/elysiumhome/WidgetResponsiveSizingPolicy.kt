package com.tmwrath.elysiumhome

import kotlin.math.min
import kotlin.math.roundToInt

object WidgetResponsiveSizingPolicy {
    data class BoundsDp(val width: Int, val height: Int)
    data class FillBounds(val width: Int, val height: Int, val scale: Float)

    /** Reflow the card to its container, scaling uniformly only below its minimum usable size. */
    fun fillBounds(widthPx: Int, heightPx: Int, minWidthPx: Int, minHeightPx: Int): FillBounds {
        val width = widthPx.coerceAtLeast(1)
        val height = heightPx.coerceAtLeast(1)
        val scale = min(1f, min(width.toFloat() / minWidthPx.coerceAtLeast(1),
            height.toFloat() / minHeightPx.coerceAtLeast(1)))
        return FillBounds((width / scale).roundToInt(), (height / scale).roundToInt(), scale)
    }

    fun boundsDp(widthPx: Int, heightPx: Int, density: Float): BoundsDp {
        val safeDensity = density.coerceAtLeast(0.01f)
        return BoundsDp(
            (widthPx.coerceAtLeast(1) / safeDensity).roundToInt().coerceAtLeast(1),
            (heightPx.coerceAtLeast(1) / safeDensity).roundToInt().coerceAtLeast(1)
        )
    }

    fun uniformScale(
        availableWidthPx: Int,
        availableHeightPx: Int,
        designWidthPx: Int,
        designHeightPx: Int
    ): Float {
        if (availableWidthPx <= 0 || availableHeightPx <= 0 || designWidthPx <= 0 || designHeightPx <= 0) return 0f
        return min(
            availableWidthPx.toFloat() / designWidthPx,
            availableHeightPx.toFloat() / designHeightPx
        )
    }
}

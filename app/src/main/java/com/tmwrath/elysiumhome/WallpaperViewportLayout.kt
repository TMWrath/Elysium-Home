package com.tmwrath.elysiumhome

import kotlin.math.roundToInt

data class IntBounds(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
    val centerX: Int get() = (left + right) / 2
    val centerY: Int get() = (top + bottom) / 2
}

object WallpaperViewportLayout {
    fun currentViewport(
        surfaceWidth: Int,
        surfaceHeight: Int,
        fallbackWidth: Int,
        fallbackHeight: Int
    ): IntBounds {
        val width = surfaceWidth.takeIf { it > 0 } ?: fallbackWidth
        val height = surfaceHeight.takeIf { it > 0 } ?: fallbackHeight
        require(width > 0 && height > 0)
        return IntBounds(0, 0, width, height)
    }

    fun fit(
        sourceWidth: Int,
        sourceHeight: Int,
        viewportWidth: Int,
        viewportHeight: Int,
        systemScale: Float = 1f
    ): IntBounds = layout(
        sourceWidth = sourceWidth,
        sourceHeight = sourceHeight,
        viewportWidth = viewportWidth,
        viewportHeight = viewportHeight,
        systemScale = systemScale
    )

    fun layout(
        sourceWidth: Int,
        sourceHeight: Int,
        viewportWidth: Int,
        viewportHeight: Int,
        systemScale: Float = 1f,
        userScale: Float = 1f,
        fill: Boolean = false,
        horizontalPosition: Float = 0.5f
    ): IntBounds {
        require(sourceWidth > 0 && sourceHeight > 0)
        require(viewportWidth > 0 && viewportHeight > 0)
        require(systemScale >= 1f)
        require(userScale >= 1f)
        require(horizontalPosition in 0f..1f)

        val widthRatio = viewportWidth.toDouble() / sourceWidth
        val heightRatio = viewportHeight.toDouble() / sourceHeight
        val baseScale = if (fill) maxOf(widthRatio, heightRatio) else minOf(widthRatio, heightRatio)
        val scale = baseScale * userScale / systemScale
        val width = (sourceWidth * scale).roundToInt().coerceAtLeast(1)
        val height = (sourceHeight * scale).roundToInt().coerceAtLeast(1)
        val horizontalOverflow = (width - viewportWidth).coerceAtLeast(0)
        val left = if (horizontalOverflow > 0) {
            -(horizontalOverflow * horizontalPosition).roundToInt()
        } else {
            (viewportWidth - width) / 2
        }
        val top = (viewportHeight - height) / 2
        return IntBounds(left, top, left + width, top + height)
    }
}

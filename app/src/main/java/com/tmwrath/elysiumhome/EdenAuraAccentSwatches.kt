package com.tmwrath.elysiumhome

import kotlin.math.roundToInt

/** Geometry shared by EdenAura preview rendering and touch handling. */
object EdenAuraAccentSwatches {
    fun create(left: Int, top: Int, width: Int, density: Float): List<PreviewBounds> {
        val count = ThemeAccentPalette.colors.size
        val diameter = (28f * density).roundToInt()
        val gap = (8f * density).roundToInt()
        val required = count * diameter + (count - 1) * gap
        val actualGap = if (count > 1) ((width - count * diameter) / (count - 1)).coerceAtLeast(2) else 0
        val start = left + ((width - required).coerceAtLeast(0) / 2)
        val spacing = if (required <= width) gap else actualGap
        return List(count) { index ->
            val x = start + index * (diameter + spacing)
            PreviewBounds(x, top, x + diameter, top + diameter)
        }
    }

    fun colorAt(x: Int, y: Int, bounds: List<PreviewBounds>): Int? =
        bounds.indexOfFirst { it.contains(x, y) }.takeIf { it >= 0 }?.let(ThemeAccentPalette.colors::get)
}

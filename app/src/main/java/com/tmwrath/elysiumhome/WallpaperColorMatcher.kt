package com.tmwrath.elysiumhome

import kotlin.math.abs

/** Maps wallpaper artwork onto Elysium's existing, curated theme swatches. */
object WallpaperColorMatcher {
    const val SURFACE_NEUTRAL: Int = -15592942 // 0xFF121212
    const val SURFACE_MIDNIGHT: Int = -16051166 // 0xFF0B1422
    const val SURFACE_TEAL: Int = -16313329 // 0xFF07140F
    const val SURFACE_VIOLET: Int = -15594980 // 0xFF120A1C
    const val SURFACE_EMBER: Int = -15069682 // 0xFF1A0E0E
    const val SURFACE_UMBER: Int = -15462134 // 0xFF14110A

    const val ACCENT_SILVER: Int = -1118482 // 0xFFEEEEEE
    const val ACCENT_GOLD: Int = -1657766 // 0xFFE6B45A
    const val ACCENT_AMBER: Int = -19712 // 0xFFFFB300
    const val ACCENT_ROSE: Int = -36978 // 0xFFFF6F8E
    const val ACCENT_VIOLET: Int = -4944641 // 0xFFB48CFF
    const val ACCENT_TEAL: Int = -11544892 // 0xFF4FD6C4
    const val ACCENT_SKY: Int = -10835713 // 0xFF5AA8FF
    const val ACCENT_LIME: Int = -6561443 // 0xFF9BE15D

    data class Match(val accent: Int, val surface: Int)

    private val accents = intArrayOf(
        ACCENT_GOLD, ACCENT_AMBER, ACCENT_ROSE, ACCENT_VIOLET,
        ACCENT_TEAL, ACCENT_SKY, ACCENT_LIME
    )

    fun match(pixels: IntArray): Match {
        if (pixels.isEmpty()) return Match(ACCENT_SILVER, SURFACE_NEUTRAL)
        val scores = DoubleArray(accents.size)
        var colorfulWeight = 0.0
        pixels.forEach { color ->
            val hsv = rgbToHsv(color)
            val saturation = hsv[1]
            val value = hsv[2]
            if (saturation < 0.18 || value < 0.12 || value > 0.98) return@forEach
            val weight = saturation * (0.35 + value)
            colorfulWeight += weight
            accents.forEachIndexed { index, swatch ->
                val target = rgbToHsv(swatch)
                val hueDistance = hueDistance(hsv[0], target[0]) / 180.0
                val saturationDistance = abs(saturation - target[1])
                scores[index] += weight / (0.08 + hueDistance * hueDistance * 5.0 + saturationDistance * 0.3)
            }
        }
        if (colorfulWeight < pixels.size * 0.025) return Match(ACCENT_SILVER, SURFACE_NEUTRAL)
        val accent = accents[scores.indices.maxByOrNull { scores[it] } ?: 0]
        return Match(accent, surfaceFor(accent))
    }

    /** Bright green artwork deliberately pairs with Elysium's deep teal surface, as in Nuclear. */
    private fun surfaceFor(accent: Int): Int = when (accent) {
        ACCENT_TEAL, ACCENT_LIME -> SURFACE_TEAL
        ACCENT_SKY -> SURFACE_MIDNIGHT
        ACCENT_VIOLET -> SURFACE_VIOLET
        ACCENT_ROSE -> SURFACE_EMBER
        ACCENT_GOLD, ACCENT_AMBER -> SURFACE_UMBER
        else -> SURFACE_NEUTRAL
    }

    private fun hueDistance(a: Double, b: Double): Double {
        val direct = abs(a - b)
        return minOf(direct, 360.0 - direct)
    }

    private fun rgbToHsv(color: Int): DoubleArray {
        val r = ((color shr 16) and 0xFF) / 255.0
        val g = ((color shr 8) and 0xFF) / 255.0
        val b = (color and 0xFF) / 255.0
        val max = maxOf(r, g, b)
        val min = minOf(r, g, b)
        val delta = max - min
        val hue = when {
            delta == 0.0 -> 0.0
            max == r -> 60.0 * (((g - b) / delta) % 6.0)
            max == g -> 60.0 * (((b - r) / delta) + 2.0)
            else -> 60.0 * (((r - g) / delta) + 4.0)
        }.let { if (it < 0.0) it + 360.0 else it }
        return doubleArrayOf(hue, if (max == 0.0) 0.0 else delta / max, max)
    }
}

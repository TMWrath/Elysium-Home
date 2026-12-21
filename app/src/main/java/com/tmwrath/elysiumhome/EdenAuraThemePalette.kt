package com.tmwrath.elysiumhome

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** One source of truth for launcher Theme accents and wallpaper-preview accent choices. */
object ThemeAccentPalette {
    data class ThemePair(val accent: Int, val surface: Int)

    val pairs = listOf(
        ThemePair(0xFFEEEEEE.toInt(), 0xFF121212.toInt()), // Silver → Neutral
        ThemePair(0xFFE6B45A.toInt(), 0xFF14110A.toInt()), // Gold → Umber
        ThemePair(0xFFFFB300.toInt(), 0xFF14110A.toInt()), // Amber → Umber
        ThemePair(0xFFFF6F8E.toInt(), 0xFF1A0E0E.toInt()), // Rose → Ember
        ThemePair(0xFFB48CFF.toInt(), 0xFF120A1C.toInt()), // Violet → Deep violet
        ThemePair(0xFF4FD6C4.toInt(), 0xFF07140F.toInt()), // Teal → Deep teal
        ThemePair(0xFF5AA8FF.toInt(), 0xFF0B1422.toInt()), // Blue → Midnight blue
        ThemePair(0xFF9BE15D.toInt(), 0xFF0A1410.toInt())  // Lime → Forest
    )
    val colors = pairs.map(ThemePair::accent)
    fun surfaceFor(accent: Int): Int = pairs.firstOrNull { it.accent == accent }?.surface ?: pairs.first().surface
}

data class EdenAuraPalette(val base: Int, val c0: Int, val c1: Int, val c2: Int, val c3: Int, val accent: Int)

/** Retains EdenAura's exact luminance structure while replacing its canonical blue hue. */
object EdenAuraThemePalette {
    val selectableAccents: List<Int> get() = ThemeAccentPalette.colors

    fun fromAccent(accent: Int): EdenAuraPalette {
        if (accent == EdenAuraContract.ACCENT) return EdenAuraPalette(
            EdenAuraContract.BASE, EdenAuraContract.C0, EdenAuraContract.C1,
            EdenAuraContract.C2, EdenAuraContract.C3, EdenAuraContract.ACCENT
        )
        val accentHsv = rgbToHsv(accent)
        fun tint(canonical: Int): Int {
            val source = rgbToHsv(canonical)
            val saturation = if (accentHsv[1] < 0.08f) 0f else (source[1] * accentHsv[1]).coerceIn(0f, 1f)
            val valueScale = (accentHsv[2] / 0.956f).coerceIn(0.35f, 1.25f)
            return hsvToColor(accentHsv[0], saturation, (source[2] * valueScale).coerceIn(0f, 1f))
        }
        return EdenAuraPalette(tint(EdenAuraContract.BASE), tint(EdenAuraContract.C0), tint(EdenAuraContract.C1), tint(EdenAuraContract.C2), tint(EdenAuraContract.C3), accent)
    }

    private fun rgbToHsv(color: Int): FloatArray {
        val r = ((color ushr 16) and 0xFF) / 255f; val g = ((color ushr 8) and 0xFF) / 255f; val b = (color and 0xFF) / 255f
        val hi = max(r, max(g, b)); val lo = min(r, min(g, b)); val delta = hi - lo
        val hue = when { delta == 0f -> 0f; hi == r -> 60f * (((g - b) / delta) % 6f); hi == g -> 60f * ((b - r) / delta + 2f); else -> 60f * ((r - g) / delta + 4f) }.let { if (it < 0f) it + 360f else it }
        return floatArrayOf(hue, if (hi == 0f) 0f else delta / hi, hi)
    }

    private fun hsvToColor(hue: Float, saturation: Float, value: Float): Int {
        val c = value * saturation; val x = c * (1f - abs((hue / 60f) % 2f - 1f)); val m = value - c
        val (rp, gp, bp) = when (hue) { in 0f..<60f -> Triple(c, x, 0f); in 60f..<120f -> Triple(x, c, 0f); in 120f..<180f -> Triple(0f, c, x); in 180f..<240f -> Triple(0f, x, c); in 240f..<300f -> Triple(x, 0f, c); else -> Triple(c, 0f, x) }
        fun channel(v: Float) = ((v + m) * 255f + 0.5f).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (channel(rp) shl 16) or (channel(gp) shl 8) or channel(bp)
    }
}

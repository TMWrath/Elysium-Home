package com.tmwrath.elysiumhome

import java.util.Locale

/**
 * The deterministic visual treatment Icon Forge applies to a source icon — see
 * docs/ICON_FORGE_MASTER_PLAN.md §4.1/§4.4. Derived from the launcher's existing Global theme
 * prefs (the same `theme_accent`/`theme_surface` ints driving folders, panels, and Eden Aura)
 * rather than a second palette system.
 *
 * Deliberately free of android.graphics.Color: the color math is hand-rolled over ARGB ints so
 * [derive] and [signature] are plain JVM code the determinism/derivation unit tests can exercise
 * for real (android.jar's Color methods are stubs on the unit-test classpath).
 *
 * [signature] participates in every forge cache key (§5): any recipe change — a theme swatch tap,
 * or a future change to the derivation itself via [RECIPE_VERSION] — makes old cache entries miss
 * lazily instead of requiring an explicit wipe.
 */
data class IconForgeRecipe(
    /** Opaque plate color behind the artwork, derived from the surface tint like `surfaceColor()`. */
    val backgroundColor: Int,
    /** Subtle accent stroke around the plate edge. */
    val frameColor: Int,
    /** Rounded-rect corner radius as a fraction of the icon edge. */
    val cornerRadiusFraction: Float,
    /** Frame stroke width as a fraction of the icon edge. */
    val frameWidthFraction: Float,
    /** Inset for legacy (non-adaptive) source artwork so it floats on the plate. */
    val legacyInsetFraction: Float,
    /**
     * Bounds overscale for adaptive sources: 1.5 guarantees any device mask shape (worst case a
     * circle, inradius = bounds/2) still covers the full plate once clipped to the Elysium shape,
     * so adaptive icons render edge-to-edge instead of a device-mask outline floating inside it.
     */
    val adaptiveOverscale: Float
) {
    fun signature(): String = String.format(
        Locale.US,
        "%s:%08x:%08x:%.3f:%.3f:%.3f:%.3f",
        RECIPE_VERSION, backgroundColor, frameColor,
        cornerRadiusFraction, frameWidthFraction, legacyInsetFraction, adaptiveOverscale
    )

    companion object {
        /** Bump when the renderer's interpretation of a recipe changes, to lazily retire old cache entries. */
        const val RECIPE_VERSION = "v1"

        private const val BLACKOUT = 0xFF000000.toInt()

        /**
         * Faithful treatment from the global theme. [style] is accepted for extensibility but does
         * not yet vary the recipe — Balanced/Reimagined are later phases and currently render the
         * Faithful treatment (their cache keys say "faithful" too, so no duplicate entries).
         */
        fun derive(
            accentColor: Int,
            surfaceTint: Int,
            @Suppress("UNUSED_PARAMETER") style: IconForgeStyle = IconForgeStyle.FAITHFUL
        ): IconForgeRecipe = IconForgeRecipe(
            backgroundColor = plateColor(surfaceTint),
            frameColor = withAlpha(accentColor, 82),
            cornerRadiusFraction = 0.26f,
            frameWidthFraction = 0.035f,
            legacyInsetFraction = 0.17f,
            adaptiveOverscale = 1.5f
        )

        /**
         * Mirrors `MainActivity.surfaceColor(255, lightness)`'s look in pure math: keep the surface
         * hue, cap saturation at 0.60 so the plate stays "near-black with a hint of color," fix
         * value at a dim plate level. Blackout surface yields a just-visible near-black plate.
         */
        internal fun plateColor(surfaceTint: Int): Int {
            if (surfaceTint == BLACKOUT) return 0xFF0B0B0B.toInt()
            val hsv = rgbToHsv(surfaceTint)
            return hsvToRgb(hsv[0], minOf(hsv[1], 0.60f), 0.13f)
        }

        internal fun withAlpha(color: Int, alpha: Int): Int =
            (alpha.coerceIn(0, 255) shl 24) or (color and 0x00FFFFFF)

        /** [h 0..360, s 0..1, v 0..1] — same convention as android.graphics.Color.colorToHSV. */
        internal fun rgbToHsv(color: Int): FloatArray {
            val r = ((color shr 16) and 0xFF) / 255f
            val g = ((color shr 8) and 0xFF) / 255f
            val b = (color and 0xFF) / 255f
            val max = maxOf(r, g, b)
            val min = minOf(r, g, b)
            val delta = max - min
            val h = when {
                delta == 0f -> 0f
                max == r -> 60f * (((g - b) / delta + 6f) % 6f)
                max == g -> 60f * ((b - r) / delta + 2f)
                else -> 60f * ((r - g) / delta + 4f)
            }
            val s = if (max == 0f) 0f else delta / max
            return floatArrayOf(h, s, max)
        }

        /** Opaque ARGB from HSV — inverse of [rgbToHsv], same convention as android.graphics.Color. */
        internal fun hsvToRgb(h: Float, s: Float, v: Float): Int {
            val c = v * s
            val hh = (h % 360f) / 60f
            val x = c * (1f - kotlin.math.abs(hh % 2f - 1f))
            val (r1, g1, b1) = when {
                hh < 1f -> Triple(c, x, 0f)
                hh < 2f -> Triple(x, c, 0f)
                hh < 3f -> Triple(0f, c, x)
                hh < 4f -> Triple(0f, x, c)
                hh < 5f -> Triple(x, 0f, c)
                else -> Triple(c, 0f, x)
            }
            val m = v - c
            val r = ((r1 + m) * 255f + 0.5f).toInt().coerceIn(0, 255)
            val g = ((g1 + m) * 255f + 0.5f).toInt().coerceIn(0, 255)
            val b = ((b1 + m) * 255f + 0.5f).toInt().coerceIn(0, 255)
            return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
    }
}

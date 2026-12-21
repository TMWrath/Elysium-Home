package com.tmwrath.elysiumhome

/**
 * Pure, Android-free policy for Elysium Home's navigation bar: always genuinely transparent.
 *
 * There is no user setting — Tyler's Pixel 10 Pro Fold evidence showed Wallpaper/Black choices did
 * not stick, and the real fix for the original dark-gray complaint is suppressing Android's
 * contrast scrim. MainActivity only maps [spec] onto window APIs with SDK guards; the luminance
 * decision stays here so JVM tests cover it.
 */
object NavigationBarTransparencyPolicy {
    /** Local mirror of android.graphics.Color.TRANSPARENT so the policy stays JVM-testable. */
    const val TRANSPARENT_COLOR: Int = 0x00000000

    /**
     * Elysium's default dark surface (matches WallpaperColorMatcher.SURFACE_NEUTRAL), assumed when
     * no wallpaper/theme-derived color can be resolved — e.g. pre-API 27 without WallpaperColors.
     */
    const val FALLBACK_BACKGROUND_COLOR: Int = -15592942 // 0xFF121212

    /**
     * @param color always [TRANSPARENT_COLOR]; the window background (system wallpaper via
     *   FLAG_SHOW_WALLPAPER) shows through behind the nav area.
     * @param contrastEnforced always false — requested for Window.isNavigationBarContrastEnforced
     *   (API 29+). The enforced scrim is what turned transparency into the dark-gray bar.
     * @param lightIcons true = light (white) navigation icons; false = dark icons for light
     *   backgrounds, derived from the effective background luminance.
     */
    data class Spec(
        val color: Int,
        val contrastEnforced: Boolean,
        val lightIcons: Boolean
    )

    fun spec(backgroundColor: Int?): Spec {
        val behind = backgroundColor ?: FALLBACK_BACKGROUND_COLOR
        return Spec(TRANSPARENT_COLOR, contrastEnforced = false, lightIcons = !isLight(behind))
    }

    /** Light backgrounds need dark icons; WCAG relative luminance with a mid-range threshold. */
    fun isLight(color: Int): Boolean = relativeLuminance(color) >= 0.5

    fun relativeLuminance(color: Int): Double {
        fun channel(value: Int): Double {
            val c = value / 255.0
            return if (c <= 0.04045) c / 12.92 else Math.pow((c + 0.055) / 1.055, 2.4)
        }
        val r = channel((color shr 16) and 0xFF)
        val g = channel((color shr 8) and 0xFF)
        val b = channel(color and 0xFF)
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }
}

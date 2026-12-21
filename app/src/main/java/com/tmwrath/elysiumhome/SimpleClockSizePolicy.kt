package com.tmwrath.elysiumhome

import kotlin.math.ceil

/** The three approved Simple-mode digital clock scales exposed in Home screen settings. */
enum class SimpleClockSizePolicy(
    val key: String,
    val label: String,
    val timeSp: Float,
    val dateSp: Float,
) {
    SMALL("small", "Small", 62f, 13.5f),
    MEDIUM("medium", "Medium", 76f, 15.5f),
    LARGE("large", "Large", 96f, 18f);

    /**
     * Height in dp of the shared clock/media top carousel that safely hosts this scale's clock
     * page. Derived from the text sizes instead of a fixed box so the large clock's date line is
     * no longer clipped by the search bar beneath it.
     *
     * The text line budgets use [LINE_HEIGHT_FACTOR] × the sp size rather than the exact metrics
     * of one typeface: custom display fonts can carry ascent/descent well above the em box, and
     * [FIXED_ALLOWANCE_DP] covers the clock column's padding (6+4dp), the date's 2dp top gap,
     * the 8dp upward nudge, and the shadow blur/offset shared by both lines.
     *
     * [fontScale] (scaledDensity / density) grows the text budget for accessibility font sizes.
     * Scales below 1.0 keep the base design height because the fixed padding/nudge allowances do
     * not shrink with the text.
     */
    fun topCarouselHeightDp(fontScale: Float = 1f): Int =
        ceil((timeSp + dateSp) * LINE_HEIGHT_FACTOR * fontScale.coerceAtLeast(1f)).toInt() +
            FIXED_ALLOWANCE_DP

    /**
     * Smallest time-line size (sp) TextView auto-sizing may shrink to when the full "h:mm a"
     * string cannot fit the available width at [timeSp] — a double-digit 12-hour time with AM/PM
     * is the worst ordinary case. The time line never wraps, clips, ellipsizes, or drops AM/PM;
     * it downscales within [minTimeSp]..[timeSp] instead. The floor keeps the shrunken clock
     * readable (never below half the selected size) and is width- and font-scale-aware because
     * the auto-size measurement runs against the laid-out view and the active typeface.
     */
    val minTimeSp: Float get() = timeSp * MIN_TIME_SCALE

    companion object {
        private const val LINE_HEIGHT_FACTOR = 1.4f
        private const val FIXED_ALLOWANCE_DP = 24

        /** Lower bound of the time line's auto-size range relative to the selected [timeSp]. */
        const val MIN_TIME_SCALE = 0.5f

        /** Auto-size granularity in sp: any integer size in min..max is a valid fit. */
        const val AUTOSIZE_STEP_GRANULARITY_SP = 1

        val options: List<SimpleClockSizePolicy> = entries

        fun fromKey(key: String?): SimpleClockSizePolicy =
            entries.firstOrNull { it.key == key } ?: LARGE
    }
}

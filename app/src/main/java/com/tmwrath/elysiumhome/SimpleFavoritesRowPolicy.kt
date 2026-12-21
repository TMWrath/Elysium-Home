package com.tmwrath.elysiumhome

/**
 * Layout policy for Simple mode's label-only pinned favorites row. Kept Android-free so the
 * layout contract (compact host height, minimum content-sized slot width, and separator placement)
 * is unit-testable on the JVM; MainActivity wires these values into views.
 */
object SimpleFavoritesRowPolicy {
    /** Compact text-row host height; replaces the icon-oriented 64dp only in Simple mode. */
    const val HOST_HEIGHT_DP = 40

    /** Narrowest label slot; longer labels expand naturally and make the row scroll when needed. */
    const val MIN_SLOT_WIDTH_DP = 84

    /** A subtle separator sits between neighbors: before every item except the first. */
    fun showSeparatorBefore(index: Int, itemCount: Int): Boolean =
        index in 1 until itemCount

    /** Separators take the active launcher accent color exactly as-is, with no added opacity. */
    fun dividerColor(accentColor: Int): Int = accentColor
}

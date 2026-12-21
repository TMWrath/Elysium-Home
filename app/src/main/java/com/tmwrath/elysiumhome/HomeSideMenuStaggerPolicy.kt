package com.tmwrath.elysiumhome

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Android-independent timing and depth policy for the long-press home side menu.
 * Rows enter staggered top to bottom and exit staggered bottom to top; a graded
 * scale and inset toward the vertical edges evoke carousel depth while every row
 * stays stationary, readable, and comfortably touchable.
 */
object HomeSideMenuStaggerPolicy {
    const val ROW_DURATION_MS = 220L
    const val ENTER_STAGGER_MS = 55L
    const val EXIT_STAGGER_MS = 45L
    const val SLIDE_OFFSET_DP = 28
    private const val MIN_ROW_SCALE = 0.92f
    private const val MAX_ROW_INSET_DP = 10

    /** Top row first: delay grows with the row index. */
    fun enterDelayMs(index: Int, count: Int): Long = index.toLong() * ENTER_STAGGER_MS

    /** Bottom row first: delay shrinks with the row index. */
    fun exitDelayMs(index: Int, count: Int): Long = (count - 1 - index).toLong() * EXIT_STAGGER_MS

    fun enterTotalMs(count: Int): Long = enterDelayMs(count - 1, count) + ROW_DURATION_MS

    fun exitTotalMs(count: Int): Long = exitDelayMs(0, count) + ROW_DURATION_MS

    /** Full size at the vertical middle, easing toward [MIN_ROW_SCALE] at both edges. */
    fun rowScale(index: Int, count: Int): Float {
        val t = edgeFactor(index, count)
        return 1f - (1f - MIN_ROW_SCALE) * t
    }

    /** Inset (pull toward screen center) grows toward the edges, like a carousel arc. */
    fun rowInsetDp(index: Int, count: Int): Int =
        (MAX_ROW_INSET_DP * edgeFactor(index, count)).roundToInt()

    /** 0 in the central band (the middle row, or both middle rows for even counts), 1 at the outermost rows; symmetric. */
    private fun edgeFactor(index: Int, count: Int): Float {
        if (count <= 2) return 0f
        val middle = (count - 1) / 2f
        val distance = (abs(index - middle) - 0.5f).coerceAtLeast(0f)
        val maxDistance = middle - 0.5f
        return if (maxDistance <= 0f) 0f else (distance / maxDistance).coerceAtMost(1f)
    }
}

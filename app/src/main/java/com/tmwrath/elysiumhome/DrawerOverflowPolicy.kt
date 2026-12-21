package com.tmwrath.elysiumhome

/** Decides whether navigation aids are useful after the Normal app grid has completed layout. */
object DrawerOverflowPolicy {
    fun hasOverflow(canScrollUp: Boolean, canScrollDown: Boolean): Boolean =
        canScrollUp || canScrollDown
}

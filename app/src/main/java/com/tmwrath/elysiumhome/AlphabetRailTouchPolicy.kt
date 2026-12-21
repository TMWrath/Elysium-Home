package com.tmwrath.elysiumhome

object AlphabetRailTouchPolicy {
    // The remaining 46dp exists only for the animated letter bloom, not input capture.
    fun acceptsDown(x: Float, width: Float, density: Float, alpha: Float, hasLetters: Boolean): Boolean =
        hasLetters && alpha >= 0.5f && width > 0f &&
            x >= (width - 28f * density).coerceAtLeast(0f) && x <= width
}

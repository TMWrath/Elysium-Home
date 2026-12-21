package com.tmwrath.elysiumhome

import org.junit.Assert.assertEquals
import org.junit.Test

class LauncherContentInsetsPolicyTest {
    @Test fun `home surface stays full width while respecting vertical system insets`() {
        val padding = LauncherContentInsetsPolicy.resolve(
            isHomeSurface = true,
            baseLeft = 0,
            baseTop = 0,
            baseRight = 0,
            baseBottom = 0,
            safeLeft = 29,
            safeTop = 96,
            safeRight = 0,
            safeBottom = 120,
        )

        assertEquals(0, padding.left)
        assertEquals(96, padding.top)
        assertEquals(0, padding.right)
        assertEquals(120, padding.bottom)
    }

    @Test fun `non-home surfaces retain all safe-area insets`() {
        val padding = LauncherContentInsetsPolicy.resolve(
            isHomeSurface = false,
            baseLeft = 18,
            baseTop = 42,
            baseRight = 18,
            baseBottom = 18,
            safeLeft = 29,
            safeTop = 96,
            safeRight = 0,
            safeBottom = 120,
        )

        assertEquals(47, padding.left)
        assertEquals(138, padding.top)
        assertEquals(18, padding.right)
        assertEquals(138, padding.bottom)
    }
}

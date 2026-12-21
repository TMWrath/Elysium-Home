package com.tmwrath.elysiumhome

import org.junit.Assert.assertEquals
import org.junit.Test

class WallpaperColorMatcherTest {
    @Test fun `nuclear green resolves to lime accent and teal surface`() {
        val pixels = IntArray(400) { index ->
            if (index % 4 == 0) 0xFF16D9C1.toInt() else 0xFF72F238.toInt()
        }

        val match = WallpaperColorMatcher.match(pixels)

        assertEquals(WallpaperColorMatcher.ACCENT_LIME, match.accent)
        assertEquals(WallpaperColorMatcher.SURFACE_TEAL, match.surface)
    }

    @Test fun `mostly blue artwork resolves to sky and midnight`() {
        val match = WallpaperColorMatcher.match(IntArray(200) { 0xFF318DDE.toInt() })

        assertEquals(WallpaperColorMatcher.ACCENT_SKY, match.accent)
        assertEquals(WallpaperColorMatcher.SURFACE_MIDNIGHT, match.surface)
    }

    @Test fun `neutral artwork keeps the neutral theme`() {
        val match = WallpaperColorMatcher.match(IntArray(200) { 0xFF343434.toInt() })

        assertEquals(WallpaperColorMatcher.ACCENT_SILVER, match.accent)
        assertEquals(WallpaperColorMatcher.SURFACE_NEUTRAL, match.surface)
    }
}

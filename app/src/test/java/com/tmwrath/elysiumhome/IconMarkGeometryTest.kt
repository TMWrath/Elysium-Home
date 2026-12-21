package com.tmwrath.elysiumhome

import org.junit.Assert.*
import org.junit.Test

class IconMarkGeometryTest {
    @Test fun cropsTransparentPaddingWithoutDiscardingActualIcon() {
        val pixels = IntArray(16)
        pixels[5] = -1; pixels[6] = -1; pixels[9] = -1; pixels[10] = -1
        assertEquals(IconMarkGeometry.Bounds(1, 1, 3, 3), IconMarkGeometry.inkBounds(pixels, 4, 4))
    }
    @Test fun opaqueLegacyIconRemainsWhole() {
        assertEquals(IconMarkGeometry.Bounds(0, 0, 4, 4), IconMarkGeometry.inkBounds(IntArray(16) { -1 }, 4, 4))
    }
    @Test fun emptySourceHasNoInventedLetter() {
        assertNull(IconMarkGeometry.inkBounds(IntArray(16), 4, 4))
    }
}

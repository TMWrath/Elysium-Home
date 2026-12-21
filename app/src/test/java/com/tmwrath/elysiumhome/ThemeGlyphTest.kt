package com.tmwrath.elysiumhome

import org.junit.Assert.*
import org.junit.Test

class ThemeGlyphTest {
    @Test fun paletteUsesBothColorsAndKeepsDarkAccentsReadable() {
        val cyan = 0xff70ddff.toInt()
        val black = 0xff000000.toInt()
        val p = ThemeGlyph.palette(cyan, black)
        assertEquals(cyan, p.ink)
        assertNotEquals(p.tile, ThemeGlyph.palette(cyan, 0xff332211.toInt()).tile)
        assertNotEquals(p.tile, ThemeGlyph.palette(0xffff8080.toInt(), black).tile)
        for (a in listOf(black, cyan, -1, 0xff400012.toInt())) for (s in listOf(black, -1, a)) {
            val colors = ThemeGlyph.palette(a, s)
            assertTrue(ThemeGlyph.contrast(colors.tile, colors.ink) >= 4.5)
        }
    }
    @Test fun alphaPreservesCutoutsAndPartiallyTransparentEdges() {
        val pixels = IntArray(100)
        pixels[35] = -1; pixels[36] = 0x80000000.toInt()
        val mask = ThemeGlyph.mask(pixels,10,true)!!
        assertEquals(255, mask[35] ushr 24); assertEquals(128, mask[36] ushr 24)
        assertEquals(0, mask[34] ushr 24)
    }
    @Test fun opaqueLegacyArtUsesColorDifferenceNotSolidSquare() {
        val pixels = IntArray(100) { 0xffff0000.toInt() }
        assertNull(ThemeGlyph.mask(pixels,10,false))
        for (y in 3..6) for (x in 3..6) pixels[y*10+x] = 0xff0000ff.toInt()
        val mask = ThemeGlyph.mask(pixels,10,false)!!
        assertEquals(0,mask[0] ushr 24); assertEquals(255,mask[44] ushr 24)
        assertNull(ThemeGlyph.mask(IntArray(100),10,true))
    }
}

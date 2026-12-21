package com.tmwrath.elysiumhome

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EdenAuraThemePaletteTest {
    @Test
    fun themeSwatchesAreSharedWithWallpaperPreview() {
        assertEquals(ThemeAccentPalette.colors, EdenAuraThemePalette.selectableAccents)
    }

    @Test
    fun originalSkyAccentPreservesCanonicalEdenAuraPalette() {
        val palette = EdenAuraThemePalette.fromAccent(EdenAuraContract.ACCENT)
        assertEquals(EdenAuraContract.BASE, palette.base)
        assertEquals(EdenAuraContract.C0, palette.c0)
        assertEquals(EdenAuraContract.C1, palette.c1)
        assertEquals(EdenAuraContract.C2, palette.c2)
        assertEquals(EdenAuraContract.C3, palette.c3)
        assertEquals(EdenAuraContract.ACCENT, palette.accent)
    }

    @Test
    fun selectedThemeAccentRetintsEverySmokeColor() {
        val rose = 0xFFFF6F8E.toInt()
        val palette = EdenAuraThemePalette.fromAccent(rose)
        assertEquals(rose, palette.accent)
        assertTrue(palette.base != EdenAuraContract.BASE)
        assertTrue(palette.c0 != EdenAuraContract.C0)
        assertTrue(palette.c1 != EdenAuraContract.C1)
        assertTrue(palette.c2 != EdenAuraContract.C2)
        assertTrue(palette.c3 != EdenAuraContract.C3)
    }

    @Test
    fun eachAccentSelectsItsEquivalentSurfaceTint() {
        val expected = listOf(
            0xFF121212.toInt(), 0xFF14110A.toInt(), 0xFF14110A.toInt(), 0xFF1A0E0E.toInt(),
            0xFF120A1C.toInt(), 0xFF07140F.toInt(), 0xFF0B1422.toInt(), 0xFF0A1410.toInt()
        )
        assertEquals(expected, ThemeAccentPalette.colors.map(ThemeAccentPalette::surfaceFor))
    }

    @Test
    fun previewSwatchesMapTapToSharedThemeAccent() {
        val bounds = EdenAuraAccentSwatches.create(left = 20, top = 100, width = 320, density = 1f)
        assertEquals(ThemeAccentPalette.colors.size, bounds.size)
        assertEquals(ThemeAccentPalette.colors[3], EdenAuraAccentSwatches.colorAt(bounds[3].centerX, bounds[3].centerY, bounds))
        assertEquals(null, EdenAuraAccentSwatches.colorAt(0, 0, bounds))
    }
}

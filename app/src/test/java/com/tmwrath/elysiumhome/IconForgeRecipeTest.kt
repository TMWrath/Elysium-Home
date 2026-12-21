package com.tmwrath.elysiumhome

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IconForgeRecipeTest {

    // ── derive / signature ───────────────────────────────────────────────────

    @Test
    fun `derive is deterministic - same inputs produce equal recipes`() {
        val accent  = 0x5A78FF
        val surface = 0xFF0B1422.toInt()
        assertEquals(IconForgeRecipe.derive(accent, surface), IconForgeRecipe.derive(accent, surface))
    }

    @Test
    fun `derive is deterministic - signature string is stable across calls`() {
        val accent  = 0x5A78FF
        val surface = 0xFF0B1422.toInt()
        val sig1 = IconForgeRecipe.derive(accent, surface).signature()
        val sig2 = IconForgeRecipe.derive(accent, surface).signature()
        assertEquals(sig1, sig2)
    }

    @Test
    fun `signature changes when accentColor changes`() {
        val surface = 0xFF0B1422.toInt()
        val sig1 = IconForgeRecipe.derive(0x5A78FF, surface).signature()
        val sig2 = IconForgeRecipe.derive(0xFF3300, surface).signature()
        assertNotEquals(sig1, sig2)
    }

    @Test
    fun `signature changes when surfaceTint changes`() {
        val accent = 0x5A78FF
        val tint1  = 0xFF0B1422.toInt()   // dark blue hint
        val tint2  = 0xFF1A0E0E.toInt()   // dark red hint — clearly different hue
        assertNotEquals(
            IconForgeRecipe.derive(accent, tint1).signature(),
            IconForgeRecipe.derive(accent, tint2).signature()
        )
    }

    @Test
    fun `different IconForgeStyle values yield the same recipe - style is not yet wired`() {
        val accent  = 0x5A78FF
        val surface = 0xFF0B1422.toInt()
        val faithful   = IconForgeRecipe.derive(accent, surface, IconForgeStyle.FAITHFUL)
        val balanced   = IconForgeRecipe.derive(accent, surface, IconForgeStyle.BALANCED)
        val reimagined = IconForgeRecipe.derive(accent, surface, IconForgeStyle.REIMAGINED)
        assertEquals(faithful, balanced)
        assertEquals(faithful, reimagined)
    }

    @Test
    fun `signature starts with RECIPE_VERSION`() {
        val sig = IconForgeRecipe.derive(0x5A78FF, 0xFF0B1422.toInt()).signature()
        assertTrue("signature must start with RECIPE_VERSION", sig.startsWith(IconForgeRecipe.RECIPE_VERSION))
    }

    // ── plateColor ───────────────────────────────────────────────────────────

    @Test
    fun `plateColor maps blackout 0xFF000000 to near-black 0xFF0B0B0B`() {
        assertEquals(0xFF0B0B0B.toInt(), IconForgeRecipe.plateColor(0xFF000000.toInt()))
    }

    @Test
    fun `plateColor non-blackout tint yields opaque color distinct from the blackout plate`() {
        val plate = IconForgeRecipe.plateColor(0xFF0B1422.toInt())
        assertEquals("plate must be fully opaque", 0xFF, (plate ushr 24) and 0xFF)
        assertNotEquals("non-blackout tint must not produce the blackout plate", 0xFF0B0B0B.toInt(), plate)
    }

    // ── withAlpha ────────────────────────────────────────────────────────────

    @Test
    fun `withAlpha replaces only the alpha byte and leaves the RGB channels intact`() {
        val rgb = 0x00AABBCC
        assertEquals(0xFFAABBCC.toInt(), IconForgeRecipe.withAlpha(rgb, 0xFF))
        assertEquals(0x52AABBCC,         IconForgeRecipe.withAlpha(rgb, 0x52))
        assertEquals(0x00AABBCC,         IconForgeRecipe.withAlpha(0xFFAABBCC.toInt(), 0))
    }

    @Test
    fun `withAlpha clamps alpha values outside 0 to 255`() {
        val rgb = 0x001122
        assertEquals("alpha > 255 should clamp to 0xFF", 0xFF001122.toInt(), IconForgeRecipe.withAlpha(rgb, 300))
        assertEquals("alpha < 0 should clamp to 0x00",   0x00001122,         IconForgeRecipe.withAlpha(rgb, -5))
    }

    // ── rgbToHsv / hsvToRgb round-trip ──────────────────────────────────────

    @Test
    fun `hsvToRgb round-trips rgbToHsv within plus-or-minus 1 per channel`() {
        val testColors = listOf(
            (0xFF shl 24) or (0xFF shl 16),                                         // pure red   #FF0000
            (0xFF shl 24) or (0xFF shl 8),                                          // pure green #00FF00
            (0xFF shl 24) or 0xFF,                                                  // pure blue  #0000FF
            (0xFF shl 24) or (0x80 shl 16) or (0x80 shl 8) or 0x80,               // grey       #808080
            0xFF5AA8FF.toInt()                                                       // arbitrary  #5AA8FF
        )
        for (original in testColors) {
            val hsv          = IconForgeRecipe.rgbToHsv(original)
            val roundTripped = IconForgeRecipe.hsvToRgb(hsv[0], hsv[1], hsv[2])
            val rOrig = (original     shr 16) and 0xFF
            val gOrig = (original     shr  8) and 0xFF
            val bOrig =  original             and 0xFF
            val rNew  = (roundTripped shr 16) and 0xFF
            val gNew  = (roundTripped shr  8) and 0xFF
            val bNew  =  roundTripped         and 0xFF
            val tag   = "color=0x${Integer.toHexString(original).uppercase()}"
            assertTrue("$tag R channel off by more than 1", kotlin.math.abs(rOrig - rNew) <= 1)
            assertTrue("$tag G channel off by more than 1", kotlin.math.abs(gOrig - gNew) <= 1)
            assertTrue("$tag B channel off by more than 1", kotlin.math.abs(bOrig - bNew) <= 1)
        }
    }
}

package com.tmwrath.elysiumhome

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The two product rules of the dynamic Elysium fallback that are decidable without a device: which
 * letter gets drawn, and which accent the paint layer is tinted with. Composition itself
 * ([ElysiumFallbackIconRenderer]) needs a real Canvas and is out of scope for JVM tests.
 */
class ElysiumFallbackIconTest {

    // ---- layer 3: exactly one white uppercase letter ----

    @Test
    fun `letter is the uppercased first letter of the display name`() {
        assertEquals("S", ElysiumFallbackMark.letterFor("Signal", "org.thoughtcrime.securesms"))
        assertEquals("G", ElysiumFallbackMark.letterFor("gmail", "com.google.android.gm"))
    }

    @Test
    fun `letter is never two initials`() {
        assertEquals("G", ElysiumFallbackMark.letterFor("Google Play Store", "com.android.vending"))
        assertEquals(1, ElysiumFallbackMark.letterFor("Amazon Shopping", "com.amazon.mShop").length)
    }

    @Test
    fun `leading whitespace and punctuation are skipped`() {
        assertEquals("D", ElysiumFallbackMark.letterFor("  ~Discord!", "com.discord"))
        assertEquals("V", ElysiumFallbackMark.letterFor("*VLC", "org.videolan.vlc"))
    }

    @Test
    fun `a leading digit is kept as the mark`() {
        assertEquals("1", ElysiumFallbackMark.letterFor("1Password", "com.onepassword.android"))
    }

    @Test
    fun `a symbol-only display name falls back to the package name`() {
        assertEquals("F", ElysiumFallbackMark.letterFor("!!! ???", "com.foo.bar"))
    }

    @Test
    fun `the package fallback skips generic namespace segments`() {
        // Otherwise every symbol-named com dot app would share the letter "C".
        assertEquals("T", ElysiumFallbackMark.letterFor("~", "org.thoughtcrime.securesms"))
        assertEquals("S", ElysiumFallbackMark.letterFor("~", "io.stellar.wallet"))
    }

    @Test
    fun `a blank display name falls back to the package name`() {
        assertEquals("W", ElysiumFallbackMark.letterFor("   ", "widget.example.app"))
    }

    @Test
    fun `an empty display name and package still yield exactly one letter`() {
        assertEquals(1, ElysiumFallbackMark.letterFor("", "").length)
    }

    @Test
    fun `uppercasing never expands to two letters`() {
        // German sharp s uppercases to "SS"; the mark layer is specified as a single letter.
        assertEquals("S", ElysiumFallbackMark.letterFor("ßeta", "com.beta.app"))
    }

    @Test
    fun `the mark does not follow the device locale`() {
        val previous = java.util.Locale.getDefault()
        try {
            // In Turkish, "i".uppercase() is "İ" — the mark rides in the cache key, so it must not
            // change per locale.
            java.util.Locale.setDefault(java.util.Locale("tr", "TR"))
            assertEquals("I", ElysiumFallbackMark.letterFor("instagram", "com.instagram.android"))
        } finally {
            java.util.Locale.setDefault(previous)
        }
    }

    @Test
    fun `non-latin display names keep their own first character`() {
        assertEquals("微", ElysiumFallbackMark.letterFor("微信", "com.tencent.mm"))
    }

    // ---- layer 2: accent extracted from the app's own icon ----

    private fun solid(argb: Int, count: Int = 256) = IntArray(count) { argb }

    private fun hueOf(argb: Int): Float {
        val r = (argb shr 16 and 0xFF) / 255f
        val g = (argb shr 8 and 0xFF) / 255f
        val b = (argb and 0xFF) / 255f
        val maxC = maxOf(r, g, b)
        val minC = minOf(r, g, b)
        val delta = maxC - minC
        if (delta == 0f) return 0f
        val hue = when (maxC) {
            r -> 60f * (((g - b) / delta) % 6f)
            g -> 60f * (((b - r) / delta) + 2f)
            else -> 60f * (((r - g) / delta) + 4f)
        }
        return if (hue < 0f) hue + 360f else hue
    }

    private fun assertHueNear(expected: Float, argb: Int, tolerance: Float = 12f) {
        val actual = hueOf(argb)
        val delta = kotlin.math.min(kotlin.math.abs(actual - expected), 360f - kotlin.math.abs(actual - expected))
        assertTrue("expected hue ~$expected but was $actual (from ${"%08x".format(argb)})", delta <= tolerance)
    }

    @Test
    fun `a solid red icon extracts a red accent`() {
        val accent = ElysiumFallbackPalette.extractAccent(solid(0xFFD93025.toInt()))!!
        assertHueNear(hueOf(0xFFD93025.toInt()), accent)
    }

    @Test
    fun `a solid blue icon extracts a blue accent`() {
        val accent = ElysiumFallbackPalette.extractAccent(solid(0xFF1A73E8.toInt()))!!
        assertHueNear(hueOf(0xFF1A73E8.toInt()), accent)
    }

    @Test
    fun `the accent is opaque and lands in the restrained legibility window`() {
        // A near-black brand color would be invisible on the matte tile; it must be lifted.
        val accent = ElysiumFallbackPalette.extractAccent(solid(0xFF20120E.toInt()))!!
        assertEquals(0xFF, accent ushr 24 and 0xFF)
        val r = accent shr 16 and 0xFF
        val g = accent shr 8 and 0xFF
        val b = accent and 0xFF
        val maxC = maxOf(r, g, b)
        val minC = minOf(r, g, b)
        assertTrue("accent too dark: ${"%08x".format(accent)}", maxC >= 0.62f * 255f - 2)
        assertTrue("accent too washed out: ${"%08x".format(accent)}", (maxC - minC) >= 0.5f * maxC)
    }

    @Test
    fun `a small vibrant mark beats a large desaturated wash`() {
        // 90% pale gray, 10% saturated orange — a human reads this icon as "the orange one".
        val pixels = IntArray(1000) { index ->
            if (index < 100) 0xFFFF9900.toInt() else 0xFFC8C8CA.toInt()
        }
        val accent = ElysiumFallbackPalette.extractAccent(pixels)!!
        assertHueNear(hueOf(0xFFFF9900.toInt()), accent)
    }

    @Test
    fun `transparent padding does not vote`() {
        // Fully transparent green padding around an opaque red mark must not pull the accent green.
        val pixels = IntArray(1000) { index ->
            if (index < 100) 0xFFD93025.toInt() else 0x0000FF00
        }
        val accent = ElysiumFallbackPalette.extractAccent(pixels)!!
        assertHueNear(hueOf(0xFFD93025.toInt()), accent)
    }

    @Test
    fun `hues straddling the 0-360 wrap still read as red, never cyan`() {
        // Half at 358 degrees, half at 2 degrees: averaging hue linearly would land on 180 (cyan).
        val low = ElysiumFallbackPalette.hsvToRgb(358f, 0.8f, 0.9f)
        val high = ElysiumFallbackPalette.hsvToRgb(2f, 0.8f, 0.9f)
        val pixels = IntArray(200) { index -> if (index % 2 == 0) low else high }
        val accent = ElysiumFallbackPalette.extractAccent(pixels)!!
        assertHueNear(0f, accent)
    }

    @Test
    fun `extraction is order independent for the same pixels`() {
        val pixels = IntArray(600) { index ->
            when (index % 3) {
                0 -> 0xFF1A73E8.toInt()
                1 -> 0xFFD93025.toInt()
                else -> 0xFFFFFFFF.toInt()
            }
        }
        val forward = ElysiumFallbackPalette.extractAccent(pixels)
        val reversed = ElysiumFallbackPalette.extractAccent(pixels.reversedArray())
        assertEquals(forward, reversed)
    }

    // ---- unusable extraction -> deterministic package fallback ----

    @Test
    fun `a fully transparent icon yields no accent`() {
        assertNull(ElysiumFallbackPalette.extractAccent(IntArray(256)))
    }

    @Test
    fun `a monochrome icon yields no accent`() {
        assertNull(ElysiumFallbackPalette.extractAccent(solid(0xFFFFFFFF.toInt())))
        assertNull(ElysiumFallbackPalette.extractAccent(solid(0xFF9A9A9A.toInt())))
        assertNull(ElysiumFallbackPalette.extractAccent(solid(0xFF000000.toInt())))
    }

    @Test
    fun `an empty pixel array yields no accent`() {
        assertNull(ElysiumFallbackPalette.extractAccent(IntArray(0)))
    }

    @Test
    fun `accentFor uses the package fallback when extraction fails`() {
        val pkg = "com.example.neutral"
        assertEquals(
            ElysiumFallbackPalette.deterministicAccent(pkg),
            ElysiumFallbackPalette.accentFor(solid(0xFFFFFFFF.toInt()), pkg)
        )
    }

    @Test
    fun `accentFor uses the package fallback when there are no pixels at all`() {
        val pkg = "com.example.noicon"
        assertEquals(
            ElysiumFallbackPalette.deterministicAccent(pkg),
            ElysiumFallbackPalette.accentFor(null, pkg)
        )
    }

    @Test
    fun `accentFor prefers the extracted color when the icon has one`() {
        val pkg = "com.example.colorful"
        val accent = ElysiumFallbackPalette.accentFor(solid(0xFFD93025.toInt()), pkg)
        assertNotEquals(ElysiumFallbackPalette.deterministicAccent(pkg), accent)
        assertHueNear(hueOf(0xFFD93025.toInt()), accent)
    }

    @Test
    fun `the package fallback is stable across calls`() {
        val first = ElysiumFallbackPalette.deterministicAccent("com.example.app")
        repeat(5) { assertEquals(first, ElysiumFallbackPalette.deterministicAccent("com.example.app")) }
    }

    @Test
    fun `the package fallback is pinned to exact values so cached icons never shift`() {
        // Golden values: changing the hash or the palette silently re-colors every neutral app's
        // already-cached icon, so it must be a deliberate edit (and an ElysiumFallbackIconSpec
        // VERSION bump), never an accident.
        assertEquals(0xFF6E9C4B.toInt(), ElysiumFallbackPalette.deterministicAccent("com.example.app"))
        assertEquals(0xFFB2453C.toInt(), ElysiumFallbackPalette.deterministicAccent("com.google.android.gm"))
        assertEquals(0xFFB79A3E.toInt(), ElysiumFallbackPalette.deterministicAccent("com.tmwrath.elysiumhome"))
    }

    @Test
    fun `the package fallback always comes from the restrained palette and is opaque`() {
        val palette = ElysiumFallbackPalette.fallbackAccents().toSet()
        repeat(200) { index ->
            val accent = ElysiumFallbackPalette.deterministicAccent("com.example.app$index")
            assertTrue("off-palette accent ${"%08x".format(accent)}", palette.contains(accent))
            assertEquals(0xFF, accent ushr 24 and 0xFF)
        }
    }

    @Test
    fun `different packages spread across the palette`() {
        val used = (0 until 200).map { ElysiumFallbackPalette.deterministicAccent("com.example.app$it") }.toSet()
        assertTrue("fallback collapsed onto ${used.size} colors", used.size >= 8)
    }

    @Test
    fun `an empty package name still yields a usable accent`() {
        assertEquals(0xFF, ElysiumFallbackPalette.deterministicAccent("") ushr 24 and 0xFF)
    }

    // ---- cache-key identity ----

    @Test
    fun `the fallback treatment is distinct from the forge treatment`() {
        assertNotEquals("faithful", ElysiumFallbackIconSpec.TREATMENT)
    }

    @Test
    fun `a renamed app gets a different cache key`() {
        val before = ElysiumFallbackIconSpec.signature(ElysiumFallbackMark.letterFor("Signal", "org.example"))
        val after = ElysiumFallbackIconSpec.signature(ElysiumFallbackMark.letterFor("Telegram", "org.example"))
        assertNotEquals(before, after)
    }

    @Test
    fun `the signature carries the version so a style change invalidates old bitmaps`() {
        assertTrue(ElysiumFallbackIconSpec.signature("S").contains(ElysiumFallbackIconSpec.VERSION))
    }
}

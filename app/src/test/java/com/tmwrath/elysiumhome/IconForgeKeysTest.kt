package com.tmwrath.elysiumhome

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IconForgeKeysTest {

    private val baseComponentKey = "com.example.app/com.example.app.MainActivity"
    private val baseSourceHash   = "abcdef01"
    private val baseTreatment    = "faithful"
    private val baseRecipeSig    = "v1:aabbccdd:00000052:0.260:0.035:0.170:1.500"
    private val baseSizePx       = 128

    private fun baseline(): String = IconForgeKeys.cacheKey(
        baseComponentKey, baseSourceHash, baseTreatment, baseRecipeSig, baseSizePx
    )

    // ── cacheKey uniqueness ──────────────────────────────────────────────────

    @Test
    fun `cacheKey is equal when all inputs are identical`() {
        assertEquals(baseline(), baseline())
    }

    @Test
    fun `cacheKey changes when componentKey changes`() {
        val other = IconForgeKeys.cacheKey(
            "com.other.app/com.other.app.Main", baseSourceHash, baseTreatment, baseRecipeSig, baseSizePx
        )
        assertNotEquals(baseline(), other)
    }

    @Test
    fun `cacheKey changes when sourceHash changes`() {
        val other = IconForgeKeys.cacheKey(
            baseComponentKey, "deadbeef", baseTreatment, baseRecipeSig, baseSizePx
        )
        assertNotEquals(baseline(), other)
    }

    @Test
    fun `cacheKey changes when treatment changes`() {
        val other = IconForgeKeys.cacheKey(
            baseComponentKey, baseSourceHash, "reimagined", baseRecipeSig, baseSizePx
        )
        assertNotEquals(baseline(), other)
    }

    @Test
    fun `cacheKey changes when recipeSignature changes`() {
        val other = IconForgeKeys.cacheKey(
            baseComponentKey, baseSourceHash, baseTreatment,
            "v1:deadbeef:00000052:0.260:0.035:0.170:1.500", baseSizePx
        )
        assertNotEquals(baseline(), other)
    }

    @Test
    fun `cacheKey changes when sizePx changes`() {
        val other = IconForgeKeys.cacheKey(
            baseComponentKey, baseSourceHash, baseTreatment, baseRecipeSig, 256
        )
        assertNotEquals(baseline(), other)
    }

    // ── packageOf ────────────────────────────────────────────────────────────

    @Test
    fun `packageOf extracts the package name from a real cacheKey`() {
        val key = IconForgeKeys.cacheKey(
            "com.example.app/com.example.app.MainActivity", "abcd", "faithful", "v1:sig", 128
        )
        assertEquals("com.example.app", IconForgeKeys.packageOf(key))
    }

    // ── diskFileName ─────────────────────────────────────────────────────────

    @Test
    fun `diskFileName starts with packageDiskPrefix-dash and ends with dot-png`() {
        val key            = baseline()
        val fileName       = IconForgeKeys.diskFileName(key)
        val expectedPrefix = IconForgeKeys.packageDiskPrefix(IconForgeKeys.packageOf(key)) + "-"
        assertTrue("diskFileName should start with <packageDiskPrefix>-", fileName.startsWith(expectedPrefix))
        assertTrue("diskFileName should end with .png", fileName.endsWith(".png"))
    }

    // ── packageDiskPrefix ────────────────────────────────────────────────────

    @Test
    fun `packageDiskPrefix is exactly 16 characters`() {
        assertEquals(16, IconForgeKeys.packageDiskPrefix("com.example.app").length)
    }

    @Test
    fun `packageDiskPrefix is injective - com_a_b and com_a_dot_b differ`() {
        val prefixDot        = IconForgeKeys.packageDiskPrefix("com.a.b")
        val prefixUnderscore = IconForgeKeys.packageDiskPrefix("com.a_b")
        assertNotEquals(prefixDot, prefixUnderscore)
    }

    // ── sha1Hex ──────────────────────────────────────────────────────────────

    @Test
    fun `sha1Hex of abc matches the standard SHA-1 digest`() {
        assertEquals("a9993e364706816aba3e25717850c26c9cd0d89d", IconForgeKeys.sha1Hex("abc"))
    }
}

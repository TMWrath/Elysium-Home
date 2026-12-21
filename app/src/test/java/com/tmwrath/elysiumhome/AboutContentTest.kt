package com.tmwrath.elysiumhome

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AboutContentTest {
    @Test
    fun `about copy describes the current wallpaper-first launcher`() {
        val copy = AboutContent.productDescription("1.0")

        assertTrue(copy.contains("wallpaper-first", ignoreCase = true))
        assertTrue(copy.contains("Sideblade"))
        assertTrue(copy.contains("Widget Sidebar"))
        assertTrue(copy.contains("Version 1.0"))
    }

    @Test
    fun `about copy contains no retired product or competitor names`() {
        val visibleCopy = AboutContent.visibleCopy("1.0").joinToString(" ")

        assertFalse(visibleCopy.contains("Nova", ignoreCase = true))
        assertFalse(visibleCopy.contains("Eden Aura", ignoreCase = true))
        assertFalse(visibleCopy.contains("EdenAura", ignoreCase = true))
    }

    @Test
    fun `credits accurately describe current platform use`() {
        val credits = AboutContent.platformCreditSummary

        assertTrue(credits.contains("launcher/home"))
        assertTrue(credits.contains("widgets"))
        assertFalse(credits.contains("live wallpaper", ignoreCase = true))
    }
}

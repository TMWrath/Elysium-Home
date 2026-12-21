package com.tmwrath.elysiumhome

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Contract tests for the built-in folder-icon glyph keys. The fourth built-in icon is user-facing
 * "Folder" but its persisted key stays "dots" so existing stored folder styles, presets, and the
 * legacy Theme migration keep resolving without invalidating users. These lock that compatibility in.
 */
class FolderIconKeyTest {

    @Test
    fun `dots remains a recognized icon key`() {
        assertTrue("\"dots\" must stay in ICON_KEYS for persistence compatibility",
            "dots" in FolderStyleConfig.ICON_KEYS)
    }

    @Test
    fun `the four built-in keys are stable and ordered`() {
        assertEquals(listOf("square", "rounded", "circle", "dots"), FolderStyleConfig.ICON_KEYS)
    }

    @Test
    fun `coerceIconKey preserves a stored dots key`() {
        assertEquals("dots", FolderStyleConfig.coerceIconKey("dots"))
    }

    @Test
    fun `coerceIconKey preserves every known key`() {
        FolderStyleConfig.ICON_KEYS.forEach { key ->
            assertEquals(key, FolderStyleConfig.coerceIconKey(key))
        }
    }

    @Test
    fun `coerceIconKey falls back to square for unknown or null keys`() {
        assertEquals("square", FolderStyleConfig.coerceIconKey("grid"))
        assertEquals("square", FolderStyleConfig.coerceIconKey(null))
        assertEquals("square", FolderStyleConfig.coerceIconKey(""))
    }

    @Test
    fun `the Folder icon shares the rounded silhouette with rounded`() {
        assertEquals(
            FolderStyleConfig.silhouetteForIconKey("rounded"),
            FolderStyleConfig.silhouetteForIconKey("dots")
        )
        assertEquals(FolderSilhouette.ROUNDED, FolderStyleConfig.silhouetteForIconKey("dots"))
    }
}

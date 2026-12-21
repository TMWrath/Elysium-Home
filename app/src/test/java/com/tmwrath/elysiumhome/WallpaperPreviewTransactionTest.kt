package com.tmwrath.elysiumhome

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WallpaperPreviewTransactionTest {
    @Test
    fun previewKeysAreIsolatedFromCommittedWallpaperKeys() {
        assertEquals(
            "wallpaper_preview_value_wallpaper_uri",
            WallpaperPreviewTransaction.previewKey("wallpaper_uri")
        )
        assertEquals(
            "wallpaper_preview_removed_wallpaper_special_locked_uri",
            WallpaperPreviewTransaction.removedKey("wallpaper_special_locked_uri")
        )
    }

    @Test
    fun transactionIncludesWallpaperAndColorMatchedThemeState() {
        assertTrue(WallpaperPreviewTransaction.keys.contains("wallpaper_uri"))
        assertTrue(WallpaperPreviewTransaction.keys.contains("wallpaper_tile_landscape_rows"))
        assertTrue(WallpaperPreviewTransaction.keys.contains("wallpaper_special_apply_pending"))
        assertTrue(WallpaperPreviewTransaction.keys.contains("theme_accent"))
        assertTrue(WallpaperPreviewTransaction.keys.contains("theme_surface"))
    }

    @Test
    fun discardClearsActiveFlagPreviewValuesAndTombstones() {
        val prefs = FakeSharedPreferences()
        prefs.edit().putString("wallpaper_uri", "content://kept").commit()
        WallpaperPreviewTransaction.begin(prefs)
        WallpaperPreviewPreferences(prefs).edit()
            .putString("wallpaper_fill", "fit")
            .remove("wallpaper_uri")
            .commit()

        WallpaperPreviewTransaction.discard(prefs)

        assertFalse(prefs.getBoolean(WallpaperPreviewTransaction.ACTIVE_KEY, false))
        WallpaperPreviewTransaction.keys.forEach { key ->
            assertFalse(prefs.contains(WallpaperPreviewTransaction.previewKey(key)))
            assertFalse(prefs.contains(WallpaperPreviewTransaction.removedKey(key)))
        }
        assertEquals("content://kept", prefs.getString("wallpaper_uri", null))
    }

    @Test
    fun newFolderStyleDefaultsAppGridPreviewOff() {
        assertFalse(FolderStyleConfig.DEFAULT.showAppPreviewGrid)
        assertFalse(FolderStyleConfig.fromJson(org.json.JSONObject()).showAppPreviewGrid)
    }
}

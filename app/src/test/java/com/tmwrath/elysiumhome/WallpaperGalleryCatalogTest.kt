package com.tmwrath.elysiumhome

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WallpaperGalleryCatalogTest {
    @Test
    fun `catalog exposes standard animated and tile artwork in separate collections`() {
        assertTrue(WallpaperGalleryCatalog.presets.isNotEmpty())
        assertTrue(WallpaperGalleryCatalog.animated.isNotEmpty())
        assertTrue(WallpaperGalleryCatalog.tiles.isNotEmpty())
        assertTrue(WallpaperGalleryCatalog.presets.all { !it.tileOptimized })
        assertTrue(WallpaperGalleryCatalog.tiles.all { it.tileOptimized })
    }

    @Test
    fun `catalog includes Tyler selected Modern Art presets first`() {
        assertEquals(
            listOf(
                "wallpaper_wrath_modern_art",
                "wallpaper_wrath_modern_art_2_darker",
                "wallpaper_wrath_modern_art_6_comic"
            ),
            WallpaperGalleryCatalog.presets.take(3).map { it.drawableName }
        )
    }

    @Test
    fun `catalog includes Tyler selected collection artwork in requested order`() {
        assertEquals(
            listOf(
                "wallpaper_wrath_cream_and_honey",
                "wallpaper_wrath_deep",
                "wallpaper_wrath_pretty_love",
                "wallpaper_wrath_scarlet_in_gray",
                "wallpaper_wrath_dunes",
                "wallpaper_wrath_pain",
                "wallpaper_wrath_nuclear",
                "wallpaper_wrath_stock",
                "wallpaper_wrath_psyart_v",
                "wallpaper_wrath_mystics",
                "wallpaper_wrath_liquid",
                "wallpaper_wrath_diffraction",
                "wallpaper_wrath_neon_stream",
                "wallpaper_wrath_palm",
                "wallpaper_wrath_forever_2",
                "wallpaper_wrath_aurora_stormy",
                "wallpaper_wrath_blood",
                "wallpaper_wrath_chalk_2",
                "wallpaper_wrath_delicate",
                "wallpaper_wrath_mossy",
                "wallpaper_wrath_spectrum_scales",
                "wallpaper_wrath_sunset",
                "wallpaper_wrath_wooden_hex",
                "wallpaper_wrath_broken_material_2",
                "wallpaper_wrath_smoke_2",
                "wallpaper_wrath_thermal"
            ),
            WallpaperGalleryCatalog.presets.drop(3).map { it.drawableName }
        )
    }

    @Test
    fun `E 373 lives only in animated wallpapers and pairs On home artwork with Off lock artwork`() {
        assertFalse(WallpaperGalleryCatalog.presets.any { it.drawableName == "wallpaper_wrath_e373_on" })
        assertEquals("wallpaper_wrath_e373_on", WallpaperGalleryCatalog.animated.first().drawableName)
        val selection = WallpaperGalleryCatalog.selectionFor(WallpaperGalleryCatalog.animated.first())

        assertTrue(selection.uri.endsWith("/wallpaper_wrath_e373_on"))
        assertTrue(selection.lockedUri?.endsWith("/wallpaper_wrath_e373_off") == true)
        assertFalse(selection.tileEnabled)
    }

    @Test
    fun `animated wallpapers provide a user facing description`() {
        val e373 = WallpaperGalleryCatalog.animated.first()

        assertEquals(
            "The light turns on when you unlock your device and switches off when you lock it. E.373 is always watching.",
            e373.description
        )
        assertTrue(WallpaperGalleryCatalog.animated.all { !it.description.isNullOrBlank() })
    }

    @Test
    fun `EdenAura is a selectable animated renderer using the canonical fallback palette`() {
        val edenAura = WallpaperGalleryCatalog.animated.single { it.title == "EdenAura" }

        assertEquals("eden_aura", edenAura.animatedRenderer)
        assertEquals("wallpaper_eden_aura_preview", edenAura.drawableName)
        assertEquals(
            "Slow, atmospheric smoke generated live with EdenAura's original deep-blue palette.",
            edenAura.description
        )
    }

    @Test
    fun `Beast patterns are first-class tile presets`() {
        assertEquals(
            listOf("wallpaper_tile_beast_pattern", "wallpaper_tile_beast_outline_pattern"),
            WallpaperGalleryCatalog.tiles.take(2).map { it.drawableName }
        )
        assertTrue(WallpaperGalleryCatalog.tiles.take(2).all { it.tileOptimized })
        assertTrue(WallpaperGalleryCatalog.tiles.take(2).all {
            WallpaperGalleryCatalog.selectionFor(it).tileEnabled
        })
    }

    @Test
    fun `selecting a tile preset enables tile rendering`() {
        val selection = WallpaperGalleryCatalog.selectionFor(WallpaperGalleryCatalog.tiles.first())

        assertTrue(selection.tileEnabled)
        assertTrue(selection.uri.startsWith("android.resource://"))
    }

    @Test
    fun `selecting a standard preset disables tile rendering`() {
        val selection = WallpaperGalleryCatalog.selectionFor(WallpaperGalleryCatalog.presets.first())

        assertFalse(selection.tileEnabled)
    }
}

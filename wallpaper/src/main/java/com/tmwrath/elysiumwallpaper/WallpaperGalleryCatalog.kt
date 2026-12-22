package com.tmwrath.tmw

data class BuiltInWallpaper(
    val title: String,
    val drawableName: String,
    val tileOptimized: Boolean,
    val lockedDrawableName: String? = null,
    val description: String? = null,
    val animatedRenderer: String? = null,
    val madeWithAi: Boolean = false
)

data class BuiltInWallpaperSelection(
    val uri: String,
    val tileEnabled: Boolean,
    val lockedUri: String? = null
)

object WallpaperGalleryCatalog {
    private const val RESOURCE_PREFIX = "android.resource://com.tmwrath.tmw/drawable/"

    val presets = listOf(
        BuiltInWallpaper("Modern Art", "wallpaper_wrath_modern_art", false),
        BuiltInWallpaper("Modern Art — Darker", "wallpaper_wrath_modern_art_2_darker", false),
        BuiltInWallpaper("Modern Art — Comic", "wallpaper_wrath_modern_art_6_comic", false),
        BuiltInWallpaper("Cream and Honey", "wallpaper_wrath_cream_and_honey", false),
        BuiltInWallpaper("Deep", "wallpaper_wrath_deep", false),
        BuiltInWallpaper("Pretty Love", "wallpaper_wrath_pretty_love", false),
        BuiltInWallpaper("Scarlet in Gray", "wallpaper_wrath_scarlet_in_gray", false),
        BuiltInWallpaper("Dunes", "wallpaper_wrath_dunes", false),
        BuiltInWallpaper("Pain", "wallpaper_wrath_pain", false),
        BuiltInWallpaper("Nuclear", "wallpaper_wrath_nuclear", false),
        BuiltInWallpaper("Stock", "wallpaper_wrath_stock", false),
        BuiltInWallpaper("Psyart V", "wallpaper_wrath_psyart_v", false),
        BuiltInWallpaper("Mystics", "wallpaper_wrath_mystics", false),
        BuiltInWallpaper("Liquid", "wallpaper_wrath_liquid", false),
        BuiltInWallpaper("Diffraction", "wallpaper_wrath_diffraction", false),
        BuiltInWallpaper("Neon Stream", "wallpaper_wrath_neon_stream", false),
        BuiltInWallpaper("Palm", "wallpaper_wrath_palm", false),
        BuiltInWallpaper("Forever 2", "wallpaper_wrath_forever_2", false),
        BuiltInWallpaper("Aurora Stormy", "wallpaper_wrath_aurora_stormy", false),
        BuiltInWallpaper("Blood", "wallpaper_wrath_blood", false),
        BuiltInWallpaper("Chalk 2", "wallpaper_wrath_chalk_2", false),
        BuiltInWallpaper("Delicate", "wallpaper_wrath_delicate", false),
        BuiltInWallpaper("Mossy", "wallpaper_wrath_mossy", false),
        BuiltInWallpaper("Spectrum Scales", "wallpaper_wrath_spectrum_scales", false),
        BuiltInWallpaper("Sunset", "wallpaper_wrath_sunset", false),
        BuiltInWallpaper("Wooden Hex", "wallpaper_wrath_wooden_hex", false),
        BuiltInWallpaper("Broken Material 2", "wallpaper_wrath_broken_material_2", false),
        BuiltInWallpaper("Smoke 2", "wallpaper_wrath_smoke_2", false),
        BuiltInWallpaper("Thermal", "wallpaper_wrath_thermal", false)
    )

    val animated = listOf(
        BuiltInWallpaper("Beast · Lava", "beast_lava_preview", false,
            description = "Watch closely. A rising or sinking glob may briefly take the shape of the Beast.",
            animatedRenderer = BeastLava.ID, madeWithAi = true),
        BuiltInWallpaper(
            "E.373 — Home On · Lock Off",
            "wallpaper_wrath_e373_on",
            false,
            lockedDrawableName = "wallpaper_wrath_e373_off",
            description = "The light turns on when you unlock your device and switches off when you lock it. E.373 is always watching."
        ),
        BuiltInWallpaper(
            title = "EdenAura",
            drawableName = "wallpaper_eden_aura_preview",
            tileOptimized = false,
            description = "Slow, atmospheric smoke generated live with EdenAura's original deep-blue palette.",
            animatedRenderer = "eden_aura",
            madeWithAi = true
        )
    )

    val tiles = listOf(
        BuiltInWallpaper("The Beast Pattern", "wallpaper_tile_beast_pattern", true),
        BuiltInWallpaper("The Beast Outline", "wallpaper_tile_beast_outline_pattern", true)
    )

    fun selectionFor(wallpaper: BuiltInWallpaper) = BuiltInWallpaperSelection(
        uri = RESOURCE_PREFIX + wallpaper.drawableName,
        tileEnabled = wallpaper.tileOptimized,
        lockedUri = wallpaper.lockedDrawableName?.let { RESOURCE_PREFIX + it }
    )
}

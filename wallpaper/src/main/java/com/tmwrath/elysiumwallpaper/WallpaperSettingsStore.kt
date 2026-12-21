package com.tmwrath.tmw

import android.content.Context
import android.content.SharedPreferences

/** Wallpaper-owned state. Browsing a design never mutates the running engine. */
class WallpaperSettingsStore(private val context: Context) {
    val active: SharedPreferences = context.getSharedPreferences("wallpaper_active", Context.MODE_PRIVATE)
    val designs = WallpaperGalleryCatalog.animated + WallpaperGalleryCatalog.tiles + WallpaperGalleryCatalog.presets
    fun saved(id: String): SharedPreferences = context.getSharedPreferences("design_$id", Context.MODE_PRIVATE)
    fun values(item: BuiltInWallpaper): Map<String, Any> = defaults(item) + saved(item.drawableName).all.filterValues { it != null }.mapValues { it.value!! }
    fun defaults(item: BuiltInWallpaper): Map<String, Any> = buildMap {
        put("design_id", item.drawableName)
        put("wallpaper_uri", "android.resource://${context.packageName}/drawable/${item.drawableName}")
        item.lockedDrawableName?.let { put("wallpaper_special_locked_uri", "android.resource://${context.packageName}/drawable/$it") }
        put("wallpaper_source_kind", if (item.animatedRenderer != null) "built_in_animated:${item.animatedRenderer}" else "built_in:${item.drawableName}")
        put("wallpaper_tile", item.tileOptimized)
        put("wallpaper_zoom_percent", 100)
        put("wallpaper_horizontal_position", 50)
        put("wallpaper_tile_portrait_columns", 2)
        put("wallpaper_tile_portrait_rows", 3)
        put("wallpaper_tile_landscape_columns", 3)
        put("wallpaper_tile_landscape_rows", 2)
        put("theme_accent", if (item.animatedRenderer == BeastLava.ID) BeastLava.COLOR else EdenAuraContract.ACCENT)
        put("wallpaper_color_match", false)
    }
    fun save(id: String, values: Map<String, Any>) { replace(saved(id), values) }
    fun select(values: Map<String, Any>) { replace(active, values) }
    fun ensureDefault() {
        if (!active.contains("wallpaper_source_kind")) select(values(WallpaperGalleryCatalog.animated.last()))
    }
    companion object {
        fun replace(prefs: SharedPreferences, values: Map<String, Any>) {
            val edit = prefs.edit().clear()
            values.forEach { (key, value) -> when(value) {
                is String -> edit.putString(key, value)
                is Boolean -> edit.putBoolean(key, value)
                is Int -> edit.putInt(key, value)
                is Long -> edit.putLong(key, value)
                is Float -> edit.putFloat(key, value)
            } }
            check(edit.commit()) { "Could not save wallpaper settings" }
        }
    }
}

package com.tmwrath.elysiumhome

import android.app.WallpaperManager
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.SharedPreferences
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import com.tmwrath.elysiumhome.workspaces.SharedPreferencesWorkspaceRepository

/** Read-only visual tokens for the wallpaper companion; no layouts, files or arbitrary preferences. */
class CompanionThemeProvider : ContentProvider() {
    private val themeUri = Uri.parse("content://com.tmwrath.elysiumhome.theme")
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        context?.contentResolver?.notifyChange(themeUri, null)
    }
    override fun onCreate(): Boolean {
        context?.getSharedPreferences("elysium_home", Context.MODE_PRIVATE)
            ?.registerOnSharedPreferenceChangeListener(listener)
        return true
    }
    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        // Android validates callingPackage against Binder UID. Different Play signing keys are OK:
        // these three non-sensitive visual values are the entire API, never arbitrary prefs/files.
        if (callingPackage != "com.tmwrath.tmw") throw SecurityException("Wallpaper companion only")
        require(method == "theme" && arg == null && extras == null) { "Unsupported theme request" }
        val ctx = requireNotNull(context)
        val raw = ctx.getSharedPreferences("elysium_home", Context.MODE_PRIVATE)
        // Reading a theme must not initialize/migrate an unopened Home installation.
        val prefs = if (raw.contains("workspace_schema_version"))
            SharedPreferencesWorkspaceRepository(raw, initialize = false).preferences()
        else raw
        val colorMatch = prefs.getBoolean("wallpaper_color_match", false)
        var accent = prefs.getInt("theme_accent", ThemeAccentPalette.colors.first())
        var surface = prefs.getInt("theme_surface", 0xff121212.toInt())
        // Home can be paused while its wallpaper changes. Resolve with the same matcher without
        // writing launcher preferences, changing a wallpaper, or sampling the editor's draft.
        if (colorMatch && Build.VERSION.SDK_INT >= 27) {
            val colors = runCatching {
                WallpaperManager.getInstance(ctx).getWallpaperColors(WallpaperManager.FLAG_SYSTEM)
            }.getOrNull()
            if (colors != null) {
                val match = WallpaperColorMatcher.match(listOfNotNull(
                    colors.primaryColor, colors.secondaryColor, colors.tertiaryColor
                ).map { it.toArgb() }.toIntArray())
                accent = match.accent
                surface = match.surface
            }
        }
        return Bundle().apply {
            putInt("accent", accent)
            putInt("surface", surface)
            putBoolean("color_match", colorMatch)
        }
    }
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri = throw UnsupportedOperationException("Read only")
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException("Read only")
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException("Read only")
}

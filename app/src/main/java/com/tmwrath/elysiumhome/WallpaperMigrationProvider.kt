package com.tmwrath.elysiumhome

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import com.tmwrath.elysiumhome.workspaces.SharedPreferencesWorkspaceRepository
import org.json.JSONObject
import java.io.FileNotFoundException

/** Read-only, signature-protected transfer of the active workspace's wallpaper, never launcher data. */
class WallpaperMigrationProvider : ContentProvider() {
    override fun onCreate() = true
    private fun prefs() = SharedPreferencesWorkspaceRepository(requireNotNull(context).getSharedPreferences("elysium_home",0)).preferences()
    private val keys = setOf("wallpaper_uri", "wallpaper_lock_uri", "wallpaper_special_locked_uri", "wallpaper_source_kind", "wallpaper_tile", "wallpaper_zoom_percent", "wallpaper_horizontal_position", "wallpaper_tile_portrait_columns", "wallpaper_tile_portrait_rows", "wallpaper_tile_landscape_columns", "wallpaper_tile_landscape_rows", "wallpaper_color_match", "theme_accent", "theme_surface")
    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        requireNotNull(context).enforceCallingOrSelfPermission("com.tmwrath.elysiumhome.permission.WALLPAPER_MIGRATION", "Wallpaper migration requires the same app signer")
        require(method == "export")
        val json = JSONObject()
        prefs().all.filterKeys { it in keys }.forEach { (k,v) -> if(v != null) json.put(k,v) }
        return Bundle().apply { putString("wallpaper",json.toString()) }
    }
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if(mode != "r" || uri.lastPathSegment !in setOf("wallpaper_uri","wallpaper_lock_uri","wallpaper_special_locked_uri")) throw FileNotFoundException()
        val value = prefs().getString(uri.lastPathSegment,null) ?: throw FileNotFoundException()
        // Stream only a selected wallpaper, never an arbitrary caller-supplied filesystem path.
        val input = requireNotNull(context).contentResolver.openInputStream(Uri.parse(value)) ?: throw FileNotFoundException()
        val pipe = ParcelFileDescriptor.createPipe()
        Thread { input.use { source -> ParcelFileDescriptor.AutoCloseOutputStream(pipe[1]).use { source.copyTo(it) } } }.start()
        return pipe[0]
    }
    override fun getType(uri: Uri) = "application/octet-stream"
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException()
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException()
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException()
}

package com.tmwrath.elysiumhome

import android.content.SharedPreferences

/**
 * MRU ring of the last device-picked wallpaper images (max 10, deduped, newest first).
 * Built-in presets never enter this list — only images the user picked from storage.
 */
object WallpaperHistoryStore {
    const val KEY = "device_wallpaper_history"
    const val MAX_ENTRIES = 10
    private const val SEPARATOR = "\n"

    fun load(prefs: SharedPreferences): List<String> =
        prefs.getString(KEY, null)
            ?.split(SEPARATOR)
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            .orEmpty()

    fun remember(prefs: SharedPreferences, uri: String) {
        prefs.edit().putString(KEY, updated(load(prefs), uri).joinToString(SEPARATOR)).apply()
    }

    fun forget(prefs: SharedPreferences, uri: String) {
        prefs.edit().putString(KEY, load(prefs).filter { it != uri }.joinToString(SEPARATOR)).apply()
    }

    /** Pure so unit tests can verify ordering, dedupe, and cap without Android prefs. */
    fun updated(existing: List<String>, uri: String): List<String> =
        (listOf(uri) + existing.filter { it != uri }).take(MAX_ENTRIES)
}

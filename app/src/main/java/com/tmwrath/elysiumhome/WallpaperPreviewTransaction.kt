package com.tmwrath.elysiumhome

import android.content.SharedPreferences

/** Keeps edits made inside Android's live-wallpaper preview separate until Apply succeeds. */
object WallpaperPreviewTransaction {
    const val ACTIVE_KEY = "wallpaper_preview_active"
    private const val VALUE_PREFIX = "wallpaper_preview_value_"
    private const val REMOVED_PREFIX = "wallpaper_preview_removed_"

    val keys = setOf(
        "wallpaper_uri",
        "wallpaper_special_locked_uri",
        "wallpaper_special_apply_pending",
        "wallpaper_source_kind",
        "wallpaper_fill",
        "wallpaper_zoom_percent",
        "wallpaper_horizontal_position",
        "wallpaper_tile",
        "wallpaper_tile_portrait_columns",
        "wallpaper_tile_portrait_rows",
        "wallpaper_tile_landscape_columns",
        "wallpaper_tile_landscape_rows",
        "wallpaper_color_match",
        "theme_accent",
        "theme_surface"
    )

    fun previewKey(key: String) = "$VALUE_PREFIX$key"
    fun removedKey(key: String) = "$REMOVED_PREFIX$key"

    fun begin(prefs: SharedPreferences) {
        clear(prefs)
        prefs.edit().putBoolean(ACTIVE_KEY, true).commit()
    }

    fun commit(prefs: SharedPreferences) = commit(prefs, WallpaperTargetPolicy.ApplyTarget.BOTH)

    /**
     * Commits the pending preview state for the picker target the user applied to.
     * A pending image normally lands on [WallpaperTargetPolicy.HOME_URI_KEY]; for a Lock-only apply
     * it is routed to [WallpaperTargetPolicy.LOCK_URI_KEY] so the untouched Home source survives,
     * and `wallpaper_source_kind` stays with the untouched Home image. Applying to Both clears any
     * explicit Lock source so the Lock engine falls back to the new Home image.
     */
    fun commit(prefs: SharedPreferences, target: WallpaperTargetPolicy.ApplyTarget) {
        if (!prefs.getBoolean(ACTIVE_KEY, false)) return
        val editor = prefs.edit()
        keys.forEach { key ->
            if (!WallpaperTargetPolicy.shouldCommitPreviewKey(key, target)) return@forEach
            val effectiveKey = when {
                key == WallpaperTargetPolicy.HOME_URI_KEY &&
                    target == WallpaperTargetPolicy.ApplyTarget.LOCK -> WallpaperTargetPolicy.LOCK_URI_KEY
                key == "wallpaper_source_kind" &&
                    target == WallpaperTargetPolicy.ApplyTarget.LOCK -> null
                else -> key
            } ?: return@forEach
            when {
                prefs.getBoolean(removedKey(key), false) -> editor.remove(effectiveKey)
                prefs.contains(previewKey(key)) -> copyValue(prefs.all[previewKey(key)], effectiveKey, editor)
            }
        }
        val pendingImageChanged = prefs.getBoolean(removedKey(WallpaperTargetPolicy.HOME_URI_KEY), false) ||
            prefs.contains(previewKey(WallpaperTargetPolicy.HOME_URI_KEY))
        if (target == WallpaperTargetPolicy.ApplyTarget.BOTH && pendingImageChanged) {
            editor.remove(WallpaperTargetPolicy.LOCK_URI_KEY)
        }
        clearPreviewKeys(editor)
        editor.commit()
    }

    fun discard(prefs: SharedPreferences) {
        if (!prefs.getBoolean(ACTIVE_KEY, false)) return
        clear(prefs)
    }

    private fun clear(prefs: SharedPreferences) {
        val editor = prefs.edit()
        clearPreviewKeys(editor)
        editor.commit()
    }

    private fun clearPreviewKeys(editor: SharedPreferences.Editor) {
        editor.remove(ACTIVE_KEY)
        keys.forEach { key ->
            editor.remove(previewKey(key))
            editor.remove(removedKey(key))
        }
    }

    private fun copyValue(value: Any?, key: String, editor: SharedPreferences.Editor) {
        when (value) {
            is String -> editor.putString(key, value)
            is Int -> editor.putInt(key, value)
            is Long -> editor.putLong(key, value)
            is Float -> editor.putFloat(key, value)
            is Boolean -> editor.putBoolean(key, value)
            is Set<*> -> @Suppress("UNCHECKED_CAST") editor.putStringSet(key, value as Set<String>)
        }
    }
}

/** SharedPreferences view that overlays pending preview values without exposing them to installed engines. */
class WallpaperPreviewPreferences(private val committed: SharedPreferences) : SharedPreferences {
    private fun mapped(key: String) = WallpaperPreviewTransaction.previewKey(key)
    private fun removed(key: String) = committed.getBoolean(WallpaperPreviewTransaction.removedKey(key), false)
    private fun usePreview(key: String) = WallpaperPreviewTransaction.keys.contains(key) && committed.contains(mapped(key))

    override fun getAll(): MutableMap<String, *> = committed.all.toMutableMap().apply {
        WallpaperPreviewTransaction.keys.forEach { key ->
            if (removed(key)) remove(key)
            else if (usePreview(key)) this[key] = committed.all[mapped(key)]
        }
    }

    override fun getString(key: String, defValue: String?): String? = when {
        removed(key) -> defValue
        usePreview(key) -> committed.getString(mapped(key), defValue)
        else -> committed.getString(key, defValue)
    }

    override fun getStringSet(key: String, defValues: MutableSet<String>?): MutableSet<String>? = when {
        removed(key) -> defValues
        usePreview(key) -> committed.getStringSet(mapped(key), defValues)
        else -> committed.getStringSet(key, defValues)
    }

    override fun getInt(key: String, defValue: Int) = when {
        removed(key) -> defValue
        usePreview(key) -> committed.getInt(mapped(key), defValue)
        else -> committed.getInt(key, defValue)
    }

    override fun getLong(key: String, defValue: Long) = when {
        removed(key) -> defValue
        usePreview(key) -> committed.getLong(mapped(key), defValue)
        else -> committed.getLong(key, defValue)
    }

    override fun getFloat(key: String, defValue: Float) = when {
        removed(key) -> defValue
        usePreview(key) -> committed.getFloat(mapped(key), defValue)
        else -> committed.getFloat(key, defValue)
    }

    override fun getBoolean(key: String, defValue: Boolean) = when {
        removed(key) -> defValue
        usePreview(key) -> committed.getBoolean(mapped(key), defValue)
        else -> committed.getBoolean(key, defValue)
    }

    override fun contains(key: String): Boolean = !removed(key) && (usePreview(key) || committed.contains(key))

    override fun edit(): SharedPreferences.Editor = PreviewEditor(committed.edit())
    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) =
        committed.registerOnSharedPreferenceChangeListener(listener)
    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) =
        committed.unregisterOnSharedPreferenceChangeListener(listener)

    private class PreviewEditor(private val editor: SharedPreferences.Editor) : SharedPreferences.Editor {
        private fun key(key: String) = if (WallpaperPreviewTransaction.keys.contains(key)) WallpaperPreviewTransaction.previewKey(key) else key
        private fun clearRemoval(key: String) { if (WallpaperPreviewTransaction.keys.contains(key)) editor.remove(WallpaperPreviewTransaction.removedKey(key)) }

        override fun putString(key: String, value: String?) = apply { clearRemoval(key); editor.putString(key(key), value) }
        override fun putStringSet(key: String, values: MutableSet<String>?) = apply { clearRemoval(key); editor.putStringSet(key(key), values) }
        override fun putInt(key: String, value: Int) = apply { clearRemoval(key); editor.putInt(key(key), value) }
        override fun putLong(key: String, value: Long) = apply { clearRemoval(key); editor.putLong(key(key), value) }
        override fun putFloat(key: String, value: Float) = apply { clearRemoval(key); editor.putFloat(key(key), value) }
        override fun putBoolean(key: String, value: Boolean) = apply { clearRemoval(key); editor.putBoolean(key(key), value) }
        override fun remove(key: String) = apply {
            if (WallpaperPreviewTransaction.keys.contains(key)) {
                editor.remove(WallpaperPreviewTransaction.previewKey(key))
                editor.putBoolean(WallpaperPreviewTransaction.removedKey(key), true)
            } else editor.remove(key)
        }
        override fun clear() = apply { WallpaperPreviewTransaction.keys.forEach { remove(it) } }
        override fun commit() = editor.commit()
        override fun apply() = editor.apply()
    }
}

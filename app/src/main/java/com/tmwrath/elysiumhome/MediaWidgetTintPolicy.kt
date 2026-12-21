package com.tmwrath.elysiumhome

/**
 * Source-selection and fallback policy for the media widget card tint. The widget keeps its
 * translucent panel alpha and geometry untouched; only the tint RGB source switches between the
 * wallpaper-matched surface tint and the current album artwork's color.
 */
object MediaWidgetTintPolicy {
    const val PREF_KEY = "media_widget_color_source"
    const val SOURCE_WALLPAPER = "wallpaper"
    const val SOURCE_ALBUM_ART = "album_art"
    const val SOURCE_ALBUM_ART_BACKGROUND = "album_art_background"
    const val LABEL_WALLPAPER = "Wallpaper"
    const val LABEL_ALBUM_ART = "Album art"
    const val LABEL_ALBUM_ART_BACKGROUND = "Album art background"

    /** Persisted pref → known source; anything unrecognized stays on wallpaper matching. */
    fun sourceFromPref(value: String?): String = when (value) {
        SOURCE_ALBUM_ART -> SOURCE_ALBUM_ART
        SOURCE_ALBUM_ART_BACKGROUND -> SOURCE_ALBUM_ART_BACKGROUND
        else -> SOURCE_WALLPAPER
    }

    fun sourceLabel(source: String): String = when (source) {
        SOURCE_ALBUM_ART -> LABEL_ALBUM_ART
        SOURCE_ALBUM_ART_BACKGROUND -> LABEL_ALBUM_ART_BACKGROUND
        else -> LABEL_WALLPAPER
    }

    /**
     * Tint hue for the media widget card. Album art mode falls back to the wallpaper-matched
     * surface tint whenever the artwork is absent or unreadable ([albumArtColor] == null).
     */
    fun resolveTint(source: String?, albumArtColor: Int?, wallpaperColor: Int): Int =
        if (sourceFromPref(source) != SOURCE_WALLPAPER && albumArtColor != null) albumArtColor else wallpaperColor

    /** Album hues need enough value to remain visible after the dark-panel transform. */
    fun panelLightness(source: String?, albumArtColor: Int?): Float =
        if (sourceFromPref(source) == SOURCE_ALBUM_ART && albumArtColor != null) 0.28f else 0.04f

    fun showsAlbumArtBackground(source: String?, artworkAvailable: Boolean): Boolean =
        sourceFromPref(source) == SOURCE_ALBUM_ART_BACKGROUND && artworkAvailable

    fun albumArtBackgroundAlpha(): Float = 0.42f

    /**
     * Deterministic average of a downsampled album-art pixel grid (ARGB ints). Transparent,
     * near-black, and near-white pixels are skipped so the tint keeps a usable hue; returns null
     * when nothing usable remains, which routes the widget back to wallpaper matching.
     */
    fun dominantColor(pixels: IntArray): Int? {
        var count = 0L
        var red = 0L
        var green = 0L
        var blue = 0L
        for (pixel in pixels) {
            if (pixel ushr 24 < 0x80) continue
            val r = (pixel shr 16) and 0xFF
            val g = (pixel shr 8) and 0xFF
            val b = pixel and 0xFF
            if (r + g + b < 48) continue
            if (r > 235 && g > 235 && b > 235) continue
            red += r
            green += g
            blue += b
            count++
        }
        if (count == 0L) return null
        return (0xFF shl 24) or
            ((red / count).toInt() shl 16) or
            ((green / count).toInt() shl 8) or
            (blue / count).toInt()
    }
}
